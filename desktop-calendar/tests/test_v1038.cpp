// v1.0.38 단위 테스트 — 실시간 연결 상태 · 할 일 보관함(todoTrash) · PC 알림 판정
//
//   확인하는 것
//     1  실시간 연결 상태 한 줄 — 로그인 전 · 연결 중 · 연결됨(마지막 수신 나이) · 재연결 중(남은 시간·실패 횟수·오류)
//     2  할 일 삭제 → todoTrash 이동(삭제 시각·모르는 필드 보존) · 복구 · 영구 삭제 · 전체 비우기
//     3  todoTrash 정렬·중복·목록과 겹침 제거·최대 개수 · 동기화(올리기·받기)
//     4  일정 알림(reminder 분) 정규화·이름 · 추가/수정에서 보존·저장
//     5  알림 도래 판정 — 일정(시각·종일 09:00·반복 회차·완료 제외) · 할 일(due.remind.at·예전 before)
//     6  중복 알림 방지 키 · 늦게 잡아 주는 창(grace) · 기록 정리(14일·최대 500)
//
//   g++ -std=c++17 -O2 -o test_v1038 tests/test_v1038.cpp native/src/json.cpp native/src/core.cpp
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/core.h"
#include "../native/src/json.h"
#include "../native/src/notify_core.h"
#include "../native/src/realtime_core.h"
#include "../native/src/sync_core.h"
#include "../native/src/todo_core.h"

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

static dc::Json Parse(const char* text) {
    bool ok = false;
    return dc::Json::Parse(text, &ok);
}

static dc::Json TodoDoc() {
    return Parse(
        "{"
        "\"version\":\"1.39\","
        "\"meta\":{\"createdAt\":\"2026-11-01T00:00:00.000Z\",\"updatedAt\":\"2026-12-06T00:00:00.000Z\","
        "\"domains\":{\"events\":\"2026-12-06T00:00:00.000Z\",\"todos\":\"2026-12-06T00:00:00.000Z\"}},"
        "\"events\":[{\"id\":\"ev1\",\"date\":\"2026-12-07\",\"title\":\"회의\",\"kind\":\"work\"}],"
        "\"todos\":["
        " {\"id\":\"td1\",\"text\":\"보고서\",\"kind\":\"work\",\"pinned\":false,\"done\":false,"
        "  \"createdAt\":\"2026-12-01T00:00:00.000Z\",\"startDate\":\"2026-12-02\","
        "  \"due\":{\"date\":\"2026-12-05\",\"repeat\":\"weekdays\",\"days\":[1,3,5],\"remind\":{\"at\":\"08:30\"}},"
        "  \"memo\":\"초안 먼저\",\"extraKey\":{\"a\":1}},"
        " {\"id\":\"td2\",\"text\":\"장보기\",\"kind\":\"personal\",\"pinned\":true,\"done\":false,"
        "  \"createdAt\":\"2026-11-20T00:00:00.000Z\"},"
        " {\"id\":\"td3\",\"text\":\"끝난 일\",\"kind\":\"work\",\"pinned\":false,\"done\":true,"
        "  \"createdAt\":\"2026-12-05T00:00:00.000Z\"}"
        "],"
        "\"memos\":[{\"id\":\"m1\",\"text\":\"메모 본문\"}],"
        "\"settings\":{\"theme\":\"dark\"}"
        "}");
}

// ── 1) 실시간 연결 상태 ──────────────────────────────
static void TestRealtimeStatus() {
    rt::StatusInfo s;
    Check(Contains(rt::BuildStatusLine(s), "로그인 전"), "로그인 전 상태",
          rt::BuildStatusLine(s));
    Check(rt::BuildStatusLine(s).rfind("실시간 연결: ", 0) == 0, "한 줄은 `실시간 연결:` 로 시작");

    s.loggedIn = true;
    s.state = rt::ConnState::Connecting;
    Check(Contains(rt::BuildStatusLine(s), "연결 중"), "연결 중 상태", rt::BuildStatusLine(s));

    s.state = rt::ConnState::Connected;
    s.nowTickMs = 100000;
    s.lastRecvTickMs = 94000;
    std::string line = rt::BuildStatusLine(s);
    Check(Contains(line, "연결됨") && Contains(line, "마지막 수신 6초 전"), "연결됨 + 마지막 수신 나이", line);

    s.nowTickMs = 200000;
    s.lastRecvTickMs = 75000;   // 2분 5초 전
    line = rt::BuildStatusLine(s);
    Check(Contains(line, "마지막 수신 2분 전"), "마지막 수신 분 단위", line);
    s.nowTickMs = 100000;

    s.lastRecvTickMs = 0;
    line = rt::BuildStatusLine(s);
    Check(Contains(line, "연결됨") && !Contains(line, "마지막 수신"), "받은 적 없으면 나이를 적지 않는다", line);

    s.state = rt::ConnState::Reconnecting;
    s.failedAttempts = 2;
    s.retryAtTickMs = 105000;
    s.lastError = "수신이 오래 없음";
    line = rt::BuildStatusLine(s);
    Check(Contains(line, "재연결 중") && Contains(line, "5초 뒤 다시 시도"), "재연결 중 남은 시간", line);
    Check(Contains(line, "연속 실패 2회") && Contains(line, "수신이 오래 없음"), "실패 횟수·오류 사유", line);

    s.retryAtTickMs = 90000;   // 이미 지난 시각
    line = rt::BuildStatusLine(s);
    Check(!Contains(line, "초 뒤 다시 시도"), "재시도 시각이 지났으면 남은 시간을 적지 않는다", line);

    s.state = rt::ConnState::Disconnected;
    s.lastError = "서버가 연결을 닫았습니다 (status 1000)";
    line = rt::BuildStatusLine(s);
    Check(Contains(line, "끊김") && Contains(line, "status 1000"), "끊김 + 오류 사유", line);

    s.state = rt::ConnState::Connected;
    s.supported = false;
    line = rt::BuildStatusLine(s);
    Check(Contains(line, "미지원") && Contains(line, "20초"), "WebSocket 미지원 환경", line);

    Check(rt::StatusAgeText(0) == "방금", "0초는 방금");
    Check(rt::StatusAgeText(4999) == "방금", "5초 미만은 방금");
    Check(rt::StatusAgeText(5000) == "5초 전", "5초", rt::StatusAgeText(5000));
    Check(rt::StatusAgeText(59000) == "59초 전", "59초", rt::StatusAgeText(59000));
    Check(rt::StatusAgeText(60000) == "1분 전", "1분", rt::StatusAgeText(60000));
    Check(rt::StatusAgeText(3600000) == "1시간 전", "1시간", rt::StatusAgeText(3600000));
    Check(rt::StatusAgeText(86400000) == "1일 전", "1일", rt::StatusAgeText(86400000));
}

// ── 2) 할 일 보관함(todoTrash) ─────────────────────────
static void TestTodoTrashCrud() {
    {
        dc::Json doc = TodoDoc();
        const std::string now = "2026-12-18T01:30:00.000Z";
        Check(dc::DeleteTodoFromDoc(&doc, "td1", now), "삭제 성공");
        Check(dc::TodoItemsOf(doc).size() == 2, "목록에서 하나 줄었다", std::to_string(dc::TodoItemsOf(doc).size()));
        Check(doc["todos"].size() == 2, "원본 todos 배열에서도 빠졌다");
        Check(doc.has("todoTrash") && doc["todoTrash"].isArray() && doc["todoTrash"].size() == 1,
              "todoTrash 로 옮겼다");
        const dc::Json& e = doc["todoTrash"].at(0);
        Check(e["id"].asString() == "td1" && e["text"].asString() == "보고서", "보관함 원소 id·text");
        Check(e["deletedAt"].asString() == now, "deletedAt = 삭제 시각", e["deletedAt"].asString());
        Check(e["memo"].asString() == "초안 먼저", "모르는 필드(memo) 보존");
        Check(e["extraKey"]["a"].asInt() == 1, "모르는 필드(extraKey) 보존");
        Check(e["due"]["date"].asString() == "2026-12-05" && e["due"]["repeat"].asString() == "weekdays" &&
                  e["due"]["remind"]["at"].asString() == "08:30",
              "반복·알림(due) 보존");
        Check(e["startDate"].asString() == "2026-12-02", "시작일 보존");
        Check(dc::TodosStamp(doc) == now, "meta.domains.todos 를 삭제 시각으로");
        Check(doc["events"].size() == 1 && doc["memos"].size() == 1, "다른 영역은 그대로");
        Check(dc::HasTodoTrash(doc), "보관함에 들어 있다");

        Check(!dc::DeleteTodoFromDoc(&doc, "td1", "2026-12-18T02:00:00.000Z"), "이미 없는 id 삭제는 false");
        Check(doc["todoTrash"].size() == 1, "중복 삭제로 보관함이 늘지 않는다");

        // 복구 — 목록 맨 앞으로 돌아오고 deletedAt 은 남지 않는다
        Check(dc::RestoreTodoFromTrash(&doc, "td1", "2026-12-18T03:00:00.000Z"), "복구 성공");
        Check(doc["todos"].at(0)["id"].asString() == "td1", "복구한 할 일이 목록 맨 앞");
        Check(!doc["todos"].at(0).has("deletedAt"), "복구한 할 일에 deletedAt 이 남지 않는다");
        Check(doc["todos"].at(0)["extraKey"]["a"].asInt() == 1, "복구해도 모르는 필드 보존");
        Check(doc.has("todoTrash") && doc["todoTrash"].isArray() && doc["todoTrash"].size() == 0,
              "보관함은 빈 배열로 남는다(전파용)");
        Check(dc::TodosStamp(doc) == "2026-12-18T03:00:00.000Z", "복구도 todos 영역 시각 갱신");
        Check(!dc::RestoreTodoFromTrash(&doc, "없는id", "2026-12-18T03:10:00.000Z"), "없는 id 복구는 false");
    }
    {
        // 영구 삭제 · 전체 비우기
        dc::Json doc = TodoDoc();
        Check(dc::DeleteTodoFromDoc(&doc, "td2", "2026-12-18T01:00:00.000Z"), "td2 삭제");
        Check(dc::DeleteTodoFromDoc(&doc, "td1", "2026-12-18T02:00:00.000Z"), "td1 삭제");
        Check(dc::TodoTrashCount(doc) == 2, "2건 보관");
        Check(doc["todoTrash"].at(0)["id"].asString() == "td1", "최근에 지운 것이 먼저",
              doc["todoTrash"].at(0)["id"].asString());
        Check(dc::PurgeTodoFromTrash(&doc, "td2", "2026-12-18T04:00:00.000Z"), "영구 삭제");
        Check(dc::TodoTrashCount(doc) == 1 && doc["todoTrash"].at(0)["id"].asString() == "td1",
              "한 건만 사라졌다");
        Check(!dc::PurgeTodoFromTrash(&doc, "td2", "2026-12-18T04:10:00.000Z"), "이미 지운 항목은 false");
        Check(dc::PurgeAllTodoTrash(&doc, "2026-12-18T05:00:00.000Z") == 1, "전체 비우기 1건");
        Check(doc["todoTrash"].isArray() && doc["todoTrash"].size() == 0, "전체 비우면 []");
        Check(dc::PurgeAllTodoTrash(&doc, "2026-12-18T05:10:00.000Z") == 0, "빈 보관함은 0");
    }
    {
        // 정렬 — 지운 시각 내림차순, 같으면 id 내림차순 / 잘못된 원소·목록과 겹치는 id 는 뺀다
        dc::Json doc = Parse(
            "{\"todos\":[{\"id\":\"live1\",\"text\":\"살아 있음\"}],"
            "\"todoTrash\":["
            " {\"id\":\"a\",\"text\":\"에이\",\"deletedAt\":\"2026-12-18T01:00:00.000Z\"},"
            " {\"id\":\"b\",\"text\":\"비\",\"deletedAt\":\"2026-12-18T02:00:00.000Z\"},"
            " {\"id\":\"c\",\"text\":\"씨\",\"deletedAt\":\"2026-12-18T02:00:00.000Z\"},"
            " {\"id\":\"live1\",\"text\":\"겹침\",\"deletedAt\":\"2026-12-18T09:00:00.000Z\"},"
            " {\"id\":\"\",\"text\":\"id 없음\",\"deletedAt\":\"2026-12-18T09:00:00.000Z\"},"
            " {\"id\":\"blank\",\"text\":\"   \",\"deletedAt\":\"2026-12-18T09:00:00.000Z\"},"
            " {\"id\":\"a\",\"text\":\"에이 중복\",\"deletedAt\":\"2026-12-18T00:30:00.000Z\"}"
            "]}");
        const std::vector<dc::Json> list = dc::TodoTrashEntriesOf(doc);
        Check(list.size() == 3, "유효한 3건만", std::to_string(list.size()));
        Check(list[0]["id"].asString() == "c" && list[1]["id"].asString() == "b" && list[2]["id"].asString() == "a",
              "지운 시각 내림차순 · 같으면 id 내림차순");
        // 같은 id 를 다시 지우면 한 줄만 남고 삭제 시각만 새 값
        doc["todoTrash"] = dc::Json::Array();
        doc["todos"] = dc::Json::Array();
        for (int i = 0; i < 4; i++) {
            dc::Json t = dc::Json::Object();
            t.set("id", dc::Json("x1"));
            t.set("text", dc::Json("같은 일"));
            t.set("createdAt", dc::Json("2026-12-01T00:00:00.000Z"));
            doc["todos"].push(t);
        }
        doc["todos"].at(0).set("text", dc::Json("같은 일"));
        Check(dc::DeleteTodoFromDoc(&doc, "x1", "2026-12-18T01:00:00.000Z"), "중복 id 삭제");
        Check(doc["todos"].size() == 0, "같은 id 중복 원소를 모두 목록에서 뺀다");
        Check(doc["todoTrash"].size() == 1, "보관함에는 한 줄만");
    }
    {
        // 최대 개수 — 목록이 가득 차면 복구하지 않는다
        dc::Json doc = Parse(
            "{\"todos\":[{\"id\":\"t0\",\"text\":\"할 일\"}],"
            "\"todoTrash\":[{\"id\":\"dead1\",\"text\":\"지운 일\",\"deletedAt\":\"2026-12-18T01:00:00.000Z\"}]}");
        for (size_t i = doc["todos"].size(); i < dc::kTodoMax; i++) {
            dc::Json t = dc::Json::Object();
            t.set("id", dc::Json("t" + std::to_string(i)));
            t.set("text", dc::Json("할 일"));
            doc["todos"].push(t);
        }
        Check(dc::TodoItemsOf(doc).size() == dc::kTodoMax, "목록이 꽉 찼다");
        Check(!dc::RestoreTodoFromTrash(&doc, "dead1", "2026-12-18T02:00:00.000Z"),
              "목록이 가득 차면 복구 실패");
        Check(dc::TodoTrashCount(doc) == 1, "실패하면 보관함 그대로");
    }
    {
        // 보관함 최대 개수(목록과 같은 1000) — 넘치면 오래된 것부터 버린다
        dc::Json doc = dc::Json::Object();
        doc.set("todos", dc::Json::Array());
        dc::Json arr = dc::Json::Array();
        for (int i = 0; i < 1005; i++) {
            dc::Json e = dc::Json::Object();
            e.set("id", dc::Json("z" + std::to_string(1000 - i)));
            e.set("text", dc::Json("지운 일"));
            char at[40];
            snprintf(at, sizeof(at), "2026-12-18T%02d:%02d:00.000Z", i / 60, i % 60);
            e.set("deletedAt", dc::Json(at));
            arr.push(e);
        }
        doc.set("todoTrash", arr);
        Check(dc::TodoTrashEntriesOf(doc).size() == dc::kTodoMax, "보관함은 최대 1000건",
              std::to_string(dc::TodoTrashEntriesOf(doc).size()));
        // 처음 1000건까지만 담고(일정수첩·APK 와 같은 규칙) 정렬한 뒤 가장 최근이 맨 앞이다.
        Check(dc::TodoTrashEntriesOf(doc).at(0)["deletedAt"].asString() == "2026-12-18T16:39:00.000Z",
              "가장 최근 것부터", dc::TodoTrashEntriesOf(doc).at(0)["deletedAt"].asString());
    }
}

// ── 3) todoTrash 동기화 ────────────────────────────────
static void TestTodoTrashSync() {
    {
        dc::Json local = TodoDoc();
        dc::Json remote = TodoDoc();
        dc::DeleteTodoFromDoc(&local, "td1", "2026-12-18T01:00:00.000Z");
        remote["memos"] = Parse("[{\"id\":\"m9\",\"text\":\"서버 메모\"}]");
        remote.set("todoTrash", Parse("[{\"id\":\"oldRemote\",\"text\":\"서버에만\",\"deletedAt\":\"2026-12-01T00:00:00.000Z\"}]"));
        dc::DomainPush push;
        push.todos = true;
        push.todosStamp = "2026-12-18T01:00:00.000Z";
        const dc::Json merged = dc::MergeDomainsIntoRemote(remote, local, push);
        Check(merged["memos"].dump() == "[{\"id\":\"m9\",\"text\":\"서버 메모\"}]", "다른 영역은 서버 것 그대로");
        Check(merged.has("todoTrash") && merged["todoTrash"].size() == 1 &&
                  merged["todoTrash"].at(0)["id"].asString() == "td1",
              "이 PC 보관함을 올린다(영구 삭제가 되살아나지 않게)", merged["todoTrash"].dump());
        Check(merged["todoTrash"].at(0)["deletedAt"].asString() == "2026-12-18T01:00:00.000Z",
              "deletedAt 포함");
        // 이 PC 에 todoTrash 키가 없으면 서버 보관함을 건드리지 않는다
        dc::Json oldLocal = TodoDoc();
        const dc::Json merged2 = dc::MergeDomainsIntoRemote(remote, oldLocal, push);
        Check(merged2["todoTrash"].size() == 1 && merged2["todoTrash"].at(0)["id"].asString() == "oldRemote",
              "예전 판(키 없음)은 서버 보관함 유지");
    }
    {
        // 받기 — 원격이 보관함을 아는 문서면 원격 보관함을 따른다(목록과 겹치는 id 는 뺀다)
        dc::Json local = TodoDoc();
        dc::DeleteTodoFromDoc(&local, "td1", "2026-12-18T01:00:00.000Z");
        dc::Json remote = TodoDoc();
        remote.set("todoTrash", Parse(
            "[{\"id\":\"r1\",\"text\":\"폰에서 지움\",\"deletedAt\":\"2026-12-17T00:00:00.000Z\"},"
            " {\"id\":\"td2\",\"text\":\"목록에 있음\",\"deletedAt\":\"2026-12-17T00:00:00.000Z\"}]"));
        dc::AdoptRemoteDoc(&local, remote);
        Check(dc::TodoTrashCount(local) == 1 && local["todoTrash"].at(0)["id"].asString() == "r1",
              "원격 보관함을 따른다 · 목록과 겹치는 항목은 뺀다", local["todoTrash"].dump());
        Check(local["todos"].size() == 3, "원격 목록을 받는다");
    }
    {
        // 받기 — 원격에 키가 없으면(기능을 모르는 앱이 저장) 이 PC 보관함을 살린다
        //   단, 원격 목록에 있는 id 는 뺀다(그 할 일은 살아 있으므로 보관함에 겹치면 안 된다).
        dc::Json local = TodoDoc();
        dc::DeleteTodoFromDoc(&local, "td1", "2026-12-18T01:00:00.000Z");
        dc::Json remote = TodoDoc();   // todoTrash 키 없음
        remote["todos"] = Parse("[{\"id\":\"td2\",\"text\":\"장보기\"}]");
        dc::AdoptRemoteDoc(&local, remote);
        Check(local.has("todoTrash") && dc::TodoTrashCount(local) == 1 &&
                  local["todoTrash"].at(0)["id"].asString() == "td1",
              "원격에 키가 없으면 이 PC 보관함 유지", local["todoTrash"].dump());
        // 원격 목록에 다시 생긴 id 는 보관함에서 뺀다
        dc::Json local2 = TodoDoc();
        dc::DeleteTodoFromDoc(&local2, "td1", "2026-12-18T01:00:00.000Z");
        dc::Json remote2 = TodoDoc();   // td1 이 목록에 다시 있음
        dc::AdoptRemoteDoc(&local2, remote2);
        Check(dc::TodoTrashCount(local2) == 0, "목록에 있으면 보관함에서 뺀다");
    }
    {
        // 지운 항목이 모두 보관함에 있으면 HasTodos=false 여도 의도적 삭제 — HasTodoTrash 로 구분
        dc::Json doc = Parse("{\"todos\":[{\"id\":\"only\",\"text\":\"마지막\"}]}");
        Check(dc::HasTodos(doc) && !dc::HasTodoTrash(doc), "처음에는 목록만");
        dc::DeleteTodoFromDoc(&doc, "only", "2026-12-18T01:00:00.000Z");
        Check(!dc::HasTodos(doc) && dc::HasTodoTrash(doc), "마지막 할 일을 지우면 보관함에 남는다");
        Check(dc::TodoItemsOf(doc).empty(), "목록은 비었다");
    }
}

// ── 4) 일정 알림(reminder) 저장 ────────────────────────
static void TestEventReminderStore() {
    Check(dc::NormalizeReminderMinutes(dc::Json(30)) == 30, "정수 30");
    Check(dc::NormalizeReminderMinutes(dc::Json("30")) == 30, "글자 \"30\"");
    Check(dc::NormalizeReminderMinutes(dc::Json(0)) == 0, "정각 0");
    Check(dc::NormalizeReminderMinutes(dc::Json("")) == dc::kReminderNone, "빈 글자 = 없음");
    Check(dc::NormalizeReminderMinutes(dc::Json()) == dc::kReminderNone, "null = 없음");
    Check(dc::NormalizeReminderMinutes(dc::Json(-1)) == dc::kReminderNone, "-1 = 없음");
    Check(dc::NormalizeReminderMinutes(dc::Json(-10)) == dc::kReminderNone, "음수 = 없음");
    Check(dc::NormalizeReminderMinutes(dc::Json("abc")) == dc::kReminderNone, "숫자 아님 = 없음");
    Check(dc::NormalizeReminderMinutes(dc::Json(43200)) == 43200, "30일(43200) 허용");
    Check(dc::NormalizeReminderMinutes(dc::Json(43201)) == dc::kReminderNone, "30일 초과 = 없음");
    Check(dc::NormalizeReminderMinutes(dc::Json("-5")) == dc::kReminderNone, "음수 글자 = 없음");

    dc::Json doc = Parse("{\"events\":[]}");
    dc::EventInput in;
    in.title = "치과";
    in.date = "2026-12-20";
    in.time = "15:00";
    in.reminder = 30;
    std::string error;
    Check(dc::AddEventToDoc(&doc, in, "2026-12-18T01:00:00.000Z", &error), "일정 추가", error);
    Check(doc["events"].at(0)["reminder"].asInt(-1) == 30, "추가할 때 reminder(분) 저장",
          doc["events"].at(0)["reminder"].dump());
    const std::string id = doc["events"].at(0)["id"].asString();

    in.reminder = 0;
    Check(dc::UpdateEventInDoc(&doc, id, in, "2026-12-18T02:00:00.000Z", false, &error), "수정 — 정각",
          error);
    Check(doc["events"].at(0)["reminder"].asInt(-1) == 0, "수정할 때 0(정각) 저장");

    in.reminder = dc::kReminderNone;
    Check(dc::UpdateEventInDoc(&doc, id, in, "2026-12-18T03:00:00.000Z", false, &error), "수정 — 없음",
          error);
    Check(!doc["events"].at(0).has("reminder"), "없음이면 reminder 키를 지운다");

    // 웹이 글자 "15" 로 쓴 값도 읽고, 다시 저장하면 정수로 적는다
    dc::Json doc2 = Parse(
        "{\"events\":[{\"id\":\"ev9\",\"date\":\"2026-12-20\",\"title\":\"약속\",\"reminder\":\"15\"}]}");
    const int got = dc::NormalizeReminderMinutes(doc2["events"].at(0)["reminder"]);
    Check(got == 15, "웹이 쓴 숫자 글자도 읽는다", std::to_string(got));
    dc::EventInput in2;
    in2.title = "약속";
    in2.date = "2026-12-20";
    in2.reminder = got;
    Check(dc::UpdateEventInDoc(&doc2, "ev9", in2, "2026-12-18T03:00:00.000Z", false, &error), "수정", error);
    Check(doc2["events"].at(0)["reminder"].isNumber() && doc2["events"].at(0)["reminder"].asInt(-1) == 15,
          "정규화된 정수로 저장");
}

// ── 5) 알림 도래 판정 ─────────────────────────────────
static long long At(int y, int m, int d, int hh, int mm, int ss = 0) {
    return notify::WallMs(y, m, d, hh, mm, ss);
}

static void TestNotifyDue() {
    Check(notify::ReminderLabelKo(-1) == "없음", "알림 없음 이름");
    Check(notify::ReminderLabelKo(0) == "정각", "정각");
    Check(notify::ReminderLabelKo(10) == "10분 전", "10분 전", notify::ReminderLabelKo(10));
    Check(notify::ReminderLabelKo(60) == "1시간 전", "1시간 전", notify::ReminderLabelKo(60));
    Check(notify::ReminderLabelKo(90) == "1시간 30분 전", "1시간 30분 전", notify::ReminderLabelKo(90));
    Check(notify::ReminderLabelKo(1440) == "1일 전", "1일 전", notify::ReminderLabelKo(1440));
    Check(notify::ReminderLabelKo(1500) == "1일 1시간 전", "1일 1시간 전", notify::ReminderLabelKo(1500));
    Check(notify::ReminderLabelKo(1440 + 120 + 5) == "1일 2시간 5분 전", "1일 2시간 5분 전");

    int y = 0, m = 0, d = 0, hh = 0, mm = 0, ss = 0;
    notify::CivilFromWallMs(At(2026, 12, 18, 10, 5, 30), &y, &m, &d, &hh, &mm, &ss);
    Check(y == 2026 && m == 12 && d == 18 && hh == 10 && mm == 5 && ss == 30, "벽시계 ms 왕복");
    Check(notify::WallMsOfDateClock("2026-12-18", "10:30") == At(2026, 12, 18, 10, 30), "날짜·시각 → 벽시계 ms");

    const std::vector<std::string> none;
    {
        // 일정 — 10:30 시작, 30분 전 알림 → 10:00 에 울린다
        dc::Json doc = Parse(
            "{\"todos\":[],\"events\":["
            " {\"id\":\"ev1\",\"date\":\"2026-12-18\",\"time\":\"10:30\",\"title\":\"회의\",\"reminder\":30},"
            " {\"id\":\"evNo\",\"date\":\"2026-12-18\",\"time\":\"10:30\",\"title\":\"알림 없음\"},"
            " {\"id\":\"evDone\",\"date\":\"2026-12-18\",\"time\":\"10:30\",\"title\":\"끝난 일\",\"reminder\":30,\"done\":true}"
            "]}");
        Check(notify::DueReminders(doc, At(2026, 12, 18, 9, 59, 59), none).empty(), "울림 1초 전은 아직");
        auto hits = notify::DueReminders(doc, At(2026, 12, 18, 10, 0, 0), none);
        Check(hits.size() == 1, "정각에 1건", std::to_string(hits.size()));
        Check(hits[0].kind == "event" && hits[0].title == "회의" && hits[0].id == "ev1", "일정 알림 내용");
        Check(Contains(hits[0].body, "[일정]") && Contains(hits[0].body, "12월 18일") &&
                  Contains(hits[0].body, "10:30") && Contains(hits[0].body, "30분 전"),
              "본문 — 날짜·시각·몇 분 전", hits[0].body);
        Check(hits[0].fireAtMs == At(2026, 12, 18, 10, 0), "울림 시각 = 시작 - 30분");
        Check(hits[0].key == "ev|ev1|2026-12-18|" + std::to_string(At(2026, 12, 18, 10, 0)), "키", hits[0].key);

        Check(notify::DueReminders(doc, At(2026, 12, 18, 10, 9, 59), none).size() == 1, "9분 59초 늦게도 잡는다");
        Check(notify::DueReminders(doc, At(2026, 12, 18, 10, 10, 1), none).empty(), "10분 넘게 늦으면 놓친다");

        // 이미 울린 키는 다시 울리지 않는다
        const std::vector<std::string> seen = {hits[0].key};
        Check(notify::DueReminders(doc, At(2026, 12, 18, 10, 0, 30), seen).empty(), "중복 알림 방지");
    }
    {
        // 종일 일정 — 오전 9시 기준 / 정각 알림
        dc::Json doc = Parse(
            "{\"todos\":[],\"events\":["
            " {\"id\":\"evAll\",\"date\":\"2026-12-18\",\"title\":\"종일 일\",\"reminder\":60},"
            " {\"id\":\"evAll0\",\"date\":\"2026-12-18\",\"title\":\"종일 정각\",\"reminder\":0}"
            "]}");
        auto hits = notify::DueReminders(doc, At(2026, 12, 18, 8, 0, 0), none);
        Check(hits.size() == 1 && hits[0].id == "evAll", "종일은 09:00 기준 1시간 전 = 08:00",
              std::to_string(hits.size()));
        Check(Contains(hits[0].body, "종일"), "본문에 종일 표시", hits[0].body);
        auto hits2 = notify::DueReminders(doc, At(2026, 12, 18, 9, 0, 0), none);
        bool all0 = false;
        for (const auto& h : hits2) {
            if (h.id == "evAll0") all0 = true;
        }
        Check(all0, "종일 정각 알림은 09:00 에");
        Check(notify::DueReminders(doc, At(2026, 12, 18, 10, 0, 0), none).empty(), "한참 지난 종일 알림은 놓친다");
    }
    {
        // 반복 일정 — 회차마다 알림
        dc::Json doc = Parse(
            "{\"todos\":[],\"events\":["
            " {\"id\":\"evR\",\"date\":\"2026-12-11\",\"time\":\"10:30\",\"title\":\"주간 회의\","
            "  \"reminder\":10,\"rrule\":\"FREQ=WEEKLY;BYDAY=FR\"}"
            "]}");
        auto hits = notify::DueReminders(doc, At(2026, 12, 18, 10, 20, 0), none);
        Check(hits.size() == 1, "금요일 회차 알림 1건", std::to_string(hits.size()));
        if (!hits.empty()) {
            Check(Contains(hits[0].key, "|2026-12-18|"), "회차 날짜가 키에 들어간다", hits[0].key);
        }
        Check(notify::DueReminders(doc, At(2026, 12, 17, 10, 20, 0), none).empty(), "목요일에는 울리지 않는다");
    }
    {
        // 할 일 — due.remind.at / 예전 before / 완료 제외
        dc::Json doc = Parse(
            "{\"events\":[],\"todos\":["
            " {\"id\":\"td1\",\"text\":\"보고서\",\"done\":false,"
            "  \"due\":{\"date\":\"2026-12-18\",\"remind\":{\"at\":\"10:00\"}}},"
            " {\"id\":\"tdDone\",\"text\":\"끝난 할 일\",\"done\":true,"
            "  \"due\":{\"date\":\"2026-12-18\",\"remind\":{\"at\":\"10:00\"}}},"
            " {\"id\":\"tdOld\",\"text\":\"예전 모양\",\"done\":false,"
            "  \"due\":{\"date\":\"2026-12-18\",\"time\":\"11:30\",\"remind\":{\"before\":20}}},"
            " {\"id\":\"tdNo\",\"text\":\"알림 없음\",\"done\":false,\"due\":{\"date\":\"2026-12-18\"}}"
            "]}");
        auto hits = notify::DueReminders(doc, At(2026, 12, 18, 10, 0, 0), none);
        Check(hits.size() == 1 && hits[0].kind == "todo" && hits[0].id == "td1", "할 일 알림 1건",
              std::to_string(hits.size()));
        if (!hits.empty()) {
            Check(hits[0].title == "보고서" && Contains(hits[0].body, "[할 일]") &&
                      Contains(hits[0].body, "10:00 알림"),
                  "할 일 알림 본문", hits[0].body);
        }
        auto oldHits = notify::DueReminders(doc, At(2026, 12, 18, 11, 10, 0), none);
        Check(oldHits.size() == 1 && oldHits[0].id == "tdOld", "예전 before 도 읽는다(11:30 - 20분 = 11:10)",
              std::to_string(oldHits.size()));
        Check(notify::DueReminders(doc, At(2026, 12, 18, 9, 0, 0), none).empty(), "이르면 울리지 않는다");
        Check(notify::DueReminders(doc, At(2026, 12, 18, 23, 0, 0), none).empty(), "하루 지나면 놓친다");
    }
    {
        // 정렬 · 알림 시각을 바꾸면 새 키로 다시 울린다
        dc::Json doc = Parse(
            "{\"todos\":[{\"id\":\"t1\",\"text\":\"할 일\",\"due\":{\"date\":\"2026-12-18\",\"remind\":{\"at\":\"10:20\"}}}],"
            "\"events\":[{\"id\":\"e1\",\"date\":\"2026-12-18\",\"time\":\"10:50\",\"title\":\"일정\",\"reminder\":30}]}");
        auto hits = notify::DueReminders(doc, At(2026, 12, 18, 10, 20, 0), none);
        Check(hits.size() == 2, "두 건", std::to_string(hits.size()));
        if (hits.size() == 2) {
            Check(hits[0].kind == "event" && hits[1].kind == "todo", "울림 시각 순(같으면 kind 순)");
            const std::string oldEventKey = hits[0].key;
            // 30분 전 → 10분 전으로 바꾸면 울림 시각이 10:40 으로 바뀌고 키도 달라진다
            dc::Json doc2 = doc;
            doc2["events"].at(0)["reminder"] = dc::Json(10);
            const std::vector<std::string> seen = {oldEventKey};
            auto hits2 = notify::DueReminders(doc2, At(2026, 12, 18, 10, 40, 0), seen);
            bool newEvent = false;
            for (const auto& h : hits2) {
                if (h.kind == "event" && h.key != oldEventKey) newEvent = true;
            }
            Check(newEvent, "알림 시각을 바꾸면 새 키로 울린다");
        }
    }
    {
        // 기록 정리 — 14일 지난 것은 버리고 최대 500건
        const long long now = At(2026, 12, 18, 12, 0, 0);
        std::vector<notify::NotifiedEntry> list;
        list.push_back({"old", now - notify::kKeepMs - 1});
        list.push_back({"edge", now - notify::kKeepMs});
        list.push_back({"new", now});
        auto pruned = notify::PruneNotified(list, now);
        Check(pruned.size() == 2, "14일 지난 기록은 버린다", std::to_string(pruned.size()));
        Check(pruned[0].key == "new" && pruned[1].key == "edge", "최신 순으로 남는다");
        std::vector<notify::NotifiedEntry> many;
        for (int i = 0; i < 600; i++) many.push_back({"k" + std::to_string(i), now - i * 1000});
        auto manyPruned = notify::PruneNotified(many, now);
        Check(manyPruned.size() == notify::kMaxNotified, "최대 500건만 남는다",
              std::to_string(manyPruned.size()));
        Check(manyPruned[0].key == "k0", "가장 최근이 맨 앞");
        const std::vector<std::string> keys = notify::NotifiedKeysOf(pruned);
        Check(keys.size() == 2 && keys[0] == "new", "NotifiedKeysOf");
    }
}

int main() {
    TestRealtimeStatus();
    TestTodoTrashCrud();
    TestTodoTrashSync();
    TestEventReminderStore();
    TestNotifyDue();
    std::printf("\nv1.0.38 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
