// v1.0.28 단위 테스트 — ① 분류별 **달력 표시 우선순위**(제일 위 · 기본 · 제일 아래)
//                       ② 저장·동기화 병합에서 값이 살아남는가 ③ 달력 막대·그 날 목록 정렬
//
//   김진현 님 피클 요청(2026-12-10)
//     "달력 날짜 칸에 여러 일정이 겹쳐 나올 때 분류별로 달력 표시 우선순위를 3단계
//      (제일 위 / 기본 / 제일 아래)로 설정할 수 있게 해 달라. 기념일=제일 위, 업무=기본,
//      개인=제일 아래로 두면 같은 칸에서 그 순서대로 위아래에 놓여야 한다."
//
//   g++ -std=c++17 -O2 -o test_v128 tests/test_v128.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <cwchar>
#include <string>
#include <vector>

#include "../native/src/event_cat_core.h"
#include "../native/src/sync_core.h"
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

static std::string W(const std::wstring& s) {
    std::string out;
    for (wchar_t wc : s) {
        unsigned int c = static_cast<unsigned int>(wc);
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

// ── 문서 ──────────────────────────────────────────────
static dc::Json Ev(const char* id, const char* date, const char* endDate, const char* time,
                   const char* title, const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("endDate", dc::Json(endDate));
    e.set("time", dc::Json(time));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("memo", dc::Json(""));
    e.set("important", dc::Json(false));
    e.set("done", dc::Json(false));
    e.set("recurring", dc::Json(""));
    e.set("rrule", dc::Json(""));
    e.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    return e;
}

static dc::Json Cat(const char* id, const char* name, const char* color, const char* priority,
                    bool deleted = false) {
    dc::Json c = dc::Json::Object();
    c.set("id", dc::Json(id));
    c.set("name", dc::Json(name));
    c.set("color", dc::Json(color));
    if (priority) c.set("priority", dc::Json(priority));   // nullptr = 키가 없는 옛 문서
    c.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    c.set("updatedAt", dc::Json("2026-01-01T00:00:00.000Z"));
    if (deleted) c.set("deleted", dc::Json(true));
    return c;
}

// 2026-12-12(토) 이 속한 주는 12/6(일)~12/12(토).
//   · 12/12 칸에 네 분류의 종일 일정 + 시간 일정이 겹친다
//   · 주중에 normal 여러 날 일정 · top 하루 일정 (한 주 안에서 top 이 위로 오는지)
static dc::Json DocWithPriorities() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-12", "", "", "업무 종일", "work"));
    events.push(Ev("e2", "2026-12-12", "", "", "개인 종일", "personal"));
    events.push(Ev("e3", "2026-12-12", "", "", "기념일 종일", "anniversary"));
    events.push(Ev("e4", "2026-12-12", "", "", "현장 종일", "site"));
    events.push(Ev("e5", "2026-12-12", "", "09:00", "개인 시간", "personal"));
    events.push(Ev("e6", "2026-12-06", "2026-12-10", "", "주간 점검", "work"));
    events.push(Ev("e7", "2026-12-09", "", "", "기념일 당일", "anniversary"));
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    cats.push(Cat("work", "업무", "blue", "normal"));
    cats.push(Cat("personal", "개인", "green", "normal"));
    cats.push(Cat("anniversary", "기념일", "rose", "top"));
    cats.push(Cat("site", "현장", "teal", "bottom"));
    doc.set("eventCategories", cats);
    return doc;
}

// 같은 일정·분류인데 priority 키가 없는 문서(= v1.0.27 이 쓰던 문서)
static dc::Json DocNoPriorities() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-12", "", "", "업무 종일", "work"));
    events.push(Ev("e2", "2026-12-12", "", "", "개인 종일", "personal"));
    events.push(Ev("e3", "2026-12-12", "", "", "기념일 종일", "anniversary"));
    events.push(Ev("e4", "2026-12-12", "", "", "현장 종일", "site"));
    events.push(Ev("e5", "2026-12-12", "", "09:00", "개인 시간", "personal"));
    events.push(Ev("e6", "2026-12-06", "2026-12-10", "", "주간 점검", "work"));
    events.push(Ev("e7", "2026-12-09", "", "", "기념일 당일", "anniversary"));
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    cats.push(Cat("work", "업무", "blue", nullptr));
    cats.push(Cat("personal", "개인", "green", nullptr));
    cats.push(Cat("anniversary", "기념일", "rose", nullptr));
    cats.push(Cat("site", "현장", "teal", nullptr));
    doc.set("eventCategories", cats);
    return doc;
}

static vc::Frame Build(const dc::Json& doc, const std::string& filter = "all", int w = 620,
                       int h = 1500) {   // 칸이 높아야 막대 다섯 줄이 다 보인다(겹칠 때 순서를 재려고)
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = 96;
    in.fontScale = 100;
    in.today = dc::Date{2026, 12, 12};
    in.selected = dc::Date{2026, 12, 12};
    in.eventFilter = filter;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static const vc::Cell* CellOf(const vc::Frame& f, const char* iso) {
    for (const auto& c : f.cells) {
        if (dc::FormatIso(c.date) == iso) return &c;
    }
    return nullptr;
}

// 한 칸의 막대를 위에서 아래로 (lane 순서) 제목 목록으로
static std::vector<std::string> BarLabels(const vc::Cell* c) {
    std::vector<std::string> out;
    if (!c) return out;
    for (const auto& b : c->bars) out.push_back(W(b.label));
    return out;
}

static int IndexOfLabel(const std::vector<std::string>& list, const std::string& label) {
    for (size_t i = 0; i < list.size(); i++) {
        if (list[i] == label) return static_cast<int>(i);
    }
    return -1;
}

static std::string Join(const std::vector<std::string>& list) {
    std::string s;
    for (size_t i = 0; i < list.size(); i++) {
        if (i) s += " · ";
        s += list[i];
    }
    return s;
}

static std::vector<std::string> DayOrder(const vc::Frame& f) {
    std::vector<std::string> out;
    for (const auto& ev : f.dayEvents) out.push_back(ev.id);
    return out;
}

static std::string JoinIds(const std::vector<std::string>& list) {
    std::string s;
    for (size_t i = 0; i < list.size(); i++) {
        if (i) s += ",";
        s += list[i];
    }
    return s;
}

int main() {
    // ══════════════════════════════════════════════════════════════
    // ① 값 — 키·이름·해석
    // ══════════════════════════════════════════════════════════════
    {
        Check(dc::EventPriorityTop == 0 && dc::EventPriorityNormal == 1 &&
                  dc::EventPriorityBottom == 2,
              "우선순위 값 — 제일 위 0 · 기본 1 · 제일 아래 2");
        Check(dc::EventPriorityKey(dc::EventPriorityTop) == "top", "키 top");
        Check(dc::EventPriorityKey(dc::EventPriorityNormal) == "normal", "키 normal");
        Check(dc::EventPriorityKey(dc::EventPriorityBottom) == "bottom", "키 bottom");
        Check(dc::EventPriorityKey(99) == "normal", "모르는 값은 normal 로 적는다");
        Check(dc::EventPriorityKey(dc::EventPriorityBottomFixed) == "bottomFixed",
              "v1.0.30 — 하단고정 키");

        Check(dc::EventPriorityFromKey("top") == dc::EventPriorityTop, "읽기 top");
        Check(dc::EventPriorityFromKey("normal") == dc::EventPriorityNormal, "읽기 normal");
        Check(dc::EventPriorityFromKey("bottom") == dc::EventPriorityBottom, "읽기 bottom");
        Check(dc::EventPriorityFromKey("") == dc::EventPriorityNormal,
              "키가 없으면 기본 — 기존 문서 호환");
        Check(dc::EventPriorityFromKey("TOP") == dc::EventPriorityNormal,
              "알아보지 못하는 표기는 기본(대소문자)");
        Check(dc::EventPriorityFromKey("middle") == dc::EventPriorityNormal,
              "모르는 값은 기본");

        Check(dc::ValidEventPriority(0) && dc::ValidEventPriority(1) && dc::ValidEventPriority(2),
              "0·1·2 만 올바른 값");
        // v1.0.30 — 네 번째 값 `하단고정`(3)이 더해졌다. 그래서 3 은 이제 올바른 값이고,
        //   범위를 넘은 4 부터가 잘못된 값이다(이 검사의 뜻: 세 단계 밖의 값은 받지 않는다).
        Check(!dc::ValidEventPriority(-1) && !dc::ValidEventPriority(4) &&
                  !dc::ValidEventPriority(dc::EventPriorityKeep),
              "-1(그대로)·4 은 올바른 값이 아니다");

        Check(std::wstring(dc::EventPriorityLabel(dc::EventPriorityTop)) == L"제일 위",
              "이름 — 제일 위");
        Check(std::wstring(dc::EventPriorityLabel(dc::EventPriorityNormal)) == L"기본",
              "이름 — 기본");
        Check(std::wstring(dc::EventPriorityLabel(dc::EventPriorityBottom)) == L"제일 아래",
              "이름 — 제일 아래");
    }

    // ══════════════════════════════════════════════════════════════
    // ② 읽기 — 기존 문서(키 없음)는 모두 '기본'
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json legacy = DocNoPriorities();
        const std::vector<dc::EventCat> cats = dc::EventCatsAlive(legacy);
        Check(cats.size() == 4, "옛 문서 — 분류 네 개", std::to_string(cats.size()));
        bool allNormal = true;
        for (const auto& c : cats) {
            if (c.priority != dc::EventPriorityNormal) allNormal = false;
        }
        Check(allNormal, "옛 문서(priority 키 없음) — 모두 기본");
        Check(dc::EventCatPriorityOf(legacy, "anniversary") == dc::EventPriorityNormal,
              "옛 문서 — 기념일도 기본");
        Check(dc::EventCatPriorityOf(legacy, "없는분류") == dc::EventPriorityNormal,
              "문서에 없는 분류(지운 맞춤 분류의 옛 일정) — 기본");
        const dc::EventPriorityMap m = dc::EventPrioritiesOf(legacy);
        Check(m.rankOf("work") == dc::EventPriorityNormal && m.rankOf("없음") == dc::EventPriorityNormal,
              "우선순위 표 — 기본값");

        const dc::Json doc = DocWithPriorities();
        const std::vector<dc::EventCat> cats2 = dc::EventCatsAlive(doc);
        int top = 0, bottom = 0;
        for (const auto& c : cats2) {
            if (c.priority == dc::EventPriorityTop) top++;
            if (c.priority == dc::EventPriorityBottom) bottom++;
        }
        Check(top == 1 && bottom == 1, "문서에서 읽은 우선순위 — 제일 위 1 · 제일 아래 1",
              std::to_string(top) + "/" + std::to_string(bottom));
        Check(dc::EventCatPriorityOf(doc, "anniversary") == dc::EventPriorityTop,
              "기념일 = 제일 위");
        Check(dc::EventCatPriorityOf(doc, "site") == dc::EventPriorityBottom, "현장 = 제일 아래");
        Check(dc::EventCatPriorityOf(doc, "work") == dc::EventPriorityNormal, "업무 = 기본");
    }

    // ══════════════════════════════════════════════════════════════
    // ③ 저장 — priority 를 적고, 이름만 고쳐도 값이 살아남는다
    // ══════════════════════════════════════════════════════════════
    {
        dc::Json doc = DocNoPriorities();
        Check(dc::SetEventCategoryPriority(&doc, "work", dc::EventPriorityBottom,
                                           "2026-12-10T01:00:00.000Z"),
              "우선순위 설정 — 성공");
        Check(dc::EventCatPriorityOf(doc, "work") == dc::EventPriorityBottom, "설정값이 읽힌다");

        // 파일로 저장한 모양 그대로 — JSON 문자열에 priority 가 남는가
        const std::string text = doc.dump();
        bool ok = false;
        dc::Json again = dc::Json::Parse(text, &ok);
        Check(ok && dc::EventCatPriorityOf(again, "work") == dc::EventPriorityBottom,
              "저장(JSON) → 다시 읽기 — 값 유지");
        Check(text.find("\"priority\":\"bottom\"") != std::string::npos,
              "저장 문자열에 priority:bottom", text.substr(0, 200));
        // 키가 없던 분류도 기본값이 **적혀** 저장된다
        Check(text.find("\"priority\":\"normal\"") != std::string::npos,
              "기본값도 priority:normal 으로 적힌다");

        // 이름·색만 고치는 예전 호출이 우선순위를 지우지 않는다
        Check(dc::UpdateEventCategory(&doc, "work", "회사 업무", "amber",
                                      "2026-12-10T02:00:00.000Z", nullptr),
              "이름·색 고치기 — 성공");
        Check(dc::EventCatPriorityOf(doc, "work") == dc::EventPriorityBottom,
              "이름만 고쳐도 우선순위(제일 아래)가 그대로");
        Check(dc::EventCatNameOf(doc, "work") == "회사 업무", "이름은 바뀌었다");

        // updatedAt 이 갱신된다(다른 앱이 최신을 가릴 수 있게)
        std::string stamp;
        for (const auto& c : doc["eventCategories"].items()) {
            if (c["id"].asString() == "work") stamp = c["updatedAt"].asString();
        }
        Check(stamp == "2026-12-10T02:00:00.000Z", "updatedAt 갱신", stamp);
    }

    // ══════════════════════════════════════════════════════════════
    // ④ 추가·순서·삭제에서도 값이 유지된다
    // ══════════════════════════════════════════════════════════════
    {
        dc::Json doc = DocWithPriorities();
        Check(dc::AddEventCategory(&doc, "세무", "amber", "2026-12-10T03:00:00.000Z", nullptr),
              "분류 추가 — 성공");
        std::string newId;
        for (const auto& c : dc::EventCatsAlive(doc)) {
            if (c.name == "세무") newId = c.id;
        }
        Check(!newId.empty(), "새 분류 id");
        Check(dc::EventCatPriorityOf(doc, newId) == dc::EventPriorityNormal,
              "새 분류는 기본(제일 위·아래 아님)");

        // 순서 바꾸기 — 기본 세 분류는 못 바꾸고, 맞춤 분류끼리 바꿔도 우선순위가 따라온다
        Check(!dc::MoveEventCategory(&doc, "anniversary", -1, "2026-12-10T03:10:00.000Z"),
              "기본 분류는 순서를 바꿀 수 없다(회귀)");
        Check(dc::MoveEventCategory(&doc, newId, -1, "2026-12-10T03:11:00.000Z"),
              "맞춤 분류 순서 바꾸기 — 성공");
        Check(dc::EventCatPriorityOf(doc, "site") == dc::EventPriorityBottom &&
                  dc::EventCatPriorityOf(doc, "anniversary") == dc::EventPriorityTop,
              "순서를 바꿔도 우선순위는 그대로");

        // 삭제 — 남은 분류의 값이 살아 있다
        Check(dc::DeleteEventCategory(&doc, newId, "2026-12-10T03:20:00.000Z", nullptr),
              "맞춤 분류 삭제 — 성공");
        Check(dc::EventCatPriorityOf(doc, "site") == dc::EventPriorityBottom,
              "삭제 뒤에도 제일 아래 값 유지");

        // 잘못된 값은 거부하고 아무것도 바꾸지 않는다
        Check(!dc::SetEventCategoryPriority(&doc, "work", 7, "2026-12-10T03:30:00.000Z"),
              "잘못된 값(7)은 거부");
        Check(dc::EventCatPriorityOf(doc, "work") == dc::EventPriorityNormal, "거부된 뒤에도 기본값");
        Check(!dc::SetEventCategoryPriority(&doc, "없는분류", dc::EventPriorityTop,
                                            "2026-12-10T03:31:00.000Z"),
              "없는 분류는 거부");
        Check(!dc::SetEventCategoryPriority(nullptr, "work", dc::EventPriorityTop,
                                            "2026-12-10T03:32:00.000Z"),
              "문서가 없으면 거부");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑤ 다른 앱과 합치기 — 한쪽에만 있는 값을 살린다
    // ══════════════════════════════════════════════════════════════
    {
        // 이 PC 는 값이 있고(더 새로움), 서버에는 키가 없는 경우
        dc::Json local = dc::Json::Array();
        local.push(Cat("work", "업무", "blue", "top"));
        dc::Json remote = dc::Json::Array();
        dc::Json r = Cat("work", "업무", "blue", nullptr);
        r.set("updatedAt", dc::Json("2025-12-01T00:00:00.000Z"));   // 더 옛날 → 이 PC 것이 이긴다
        remote.push(r);
        dc::Json merged = dc::MergeEventCategories(local, remote);
        dc::Json doc = dc::Json::Object();
        doc.set("eventCategories", merged);
        Check(dc::EventCatPriorityOf(doc, "work") == dc::EventPriorityTop,
              "합치기 — 이 PC 의 제일 위가 남는다");

        // 반대: 서버(폰)가 더 새로우면서 priority 키가 없다 → 값이 사라지지 않는다
        dc::Json local2 = dc::Json::Array();
        dc::Json l2 = Cat("work", "업무", "blue", "top");
        l2.set("updatedAt", dc::Json("2025-12-01T00:00:00.000Z"));
        local2.push(l2);
        dc::Json remote2 = dc::Json::Array();
        dc::Json r2 = Cat("work", "회사", "blue", nullptr);
        r2.set("updatedAt", dc::Json("2026-12-10T00:00:00.000Z"));   // 더 새로움
        remote2.push(r2);
        dc::Json doc2 = dc::Json::Object();
        doc2.set("eventCategories", dc::MergeEventCategories(local2, remote2));
        Check(dc::EventCatNameOf(doc2, "work") == "회사", "합치기 — 새 쪽의 이름이 이긴다");
        Check(dc::EventCatPriorityOf(doc2, "work") == dc::EventPriorityTop,
              "합치기 — 키를 모르는 앱이 새로 써도 우선순위가 살아남는다");

        // 양쪽에 값이 있으면 더 새 쪽 값
        dc::Json local3 = dc::Json::Array();
        dc::Json l3 = Cat("work", "업무", "blue", "top");
        l3.set("updatedAt", dc::Json("2026-12-09T00:00:00.000Z"));
        local3.push(l3);
        dc::Json remote3 = dc::Json::Array();
        dc::Json r3 = Cat("work", "업무", "blue", "bottom");
        r3.set("updatedAt", dc::Json("2026-12-10T00:00:00.000Z"));
        remote3.push(r3);
        dc::Json doc3 = dc::Json::Object();
        doc3.set("eventCategories", dc::MergeEventCategories(local3, remote3));
        Check(dc::EventCatPriorityOf(doc3, "work") == dc::EventPriorityBottom,
              "합치기 — 더 새 쪽(서버)의 값이 이긴다");
    }

    // ══════════════════════════════════════════════════════════════
    // ⑥ 달력 날짜 칸 — 제일 위 → 기본 → 제일 아래 (겹칠 때 위아래 순서)
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = DocWithPriorities();
        vc::Frame f = Build(doc);
        const vc::Cell* cell = CellOf(f, "2026-12-12");
        Check(cell != nullptr, "12/12 칸이 있다");
        const std::vector<std::string> bars = BarLabels(cell);
        Check(bars.size() == 5, "12/12 칸 막대 다섯 개", Join(bars));
        Check(IndexOfLabel(bars, "기념일 종일") == 0, "제일 위 분류(기념일)가 맨 윗줄", Join(bars));
        const int iSite = IndexOfLabel(bars, "현장 종일");
        Check(iSite == static_cast<int>(bars.size()) - 1, "제일 아래 분류(현장)가 맨 아랫줄",
              Join(bars));
        const int iWork = IndexOfLabel(bars, "업무 종일");
        const int iPersonal = IndexOfLabel(bars, "개인 종일");
        const int iTimed = IndexOfLabel(bars, "개인 시간");
        Check(iWork > 0 && iWork < iSite, "업무(기본)는 기념일 아래·현장 위", std::to_string(iWork));
        Check(iPersonal > 0 && iPersonal < iSite, "개인(기본)은 기념일 아래·현장 위",
              std::to_string(iPersonal));
        Check(iTimed > 0 && iTimed < iSite, "개인의 시간 일정도 기념일 아래·현장 위",
              std::to_string(iTimed));
        // 기본끼리는 지난 판 규칙(제목) — '개인 종일' 이 '업무 종일' 보다 앞
        Check(iPersonal < iWork, "같은 우선순위 안에서는 지난 판 규칙 그대로(제목)", Join(bars));

        // 막대 높이(y)가 실제로 위에서 아래로 올라간다
        bool ascending = true;
        for (size_t i = 1; i < cell->bars.size(); i++) {
            if (cell->bars[i].rc.t <= cell->bars[i - 1].rc.t) ascending = false;
        }
        Check(ascending, "막대 y 좌표가 위에서 아래로 증가");

        // 한 주 안에서도 제일 위가 먼저 — 화요일에서 시작하는 기념일이 월요일부터 이어지는
        // 업무(여러 날)보다 위에 놓인다.
        const vc::Cell* c9 = CellOf(f, "2026-12-09");
        const std::vector<std::string> b9 = BarLabels(c9);
        Check(IndexOfLabel(b9, "기념일 당일") == 0, "12/9 — 늦게 시작해도 제일 위가 맨 위", Join(b9));
        Check(IndexOfLabel(b9, "주간 점검") > 0, "12/9 — 기본(여러 날)은 그 아래", Join(b9));
        const vc::Cell* c6 = CellOf(f, "2026-12-06");
        Check(IndexOfLabel(BarLabels(c6), "주간 점검") == 0,
              "12/6 — 앞 주에서만 이어지는 칸은 기본이 첫 줄", Join(BarLabels(c6)));
    }

    // ══════════════════════════════════════════════════════════════
    // ⑦ 그 날 목록 — 같은 순서
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = DocWithPriorities();
        const vc::Frame f = Build(doc);
        const std::string order = JoinIds(DayOrder(f));
        Check(f.dayEvents.size() == 5, "그 날 목록 다섯 건", order);
        Check(order == "e3,e2,e1,e5,e4", "목록 순서 — 기념일(제일 위) → 개인·업무(기본) → 현장(제일 아래)",
              order);
        // 기본끼리는 EventsOnDay 규칙(시작일 → 시각 → 분류 → 제목) 그대로 — 안정 정렬
        Check(f.dayEvents[0].kind == "anniversary", "목록 첫 줄이 제일 위 분류");
        Check(f.dayEvents.back().kind == "site", "목록 마지막이 제일 아래 분류");

        const std::vector<vc::Row> rows = f.rows;
        const std::vector<std::wstring> firstRowTitles = [&] {
            std::vector<std::wstring> t;
            for (const auto& r : rows) t.push_back(r.title);
            return t;
        }();
        Check(!firstRowTitles.empty() && firstRowTitles[0] == L"기념일 종일",
              "목록 첫 줄 제목이 기념일", W(firstRowTitles.empty() ? L"" : firstRowTitles[0]));
    }

    // ══════════════════════════════════════════════════════════════
    // ⑧ 호환 — priority 키가 없는 문서(v1.0.27)는 화면이 그대로
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json legacy = DocNoPriorities();
        const vc::Frame f = Build(legacy);
        const std::vector<std::string> bars = BarLabels(CellOf(f, "2026-12-12"));
        // 모두 기본 → 지난 판 규칙: 시작일 → 종일 먼저 → 끝일 → 시각 → 제목
        //   종일 넷(개인 종일 · 기념일 종일 · 업무 종일 · 현장 종일 — 제목 순) 다음 시간 일정
        Check(bars.size() == 5, "옛 문서 — 막대 다섯 개", Join(bars));
        Check(bars.back() == "개인 시간", "옛 문서 — 종일이 먼저, 시간 일정이 맨 아래", Join(bars));

        // 같은 문서에 priority:"normal" 을 **명시**해도 화면은 같아야 한다(값 준 것과 안 준 것)
        dc::Json explicitNormal = DocNoPriorities();
        for (auto& c : explicitNormal["eventCategories"].itemsMutable()) {
            if (c.isObject()) c.set("priority", dc::Json("normal"));
        }
        const vc::Frame f2 = Build(explicitNormal);
        Check(BarLabels(CellOf(f2, "2026-12-12")) == bars,
              "priority 키 없음 = priority:normal 명시 — 화면이 같다", Join(bars));

        // 목록도 같다
        Check(DayOrder(f) == DayOrder(f2), "옛 문서와 명시 기본 문서의 목록 순서가 같다",
              JoinIds(DayOrder(f)) + " vs " + JoinIds(DayOrder(f2)));
    }

    // ══════════════════════════════════════════════════════════════
    // ⑨ 회귀 — 칩·여러 분류 보기·기념일 목록이 우선순위와 함께 동작
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = DocWithPriorities();
        // 업무만 보기 — 기념일(제일 위)은 빠진다
        vc::Frame work = Build(doc, "work");
        const std::vector<std::string> wb = BarLabels(CellOf(work, "2026-12-12"));
        Check(IndexOfLabel(wb, "기념일 종일") < 0, "업무만 보기 — 기념일 막대가 없다", Join(wb));
        Check(IndexOfLabel(wb, "업무 종일") >= 0, "업무만 보기 — 업무 막대가 있다", Join(wb));
        Check(work.hiddenByFilter == 4, "업무만 보기 — 숨은 일정 4건(개인2·기념일·현장)",
              std::to_string(work.hiddenByFilter));

        // 두 분류 보기 — 기념일이 빠지면 제일 위는 기본이 된다
        vc::Frame two = Build(doc, "work,personal");
        const std::vector<std::string> tb = BarLabels(CellOf(two, "2026-12-12"));
        Check(IndexOfLabel(tb, "기념일 종일") < 0 && IndexOfLabel(tb, "현장 종일") < 0,
              "두 분류 보기 — 기념일·현장이 빠진다", Join(tb));

        // 기념일 하나만 — 다가오는 기념일 목록(우선순위와 무관하게 v1.0.23 그대로)
        vc::Frame anniv = Build(doc, "anniversary");
        Check(anniv.anniversaryList, "기념일 하나만 — 다가오는 기념일 목록(회귀)");

        // 칩 — 우선순위는 칩 순서·이름에 영향을 주지 않는다
        bool chipsOk = anniv.chips.size() >= 4;
        Check(chipsOk, "칩이 그대로 있다");
        bool namesOk = false;
        for (const auto& c : two.chips) {
            if (c.id == "anniversary" && W(c.name) == "기념일") namesOk = true;
        }
        Check(namesOk, "칩 이름 — 기념일(회귀)");

        // 좁은 창에서도 같은 순서
        vc::Frame narrow = Build(doc, "all", 380, 560);
        const std::vector<std::string> nb = BarLabels(CellOf(narrow, "2026-12-12"));
        const int nk = IndexOfLabel(nb, "기념일 종일");
        const int ns = IndexOfLabel(nb, "현장 종일");
        Check(nk >= 0 && (ns < 0 || nk < ns), "좁은 창 — 제일 위가 제일 아래보다 위", Join(nb));
    }

    // ══════════════════════════════════════════════════════════════
    // ⑩ 막대 높이·여백은 그대로 (v1.0.24~27 회귀)
    // ══════════════════════════════════════════════════════════════
    {
        const dc::Json doc = DocWithPriorities();
        vc::Frame f = Build(doc);
        Check(f.barH > 0 && f.barGap > 0, "막대 높이·간격이 계산된다",
              std::to_string(f.barH) + "/" + std::to_string(f.barGap));
        const vc::Cell* cell = CellOf(f, "2026-12-12");
        bool insideCell = true;
        for (const auto& b : cell->bars) {
            if (b.rc.t < cell->rc.t || b.rc.b > cell->rc.b) insideCell = false;
        }
        Check(insideCell, "막대가 칸 안에 들어 있다");
        // 우선순위를 바꿔도 막대 높이는 같다(칸 높이만 본다)
        dc::Json doc2 = doc;
        dc::SetEventCategoryPriority(&doc2, "work", dc::EventPriorityTop,
                                     "2026-12-10T04:00:00.000Z");
        vc::Frame f2 = Build(doc2);
        Check(f2.barH == f.barH, "우선순위를 바꿔도 막대 높이는 그대로");
    }

    std::printf("test_v128: %d 통과 / %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
