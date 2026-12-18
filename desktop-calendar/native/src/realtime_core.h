// v1.0.37 — Supabase Realtime(WebSocket) 메시지 규칙 — Win32 비의존 순수 계산
//
//   couple-diary(index.html) 가 쓰는 Phoenix 채널 v1.0.0 규약을 그대로 옮긴다.
//     · 주소  : wss://<project>.supabase.co/realtime/v1/websocket?apikey=<key>&vsn=1.0.0&access_token=<jwt>
//     · 가입  : topic `realtime:public:secretary_state:user_id=eq.<uid>`
//               event `phx_join`, payload.config.postgres_changes = [{event:'*', schema:'public',
//               table:'secretary_state', filter:'user_id=eq.<uid>'}], ref = join_ref = "1"
//     · 심장  : 25초마다 {topic:'phoenix', event:'heartbeat', payload:{}, ref:"N"}
//     · 수신  : event `postgres_changes` → payload.record(또는 payload.data.record) 의 user_id·updated_at
//     · 응답  : event `phx_reply` → payload.status ('ok' | 'error')
//
//   여기의 함수는 모두 헤더 하나로 끝나 Linux 단위 테스트(tests/test_v1037.cpp)에서 그대로 불러 쓴다.
#pragma once

#include <cstdlib>
#include <string>

#include "json.h"

namespace rt {

// ── 시간·재연결 상수 ─────────────────────────────────
constexpr int kHeartbeatMs = 25000;      // Phoenix heartbeat 주기 (25~30초)
constexpr int kJoinTimeoutMs = 12000;    // phx_join 응답을 이만큼 기다린다
constexpr int kStaleRecvMs = 75000;      // 마지막 수신이 이보다 오래되면 끊긴 것으로 본다(하트비트 2번+여유)
constexpr int kEchoGuardMs = 2500;       // 이 PC 가 올린 직후 — 시각을 못 읽는 에코를 거르는 창
constexpr int kReconnectBaseMs = 2500;   // 첫 재연결 대기
constexpr int kReconnectMaxMs = 30000;   // 최대 재연결 대기
constexpr const char* kTable = "secretary_state";

// ── 퍼센트 인코딩 (JS encodeURIComponent 와 같은 규칙) ──
inline std::string UrlEncode(const std::string& s) {
    static const char* kHex = "0123456789ABCDEF";
    std::string out;
    out.reserve(s.size() + 16);
    for (size_t i = 0; i < s.size(); i++) {
        const unsigned char c = static_cast<unsigned char>(s[i]);
        const bool unreserved = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') ||
                                (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' ||
                                c == '!' || c == '~' || c == '*' || c == '\'' || c == '(' || c == ')';
        if (unreserved) {
            out.push_back(static_cast<char>(c));
        } else {
            out.push_back('%');
            out.push_back(kHex[c >> 4]);
            out.push_back(kHex[c & 15]);
        }
    }
    return out;
}

// ── 주소 ─────────────────────────────────────────────
inline std::string BuildWebSocketUrl(const std::string& baseUrl, const std::string& apiKey,
                                     const std::string& accessToken) {
    std::string base = baseUrl;
    while (!base.empty() && base.back() == '/') base.pop_back();
    if (base.rfind("https://", 0) == 0) {
        base = "wss://" + base.substr(8);
    } else if (base.rfind("http://", 0) == 0) {
        base = "ws://" + base.substr(7);
    } else if (base.rfind("wss://", 0) != 0 && base.rfind("ws://", 0) != 0) {
        base = "wss://" + base;
    }
    return base + "/realtime/v1/websocket?apikey=" + UrlEncode(apiKey) + "&vsn=1.0.0&access_token=" +
           UrlEncode(accessToken);
}

struct WsEndpoint {
    bool secure = true;
    std::string host;
    int port = 443;
    std::string path;   // "/realtime/v1/websocket?..."
};

inline bool SplitWebSocketEndpoint(const std::string& url, WsEndpoint* out) {
    if (!out) return false;
    std::string rest = url;
    bool secure = true;
    int port = 443;
    if (rest.rfind("wss://", 0) == 0) {
        rest = rest.substr(6);
    } else if (rest.rfind("ws://", 0) == 0) {
        rest = rest.substr(5);
        secure = false;
        port = 80;
    } else if (rest.rfind("https://", 0) == 0) {
        rest = rest.substr(8);
    } else if (rest.rfind("http://", 0) == 0) {
        rest = rest.substr(7);
        secure = false;
        port = 80;
    } else {
        return false;
    }
    const size_t slash = rest.find('/');
    std::string host = (slash == std::string::npos) ? rest : rest.substr(0, slash);
    const std::string path = (slash == std::string::npos) ? "/" : rest.substr(slash);
    if (host.empty()) return false;
    const size_t colon = host.find(':');
    if (colon != std::string::npos) {
        const int p = std::atoi(host.c_str() + colon + 1);
        if (p > 0) port = p;
        host = host.substr(0, colon);
    }
    out->secure = secure;
    out->host = host;
    out->port = port;
    out->path = path;
    return true;
}

// ── 메시지 만들기 ────────────────────────────────────
inline std::string BuildJoinMessage(const std::string& table, const std::string& userId,
                                    const std::string& accessToken, int ref) {
    dc::Json change = dc::Json::Object();
    change.set("event", dc::Json("*"));
    change.set("schema", dc::Json("public"));
    change.set("table", dc::Json(table));
    change.set("filter", dc::Json("user_id=eq." + userId));

    dc::Json changes = dc::Json::Array();
    changes.push(change);

    dc::Json config = dc::Json::Object();
    config.set("postgres_changes", changes);

    dc::Json payload = dc::Json::Object();
    payload.set("access_token", dc::Json(accessToken));
    payload.set("config", config);

    const std::string refStr = std::to_string(ref);
    dc::Json msg = dc::Json::Object();
    msg.set("topic", dc::Json("realtime:public:" + table + ":user_id=eq." + userId));
    msg.set("event", dc::Json("phx_join"));
    msg.set("payload", payload);
    msg.set("ref", dc::Json(refStr));
    msg.set("join_ref", dc::Json(refStr));
    return msg.dump();
}

inline std::string BuildHeartbeatMessage(int ref) {
    dc::Json msg = dc::Json::Object();
    msg.set("topic", dc::Json("phoenix"));
    msg.set("event", dc::Json("heartbeat"));
    msg.set("payload", dc::Json::Object());
    msg.set("ref", dc::Json(std::to_string(ref)));
    return msg.dump();
}

// ── 메시지 읽기 ──────────────────────────────────────
enum class MsgKind { Other, Reply, Error, PostgresChange };

struct RealtimeMessage {
    MsgKind kind = MsgKind::Other;
    std::string event;
    std::string topic;
    std::string ref;
    std::string status;            // phx_reply: "ok" | "error"
    bool hasRecord = false;
    std::string recordUserId;
    std::string recordUpdatedAt;
};

inline RealtimeMessage ParseRealtimeMessage(const std::string& text) {
    RealtimeMessage out;
    bool ok = false;
    const dc::Json j = dc::Json::Parse(text, &ok);
    if (!ok || !j.isObject()) return out;
    out.event = j["event"].asString();
    out.topic = j["topic"].asString();
    out.ref = j["ref"].asString();
    if (out.event == "phx_reply") {
        out.kind = MsgKind::Reply;
        out.status = j["payload"]["status"].asString();
        return out;
    }
    if (out.event == "phx_error") {
        out.kind = MsgKind::Error;
        return out;
    }
    if (out.event == "postgres_changes") {
        out.kind = MsgKind::PostgresChange;
        const dc::Json& payload = j["payload"];
        const dc::Json* rec = payload.find("record");
        if (!rec || !rec->isObject()) {
            const dc::Json* data = payload.find("data");
            if (data && data->isObject()) rec = data->find("record");
        }
        if (rec && rec->isObject()) {
            out.hasRecord = true;
            out.recordUserId = (*rec)["user_id"].asString();
            out.recordUpdatedAt = (*rec)["updated_at"].asString();
        }
        return out;
    }
    return out;
}

// ── ISO 시각 → UTC 밀리초 (실패하면 0) ─────────────────
//   "2026-12-18T09:20:00.000Z" · "2026-12-18T09:20:00+00:00" · "2026-12-18T18:20:00+09:00" 을 모두 읽는다.
//   (우리가 push 한 updated_at 은 .000Z, Postgres 가 되돌려 주는 값은 +00:00 꼴이라 문자열 비교로는 못 가린다.)
inline long long ParseIsoUtcMs(const std::string& s) {
    if (s.size() < 19) return 0;
    auto num = [&](size_t pos, size_t len, int* out) -> bool {
        if (pos + len > s.size()) return false;
        int v = 0;
        for (size_t i = 0; i < len; i++) {
            const char c = s[pos + i];
            if (c < '0' || c > '9') return false;
            v = v * 10 + (c - '0');
        }
        *out = v;
        return true;
    };
    int Y = 0, M = 0, D = 0, h = 0, m = 0, sec = 0;
    if (!num(0, 4, &Y) || s[4] != '-' || !num(5, 2, &M) || s[7] != '-' || !num(8, 2, &D)) return 0;
    if (s[10] != 'T' && s[10] != 't' && s[10] != ' ') return 0;
    if (!num(11, 2, &h) || s[13] != ':' || !num(14, 2, &m) || s[16] != ':' || !num(17, 2, &sec)) return 0;
    if (M < 1 || M > 12 || D < 1 || D > 31 || h > 23 || m > 59 || sec > 60) return 0;
    size_t i = 19;
    int ms = 0;
    if (i < s.size() && s[i] == '.') {
        i++;
        int digits = 0;
        int frac = 0;
        while (i < s.size() && s[i] >= '0' && s[i] <= '9') {
            if (digits < 3) frac = frac * 10 + (s[i] - '0');
            digits++;
            i++;
        }
        if (digits == 0) return 0;
        for (int d = digits; d < 3; d++) frac *= 10;
        ms = frac;
    }
    int offsetMin = 0;
    if (i < s.size()) {
        const char c = s[i];
        if (c == 'Z' || c == 'z') {
            i++;
        } else if (c == '+' || c == '-') {
            int oh = 0, om = 0;
            if (!num(i + 1, 2, &oh)) return 0;
            size_t j = i + 3;
            if (j < s.size() && s[j] == ':') j++;
            if (j + 2 <= s.size()) {
                if (!num(j, 2, &om)) return 0;
            }
            offsetMin = oh * 60 + om;
            if (c == '-') offsetMin = -offsetMin;
            i = s.size();
        } else {
            return 0;
        }
    }
    if (i < s.size()) return 0;
    // 날짜 → 1970-01-01 부터의 날 수 (Howard Hinnant)
    const long long yy = Y;
    const long long eraM = (M <= 2) ? (yy - 1) : yy;
    const long long era = (eraM >= 0 ? eraM : eraM - 399) / 400;
    const long long yoe = eraM - era * 400;
    const long long mp = (M + 9) % 12;
    const long long doy = (153 * mp + 2) / 5 + D - 1;
    const long long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    const long long days = era * 146097 + doe - 719468;
    const long long totalSec = days * 86400LL + h * 3600LL + m * 60LL + sec - offsetMin * 60LL;
    return totalSec * 1000LL + ms;
}

// ── 자기 에코 거르기 ─────────────────────────────────
//   이 PC 가 방금 올린 행(updated_at = lastPushStamp)이 그대로 되돌아오면 곧바로 다시 받지 않는다.
//   · 둘 다 시각을 읽을 수 있으면 **같은 순간일 때만** 에코다(다른 기기가 그 사이 바꾼 것은 받는다).
//   · 시각을 못 읽는 경우에만 마지막 push 뒤 guardMs 창으로 거른다.
inline bool IsOwnEcho(const std::string& recordUpdatedAt, const std::string& lastPushStamp,
                      long long lastPushTickMs, long long nowTickMs,
                      long long guardMs = kEchoGuardMs) {
    const long long r = ParseIsoUtcMs(recordUpdatedAt);
    const long long p = ParseIsoUtcMs(lastPushStamp);
    if (r > 0 && p > 0) return r == p;
    if (lastPushTickMs > 0 && nowTickMs >= lastPushTickMs && nowTickMs - lastPushTickMs < guardMs)
        return true;
    return false;
}

// ── 재연결 백오프 ────────────────────────────────────
//   failedAttempt = 연속 실패 횟수(1부터). 2.5s → 5s → 10s → 20s → 30s(상한).
inline long long ReconnectDelayMs(int failedAttempt) {
    if (failedAttempt <= 0) return 0;
    long long ms = kReconnectBaseMs;
    for (int i = 1; i < failedAttempt && ms < kReconnectMaxMs; i++) ms *= 2;
    if (ms > kReconnectMaxMs) ms = kReconnectMaxMs;
    return ms;
}

// ── v1.0.38: 설정 창에 보여 줄 실시간 연결 상태 ─────────
//   realtime.cpp 가 유지하는 상태를 UI 스레드가 안전하게 읽고(RtGetStatus),
//   여기 있는 순수 함수가 사람이 읽는 한 줄로 만든다(설정 창 1초 갱신 · 단위 시험).
enum class ConnState {
    Disconnected = 0,   // 로그인 전이거나 지원 안 하는 환경
    Connecting,         // 연결·채널 가입 중
    Connected,          // 가입 완료 — 변경을 즉시 받는 중
    Reconnecting,       // 끊겼고 백오프 뒤 다시 붙는다
};

struct StatusInfo {
    ConnState state = ConnState::Disconnected;
    bool loggedIn = false;
    bool supported = true;          // winhttp.dll 에 WebSocket 함수가 있는가
    int failedAttempts = 0;         // 연속 실패 횟수
    long long lastRecvTickMs = 0;   // 마지막으로 서버 메시지를 받은 tick(0 = 아직 없음)
    long long connectedTickMs = 0;  // 마지막으로 연결된 tick
    long long retryAtTickMs = 0;    // 다음 재시도 예정 tick(0 = 없음)
    long long nowTickMs = 0;
    std::string lastError;
};

// "방금" · "5초 전" · "3분 전" · "2시간 전" · "3일 전"
inline std::string StatusAgeText(long long ageMs) {
    if (ageMs < 0) ageMs = 0;
    const long long sec = ageMs / 1000;
    if (sec < 5) return "방금";
    if (sec < 60) return std::to_string(sec) + "초 전";
    const long long min = sec / 60;
    if (min < 60) return std::to_string(min) + "분 전";
    const long long hr = min / 60;
    if (hr < 24) return std::to_string(hr) + "시간 전";
    return std::to_string(hr / 24) + "일 전";
}

// 설정 화면 `실시간 연결` 한 줄(UTF-8).
//   연결됨          → `실시간 연결: 연결됨 · 마지막 수신 3초 전`
//   재연결 중       → `실시간 연결: 재연결 중 · 5초 뒤 다시 시도 (연속 실패 2회) · 오류`
//   끊김            → `실시간 연결: 끊김 · 오류`
//   로그인 전       → `실시간 연결: 로그인 전 (로그인하면 바로 연결됩니다)`
//   WebSocket 미지원 → `실시간 연결: 미지원 (20초 주기 동기화로 동작)`
inline std::string BuildStatusLine(const StatusInfo& s) {
    if (!s.supported) return "실시간 연결: 미지원 (20초 주기 동기화로 동작)";
    if (!s.loggedIn) return "실시간 연결: 로그인 전 (로그인하면 바로 연결됩니다)";
    std::string line = "실시간 연결: ";
    switch (s.state) {
        case ConnState::Connected: {
            line += "연결됨";
            if (s.lastRecvTickMs > 0 && s.nowTickMs >= s.lastRecvTickMs) {
                line += " · 마지막 수신 ";
                line += StatusAgeText(s.nowTickMs - s.lastRecvTickMs);
            }
            break;
        }
        case ConnState::Connecting:
            line += "연결 중…";
            break;
        case ConnState::Reconnecting: {
            line += "재연결 중";
            if (s.retryAtTickMs > s.nowTickMs) {
                const long long remain = s.retryAtTickMs - s.nowTickMs;
                long long sec = (remain + 999) / 1000;
                if (sec < 1) sec = 1;
                line += " · " + std::to_string(sec) + "초 뒤 다시 시도";
            }
            if (s.failedAttempts > 0) line += " (연속 실패 " + std::to_string(s.failedAttempts) + "회)";
            if (!s.lastError.empty()) {
                line += " · ";
                line += s.lastError;
            }
            break;
        }
        case ConnState::Disconnected:
        default:
            line += "끊김";
            if (!s.lastError.empty()) {
                line += " · ";
                line += s.lastError;
            }
            break;
    }
    return line;
}

}  // namespace rt
