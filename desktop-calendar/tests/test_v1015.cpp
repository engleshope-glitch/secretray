// v1.0.35 호환 시험 — 할일관리 v1.0.15 의 새 반복 값이 바탕화면 달력에서 유실되지 않는가
//
//   할일관리 v1.0.15(2026-12-17)는 `todos[].due` 에 두 가지를 더한다.
//     · repeat: "everyOtherDay"             (격일)
//     · repeat: "weekdays" + days: [1,3,5]  (요일별 — 월=1 … 일=7)
//
//   바탕화면 달력은 이 값을 **모르는 값**으로 두고 그대로 보존해야 한다
//   (달력은 할 일의 날짜·시간만 읽고 반복은 해석하지 않는다).
//
//   여기서 검사하는 것
//     1  읽기(TodoItemsOf) — 새 값이 있어도 할 일을 그대로 읽고 기간 표기도 그대로다
//     2  고치기(UpdateTodoInDoc) — 제목·날짜를 고쳐도 due 의 repeat·days·remind 가 남는다
//     3  종료일만 지울 때 — due 키가 남아 있으면 repeat·days 는 남고 date 만 빠진다
//     4  올리기(MergeDomainsIntoRemote) — 이 PC 의 todos 를 그대로 실어 보낸다(새 값 포함)
//     5  받기 — 서버 문서를 통째로 받아도 새 값이 그대로다
//
//   g++ -std=c++17 -O2 -o test_v1015 tests/test_v1015.cpp native/src/json.cpp native/src/core.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/core.h"
#include "../native/src/event_cat_core.h"
#include "../native/src/json.h"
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

// 할일관리 v1.0.15 가 적은 모양 그대로의 문서
static dc::Json Doc() {
    const char* text =
        "{"
        "\"version\":\"1.36\","
        "\"meta\":{\"createdAt\":\"2026-12-01T00:00:00.000Z\",\"updatedAt\":\"2026-12-17T00:00:00.000Z\","
        "\"domains\":{\"todos\":\"2026-12-17T00:00:00.000Z\"}},"
        "\"events\":[],"
        "\"todos\":["
        "{\"id\":\"td_every2\",\"text\":\"격일 약 먹기\",\"kind\":\"personal\",\"pinned\":false,\"done\":false,"
        "\"createdAt\":\"2026-12-10T00:00:00.000Z\","
        "\"due\":{\"date\":\"2026-12-20\",\"time\":\"09:00\",\"repeat\":\"everyOtherDay\"}},"
        "{\"id\":\"td_weekdays\",\"text\":\"요일별 운동\",\"kind\":\"personal\",\"pinned\":true,\"done\":false,"
        "\"createdAt\":\"2026-12-11T00:00:00.000Z\","
        "\"due\":{\"date\":\"2026-12-18\",\"repeat\":\"weekdays\",\"days\":[1,3,5],\"remind\":{\"before\":10}}}"
        "],"
        "\"todoCategories\":[{\"id\":\"work\",\"name\":\"업무\",\"emoji\":\"💼\",\"color\":\"green\",\"createdAt\":\"\"},"
        "{\"id\":\"personal\",\"name\":\"개인\",\"emoji\":\"🏠\",\"color\":\"blue\",\"createdAt\":\"\"}],"
        "\"memos\":[],\"settings\":{}"
        "}";
    bool ok = false;
    dc::Json doc = dc::Json::Parse(text, &ok);
    Check(ok, "시험 문서를 읽는다");
    return doc;
}

static const dc::Json* TodoOf(const dc::Json& doc, const char* id) {
    const dc::Json& list = doc["todos"];
    for (const auto& t : list.items()) {
        if (t["id"].asString() == id) return &t;
    }
    return nullptr;
}

int main() {
    // ── 1 읽기 ────────────────────────────────────────────
    {
        const dc::Json doc = Doc();
        const std::vector<dc::TodoItem> items = dc::TodoItemsOf(doc);
        Check(items.size() == 2, "할 일 두 개를 읽는다", std::to_string(items.size()));
        const dc::TodoItem* w = nullptr;
        const dc::TodoItem* e = nullptr;
        for (const auto& it : items) {
            if (it.id == "td_weekdays") w = &it;
            if (it.id == "td_every2") e = &it;
        }
        Check(w && w->dueDate == "2026-12-18", "요일별 할 일의 종료일을 읽는다", w ? w->dueDate : "없음");
        Check(w && w->text == "요일별 운동", "요일별 할 일 본문이 그대로다", w ? w->text : "");
        Check(e && e->dueDate == "2026-12-20", "격일 할 일의 종료일을 읽는다", e ? e->dueDate : "없음");
        Check(w && dc::TodoPeriodText(*w) == "마감 12.18", "기간 설명이 그대로다", w ? dc::TodoPeriodText(*w) : "");
    }

    // ── 2 고치기 — 제목만 ──────────────────────────────────
    {
        dc::Json doc = Doc();
        dc::TodoInput in;
        in.text = "요일별 운동(수정)";
        in.kind = "personal";
        in.pinned = true;
        in.dueDate = "2026-12-18";
        std::string error;
        Check(dc::UpdateTodoInDoc(&doc, "td_weekdays", in, "2026-12-17T01:00:00.000Z", &error),
              "제목 수정 성공", error);
        const dc::Json* t = TodoOf(doc, "td_weekdays");
        Check(t != nullptr, "수정한 할 일이 남아 있다");
        if (t) {
            Check((*t)["due"]["repeat"].asString() == "weekdays", "repeat 가 남는다",
                  (*t)["due"]["repeat"].asString());
            const dc::Json& days = (*t)["due"]["days"];
            Check(days.isArray() && days.size() == 3, "days 배열이 남는다");
            if (days.isArray() && days.size() == 3) {
                Check(days.items()[0].asString() == "1" || days.items()[0].asInt() == 1, "days[0] = 1");
                Check(days.items()[2].asString() == "5" || days.items()[2].asInt() == 5, "days[2] = 5");
            }
            Check((*t)["due"]["remind"]["before"].asInt() == 10, "remind 가 남는다",
                  (*t)["due"].dump());
        }
    }

    // ── 3 고치기 — 종료일을 다른 날로 옮기기 ────────────────
    {
        dc::Json doc = Doc();
        dc::TodoInput in;
        in.text = "격일 약 먹기";
        in.kind = "personal";
        in.dueDate = "2026-12-22";
        std::string error;
        Check(dc::UpdateTodoInDoc(&doc, "td_every2", in, "2026-12-17T01:10:00.000Z", &error),
              "종료일 옮기기 성공", error);
        const dc::Json* t = TodoOf(doc, "td_every2");
        if (t) {
            Check((*t)["due"]["date"].asString() == "2026-12-22", "날짜가 바뀐다", (*t)["due"]["date"].asString());
            Check((*t)["due"]["repeat"].asString() == "everyOtherDay", "격일 표시가 남는다",
                  (*t)["due"]["repeat"].asString());
            Check((*t)["due"]["time"].asString() == "09:00", "시간이 남는다", (*t)["due"]["time"].asString());
        }
    }

    // ── 4 고치기 — 종료일을 지우기 ─────────────────────────
    {
        dc::Json doc = Doc();
        dc::TodoInput in;
        in.text = "요일별 운동";
        in.kind = "personal";
        in.dueDate = "";   // 종료일 없이 저장
        std::string error;
        Check(dc::UpdateTodoInDoc(&doc, "td_weekdays", in, "2026-12-17T01:20:00.000Z", &error),
              "종료일 지우기 성공", error);
        const dc::Json* t = TodoOf(doc, "td_weekdays");
        if (t) {
            const dc::Json& due = (*t)["due"];
            // date 만 빠지고 repeat·days 는 남는다(다른 앱이 적은 값을 지우지 않는다).
            Check(!due.has("date"), "종료일(date)이 빠진다");
            Check(due["repeat"].asString() == "weekdays", "repeat 는 남는다(모르는 값을 지우지 않는다)");
            Check(due["days"].isArray() && due["days"].size() == 3, "days 도 남는다");
        }
    }

    // ── 5 올리기 — 이 PC 의 todos 를 그대로 싣는다 ─────────
    {
        dc::Json local = Doc();
        // 서버 쪽은 반복이 예전 값(weekly)이라고 해 보자 — 올릴 때 이 PC 값이 이긴다.
        dc::Json remote = Doc();
        {
            bool ok = false;
            const std::string text = remote.dump();
            std::string older = text;
            const std::string from = "\"repeat\":\"weekdays\"";
            const std::string to = "\"repeat\":\"weekly\"";
            const size_t at = older.find(from);
            if (at != std::string::npos) older.replace(at, from.size(), to);
            remote = dc::Json::Parse(older, &ok);
            Check(ok, "서버 문서(예전 값)를 읽는다");
        }
        dc::DomainPush push;
        push.todos = true;
        push.todosStamp = "2026-12-17T02:00:00.000Z";
        const dc::Json merged = dc::MergeDomainsIntoRemote(remote, local, push);
        const dc::Json* t = TodoOf(merged, "td_weekdays");
        Check(t != nullptr, "합친 문서에 요일별 할 일이 있다");
        if (t) {
            Check((*t)["due"]["repeat"].asString() == "weekdays", "올릴 때 repeat 가 그대로다",
                  (*t)["due"]["repeat"].asString());
            const dc::Json& days = (*t)["due"]["days"];
            Check(days.isArray() && days.size() == 3, "올릴 때 days 가 그대로다");
        }
        const dc::Json* e = TodoOf(merged, "td_every2");
        Check(e && (*e)["due"]["repeat"].asString() == "everyOtherDay", "올릴 때 격일이 그대로다");
    }

    // ── 6 받기 — 서버 문서 통째로 ─────────────────────────
    {
        dc::Json local = Doc();
        dc::Json remote = Doc();
        dc::AdoptRemoteDoc(&local, remote);
        const dc::Json* t = TodoOf(local, "td_weekdays");
        Check(t != nullptr, "받은 문서에 요일별 할 일이 있다");
        if (t) {
            Check((*t)["due"]["repeat"].asString() == "weekdays", "받을 때 repeat 가 그대로다");
            Check((*t)["due"]["days"].isArray() && (*t)["due"]["days"].size() == 3, "받을 때 days 가 그대로다");
        }
    }

    std::printf("\n%d/%d 통과\n", g_pass, g_pass + g_fail);
    return g_fail == 0 ? 0 : 1;
}
