// v1.0.35 단위 테스트 — **할 일의 반복(없음·요일별·매월) · 알림(시:분) · 다음 회차**
//
//   김진현님 지시(2026-12-17, 단톡방 id 599) `"@서브피클 이정도면 된거같아 나머지 적용해줘"`
//   — 할일관리 v1.0.17 과 같은 규칙·같은 저장 키를 바탕화면 달력에도 넣는다.
//
//     "due": { "date":"2026-12-20", "repeat":"weekdays", "days":[1,3,5], "remind":{"at":"08:30"} }
//
//   여기서 검사하는 것
//     1  읽기 — repeat·days·remind 를 읽어 반복 이름·알림 시각을 만든다
//        (`매일`·`평일`·`주말`·`월·수·금`·`매월`·`격일`·`매주`, 예전 before → 시각)
//     2  쓰기 — 반복·알림을 due 에 적는다(`extrasSet`), 없으면 키를 남기지 않는다
//     3  보존 — 창을 열지 않은 수정은 저장된 daily·weekly 를 그대로 둔다(모르는 값을 지우지 않는다)
//     4  종료일을 끄면 반복·알림도 함께 걷힌다
//     5  다음 회차 — 요일별(금 → 월) · 매월(1/31 → 2/28) · 매일 · 매주 · 격일 · 오늘 뒤로 건너뛰기
//     6  완료 → 다음 회차가 새 할 일로 생기고(series), 되돌리면 거둔다
//     7  목록 줄 — `업무 · 매일 · 12.18~12.20 · 08:30`
//
//   g++ -std=c++17 -O2 -o test_v1035 tests/test_v1035.cpp native/src/json.cpp native/src/core.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/view_core.h"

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

static std::string Narrow(const std::wstring& w) {
    std::string out;
    for (wchar_t ch : w) {
        const unsigned int c = static_cast<unsigned int>(ch);
        if (c < 0x80) {
            out.push_back(static_cast<char>(c));
        } else if (c < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (c >> 6)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xE0 | (c >> 12)));
            out.push_back(static_cast<char>(0x80 | ((c >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        }
    }
    return out;
}

static dc::Json Doc() {
    const char* text =
        "{"
        "\"version\":\"1.37\","
        "\"meta\":{\"createdAt\":\"2026-12-01T00:00:00.000Z\",\"updatedAt\":\"2026-12-17T00:00:00.000Z\","
        "\"domains\":{\"todos\":\"2026-12-17T00:00:00.000Z\"}},"
        "\"events\":[],"
        "\"todos\":["
        "{\"id\":\"td_weekdays\",\"text\":\"월수금 운동\",\"kind\":\"personal\",\"pinned\":false,\"done\":false,"
        "\"createdAt\":\"2026-12-11T00:00:00.000Z\",\"startDate\":\"2026-12-18\","
        "\"due\":{\"date\":\"2026-12-20\",\"repeat\":\"weekdays\",\"days\":[1,3,5],\"remind\":{\"at\":\"08:30\"}}},"
        "{\"id\":\"td_daily\",\"text\":\"매일 물 마시기\",\"kind\":\"work\",\"pinned\":false,\"done\":false,"
        "\"createdAt\":\"2026-12-10T00:00:00.000Z\","
        "\"due\":{\"date\":\"2026-12-20\",\"time\":\"14:30\",\"repeat\":\"daily\",\"remind\":{\"before\":60}}},"
        "{\"id\":\"td_monthly\",\"text\":\"월말 정산\",\"kind\":\"work\",\"pinned\":false,\"done\":false,"
        "\"createdAt\":\"2026-12-12T00:00:00.000Z\",\"due\":{\"date\":\"2026-12-31\",\"repeat\":\"monthly\"}},"
        "{\"id\":\"td_none\",\"text\":\"반복 없음\",\"kind\":\"work\",\"pinned\":false,\"done\":false,"
        "\"createdAt\":\"2026-12-13T00:00:00.000Z\",\"due\":{\"date\":\"2026-12-20\"}}"
        "],"
        "\"todoCategories\":[{\"id\":\"work\",\"name\":\"업무\",\"color\":\"green\"},"
        "{\"id\":\"personal\",\"name\":\"개인\",\"color\":\"blue\"}],"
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

static const dc::TodoItem* ItemOf(const std::vector<dc::TodoItem>& items, const char* id) {
    for (const auto& it : items) {
        if (it.id == id) return &it;
    }
    return nullptr;
}

static int CountTodos(const dc::Json& doc) {
    return static_cast<int>(doc["todos"].size());
}

static const vc::TodoRow* RowOf(const vc::Frame& f, const std::string& id) {
    for (const auto& r : f.todoRows) {
        if (r.id == id) return &r;
    }
    return nullptr;
}

int main() {
    // ── 1 읽기 ────────────────────────────────────────────
    {
        const dc::Json doc = Doc();
        const std::vector<dc::TodoItem> items = dc::TodoItemsOf(doc);
        const dc::TodoItem* w = ItemOf(items, "td_weekdays");
        Check(w != nullptr, "요일별 할 일을 읽는다");
        if (w) {
            Check(w->repeat == "weekdays", "repeat 를 읽는다", w->repeat);
            Check(w->repeatDays.size() == 3 && w->repeatDays[0] == 1 && w->repeatDays[2] == 5,
                  "days 를 읽는다");
            Check(w->alertClock == "08:30", "at 알림을 읽는다", w->alertClock);
            Check(w->repeatLabel() == "월·수·금", "반복 이름 — 월·수·금", w->repeatLabel());
            Check(w->extraLabel() == "월·수·금 · 08:30 알림", "칩 한 줄", w->extraLabel());
        }
        const dc::TodoItem* d = ItemOf(items, "td_daily");
        Check(d && d->repeatLabel() == "매일", "daily → 매일", d ? d->repeatLabel() : "");
        Check(d && d->alertClock == "13:30", "before 60분 → 13:30", d ? d->alertClock : "");
        const dc::TodoItem* m = ItemOf(items, "td_monthly");
        Check(m && m->repeatLabel() == "매월", "매월", m ? m->repeatLabel() : "");
        const dc::TodoItem* n = ItemOf(items, "td_none");
        Check(n && n->repeatLabel().empty(), "반복 없음 → 빈 이름");
        Check(n && !n->hasExtras(), "반복 없음 → 강조 없음");
        /* 평일·주말 이름 */
        Check(dc::TodoWeekdayLabel(std::vector<int>{1, 2, 3, 4, 5}) == "평일", "평일");
        Check(dc::TodoWeekdayLabel(std::vector<int>{6, 7}) == "주말", "주말");
        Check(dc::TodoWeekdayLabel(std::vector<int>{1, 2, 3, 4, 5, 6, 7}) == "매일", "월~일 → 매일");
        Check(dc::TodoRepeatLabelOf("everyOtherDay", {}, "2026-12-18") == "격일", "격일");
        Check(dc::TodoRepeatLabelOf("weekly", {}, "2026-12-18") == "매주", "매주");
    }

    // ── 2 쓰기 ────────────────────────────────────────────
    {
        dc::Json doc = Doc();
        dc::TodoInput in;
        in.text = "새 반복 일";
        in.kind = "work";
        in.dueDate = "2026-12-18";
        in.extrasSet = true;
        in.repeat = "weekdays";
        in.repeatDays = {1, 3, 5};
        in.alertClock = "07:05";
        std::string error;
        Check(dc::AddTodoToDoc(&doc, in, "2026-12-17T05:00:00.000Z", &error), "추가 성공", error);
        const dc::Json* t = nullptr;
        for (const auto& x : doc["todos"].items()) {
            if (x["text"].asString() == "새 반복 일") t = &x;
        }
        Check(t != nullptr, "새 할 일이 들어 있다");
        if (t) {
            const dc::Json& due = (*t)["due"];
            Check(due["repeat"].asString() == "weekdays", "repeat 를 적는다", due.dump());
            Check(due["days"].isArray() && due["days"].size() == 3, "days 를 적는다");
            Check(due["remind"]["at"].asString() == "07:05", "remind.at 을 적는다", due.dump());
        }
        /* 반복 없음 — 키를 남기지 않는다 */
        dc::TodoInput plain;
        plain.text = "반복 없는 새 일";
        plain.dueDate = "2026-12-18";
        plain.extrasSet = true;
        Check(dc::AddTodoToDoc(&doc, plain, "2026-12-17T05:10:00.000Z", &error), "추가(반복 없음)");
        for (const auto& x : doc["todos"].items()) {
            if (x["text"].asString() == "반복 없는 새 일") {
                const dc::Json& due = x["due"];
                Check(!due.has("repeat") && !due.has("days") && !due.has("remind"),
                      "반복·알림이 없으면 키를 남기지 않는다", due.dump());
            }
        }
    }

    // ── 3 보존 — 창을 열지 않은 수정은 저장된 값을 그대로 ─────
    {
        dc::Json doc = Doc();
        dc::TodoInput in;
        in.text = "매일 물 마시기(제목만)";
        in.kind = "work";
        in.dueDate = "2026-12-20";
        std::string error;
        Check(dc::UpdateTodoInDoc(&doc, "td_daily", in, "2026-12-17T05:20:00.000Z", &error),
              "수정 성공", error);
        const dc::Json* t = TodoOf(doc, "td_daily");
        if (t) {
            const dc::Json& due = (*t)["due"];
            Check(due["repeat"].asString() == "daily", "daily 가 그대로다", due.dump());
            Check(due["remind"]["before"].asInt() == 60, "before 알림이 그대로다", due.dump());
            Check(due["time"].asString() == "14:30", "마감 시각이 그대로다", due.dump());
        }
        /* 창에서 고친 경우(extrasSet)는 덮어쓴다 */
        dc::TodoInput edit;
        edit.text = "매일 물 마시기";
        edit.kind = "work";
        edit.dueDate = "2026-12-20";
        edit.extrasSet = true;
        edit.repeat = "monthly";
        edit.alertClock = "";
        Check(dc::UpdateTodoInDoc(&doc, "td_daily", edit, "2026-12-17T05:30:00.000Z", &error),
              "수정(창에서 고침)", error);
        const dc::Json* t2 = TodoOf(doc, "td_daily");
        if (t2) {
            const dc::Json& due = (*t2)["due"];
            Check(due["repeat"].asString() == "monthly", "매월로 바뀐다", due.dump());
            Check(!due.has("days"), "매월에는 days 가 없다");
            Check(!due.has("remind"), "알림을 끄면 remind 가 없다");
            Check(due["time"].asString() == "14:30", "창이 건드리지 않은 마감 시각은 남는다");
        }
    }

    // ── 4 종료일을 끄면 반복·알림도 걷힌다 ─────────────────
    {
        dc::Json doc = Doc();
        dc::TodoInput in;
        in.text = "월수금 운동";
        in.kind = "personal";
        in.dueDate = "";
        in.extrasSet = true;
        std::string error;
        Check(dc::UpdateTodoInDoc(&doc, "td_weekdays", in, "2026-12-17T05:40:00.000Z", &error),
              "종료일 지우기", error);
        const dc::Json* t = TodoOf(doc, "td_weekdays");
        Check(t && !t->has("due"), "due 키가 통째로 빠진다", t ? t->dump() : "없음");
    }

    // ── 5 다음 회차 ────────────────────────────────────────
    {
        /* 2026-12-18 은 금요일 */
        Check(dc::TodoNextRepeatDate("weekdays", {1, 3, 5}, "2026-12-18") == "2026-12-21",
              "금 → 월", dc::TodoNextRepeatDate("weekdays", {1, 3, 5}, "2026-12-18"));
        Check(dc::TodoNextRepeatDate("weekdays", {1, 3, 5}, "2026-12-21") == "2026-12-23",
              "월 → 수");
        Check(dc::TodoNextRepeatDate("daily", {}, "2026-12-31") == "2027-01-01", "해 넘김");
        Check(dc::TodoNextRepeatDate("weekly", {}, "2026-12-18") == "2026-12-25", "매주 +7일");
        Check(dc::TodoNextRepeatDate("everyOtherDay", {}, "2026-12-18") == "2026-12-20", "격일 +2일");
        Check(dc::TodoNextRepeatDate("monthly", {}, "2026-01-31") == "2026-02-28",
              "1/31 → 2/28", dc::TodoNextRepeatDate("monthly", {}, "2026-01-31"));
        Check(dc::TodoNextRepeatDate("monthly", {}, "2026-02-28") == "2026-03-28", "당겨진 날이 이어진다");
        /* 오늘 뒤로 건너뛰기 */
        Check(dc::TodoNextDueDate("daily", {}, "2026-12-14", "2026-12-17") == "2026-12-18",
              "3일 밀린 매일 → 내일", dc::TodoNextDueDate("daily", {}, "2026-12-14", "2026-12-17"));
        Check(dc::TodoNextDueDate("weekdays", {4}, "2026-12-10", "2026-12-17") == "2026-12-24",
              "오늘 요일(목)은 다음 주", dc::TodoNextDueDate("weekdays", {4}, "2026-12-10", "2026-12-17"));
        Check(dc::TodoNextDueDate("monthly", {}, "2026-12-31", "2026-12-17") == "2027-01-31",
              "아직 안 지난 회차의 다음은 다음 달",
              dc::TodoNextDueDate("monthly", {}, "2026-12-31", "2026-12-17"));
        Check(dc::TodoNextDueDate("none", {}, "2026-12-31", "2026-12-17").empty(), "반복 없으면 없음");
    }

    // ── 6 완료 → 다음 회차 ─────────────────────────────────
    {
        dc::Json doc = Doc();
        const int before = CountTodos(doc);
        Check(dc::ToggleTodoDone(&doc, "td_monthly", "2026-12-17T06:00:00.000Z", "2026-12-17"),
              "완료 토글 성공");
        Check(CountTodos(doc) == before + 1, "다음 회차가 생긴다", std::to_string(CountTodos(doc)));
        const dc::Json* head = TodoOf(doc, "td_monthly");
        Check(head && (*head)["done"].asBool(), "끝낸 회차는 완료로 남는다");
        const dc::Json& list = doc["todos"];
        const dc::Json* gen = nullptr;
        for (const auto& t : list.items()) {
            if (t["series"].asString() == "td_monthly") gen = &t;
        }
        Check(gen != nullptr, "다음 회차에 series 가 적힌다");
        if (gen) {
            Check(!(*gen)["done"].asBool(), "다음 회차는 미완료");
            Check((*gen)["due"]["date"].asString() == "2027-01-31", "다음 회차 날짜",
                  (*gen)["due"]["date"].asString());
            Check((*gen)["due"]["repeat"].asString() == "monthly", "반복이 넘어간다");
            Check((*gen)["text"].asString() == "월말 정산", "제목이 그대로다");
            Check(!(*gen)["id"].asString().empty() && (*gen)["id"].asString() != "td_monthly", "id 가 새것");
        }
        /* 되돌리기 — 방금 만든 회차를 거둔다 */
        Check(dc::ToggleTodoDone(&doc, "td_monthly", "2026-12-17T06:10:00.000Z", "2026-12-17"),
              "완료 취소");
        Check(CountTodos(doc) == before, "다음 회차가 거둬진다", std::to_string(CountTodos(doc)));
        /* 반복 없는 할 일은 회차를 만들지 않는다 */
        Check(dc::ToggleTodoDone(&doc, "td_none", "2026-12-17T06:20:00.000Z", "2026-12-17"),
              "반복 없는 할 일 완료");
        Check(CountTodos(doc) == before, "반복 없으면 회차가 안 생긴다");
    }

    // ── 7 목록 줄 (패널) ───────────────────────────────────
    {
        const dc::Json doc = Doc();
        vc::FrameInput in;
        in.w = 1200;
        in.h = 820;
        in.dpi = 96;
        in.fontScale = 100;
        in.today = dc::Date{2026, 12, 19};
        in.selected = dc::Date{2026, 12, 19};
        in.showTodos = true;
        in.todoFilter = "all";
        in.doc = &doc;
        vc::Frame f;
        vc::BuildFrame(&f, in);
        const vc::TodoRow* w = RowOf(f, "td_weekdays");
        const vc::TodoRow* d = RowOf(f, "td_daily");
        const vc::TodoRow* n = RowOf(f, "td_none");
        Check(w != nullptr, "요일별 줄이 패널에 있다");
        if (w) {
            Check(w->metaText == L"개인 · 월·수·금 · 12.18~12.20 · 08:30",
                  "목록 줄 — 반복·기간·알림", Narrow(w->metaText));
        }
        if (d) {
            Check(d->metaText == L"업무 · 매일 · 12/20 마감 · 13:30",
                  "목록 줄 — 매일·마감·알림", Narrow(d->metaText));
        }
        if (n) {
            Check(n->metaText == L"업무 · 12/20 마감", "반복이 없으면 예전 그대로", Narrow(n->metaText));
        }
    }

    std::printf("\nv1.0.35 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
