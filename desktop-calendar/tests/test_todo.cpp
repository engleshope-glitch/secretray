// v1.0.16 할 일(todos)·분류(eventCategories) 단위 테스트 — Linux 에서 그대로 돈다.
//
//   확인하는 것
//     1  문서의 todos 읽기 — 빈 본문·중복 id 제외, **미완료 먼저 · ★ 먼저 · 최근 위** 정렬
//     2  다른 앱이 더한 필드(dueDate·memo·doneAt)를 지우지 않는다
//     3  추가·수정·체크·★·삭제가 그 항목만 바꾸고 `meta.domains.todos` 를 갱신한다
//     4  events·memos·settings 등 **다른 영역은 한 글자도 바뀌지 않는다**
//     5  올릴 때 영역별로 합친다 — 할 일만 올리면 일정은 서버 것을 그대로 둔다(그 반대도)
//     6  받을 때 문서 통째로 받되 지운 일정 tombstone 은 지킨다
//     7  분류(todoCategories) 기본값·사용 중인 분류 보완
//     8  일정 분류(eventCategories) 추가·수정·삭제·순서 — 기본 세 분류는 삭제 불가
//
//   g++ -std=c++17 -O2 -o test_todo tests/test_todo.cpp native/src/json.cpp native/src/core.cpp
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

static dc::Json DocWithTodos() {
    bool ok = false;
    const char* text =
        "{"
        "\"version\":\"1.29\","
        "\"meta\":{\"createdAt\":\"2026-11-01T00:00:00.000Z\",\"updatedAt\":\"2026-12-06T00:00:00.000Z\","
        "\"domains\":{\"events\":\"2026-12-06T00:00:00.000Z\",\"todos\":\"2026-12-06T00:00:00.000Z\"}},"
        "\"events\":[{\"id\":\"ev1\",\"date\":\"2026-12-07\",\"title\":\"회의\",\"kind\":\"work\"}],"
        "\"eventCategories\":[{\"id\":\"work\",\"name\":\"업무\",\"color\":\"blue\"}],"
        "\"todos\":["
        "  {\"id\":\"td1\",\"text\":\"보고서\",\"kind\":\"work\",\"pinned\":false,\"done\":false,"
        "   \"createdAt\":\"2026-12-01T00:00:00.000Z\",\"dueDate\":\"2026-12-05\","
        "   \"memo\":\"초안 먼저\",\"doneAt\":\"\"},"
        "  {\"id\":\"td2\",\"text\":\"장보기\",\"kind\":\"personal\",\"pinned\":true,\"done\":false,"
        "   \"createdAt\":\"2026-11-20T00:00:00.000Z\"},"
        "  {\"id\":\"td3\",\"text\":\"끝난 일\",\"kind\":\"work\",\"pinned\":false,\"done\":true,"
        "   \"createdAt\":\"2026-12-05T00:00:00.000Z\"},"
        "  {\"id\":\"td4\",\"text\":\"   \",\"kind\":\"work\",\"pinned\":false,\"done\":false,"
        "   \"createdAt\":\"2026-12-04T00:00:00.000Z\"},"
        "  {\"id\":\"td1\",\"text\":\"중복 id\",\"kind\":\"work\",\"pinned\":false,\"done\":false,"
        "   \"createdAt\":\"2026-12-03T00:00:00.000Z\"},"
        "  {\"id\":\"td5\",\"text\":\"현장 점검\",\"kind\":\"site\",\"pinned\":false,\"done\":false,"
        "   \"createdAt\":\"2026-12-06T00:00:00.000Z\"}"
        "],"
        "\"memos\":[{\"id\":\"m1\",\"text\":\"메모 본문\"}],"
        "\"settings\":{\"theme\":\"dark\"},"
        "\"ledger\":{\"total\":1234},"
        "\"deletedEvents\":[{\"id\":\"evDead\",\"at\":\"2026-12-05T00:00:00.000Z\"}]"
        "}";
    dc::Json doc = dc::Json::Parse(text, &ok);
    if (!ok) std::printf("FAIL: 테스트 문서 파싱 실패\n");
    return doc;
}

int main() {
    // ── 1) 읽기·정렬 ────────────────────────────────
    {
        const dc::Json doc = DocWithTodos();
        const std::vector<dc::TodoItem> items = dc::TodoItemsOf(doc);
        Check(items.size() == 4, "빈 본문·중복 id 를 뺀 4개", std::to_string(items.size()));
        // 미완료(★ 먼저 · 최근 위) → 완료
        Check(items[0].id == "td2", "★ 고정이 먼저", items[0].id);
        Check(items[1].id == "td5", "그다음 최근 것", items[1].id);
        Check(items[2].id == "td1", "오래된 것 다음", items[2].id);
        Check(items.back().id == "td3" && items.back().done, "완료한 일은 맨 아래", items.back().id);
        Check(items[2].dueDate == "2026-12-05", "dueDate 를 읽는다", items[2].dueDate);
        Check(items[2].memo == "초안 먼저", "memo 를 읽는다", items[2].memo);
        const dc::TodoCounts c = dc::CountTodos(items);
        Check(c.undone == 3 && c.done == 1, "남은 3 · 완료 1");
    }

    // ── 2) 다른 필드 보존 ───────────────────────────
    {
        dc::Json doc = DocWithTodos();
        const std::string before = doc.dump();
        Check(dc::ToggleTodoDone(&doc, "td1", "2026-12-07T01:00:00.000Z"), "체크 토글 성공");
        const dc::Json* list = doc.find("todos");
        const dc::Json* item = nullptr;
        for (const auto& t : list->items()) {
            if (t["id"].asString() == "td1") {
                item = &t;
                break;   // 같은 id 가 두 번 있는 문서 — 첫 항목이 실제로 바뀐다
            }
        }
        Check(item != nullptr, "td1 이 있다");
        if (item) {
            Check((*item)["done"].asBool(), "done 이 켜졌다");
            Check((*item)["dueDate"].asString() == "2026-12-05", "dueDate 보존");
            Check((*item)["memo"].asString() == "초안 먼저", "memo 보존");
            Check((*item)["doneAt"].isString(), "모르는 필드(doneAt) 보존");
        }
        // 다른 영역은 그대로
        const dc::Json after = doc;
        Check(after["memos"].dump() == doc["memos"].dump(), "memos 그대로");
        Check(after["events"].dump() == DocWithTodos()["events"].dump(), "events 그대로");
        Check(after["settings"].dump() == DocWithTodos()["settings"].dump(), "settings 그대로");
        Check(after["ledger"].dump() == DocWithTodos()["ledger"].dump(), "ledger 그대로");
        Check(doc["meta"]["domains"]["todos"].asString() == "2026-12-07T01:00:00.000Z",
              "meta.domains.todos 갱신");
        Check(doc["meta"]["domains"]["events"].asString() == "2026-12-06T00:00:00.000Z",
              "meta.domains.events 는 그대로");
        Check(before != doc.dump(), "문서가 실제로 바뀌었다");
    }

    // ── 3) 추가 ─────────────────────────────────────
    {
        dc::Json doc = DocWithTodos();
        dc::TodoInput in;
        in.text = "  새   할 일 ";
        in.kind = "Work";
        in.pinned = true;
        in.dueDate = "2026-12-09";
        std::string error;
        Check(dc::AddTodoToDoc(&doc, in, "2026-12-07T02:00:00.000Z", &error), "추가 성공", error);
        const std::vector<dc::TodoItem> items = dc::TodoItemsOf(doc);
        Check(items.size() == 5, "하나 늘었다", std::to_string(items.size()));
        Check(items[0].text == "새 할 일", "본문 공백 정리", items[0].text);
        Check(items[0].kind == "work", "분류 소문자 정규화", items[0].kind);
        Check(items[0].pinned, "★ 저장");
        Check(items[0].dueDate == "2026-12-09", "마감일 저장");
        // 잘못된 마감일은 쓰지 않는다
        dc::TodoInput bad;
        bad.text = "날짜 이상";
        bad.dueDate = "12/09";
        Check(dc::AddTodoToDoc(&doc, bad, "2026-12-07T02:10:00.000Z", &error), "추가(마감일 없이)");
        bool found = false;
        for (const auto& t : dc::TodoItemsOf(doc)) {
            if (t.text == "날짜 이상") found = t.dueDate.empty();
        }
        Check(found, "잘못된 마감일은 저장하지 않는다");
        // 빈 본문은 거절
        const size_t countBefore = doc["todos"].size();
        dc::TodoInput empty;
        empty.text = "   ";
        Check(!dc::AddTodoToDoc(&doc, empty, "2026-12-07T02:20:00.000Z", &error), "빈 본문 거절");
        Check(doc["todos"].size() == countBefore, "거절된 것은 목록에 없다",
              std::to_string(doc["todos"].size()));
    }

    // ── 4) 수정 ─────────────────────────────────────
    {
        dc::Json doc = DocWithTodos();
        dc::TodoInput in;
        in.text = "보고서 (수정)";
        in.kind = "personal";
        in.pinned = true;
        in.dueDate = "";   // 지운다
        std::string error;
        Check(dc::UpdateTodoInDoc(&doc, "td1", in, "2026-12-07T03:00:00.000Z", &error), "수정 성공",
              error);
        bool found = false;
        for (const auto& t : dc::TodoItemsOf(doc)) {
            if (t.id == "td1") {
                // 마감일을 비우면 지워지고, 메모도 빈 값이면 지워진다(창이 늘 전체 값을 보낸다).
                // 다만 완료(done)와 만든 시각(createdAt)은 수정으로 바뀌지 않는다.
                found = (t.text == "보고서 (수정)") && (t.kind == "personal") && t.pinned &&
                        t.dueDate.empty() && t.memo.empty() && !t.done &&
                        t.createdAt == "2026-12-01T00:00:00.000Z";
                break;
            }
        }
        Check(found, "본문·분류·★ 바뀌고 마감일은 지워지고 메모·완료는 그대로");
    }

    // ── 5) 삭제 ─────────────────────────────────────
    {
        dc::Json doc = DocWithTodos();
        Check(dc::DeleteTodoFromDoc(&doc, "td2", "2026-12-07T04:00:00.000Z"), "삭제 성공");
        const std::vector<dc::TodoItem> items = dc::TodoItemsOf(doc);
        Check(items.size() == 3, "하나 줄었다", std::to_string(items.size()));
        bool gone = true;
        for (const auto& t : items) {
            if (t.id == "td2") gone = false;
        }
        Check(gone, "td2 만 사라졌다");
        Check(!dc::DeleteTodoFromDoc(&doc, "없는id", "2026-12-07T04:10:00.000Z"), "없는 id 삭제는 false");
    }

    // ── 6) 영역 시각 ────────────────────────────────
    {
        dc::Json doc = DocWithTodos();
        Check(dc::TodosStamp(doc) == "2026-12-06T00:00:00.000Z", "todos stamp");
        dc::TouchTodos(&doc, "2026-12-01T00:00:00.000Z");   // 과거
        Check(doc["meta"]["updatedAt"].asString() == "2026-12-06T00:00:00.000Z",
              "문서 시각은 뒤로 가지 않는다");
    }

    // ── 7) 영역별 올리기 ────────────────────────────
    {
        dc::Json local = DocWithTodos();
        dc::Json remote = DocWithTodos();
        // 서버에는 다른 일정·할 일이 있다
        remote["events"] = dc::Json::Array();
        remote["todos"] = dc::Json::Array();
        remote.set("memos", dc::Json::Parse("{\"a\":1}", nullptr));

        dc::DomainPush push;
        push.todos = true;
        push.todosStamp = "2026-12-07T05:00:00.000Z";
        const dc::Json merged = dc::MergeDomainsIntoRemote(remote, local, push);
        Check(merged["events"].size() == 0, "할 일만 올리면 일정은 서버 것을 그대로 둔다");
        Check(merged["todos"].size() == 6, "할 일은 이 PC 것", std::to_string(merged["todos"].size()));
        Check(merged["memos"].dump() == "{\"a\":1}", "다른 영역(memos)은 서버 것 그대로");
        Check(merged["meta"]["domains"]["todos"].asString() == "2026-12-07T05:00:00.000Z",
              "todos 시각 갱신");
        Check(merged["meta"]["domains"]["events"].asString() == "2026-12-06T00:00:00.000Z",
              "events 시각은 그대로");

        dc::DomainPush onlyEvents;
        onlyEvents.events = true;
        onlyEvents.eventsStamp = "2026-12-07T06:00:00.000Z";
        const dc::Json merged2 = dc::MergeDomainsIntoRemote(remote, local, onlyEvents);
        Check(merged2["todos"].size() == 0, "일정만 올리면 할 일은 서버 것을 그대로 둔다");
        Check(merged2["events"].size() == 1, "일정은 이 PC 것", std::to_string(merged2["events"].size()));
    }

    // ── 8) 통째로 받기 ──────────────────────────────
    {
        dc::Json local = DocWithTodos();
        dc::Json remote = DocWithTodos();
        remote["todos"] = dc::Json::Array();
        remote.set("meta", dc::Json::Parse(
                               "{\"updatedAt\":\"2026-12-07T07:00:00.000Z\","
                               "\"domains\":{\"events\":\"2026-12-07T07:00:00.000Z\","
                               "\"todos\":\"2026-12-07T07:00:00.000Z\"}}",
                               nullptr));
        // 서버에 지운 일정이 되살아나려는 경우
        dc::Json re = dc::Json::Array();
        dc::Json e = dc::Json::Object();
        e.set("id", dc::Json("evDead"));
        e.set("title", dc::Json("되살아난 일정"));
        re.push(e);
        remote.set("events", re);

        const int dropped = dc::AdoptRemoteDoc(&local, remote);
        Check(dropped == 1, "tombstone 에 있는 일정은 받지 않는다", std::to_string(dropped));
        Check(local["todos"].size() == 0, "할 일도 서버 것을 받는다");
        Check(local["deletedEvents"].size() == 1, "우리 tombstone 은 남는다");
        Check(local["meta"]["domains"]["todos"].asString() == "2026-12-07T07:00:00.000Z",
              "meta(영역 시각)도 서버 것");
        Check(local["memos"].size() == 1, "다른 영역 보존(memos)");
    }

    // ── 9) 동기화 판단 ──────────────────────────────
    {
        Check(dc::DecideSyncPlan(true, "2026-12-07", "2026-12-07", true, true, true) == dc::SYNC_PUSH,
              "할 일 못 올린 변경이 있으면 올린다");
        Check(dc::DecideSyncPlan(true, "2026-12-07", "2026-12-07", false, true, true) == dc::SYNC_NOTHING,
              "같으면 아무것도 안 한다");
        Check(dc::DecideSyncPlan(true, "2026-12-06", "2026-12-07", false, true, true) == dc::SYNC_ADOPT,
              "서버가 더 최근이면 받는다");
        Check(dc::DecideSyncPlan(true, "2026-12-08", "2026-12-07", true, true, true) == dc::SYNC_PUSH,
              "못 올린 변경이 있고 이 기기가 최신이면 올린다");
        Check(dc::DecideSyncPlan(true, "2026-12-06", "2026-12-07", true, true, true) == dc::SYNC_ADOPT,
              "못 올렸어도 서버가 더 최근이면 받는다(할일관리와 같은 규칙)");
    }

    // ── 10) 할 일 분류 ──────────────────────────────
    {
        dc::Json doc = DocWithTodos();
        const std::vector<dc::TodoCategory> cats = dc::TodoCategoriesOf(doc);
        Check(cats.size() == 2 && cats[0].id == "work" && cats[1].id == "personal",
              "목록이 없으면 기본 업무·개인");
        Check(cats[0].colorIndex == 1, "업무 기본색 green", std::to_string(cats[0].colorIndex));
        const std::vector<dc::TodoCategory> used = dc::TodoCategoriesWithUsed(doc);
        Check(used.size() == 3, "쓰고 있는 `site` 분류가 더해진다", std::to_string(used.size()));
        Check(dc::TodoKindLabel(doc, "site") == "site", "모르는 분류 이름은 id 그대로");
    }

    // ── 11) 일정 분류 관리 ──────────────────────────
    {
        dc::Json doc = DocWithTodos();
        // 기본 3개가 앞, 맞춤은 없음
        std::vector<dc::EventCat> alive = dc::EventCatsAlive(doc);
        Check(alive.size() == 3 && alive[0].id == "work" && alive[1].id == "personal" &&
                  alive[2].id == "anniversary",
              "기본 세 분류가 기본 순서로 앞", std::to_string(alive.size()));

        std::string error;
        Check(dc::AddEventCategory(&doc, "현장", "teal", "2026-12-07T08:00:00.000Z", &error),
              "분류 추가", error);
        alive = dc::EventCatsAlive(doc);
        Check(alive.size() == 4 && alive[3].name == "현장", "맞춤 분류는 뒤에", alive[3].name);
        Check(dc::AddEventCategory(&doc, "현장", "teal", "2026-12-07T08:01:00.000Z", &error) == false,
              "같은 이름은 거절");
        const std::string newId = alive[3].id;

        Check(dc::UpdateEventCategory(&doc, newId, "현장팀", "amber", "2026-12-07T08:02:00.000Z",
                                      &error),
              "이름·색 수정", error);
        bool renamed = false;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.id == newId) renamed = (c.name == "현장팀" && c.color == "amber");
        }
        Check(renamed, "수정이 반영됐다");

        // 일정 분류 옮기기: 새 분류의 일정을 하나 만들고 지운다
        dc::Json events = doc["events"];
        dc::Json ev = dc::Json::Object();
        ev.set("id", dc::Json("evSite"));
        ev.set("kind", dc::Json(newId));
        ev.set("date", dc::Json("2026-12-10"));
        ev.set("title", dc::Json("현장 일정"));
        events.push(ev);
        doc.set("events", events);
        Check(dc::DeleteEventCategory(&doc, newId, "2026-12-07T08:03:00.000Z", &error), "분류 삭제",
              error);
        bool moved = false;
        for (const auto& e2 : doc["events"].items()) {
            if (e2["id"].asString() == "evSite") moved = (e2["kind"].asString() == "personal");
        }
        Check(moved, "지운 분류의 일정은 개인으로 옮겨진다");
        bool tomb = false;
        for (const auto& c : doc["eventCategories"].items()) {
            if (c["id"].asString() == newId) tomb = c["deleted"].asBool();
        }
        Check(tomb, "지운 분류는 deleted 표시로 남는다");
        Check(dc::DeleteEventCategory(&doc, "work", "2026-12-07T08:04:00.000Z", &error) == false,
              "기본 분류는 지울 수 없다");
        // 기본 분류 이름도 바꿀 수 있다
        Check(dc::UpdateEventCategory(&doc, "work", "회사", "violet", "2026-12-07T08:05:00.000Z",
                                      &error),
              "기본 분류 이름/색 수정", error);
        Check(dc::EventCatNameOf(doc, "work") == "회사", "기본 분류 이름이 바뀐다");

        // 맞춤 분류 순서 — 두 개를 더해 뒤엣것을 위로
        Check(dc::AddEventCategory(&doc, "분류가", "rose", "2026-12-07T08:06:00.000Z", &error),
              "분류 하나 더");
        Check(dc::AddEventCategory(&doc, "분류나", "teal", "2026-12-07T08:06:30.000Z", &error),
              "분류 둘 더");
        std::string idB;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.name == "분류나") idB = c.id;
        }
        const std::vector<dc::EventCat> before = dc::EventCatsAlive(doc);
        Check(dc::MoveEventCategory(&doc, idB, -1, "2026-12-07T08:07:00.000Z"),
              "맞춤 분류 순서 바꾸기");
        const std::vector<dc::EventCat> after = dc::EventCatsAlive(doc);
        Check(after.size() == before.size(), "개수는 그대로");
        Check(after[after.size() - 2].id == idB, "맞춤 분류가 한 칸 앞으로",
              after[after.size() - 2].id);
        Check(!dc::MoveEventCategory(&doc, "work", 1, "2026-12-07T08:08:00.000Z"),
              "기본 분류 순서는 못 바꾼다");
    }

    // ── 12) 시작일·종료일(기간) — v1.0.34 ──────────────
    {
        /* 문서: 시작일+종료일(due 안에 시간·반복이 함께) · 시작일만 · 옛 dueDate 만 · 기간 없음 */
        bool ok = false;
        dc::Json doc = dc::Json::Parse(
            "{\"meta\":{\"updatedAt\":\"2026-12-07T00:00:00.000Z\"},"
            "\"todos\":["
            " {\"id\":\"p1\",\"text\":\"둘 다\",\"kind\":\"work\",\"done\":false,"
            "  \"createdAt\":\"2026-12-01T00:00:00.000Z\",\"startDate\":\"2026-12-18\","
            "  \"due\":{\"date\":\"2026-12-20\",\"time\":\"14:30\",\"repeat\":\"weekly\"},"
            "  \"memo\":\"다른 앱이 더한 값\"},"
            " {\"id\":\"p2\",\"text\":\"시작만\",\"kind\":\"work\",\"done\":false,"
            "  \"createdAt\":\"2026-12-02T00:00:00.000Z\",\"startDate\":\"2026-12-18\"},"
            " {\"id\":\"p3\",\"text\":\"옛 dueDate\",\"kind\":\"work\",\"done\":false,"
            "  \"createdAt\":\"2026-12-03T00:00:00.000Z\",\"dueDate\":\"2026-12-21\"},"
            " {\"id\":\"p4\",\"text\":\"기간 없음\",\"kind\":\"work\",\"done\":false,"
            "  \"createdAt\":\"2026-12-04T00:00:00.000Z\"},"
            " {\"id\":\"p5\",\"text\":\"due 문자열\",\"kind\":\"work\",\"done\":false,"
            "  \"createdAt\":\"2026-12-05T00:00:00.000Z\",\"due\":\"2026-12-22\"}"
            "]}",
            &ok);
        Check(ok, "기간 문서 읽기");

        const std::vector<dc::TodoItem> items = dc::TodoItemsOf(doc);
        const dc::TodoItem* p1 = nullptr;
        const dc::TodoItem* p2 = nullptr;
        const dc::TodoItem* p3 = nullptr;
        const dc::TodoItem* p4 = nullptr;
        const dc::TodoItem* p5 = nullptr;
        for (const auto& t : items) {
            if (t.id == "p1") p1 = &t;
            if (t.id == "p2") p2 = &t;
            if (t.id == "p3") p3 = &t;
            if (t.id == "p4") p4 = &t;
            if (t.id == "p5") p5 = &t;
        }
        Check(p1 && p1->startDate == "2026-12-18" && p1->dueDate == "2026-12-20",
              "startDate·due.date 를 읽는다");
        Check(p2 && p2->startDate == "2026-12-18" && p2->dueDate.empty(), "시작일만 읽는다");
        Check(p3 && p3->dueDate == "2026-12-21", "옛 dueDate 를 종료일로 읽는다", p3 ? p3->dueDate : "-");
        Check(p4 && p4->startDate.empty() && p4->dueDate.empty(), "기간 없음");
        Check(p5 && p5->dueDate == "2026-12-22", "due 문자열도 종료일로 읽는다");

        // 표기 — 웹 v1.36 과 같은 규칙
        Check(p1 && dc::TodoPeriodLabel(*p1) == "12.18~12.20", "기간 배지(둘 다)",
              p1 ? dc::TodoPeriodLabel(*p1) : "-");
        Check(p2 && dc::TodoPeriodLabel(*p2) == "12.18~", "기간 배지(시작만)");
        Check(p3 && dc::TodoPeriodLabel(*p3).empty(), "종료일만이면 기간 배지는 비어 있다");
        Check(p1 && dc::TodoPeriodText(*p1) == "12.18~12.20 · 3일", "기간 설명",
              p1 ? dc::TodoPeriodText(*p1) : "-");
        Check(p2 && dc::TodoPeriodText(*p2) == "시작 12.18~", "시작일만 설명");
        Check(p3 && dc::TodoPeriodText(*p3) == "마감 12.21", "종료일만 설명");
        Check(p4 && dc::TodoPeriodText(*p4).empty(), "기간 없음 설명");

        // 오늘이 기간 안인가(양끝 포함)
        Check(dc::TodoCoversDay("2026-12-18", "2026-12-20", "2026-12-17") == false, "기간 전날은 아니다");
        Check(dc::TodoCoversDay("2026-12-18", "2026-12-20", "2026-12-18"), "시작일은 기간 안");
        Check(dc::TodoCoversDay("2026-12-18", "2026-12-20", "2026-12-20"), "종료일도 기간 안");
        Check(dc::TodoCoversDay("2026-12-18", "2026-12-20", "2026-12-21") == false, "다음 날은 아니다");
        Check(dc::TodoCoversDay("2026-12-18", "", "2026-12-18"), "시작일만 있는 일은 그 하루");
        Check(dc::TodoCoversDay("", "2026-12-20", "2026-12-20"), "종료일만 있는 일도 그 하루");

        // 저장 — 새로 쓸 때 `due.date` 하나로 모으고 옛 키는 지운다
        dc::TodoInput edit;
        edit.text = "옛 dueDate";
        edit.kind = "work";
        edit.startDate = "2026-12-19";
        edit.dueDate = "2026-12-23";
        std::string error;
        Check(dc::UpdateTodoInDoc(&doc, "p3", edit, "2026-12-08T00:00:00.000Z", &error), "수정 성공", error);
        const dc::Json* list = doc.find("todos");
        const dc::Json* p3json = nullptr;
        for (const auto& t : list->items()) {
            if (t["id"].asString() == "p3") p3json = &t;
        }
        Check(p3json != nullptr, "p3 가 있다");
        if (p3json) {
            Check((*p3json)["startDate"].asString() == "2026-12-19", "startDate 를 쓴다");
            Check((*p3json)["due"]["date"].asString() == "2026-12-23", "due.date 를 쓴다");
            Check(!(*p3json).has("dueDate"), "옛 dueDate 키는 지운다");
            Check(!(*p3json).has("endDate"), "옛 endDate 키도 지운다");
        }

        // due 안의 다른 값(시간·반복)과 모르는 필드는 그대로 남는다
        dc::TodoInput keep;
        keep.text = "둘 다";
        keep.kind = "work";
        keep.startDate = "2026-12-18";
        keep.dueDate = "2026-12-24";
        keep.memo = "다른 앱이 더한 값";
        Check(dc::UpdateTodoInDoc(&doc, "p1", keep, "2026-12-08T00:10:00.000Z", &error), "p1 수정");
        for (const auto& t : list->items()) {
            if (t["id"].asString() != "p1") continue;
            Check(t["due"]["date"].asString() == "2026-12-24", "종료일만 바뀐다");
            Check(t["due"]["time"].asString() == "14:30", "due 시간은 그대로");
            Check(t["due"]["repeat"].asString() == "weekly", "due 반복은 그대로");
            Check(t["memo"].asString() == "다른 앱이 더한 값", "모르는 필드 그대로");
        }

        // 시작일을 지우면 startDate 키가 사라지고 종료일은 남는다
        dc::TodoInput clearStart;
        clearStart.text = "둘 다";
        clearStart.kind = "work";
        clearStart.startDate = "";
        clearStart.dueDate = "2026-12-24";
        Check(dc::UpdateTodoInDoc(&doc, "p1", clearStart, "2026-12-08T00:20:00.000Z", &error), "시작일 지우기");
        for (const auto& t : list->items()) {
            if (t["id"].asString() != "p1") continue;
            Check(!t.has("startDate"), "startDate 키가 사라진다");
            Check(t["due"]["date"].asString() == "2026-12-24", "종료일은 남는다");
        }

        // 종료일을 지우면 due 키가 통째로 사라진다(남은 값이 없을 때)
        dc::TodoInput clearDue;
        clearDue.text = "시작만";
        clearDue.kind = "work";
        clearDue.startDate = "2026-12-18";
        clearDue.dueDate = "";
        Check(dc::UpdateTodoInDoc(&doc, "p2", clearDue, "2026-12-08T00:30:00.000Z", &error), "종료일 지우기");
        for (const auto& t : list->items()) {
            if (t["id"].asString() != "p2") continue;
            Check(!t.has("due"), "due 키가 사라진다");
            Check(t["startDate"].asString() == "2026-12-18", "시작일은 남는다");
        }

        // 추가 — 시작일만·종료일만·둘 다·둘 다 없음
        dc::TodoInput onlyStart;
        onlyStart.text = "추가 시작만";
        onlyStart.startDate = "2026-12-26";
        Check(dc::AddTodoToDoc(&doc, onlyStart, "2026-12-08T01:00:00.000Z", &error), "추가(시작일만)");
        dc::TodoInput onlyDue;
        onlyDue.text = "추가 종료만";
        onlyDue.dueDate = "2026-12-27";
        Check(dc::AddTodoToDoc(&doc, onlyDue, "2026-12-08T01:10:00.000Z", &error), "추가(종료일만)");
        dc::TodoInput both;
        both.text = "추가 둘 다";
        both.startDate = "2026-12-28";
        both.dueDate = "2026-12-30";
        Check(dc::AddTodoToDoc(&doc, both, "2026-12-08T01:20:00.000Z", &error), "추가(둘 다)");
        dc::TodoInput none;
        none.text = "추가 기간 없음";
        Check(dc::AddTodoToDoc(&doc, none, "2026-12-08T01:30:00.000Z", &error), "추가(기간 없음)");

        const std::vector<dc::TodoItem> after = dc::TodoItemsOf(doc);
        const dc::TodoItem* addStart = nullptr;
        const dc::TodoItem* addDue = nullptr;
        const dc::TodoItem* addBoth = nullptr;
        const dc::TodoItem* addNone = nullptr;
        for (const auto& t : after) {
            if (t.text == "추가 시작만") addStart = &t;
            if (t.text == "추가 종료만") addDue = &t;
            if (t.text == "추가 둘 다") addBoth = &t;
            if (t.text == "추가 기간 없음") addNone = &t;
        }
        Check(addStart && addStart->startDate == "2026-12-26" && addStart->dueDate.empty(), "시작일만 저장");
        Check(addDue && addDue->startDate.empty() && addDue->dueDate == "2026-12-27", "종료일만 저장");
        Check(addBoth && addBoth->startDate == "2026-12-28" && addBoth->dueDate == "2026-12-30", "둘 다 저장");
        Check(addNone && addNone->startDate.empty() && addNone->dueDate.empty(), "둘 다 없으면 키를 만들지 않는다");
        for (const auto& t : list->items()) {
            if (t["text"].asString() != "추가 기간 없음") continue;
            Check(!t.has("startDate") && !t.has("due"), "기간 없는 새 할 일에 기간 키가 없다");
        }

        // 잘못된 날짜는 쓰지 않는다
        dc::TodoInput badDate;
        badDate.text = "날짜 이상";
        badDate.startDate = "12/26";
        badDate.dueDate = "2026-13-40";
        Check(dc::AddTodoToDoc(&doc, badDate, "2026-12-08T01:40:00.000Z", &error), "추가(날짜 이상)");
        for (const auto& t : dc::TodoItemsOf(doc)) {
            if (t.text == "날짜 이상") {
                Check(t.startDate.empty() && t.dueDate.empty(), "잘못된 날짜는 저장하지 않는다");
            }
        }
    }

    std::printf("\n할 일 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
