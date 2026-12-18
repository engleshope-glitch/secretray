// v1.0.37 단위 테스트 — Supabase Realtime(WebSocket) 메시지 규칙(realtime_core.h)
//
//   김진현 님 지시(2026-12-18 · 단톡방 682): "실시간으로 당기자"
//     바탕화면 달력이 Supabase Realtime WebSocket(postgres_changes)으로 서버 행 변경을 즉시 받는 판.
//
//   확인하는 것
//     1  WebSocket 주소 — https→wss, apikey·vsn=1.0.0·access_token(퍼센트 인코딩, JS encodeURIComponent 와 같게)
//     2  phx_join 메시지 — topic·payload.config.postgres_changes(event '*', public, secretary_state,
//                          filter user_id=eq.<uid>)·ref·join_ref (couple-diary 와 같은 규약)
//     3  heartbeat 메시지 — topic phoenix · event heartbeat · 25~30초 주기
//     4  수신 메시지 해석 — phx_reply(ok/error) · phx_error · postgres_changes(record / data.record)
//     5  updated_at 시각 비교 — .000Z 와 +00:00 꼴을 같은 순간으로 읽는다
//     6  자기 에코 거르기 — 방금 올린 행의 에코만 거르고, 다른 기기의 변경은 받는다
//     7  재연결 백오프 — 2.5s → 5s → 10s → 20s → 30s(상한)
//
//   g++ -std=c++17 -O2 -o test_v1037 tests/test_v1037.cpp native/src/json.cpp
#include <cstdio>
#include <string>

#include "../native/src/json.h"
#include "../native/src/realtime_core.h"

static int g_pass = 0;
static int g_fail = 0;

static void Check(bool cond, const std::string& what, const std::string& detail = "") {
    if (cond) {
        g_pass++;
    } else {
        g_fail++;
        std::printf("FAIL: %s %s\n", what.c_str(), detail.c_str());
    }
}

static bool Contains(const std::string& hay, const std::string& needle) {
    return hay.find(needle) != std::string::npos;
}

static const char* kBase = "https://zzrgjdzybrjemkorrlmj.supabase.co";
static const char* kKey = "sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm";
static const char* kUid = "3f1c9a2e-7b4d-4e8a-9f11-0123456789ab";
static const char* kJwt =
    "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIzZjFjIn0.abc_DEF-123+xyz/==";

// ── 1) 주소 ──────────────────────────────────────────
static void TestUrl() {
    Check(rt::UrlEncode("abcXYZ019-_.!~*'()") == "abcXYZ019-_.!~*'()", "encodeURIComponent — 남기는 문자");
    Check(rt::UrlEncode("a b") == "a%20b", "공백은 %20");
    Check(rt::UrlEncode("a+b/c=d&e") == "a%2Bb%2Fc%3Dd%26e", "+ / = & 를 인코딩");
    Check(rt::UrlEncode("eyJ.abc_DEF-123") == "eyJ.abc_DEF-123", "JWT 점·밑줄·붙임표는 그대로");

    const std::string url = rt::BuildWebSocketUrl(kBase, kKey, kJwt);
    Check(url.rfind("wss://zzrgjdzybrjemkorrlmj.supabase.co/realtime/v1/websocket?", 0) == 0,
          "https → wss 로 바꾸고 /realtime/v1/websocket", url);
    Check(Contains(url, "apikey=" + std::string(kKey)), "apikey 가 그대로 들어간다");
    Check(Contains(url, "&vsn=1.0.0"), "vsn=1.0.0");
    Check(Contains(url, "&access_token=" + std::string("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIzZjFjIn0.abc_DEF-123%2Bxyz%2F%3D%3D")),
          "access_token 은 퍼센트 인코딩한다", url);
    Check(!Contains(url, "abc_DEF-123+xyz"), "토큰의 + 가 그대로 나가면 안 된다");

    // 끝 슬래시가 있어도 같은 주소
    Check(rt::BuildWebSocketUrl(std::string(kBase) + "/", kKey, kJwt) == url, "끝 슬래시를 정리한다");
    // http → ws (시험용)
    Check(rt::BuildWebSocketUrl("http://localhost:54321", "k", "t") ==
              "ws://localhost:54321/realtime/v1/websocket?apikey=k&vsn=1.0.0&access_token=t",
          "http → ws");

    // 호스트·포트·경로 나누기 (WinHTTP 는 host 와 path 를 따로 받는다)
    rt::WsEndpoint ep;
    Check(rt::SplitWebSocketEndpoint(url, &ep), "WebSocket 주소를 나눈다");
    Check(ep.secure, "wss 는 secure");
    Check(ep.host == "zzrgjdzybrjemkorrlmj.supabase.co", "호스트", ep.host);
    Check(ep.port == 443, "기본 포트 443");
    Check(ep.path.rfind("/realtime/v1/websocket?apikey=", 0) == 0, "경로는 /realtime/v1/websocket?...", ep.path);
    Check(!Contains(ep.host, "/"), "호스트에 경로가 섞이지 않는다");

    rt::WsEndpoint ep2;
    Check(rt::SplitWebSocketEndpoint("ws://localhost:54321/realtime/v1/websocket?x=1", &ep2), "ws 주소도 나눈다");
    Check(!ep2.secure && ep2.port == 54321 && ep2.host == "localhost" && ep2.path == "/realtime/v1/websocket?x=1",
          "ws · 사용자 포트 · 경로", ep2.host + ":" + std::to_string(ep2.port) + ep2.path);
    rt::WsEndpoint bad;
    Check(!rt::SplitWebSocketEndpoint("ftp://x/y", &bad), "wss/ws 주소가 아니면 거부");
}

// ── 2) phx_join 메시지 ────────────────────────────────
static void TestJoin() {
    const std::string msg = rt::BuildJoinMessage(rt::kTable, kUid, kJwt, 1);
    bool ok = false;
    const dc::Json j = dc::Json::Parse(msg, &ok);
    Check(ok && j.isObject(), "가입 메시지는 JSON 객체", msg);

    Check(j["topic"].asString() == std::string("realtime:public:secretary_state:user_id=eq.") + kUid,
          "topic = realtime:public:secretary_state:user_id=eq.<uid>", j["topic"].asString());
    Check(j["event"].asString() == "phx_join", "event = phx_join");
    Check(j["payload"]["access_token"].asString() == kJwt, "payload.access_token");
    Check(j["ref"].asString() == "1" && j["join_ref"].asString() == "1", "ref · join_ref = 1");

    const dc::Json& changes = j["payload"]["config"]["postgres_changes"];
    Check(changes.isArray() && changes.size() == 1, "postgres_changes 배열 1개");
    Check(changes.at(0)["event"].asString() == "*", "postgres_changes.event = *");
    Check(changes.at(0)["schema"].asString() == "public", "schema = public");
    Check(changes.at(0)["table"].asString() == "secretary_state", "table = secretary_state");
    Check(changes.at(0)["filter"].asString() == std::string("user_id=eq.") + kUid,
          "filter = user_id=eq.<uid>", changes.at(0)["filter"].asString());

    const std::string msg7 = rt::BuildJoinMessage(rt::kTable, kUid, kJwt, 7);
    const dc::Json j7 = dc::Json::Parse(msg7, &ok);
    Check(j7["ref"].asString() == "7" && j7["join_ref"].asString() == "7", "ref 번호가 그대로 들어간다");
}

// ── 3) heartbeat ─────────────────────────────────────
static void TestHeartbeat() {
    const std::string msg = rt::BuildHeartbeatMessage(2);
    bool ok = false;
    const dc::Json j = dc::Json::Parse(msg, &ok);
    Check(ok && j.isObject(), "하트비트는 JSON 객체", msg);
    Check(j["topic"].asString() == "phoenix", "topic = phoenix");
    Check(j["event"].asString() == "heartbeat", "event = heartbeat");
    Check(j["payload"].isObject() && j["payload"].size() == 0, "payload = 빈 객체");
    Check(j["ref"].asString() == "2", "ref = 2");

    Check(rt::kHeartbeatMs >= 25000 && rt::kHeartbeatMs <= 30000, "하트비트 주기 25~30초",
          std::to_string(rt::kHeartbeatMs));
    Check(rt::kStaleRecvMs > rt::kHeartbeatMs, "수신 끊김 판정이 하트비트 주기보다 길다",
          std::to_string(rt::kStaleRecvMs));
    Check(rt::kJoinTimeoutMs > 0 && rt::kJoinTimeoutMs < rt::kStaleRecvMs, "가입 응답 제한 시간");
    Check(rt::kEchoGuardMs > 0 && rt::kEchoGuardMs <= 5000, "에코 창 5초 이내");
    Check(std::string(rt::kTable) == "secretary_state", "표 이름이 secretary_state");
}

// ── 4) 수신 메시지 해석 ───────────────────────────────
static void TestParse() {
    {
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"topic\":\"realtime:public:secretary_state:user_id=eq.u1\",\"event\":\"phx_reply\","
            "\"payload\":{\"status\":\"ok\",\"response\":{}},\"ref\":\"1\"}");
        Check(m.kind == rt::MsgKind::Reply, "phx_reply → Reply");
        Check(m.status == "ok", "status ok");
        Check(m.ref == "1", "ref 1");
    }
    {
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"topic\":\"phoenix\",\"event\":\"phx_reply\",\"payload\":{\"status\":\"ok\"},\"ref\":\"3\"}");
        Check(m.kind == rt::MsgKind::Reply && m.status == "ok" && m.topic == "phoenix",
              "하트비트 응답도 phx_reply ok");
    }
    {
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"topic\":\"realtime:public:secretary_state\",\"event\":\"phx_reply\","
            "\"payload\":{\"status\":\"error\",\"response\":{\"reason\":\"Invalid JWT\"}},\"ref\":\"1\"}");
        Check(m.kind == rt::MsgKind::Reply && m.status == "error", "phx_reply error 를 읽는다");
    }
    {
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"topic\":\"realtime:public:secretary_state\",\"event\":\"phx_error\",\"payload\":{}}");
        Check(m.kind == rt::MsgKind::Error, "phx_error → Error");
    }
    {
        // couple-diary 가 읽는 모양: payload.record
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"topic\":\"realtime:public:secretary_state:user_id=eq.u1\",\"event\":\"postgres_changes\","
            "\"payload\":{\"ids\":[1],\"data\":{\"schema\":\"public\",\"table\":\"secretary_state\","
            "\"commit_timestamp\":\"2026-12-18T00:20:00Z\",\"type\":\"UPDATE\","
            "\"record\":{\"user_id\":\"u1\",\"updated_at\":\"2026-12-18T09:20:00+00:00\",\"data\":{\"events\":[]}},"
            "\"old_record\":{}},\"record\":{\"user_id\":\"u1\",\"updated_at\":\"2026-12-18T09:20:00+00:00\"}}}");
        Check(m.kind == rt::MsgKind::PostgresChange, "postgres_changes → PostgresChange");
        Check(m.hasRecord, "record 를 읽었다");
        Check(m.recordUserId == "u1", "record.user_id", m.recordUserId);
        Check(m.recordUpdatedAt == "2026-12-18T09:20:00+00:00", "record.updated_at", m.recordUpdatedAt);
    }
    {
        // payload.record 가 없고 payload.data.record 만 있는 모양
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"topic\":\"realtime:public:secretary_state\",\"event\":\"postgres_changes\","
            "\"payload\":{\"data\":{\"record\":{\"user_id\":\"u2\",\"updated_at\":\"2026-12-18T09:21:00Z\"}}}}");
        Check(m.kind == rt::MsgKind::PostgresChange && m.hasRecord, "data.record 모양도 읽는다");
        Check(m.recordUserId == "u2", "data.record 의 user_id", m.recordUserId);
        Check(m.recordUpdatedAt == "2026-12-18T09:21:00Z", "data.record 의 updated_at", m.recordUpdatedAt);
    }
    {
        // DELETE 레코드에는 updated_at 이 없을 수 있다 — 그래도 변경으로 받는다
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"event\":\"postgres_changes\",\"payload\":{\"record\":{\"user_id\":\"u1\"}}}");
        Check(m.kind == rt::MsgKind::PostgresChange && m.hasRecord, "record 에 updated_at 이 없어도 받는다");
        Check(m.recordUpdatedAt.empty(), "updated_at 없음은 빈 문자열");
    }
    {
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage(
            "{\"topic\":\"realtime:public:secretary_state\",\"event\":\"system\",\"payload\":{\"status\":\"ok\"}}");
        Check(m.kind == rt::MsgKind::Other, "system 등 나머지는 Other");
    }
    {
        const rt::RealtimeMessage m = rt::ParseRealtimeMessage("not json");
        Check(m.kind == rt::MsgKind::Other && !m.hasRecord, "깨진 JSON 은 Other");
        const rt::RealtimeMessage m2 = rt::ParseRealtimeMessage("[1,2,3]");
        Check(m2.kind == rt::MsgKind::Other, "객체가 아니면 Other");
    }
}

// ── 5) ISO 시각 읽기 ─────────────────────────────────
static void TestIso() {
    const long long k2026 = 1797585600000LL;   // 2026-12-18T09:20:00Z
    Check(rt::ParseIsoUtcMs("2026-12-18T09:20:00.000Z") == k2026, "우리가 push 하는 .000Z 꼴",
          std::to_string(rt::ParseIsoUtcMs("2026-12-18T09:20:00.000Z")));
    Check(rt::ParseIsoUtcMs("2026-12-18T09:20:00+00:00") == k2026, "Postgres 가 되돌려 주는 +00:00 꼴",
          std::to_string(rt::ParseIsoUtcMs("2026-12-18T09:20:00+00:00")));
    Check(rt::ParseIsoUtcMs("2026-12-18T09:20:00Z") == k2026, "소수점 없는 Z");
    Check(rt::ParseIsoUtcMs("2026-12-18T18:20:00+09:00") == k2026, "+09:00 은 9시간 빼고 읽는다");
    Check(rt::ParseIsoUtcMs("2026-12-18T09:20:00.123456+00:00") == k2026 + 123, "밀리초 첫 3자리까지");
    Check(rt::ParseIsoUtcMs("2026-12-18T09:20:00.5Z") == k2026 + 500, ".5 는 500ms");
    Check(rt::ParseIsoUtcMs("2000-02-29T12:00:00Z") == 951825600000LL, "윤년 2000-02-29");
    Check(rt::ParseIsoUtcMs("") == 0, "빈 문자열은 0");
    Check(rt::ParseIsoUtcMs("어제") == 0, "형식이 아니면 0");
    Check(rt::ParseIsoUtcMs("2026-12-18") == 0, "날짜만 있으면 0");
    Check(rt::ParseIsoUtcMs("2026-13-01T00:00:00Z") == 0, "13월은 0");
    Check(rt::ParseIsoUtcMs("2026-12-18T09:20:00.000Z extra") == 0, "꼬리가 붙으면 0");
}

// ── 6) 자기 에코 거르기 ──────────────────────────────
static void TestEcho() {
    const std::string mine = "2026-12-18T09:20:00.000Z";
    const std::string minePg = "2026-12-18T09:20:00+00:00";
    const std::string theirs = "2026-12-18T09:20:01.000Z";

    Check(rt::IsOwnEcho(minePg, mine, 0, 0), "같은 순간이면 꼴이 달라도 에코");
    Check(rt::IsOwnEcho(mine, mine, 0, 0), "같은 문자열은 에코");
    Check(!rt::IsOwnEcho(theirs, mine, 0, 0), "1초 다른 다른 기기 변경은 받는다");
    Check(!rt::IsOwnEcho(theirs, mine, 1000, 1500, 2500), "다른 기기 변경은 방금 push 였어도 받는다");
    Check(!rt::IsOwnEcho(minePg, "", 0, 0), "올린 적 없는 행의 변경은 받는다");

    // 시각을 못 읽는 경우에만 마지막 push 뒤 창으로 거른다
    Check(rt::IsOwnEcho("", mine, 1000, 2000, 2500), "시각이 없고 방금 push 했으면 에코로 본다");
    Check(!rt::IsOwnEcho("", mine, 1000, 4000, 2500), "창이 지나면 받는다");
    Check(!rt::IsOwnEcho("", "", 0, 4000, 2500), "push 한 적 없으면 받는다");
    Check(rt::IsOwnEcho("이상한값", mine, 1000, 1500, 2500), "읽을 수 없는 시각 + 방금 push → 거른다");
    Check(!rt::IsOwnEcho("이상한값", mine, 1000, 9000, 2500), "읽을 수 없는 시각 + 한참 뒤 → 받는다");
}

// ── 7) 재연결 백오프 ─────────────────────────────────
static void TestBackoff() {
    Check(rt::ReconnectDelayMs(1) == 2500, "1회 실패 → 2.5초", std::to_string(rt::ReconnectDelayMs(1)));
    Check(rt::ReconnectDelayMs(2) == 5000, "2회 → 5초", std::to_string(rt::ReconnectDelayMs(2)));
    Check(rt::ReconnectDelayMs(3) == 10000, "3회 → 10초", std::to_string(rt::ReconnectDelayMs(3)));
    Check(rt::ReconnectDelayMs(4) == 20000, "4회 → 20초", std::to_string(rt::ReconnectDelayMs(4)));
    Check(rt::ReconnectDelayMs(5) == 30000, "5회 → 30초", std::to_string(rt::ReconnectDelayMs(5)));
    Check(rt::ReconnectDelayMs(6) == 30000, "6회 이후는 30초 상한", std::to_string(rt::ReconnectDelayMs(6)));
    Check(rt::ReconnectDelayMs(100) == 30000, "아주 오래 실패해도 30초 상한");
    Check(rt::ReconnectDelayMs(0) == 0, "실패 0회는 대기 없음");
    long long prev = 0;
    bool monotonic = true;
    for (int i = 1; i <= 20; i++) {
        const long long d = rt::ReconnectDelayMs(i);
        if (d < prev || d > rt::kReconnectMaxMs) monotonic = false;
        prev = d;
    }
    Check(monotonic, "백오프는 늘어나기만 하고 상한을 넘지 않는다");
}

int main() {
    TestUrl();
    TestJoin();
    TestHeartbeat();
    TestParse();
    TestIso();
    TestEcho();
    TestBackoff();
    std::printf("\nv1.0.37 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
