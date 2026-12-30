// v1.0.45 단위 테스트 — 반복 일정 삭제·수정 확장(exdates · BYDAY · UNTIL · COUNT · 특수 RRULE 보존)
//
//   김진현 님 피클 요청(단톡방 #3469 · #3471)
//     "일정어플에서 반복일정 변경이 안되나? 지금 바탕화면 달력도 그렇고 반복일정 삭제랑 등록이 쉽지 않네"
//     "일정수첩도 그렇고 일정어플도 다 같이 만들어줘"
//
//   확인하는 것
//     1. RRULE 확장 — BYDAY(여러 요일) · UNTIL(날짜/UTC 일시) · COUNT 파싱·생성·왕복
//     2. 회차 계산 — 월요일 시작 주(격주 포함) · COUNT 실제 회차 수(없는 날은 건너뜀) · UNTIL
//     3. 특수 구글 RRULE 판정(RruleIsSimpleEditable)과 원문 보존(ResolveEditedRrule)
//     4. localSeries 회차 id 로 삭제 → 머리+전 회차+tombstone (DeleteEventFromDoc · DeleteEventSeriesFromDoc)
//     5. 이 회차만 삭제 → exdates 기록 · 그 날 회차 제거 · tombstone · 회차 재생성 제외 · 되살리기
//     6. UpdateEventInDoc — rrule 이 바뀌면 localSeries 를 다시 만들고/정리(중복 없음) · meta.domains.events 갱신
//     7. exdates 보존 — 저장·동기화 병합(MergeEventListById · MergeEventsIntoRemote · AdoptRemoteEvents)·
//        내용 비교(EventsContentText)
//     8. 화면 표시 — exdates 로 뺀 날은 안 보이고, 머리+회차가 겹쳐 두 번 보이지 않는다(겹침/레이아웃)
//     9. 미리보기 1줄(RepeatSummaryKo · RepeatPreview)
//    10. 배선·버전 1.0.45 · 문서 · v1.0.44/43/42 회귀 없음
//
//   g++ -std=c++17 -O2 -o test_v1045 tests/test_v1045.cpp native/src/json.cpp native/src/core.cpp \
//       native/src/holidays.cpp native/src/terms.cpp native/src/lunar.cpp native/src/astro.cpp
#include <algorithm>
#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

#include "../native/src/memo_core.h"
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

static std::string Num(long long v) { return std::to_string(v); }

static std::string ReadSrc(const std::string& rel) {
    std::ifstream f(rel);
    std::stringstream ss;
    ss << f.rdbuf();
    return ss.str();
}

static dc::Json MakeDoc() {
    dc::Json doc = dc::Json::Object();
    doc.set("events", dc::Json::Array());
    doc.set("eventCategories", dc::Json::Array());
    doc.set("todos", dc::Json::Array());
    doc.set("memos", dc::Json::Array());
    dc::Json meta = dc::Json::Object();
    meta.set("createdAt", dc::Json("2026-12-20T00:00:00.000Z"));
    meta.set("updatedAt", dc::Json("2026-12-20T00:00:00.000Z"));
    dc::Json domains = dc::Json::Object();
    domains.set("events", dc::Json("2026-12-20T00:00:00.000Z"));
    domains.set("todos", dc::Json("2026-12-20T00:00:00.000Z"));
    domains.set("memos", dc::Json("2026-12-20T00:00:00.000Z"));
    meta.set("domains", domains);
    doc.set("meta", meta);
    return doc;
}

static dc::Json MakeEvent(const std::string& id, const std::string& title, const std::string& date,
                          const std::string& rrule, const std::string& time = "") {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endTime", dc::Json(""));
    e.set("endDate", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json("work"));
    e.set("memo", dc::Json(""));
    e.set("important", dc::Json(false));
    e.set("done", dc::Json(false));
    e.set("recurring", dc::Json(""));
    e.set("googleRecurringId", dc::Json(""));
    e.set("rrule", dc::Json(rrule));
    e.set("localSeries", dc::Json(false));
    e.set("createdAt", dc::Json("2026-12-20T00:00:00.000Z"));
    return e;
}

static dc::Json MakeChild(const std::string& id, const std::string& date, const std::string& masterId,
                          const std::string& title) {
    dc::Json c = MakeEvent(id, title, date, "");
    c.set("recurring", dc::Json(masterId));
    c.set("googleRecurringId", dc::Json(masterId));
    c.set("localSeries", dc::Json(true));
    return c;
}

static const dc::Json* EventById(const dc::Json& doc, const std::string& id) {
    return dc::FindEventById(doc, id);
}

static int CountChildren(const dc::Json& doc, const std::string& masterId) {
    int n = 0;
    for (const auto& e : doc["events"].items()) {
        if (e.isObject() && e["localSeries"].asBool() && e["recurring"].asString() == masterId) n++;
    }
    return n;
}

static std::vector<std::string> ChildDates(const dc::Json& doc, const std::string& masterId) {
    std::vector<std::string> out;
    for (const auto& e : doc["events"].items()) {
        if (e.isObject() && e["localSeries"].asBool() && e["recurring"].asString() == masterId) {
            out.push_back(e["date"].asString());
        }
    }
    std::sort(out.begin(), out.end());
    return out;
}

static bool HasTombstone(const dc::Json& doc, const std::string& id) {
    return dc::IsDeleted(doc, id);
}

static int CountViewsOn(const dc::Json& doc, dc::Date day, const std::string& title) {
    int n = 0;
    for (const auto& v : dc::EventsOnDay(doc, day)) {
        if (v.title == title) n++;
    }
    return n;
}

static vc::Frame BuildFrame(const dc::Json& doc, dc::Date today, dc::Date selected, int panelTab = 0,
                            bool showMemo = true) {
    vc::Frame f;
    vc::FrameInput in;
    in.w = 1200;
    in.h = 820;
    in.dpi = 96;
    in.fontScale = 100;
    in.today = today;
    in.selected = selected;
    in.showTodos = true;
    in.showMemo = showMemo;
    in.panelTab = panelTab;
    in.doc = &doc;
    vc::BuildFrame(&f, in);
    return f;
}

// ── 1) RRULE 확장 — 파싱·생성·왕복 ──────────────────────────
static void TestRruleParseBuild() {
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;BYDAY=MO,WE,FR");
        Check(r.active && r.freq == "WEEKLY", "BYDAY: 주간 규칙");
        Check(r.byday.size() == 3 && r.byday[0] == 1 && r.byday[1] == 3 && r.byday[2] == 5,
              "BYDAY: 월·수·금(1,3,5)", Num(static_cast<long long>(r.byday.size())));
    }
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,TH");
        Check(r.interval == 2 && r.byday.size() == 2 && r.byday[0] == 2 && r.byday[1] == 4,
              "격주 + BYDAY 두 요일");
    }
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=DAILY;UNTIL=20270131");
        Check(r.until == "2027-01-31", "UNTIL 날짜(YYYYMMDD)", r.until);
    }
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;BYDAY=MO;UNTIL=20270331T145959Z");
        Check(r.until == "2027-03-31", "UNTIL UTC 일시에서 날짜만 읽는다", r.until);
    }
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;BYDAY=MO,WE;COUNT=5");
        Check(r.count == 5, "COUNT=5", Num(r.count));
        const dc::Rrule bad = dc::ParseRrule("FREQ=DAILY;UNTIL=2027-99-99");
        Check(bad.until.empty(), "잘못된 UNTIL 날짜는 버린다");
    }

    // 반복 설정 → RRULE (웹 일정수첩과 같은 차례)
    dc::RepeatSettings s;
    s.mode = "daily";
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 1}) == "FREQ=DAILY", "생성: 매일");
    Check(dc::BuildRrule("daily", dc::Date{2026, 12, 1}) == "FREQ=DAILY", "기존 BuildRrule(매일) 그대로");

    s.mode = "weekly";
    s.byday = {3, 1, 1};   // 수·월(중복) — 시작 2026-12-01(화) → 화도 첫 회차라 포함
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 1}) == "FREQ=WEEKLY;BYDAY=MO,TU,WE",
          "생성: 매주 — 요일 정렬·중복 제거·시작 요일 포함",
          dc::BuildRruleFor(s, dc::Date{2026, 12, 1}));

    s.mode = "biweekly";
    s.byday = {1, 3};
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 7}) == "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE",
          "생성: 격주 월·수", dc::BuildRruleFor(s, dc::Date{2026, 12, 7}));

    // 시작 요일이 콤보 밖이면 반드시 넣는다
    s.mode = "weekly";
    s.byday = {1};
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 2}) == "FREQ=WEEKLY;BYDAY=MO,WE",
          "생성: 시작 날짜 요일(수)은 필수 포함", dc::BuildRruleFor(s, dc::Date{2026, 12, 2}));

    // 반복 끝 — 횟수 / 종료 날짜
    s.mode = "weekly";
    s.byday = {1, 3};
    s.endMode = "count";
    s.count = 10;
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 7}) == "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10",
          "생성: COUNT", dc::BuildRruleFor(s, dc::Date{2026, 12, 7}));
    s.endMode = "count";
    s.count = 250;
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 7}).find("COUNT=200") != std::string::npos,
          "생성: COUNT 상한 200");
    s.endMode = "until";
    s.until = "2027-03-31";
    const std::string rUntil = dc::BuildRruleFor(s, dc::Date{2026, 12, 7}, false);
    Check(rUntil == "FREQ=WEEKLY;BYDAY=MO,WE;UNTIL=20270331", "생성: UNTIL(종일=날짜)",
          rUntil);
    const std::string rUntilTimed = dc::BuildRruleFor(s, dc::Date{2026, 12, 7}, true);
    Check(rUntilTimed.find("UNTIL=20270331T") != std::string::npos &&
              rUntilTimed.back() == 'Z',
          "생성: UNTIL(시간 일정=UTC 일시)", rUntilTimed);
    Check(dc::ParseRrule(rUntilTimed).until == "2027-03-31", "UTC 일시 UNTIL 왕복 → 날짜");
    s.endMode = "never";

    s.mode = "monthly";
    s.byday.clear();
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 15}) == "FREQ=MONTHLY;BYMONTHDAY=15",
          "생성: 매월 BYMONTHDAY", dc::BuildRruleFor(s, dc::Date{2026, 12, 15}));
    s.mode = "yearly";
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 15}) == "FREQ=YEARLY", "생성: 매년");
    s.mode = "none";
    Check(dc::BuildRruleFor(s, dc::Date{2026, 12, 15}).empty(), "생성: 반복 없음은 빈 문자열");

    // 저장된 RRULE → 설정 왕복
    {
        dc::RepeatSettings p =
            dc::RepeatSettingsFromRrule("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=6", dc::Date{2026, 12, 7});
        Check(p.mode == "biweekly" && p.byday.size() == 2 && p.byday[0] == 1 && p.byday[1] == 3,
              "왕복: 격주 월·수");
        Check(p.endMode == "count" && p.count == 6, "왕복: COUNT");
        p = dc::RepeatSettingsFromRrule("FREQ=DAILY;UNTIL=20270115");
        Check(p.mode == "daily" && p.endMode == "until" && p.until == "2027-01-15", "왕복: UNTIL");
        p = dc::RepeatSettingsFromRrule("FREQ=WEEKLY", dc::Date{2026, 12, 7});
        Check(p.mode == "weekly" && p.byday.size() == 1 && p.byday[0] == 1 && p.endMode == "never",
              "왕복: BYDAY 없는 주간 → 시작 요일");
        p = dc::RepeatSettingsFromRrule("");
        Check(p.mode == "none" && p.endMode == "never", "왕복: 빈 RRULE → none");
    }
}

// ── 2) 회차 계산 — 월요일 시작 주 · COUNT · UNTIL ────────────
static void TestOccurrenceMath() {
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;BYDAY=MO,WE");
        const dc::Date start{2026, 12, 7};   // 월
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 7}), "주간: 시작일(월)");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 8}), "주간: 화요일 제외");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 9}), "주간: 같은 주 수요일");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 14}), "주간: 다음 주 월요일");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 16}), "주간: 다음 주 수요일");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 6}), "주간: 시작 전");
    }
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE");
        const dc::Date start{2026, 12, 7};
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 9}), "격주 월시작: 같은 주 수");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 14}), "격주 월시작: 한 주 뒤 월 없음");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 16}), "격주 월시작: 한 주 뒤 수 없음");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 21}), "격주 월시작: 2주 뒤 월");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 23}), "격주 월시작: 2주 뒤 수");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 28}), "격주 월시작: 3주 뒤 없음");
        Check(dc::RruleOccursOn(start, r, dc::Date{2027, 1, 4}), "격주 월시작: 해 넘어가도 이어짐");
    }
    {
        // 수요일 시작 + 월·수 → 월요일 시작 주 기준(월요일은 시작 전이라 빠진다)
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE");
        const dc::Date start{2026, 12, 9};   // 수
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 9}), "수시작 격주: 첫 수");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 14}), "수시작 격주: 다음 주 월 없음");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 21}), "수시작 격주: 2주 뒤 월");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 23}), "수시작 격주: 2주 뒤 수");
    }
    {
        // COUNT — 실제 회차 수(여러 요일 주간)
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;BYDAY=MO,WE;COUNT=4");
        const dc::Date start{2026, 12, 7};
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 7}), "COUNT 주간: 1회차(월)");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 9}), "COUNT 주간: 2회차(수)");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 14}), "COUNT 주간: 3회차(월)");
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 16}), "COUNT 주간: 4회차(수)");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 21}), "COUNT 주간: 5회차는 없다");
    }
    {
        // COUNT — 매월 31일(없는 달은 건너뛴다)
        const dc::Rrule r = dc::ParseRrule("FREQ=MONTHLY;COUNT=3");
        const dc::Date start{2027, 1, 31};
        Check(dc::RruleOccursOn(start, r, dc::Date{2027, 1, 31}), "COUNT 매월31: 1월 31일 = 1회차");
        Check(dc::RruleOccursOn(start, r, dc::Date{2027, 3, 31}), "COUNT 매월31: 3월 31일 = 2회차");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2027, 4, 30}), "COUNT 매월31: 4월 30일 없음");
        Check(dc::RruleOccursOn(start, r, dc::Date{2027, 5, 31}), "COUNT 매월31: 5월 31일 = 3회차");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2027, 7, 31}), "COUNT 매월31: 7월 31일은 4회차라 없음");
    }
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=DAILY;UNTIL=20261210");
        const dc::Date start{2026, 12, 1};
        Check(dc::RruleOccursOn(start, r, dc::Date{2026, 12, 10}), "UNTIL: 종료일 포함");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2026, 12, 11}), "UNTIL: 이후 제외");
    }
    {
        const dc::Rrule r = dc::ParseRrule("FREQ=WEEKLY;BYDAY=MO,WE;COUNT=4");
        const std::vector<dc::Date> dates =
            dc::RruleOccurrenceDates(dc::Date{2026, 12, 7}, r, dc::Date{2027, 1, 31}, 100);
        Check(dates.size() == 4, "회차 목록: COUNT 4개", Num(static_cast<long long>(dates.size())));
        if (dates.size() == 4) {
            Check(dc::FormatIso(dates[0]) == "2026-12-07" && dc::FormatIso(dates[1]) == "2026-12-09" &&
                      dc::FormatIso(dates[2]) == "2026-12-14" && dc::FormatIso(dates[3]) == "2026-12-16",
                  "회차 목록: 12/7 · 12/9 · 12/14 · 12/16");
        }
        const std::vector<dc::Date> capped =
            dc::RruleOccurrenceDates(dc::Date{2026, 12, 7}, r, dc::Date{2027, 1, 31}, 2);
        Check(capped.size() == 2, "회차 목록: 최대 개수 제한");
    }
    {
        // 매년 2/29 — 윤년에만
        const dc::Rrule r = dc::ParseRrule("FREQ=YEARLY;COUNT=2");
        const dc::Date start{2028, 2, 29};
        Check(dc::RruleOccursOn(start, r, dc::Date{2028, 2, 29}), "매년 윤년: 2028 = 1회차");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2029, 2, 28}), "매년 윤년: 2029 없음");
        Check(dc::RruleOccursOn(start, r, dc::Date{2032, 2, 29}), "매년 윤년: 2032 = 2회차");
        Check(!dc::RruleOccursOn(start, r, dc::Date{2036, 2, 29}), "매년 윤년: 2036 은 3회차라 없음");
    }
}

// ── 3) 특수 RRULE 판정 · 원문 보존 ──────────────────────────
static void TestSpecialRrule() {
    Check(dc::RruleIsSimpleEditable("", dc::Date{2026, 12, 15}), "판정: 빈 규칙은 단순");
    Check(dc::RruleIsSimpleEditable("FREQ=DAILY"), "판정: 매일");
    Check(dc::RruleIsSimpleEditable("FREQ=WEEKLY;BYDAY=MO,WE"), "판정: 주간 여러 요일");
    Check(dc::RruleIsSimpleEditable("FREQ=WEEKLY;INTERVAL=2;BYDAY=TU"), "판정: 격주");
    Check(dc::RruleIsSimpleEditable("FREQ=MONTHLY;BYMONTHDAY=15", dc::Date{2026, 12, 15}),
          "판정: 매월 BYMONTHDAY == 시작일");
    Check(dc::RruleIsSimpleEditable("FREQ=MONTHLY", dc::Date{2026, 12, 15}), "판정: 매월 BYMONTHDAY 없음");
    Check(dc::RruleIsSimpleEditable("FREQ=YEARLY"), "판정: 매년");
    Check(dc::RruleIsSimpleEditable("FREQ=DAILY;UNTIL=20261210"), "판정: UNTIL 날짜");
    Check(dc::RruleIsSimpleEditable("FREQ=DAILY;UNTIL=20261210T145959Z"), "판정: UNTIL UTC 일시");
    Check(dc::RruleIsSimpleEditable("FREQ=WEEKLY;BYDAY=MO;COUNT=5"), "판정: COUNT");

    Check(!dc::RruleIsSimpleEditable("FREQ=WEEKLY;BYDAY=MO,WE;WKST=SU"), "특수: WKST");
    Check(!dc::RruleIsSimpleEditable("FREQ=MONTHLY;BYDAY=1MO"), "특수: 매월 서수 요일(1MO)");
    Check(!dc::RruleIsSimpleEditable("FREQ=MONTHLY;BYMONTHDAY=15;BYSETPOS=1", dc::Date{2026, 12, 15}),
          "특수: BYSETPOS");
    Check(!dc::RruleIsSimpleEditable("FREQ=YEARLY;BYMONTH=3;BYDAY=2SU"), "특수: BYMONTH+BYDAY");
    Check(!dc::RruleIsSimpleEditable("FREQ=WEEKLY;INTERVAL=3;BYDAY=MO"), "특수: INTERVAL=3");
    Check(!dc::RruleIsSimpleEditable("FREQ=DAILY;INTERVAL=2"), "특수: 매일 INTERVAL=2");
    Check(!dc::RruleIsSimpleEditable("FREQ=DAILY;BYDAY=MO"), "특수: 매일에 BYDAY");
    Check(!dc::RruleIsSimpleEditable("FREQ=DAILY;UNTIL=20261210;COUNT=5"), "특수: UNTIL+COUNT 둘 다");
    Check(!dc::RruleIsSimpleEditable("FREQ=WEEKLY;BYDAY=1MO"), "특수: BYDAY 서수(1MO)");
    Check(!dc::RruleIsSimpleEditable("FREQ=MONTHLY;BYMONTHDAY=15", dc::Date{2026, 12, 20}),
          "특수: BYMONTHDAY 가 시작일과 다름");
    Check(!dc::RruleIsSimpleEditable("FREQ=HOURLY"), "특수: 모르는 FREQ");
    Check(!dc::RruleIsSimpleEditable("BYDAY=MO"), "특수: FREQ 없음");
    Check(!dc::RruleIsSimpleEditable("FREQ=WEEKLY;COUNT=1"), "특수: COUNT<2");
    Check(!dc::RruleIsSimpleEditable("FREQ=DAILY;UNTIL=2026-12-10"), "특수: 대쉬 UNTIL");

    // 원문 보존 규칙(ResolveEditedRrule)
    const std::string special = "FREQ=MONTHLY;BYDAY=1MO;BYSETPOS=1";
    dc::RepeatSettings rs;
    rs.mode = "monthly";
    {
        const std::string out = dc::ResolveEditedRrule(special, true, false, dc::Date{2026, 12, 7},
                                                       "2026-12-01", rs);
        Check(out == special, "특수 RRULE: 손대지 않으면 날짜가 바뀌어도 원문 그대로", out);
    }
    {
        const std::string out = dc::ResolveEditedRrule(special, true, true, dc::Date{2026, 12, 7},
                                                       "2026-12-01", rs);
        Check(out == "FREQ=MONTHLY;BYMONTHDAY=7", "특수 RRULE: 손대면 지금 설정으로 새로 만든다", out);
    }
    {
        const std::string simple = "FREQ=WEEKLY;BYDAY=TU";
        dc::RepeatSettings w;
        w.mode = "weekly";
        w.byday = {2};
        const std::string kept =
            dc::ResolveEditedRrule(simple, true, false, dc::Date{2026, 12, 1}, "2026-12-01", w);
        Check(kept == simple, "단순 RRULE: 그대로면 원문 유지", kept);
        const std::string rebuilt =
            dc::ResolveEditedRrule(simple, true, false, dc::Date{2026, 12, 2}, "2026-12-01", w);
        Check(rebuilt == "FREQ=WEEKLY;BYDAY=TU,WE",
              "단순 RRULE: 시작 날짜를 바꾸면 요일을 다시 맞춘다", rebuilt);
        const std::string touched =
            dc::ResolveEditedRrule(simple, true, true, dc::Date{2026, 12, 1}, "2026-12-01", w);
        Check(touched == "FREQ=WEEKLY;BYDAY=TU", "단순 RRULE: 손대면 새로 만든다", touched);
    }
    {
        dc::RepeatSettings none;
        Check(dc::ResolveEditedRrule("FREQ=DAILY", true, true, dc::Date{2026, 12, 1}, "2026-12-01", none)
                  .empty(),
              "반복 끄기 → 빈 RRULE");
        dc::RepeatSettings d;
        d.mode = "daily";
        Check(dc::ResolveEditedRrule("", false, false, dc::Date{2026, 12, 1}, "", d) == "FREQ=DAILY",
              "새 일정은 지금 설정으로 만든다");
    }
}

// ── 4) exdates 도우미 ───────────────────────────────────────
static void TestExdateHelpers() {
    dc::Json e = MakeEvent("h", "회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE");
    e.set("exdates", dc::Json::Array());
    e["exdates"].push(dc::Json("2026-12-16"));
    e["exdates"].push(dc::Json("2026-12-14"));
    e["exdates"].push(dc::Json("2026-12-14"));
    e["exdates"].push(dc::Json("not-a-date"));
    e["exdates"].push(dc::Json(20261214));
    const std::vector<std::string> ex = dc::ReadExdates(e);
    Check(ex.size() == 2, "exdates: 잘못된 값 제거·중복 제거", Num(static_cast<long long>(ex.size())));
    Check(ex.size() == 2 && ex[0] == "2026-12-14" && ex[1] == "2026-12-16", "exdates: 오름차순");
    Check(dc::IsExdate(e, "2026-12-14") && !dc::IsExdate(e, "2026-12-15"), "exdates: 그 날짜인지");

    dc::SetExdatesOnEvent(&e, {"2026-12-09", "bad", "2026-12-09"});
    Check(e.has("exdates") && e["exdates"].isArray() && e["exdates"].size() == 1 &&
              e["exdates"].at(0).asString() == "2026-12-09",
          "exdates: 저장은 YYYY-MM-DD 문자열 배열");
    dc::SetExdatesOnEvent(&e, {});
    Check(!e.has("exdates"), "exdates: 비면 키를 지운다");
    Check(dc::ReadExdates(e).empty(), "exdates: 키가 없으면 빈 목록");
}

// ── 5) localSeries 회차 id 삭제 → 시리즈 전체 삭제 ───────────
static void TestDeleteSeriesByChildId() {
    auto makeSeriesDoc = []() {
        dc::Json doc = MakeDoc();
        dc::Json head = MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10");
        doc["events"].push(head);
        doc["events"].push(MakeChild("c1", "2026-12-09", "h1", "주간 회의"));
        doc["events"].push(MakeChild("c2", "2026-12-14", "h1", "주간 회의"));
        doc["events"].push(MakeChild("c3", "2026-12-16", "h1", "주간 회의"));
        doc["events"].push(MakeEvent("other", "다른 일정", "2026-12-15", ""));
        return doc;
    };
    {
        dc::Json doc = makeSeriesDoc();
        const std::string now = "2026-12-30T01:00:00.000Z";
        Check(dc::DeleteEventFromDoc(&doc, "c2", now), "회차 id 삭제 성공");
        Check(!EventById(doc, "h1") && !EventById(doc, "c1") && !EventById(doc, "c2") && !EventById(doc, "c3"),
              "회차 id 로 지우면 머리와 모든 회차가 사라진다");
        Check(doc["events"].size() == 1 && EventById(doc, "other") != nullptr,
              "같은 시리즈가 아닌 일정은 남는다");
        Check(HasTombstone(doc, "h1") && HasTombstone(doc, "c1") && HasTombstone(doc, "c2") &&
                  HasTombstone(doc, "c3"),
              "머리·전 회차에 tombstone");
        Check(!HasTombstone(doc, "other"), "다른 일정에는 tombstone 없음");
        Check(dc::EventsStamp(doc) == now, "시리즈 삭제 시각이 meta.domains.events 에 들어간다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 14}, "주간 회의") == 0,
              "지운 회차가 다시 살아나지 않는다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 21}, "주간 회의") == 0,
              "머리도 없으니 다음 회차도 없다");
    }
    {
        dc::Json doc = makeSeriesDoc();
        const std::string now = "2026-12-30T02:00:00.000Z";
        Check(dc::DeleteEventSeriesFromDoc(&doc, "c1", now), "DeleteEventSeriesFromDoc(회차 id)");
        Check(!EventById(doc, "h1") && !EventById(doc, "c1") && !EventById(doc, "c2") &&
                  !EventById(doc, "c3"),
              "DeleteEventSeriesFromDoc — 머리와 회차 모두 삭제");
        Check(HasTombstone(doc, "h1") && HasTombstone(doc, "c3"), "DeleteEventSeriesFromDoc — tombstone");
        Check(dc::EventsStamp(doc) == now, "DeleteEventSeriesFromDoc — 스탬프 갱신");
    }
    {
        // 머리 id 로 지우는 기존 동작도 그대로 시리즈 전체 삭제
        dc::Json doc = makeSeriesDoc();
        Check(dc::DeleteEventFromDoc(&doc, "h1", "2026-12-30T03:00:00.000Z"), "머리 id 삭제");
        Check(!EventById(doc, "h1") && CountChildren(doc, "h1") == 0, "머리 id → 회차 함께 삭제");
        Check(doc["events"].size() == 1, "나머지 일정만 남는다");
    }
    {
        // 단일 일반 일정은 예전 그대로
        dc::Json doc = MakeDoc();
        doc["events"].push(MakeEvent("s1", "단일", "2026-12-15", ""));
        doc["events"].push(MakeEvent("s2", "단일2", "2026-12-16", ""));
        Check(dc::DeleteEventFromDoc(&doc, "s1", "2026-12-30T03:00:00.000Z"), "단일 일정 삭제");
        Check(!EventById(doc, "s1") && EventById(doc, "s2") != nullptr, "단일 삭제 — 다른 일정 유지");
        Check(HasTombstone(doc, "s1"), "단일 삭제 — tombstone");
    }
}

// ── 6) 이 회차만 삭제 — exdates 기록 · 회차 제거 · 재생성 제외 · 머리는 다음 회차로 ──
static void TestDeleteOccurrenceOnly() {
    const std::string now = "2026-12-30T04:00:00.000Z";

    // ① 회차(localSeries) 날짜를 뺀다
    {
        dc::Json doc = MakeDoc();
        doc["events"].push(MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10"));
        doc["events"].push(MakeChild("c1", "2026-12-09", "h1", "주간 회의"));
        doc["events"].push(MakeChild("c2", "2026-12-14", "h1", "주간 회의"));
        doc["events"].push(MakeChild("c3", "2026-12-16", "h1", "주간 회의"));

        Check(dc::DeleteEventOccurrenceFromDoc(&doc, "c2", "2026-12-14", now), "이 회차만 삭제(회차 id)");
        const dc::Json* head = EventById(doc, "h1");
        Check(head != nullptr, "머리는 남는다");
        const std::vector<std::string> ex = head ? dc::ReadExdates(*head) : std::vector<std::string>();
        Check(ex.size() == 1 && ex[0] == "2026-12-14", "머리의 exdates 에 그 날짜(YYYY-MM-DD)");
        Check(head && head->has("exdates") && (*head)["exdates"].isArray() &&
                  (*head)["exdates"].at(0).isString(),
              "exdates 는 문자열 배열");
        Check(head && (*head)["date"].asString() == "2026-12-07" &&
                  (*head)["rrule"].asString().find("COUNT=10") != std::string::npos,
              "회차 날을 빼면 머리 날짜·COUNT 는 그대로");
        Check(!EventById(doc, "c2") && EventById(doc, "c1") != nullptr && EventById(doc, "c3") != nullptr,
              "그 회차만 사라지고 다른 회차는 남는다");
        Check(HasTombstone(doc, "c2") && !HasTombstone(doc, "h1") && !HasTombstone(doc, "c1"),
              "지운 회차에만 tombstone");
        Check(dc::EventsStamp(doc) == now, "이 회차만 삭제 — 스탬프 갱신");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 14}, "주간 회의") == 0,
              "뺀 날은 화면에 다시 나오지 않는다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 16}, "주간 회의") == 1, "다른 회차는 그대로 보인다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 7}, "주간 회의") == 1, "첫 회차(머리)도 그대로 보인다");
        Check(CountChildren(doc, "h1") == 8, "다시 펼치면 COUNT 10 중 exdate 1개 제외 → 회차 8개",
              Num(CountChildren(doc, "h1")));

        // 회차를 다시 만들어도 뺀 날은 만들지 않는다
        const dc::Date horizon{2026, 12, 31};
        const int made = dc::RegenerateLocalSeries(&doc, "h1", now, &horizon, 50);
        Check(made == 6, "재생성(12/31 까지): 뺀 날 빼고 6개", Num(made));
        const std::vector<std::string> dates = ChildDates(doc, "h1");
        Check(std::find(dates.begin(), dates.end(), "2026-12-14") == dates.end(),
              "재생성: exdates 날짜는 만들지 않는다");
        Check(dates.size() == 6 && dates[0] == "2026-12-09" && dates[1] == "2026-12-16",
              "재생성: 날짜가 겹치지 않는다", Num(static_cast<long long>(dates.size())));

        // 머리 id(화면에 보이는 회차는 머리 id 를 쓴다)로 다른 회차를 뺀다
        Check(dc::DeleteEventOccurrenceFromDoc(&doc, "h1", "2026-12-09", now),
              "이 회차만 삭제(머리 id + 회차 날짜)");
        head = EventById(doc, "h1");
        const std::vector<std::string> ex2 = head ? dc::ReadExdates(*head) : std::vector<std::string>();
        Check(ex2.size() == 2 && ex2[0] == "2026-12-09" && ex2[1] == "2026-12-14",
              "exdates 가 오름차순으로 쌓인다");
        Check(!EventById(doc, "c1") && HasTombstone(doc, "c1"), "그 날짜의 저장 회차도 지우고 tombstone");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 9}, "주간 회의") == 0, "12/9 회차도 안 보인다");

        // exdates 를 통째로 비우면 원래대로 돌아온다
        Check(dc::SetEventExdatesInDoc(&doc, "h1", {}, now), "exdates 비우기");
        Check(!EventById(doc, "h1")->has("exdates"), "exdates 키가 사라진다");
        Check(CountChildren(doc, "h1") == 9, "exdates 를 비우면 COUNT 10 만큼 회차 9개가 다시 생긴다",
              Num(CountChildren(doc, "h1")));
        Check(CountViewsOn(doc, dc::Date{2026, 12, 14}, "주간 회의") == 1, "뺐던 회차가 다시 보인다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 7}, "주간 회의") == 1, "첫 회차도 다시 보인다");
    }

    // ② 머리(첫 회차) 날짜를 뺀다 — 웹 일정수첩 v1.48 과 같이 머리를 다음 회차로 옮기고 COUNT 를 줄인다
    {
        dc::Json doc = MakeDoc();
        doc["events"].push(MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10"));
        doc["events"].push(MakeChild("c1", "2026-12-09", "h1", "주간 회의"));
        doc["events"].push(MakeChild("c2", "2026-12-14", "h1", "주간 회의"));
        doc["events"].push(MakeChild("c3", "2026-12-16", "h1", "주간 회의"));

        Check(dc::DeleteEventOccurrenceFromDoc(&doc, "h1", "2026-12-07", now), "머리(첫 회차)만 삭제");
        const dc::Json* head = EventById(doc, "h1");
        Check(head != nullptr, "머리 일정이 남는다");
        Check(head && (*head)["date"].asString() == "2026-12-09", "머리가 다음 회차(12/9)로 옮겨진다",
              head ? (*head)["date"].asString() : "");
        Check(head && (*head)["rrule"].asString() == "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=9",
              "COUNT 10 → 9 로 준다(한 회차 빠짐)", head ? (*head)["rrule"].asString() : "");
        Check(head && !head->has("exdates"), "머리 날짜는 exdates 에 넣지 않는다(웹 호환)");
        Check(!EventById(doc, "c1") && HasTombstone(doc, "c1"),
              "옮겨진 날짜(12/9)의 전 회차는 지우고 tombstone");
        Check(EventById(doc, "c2") != nullptr && EventById(doc, "c3") != nullptr,
              "12/14 · 12/16 회차는 그대로 남는다");
        Check(CountChildren(doc, "h1") == 8, "COUNT 9 → 회차 8개", Num(CountChildren(doc, "h1")));
        Check(CountViewsOn(doc, dc::Date{2026, 12, 7}, "주간 회의") == 0, "뺀 첫 회차 날은 안 보인다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 9}, "주간 회의") == 1, "옮겨진 머리가 12/9 에 보인다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 14}, "주간 회의") == 1, "다음 회차도 그대로");
    }

    // ③ 머리만 빼고 남는 회차가 하나면 — 반복을 끝내 단일 일정이 된다
    {
        dc::Json doc = MakeDoc();
        doc["events"].push(MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=2"));
        doc["events"].push(MakeChild("c1", "2026-12-09", "h1", "주간 회의"));
        Check(dc::DeleteEventOccurrenceFromDoc(&doc, "h1", "2026-12-07", now), "머리만 빼고 하나 남음");
        const dc::Json* head = EventById(doc, "h1");
        Check(head && (*head)["date"].asString() == "2026-12-09", "남은 회차 날짜로 이동");
        Check(head && (*head)["rrule"].asString().empty(), "rrule 을 비운다");
        Check(head && !head->has("exdates"), "exdates 없음");
        Check(CountChildren(doc, "h1") == 0, "회차 0개");
        Check(doc["events"].size() == 1, "단일 일정만 남는다");
        Check(HasTombstone(doc, "c1"), "마지막 회차에 tombstone");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 9}, "주간 회의") == 1 &&
                  CountViewsOn(doc, dc::Date{2026, 12, 7}, "주간 회의") == 0,
              "12/9 단일 일정만 보인다");
    }

    // ④ 다음 회차가 이미 exdates 로 빠져 있으면 그 다음 회차로 건너뛴다
    {
        dc::Json doc = MakeDoc();
        dc::Json head = MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=5");
        dc::SetExdatesOnEvent(&head, {"2026-12-09", "2026-12-14"});
        doc["events"].push(head);
        doc["events"].push(MakeChild("c3", "2026-12-16", "h1", "주간 회의"));
        doc["events"].push(MakeChild("c4", "2026-12-21", "h1", "주간 회의"));
        Check(dc::DeleteEventOccurrenceFromDoc(&doc, "h1", "2026-12-07", now), "머리만 삭제(앞 회차 2개는 이미 빠짐)");
        const dc::Json* h = EventById(doc, "h1");
        Check(h && (*h)["date"].asString() == "2026-12-16", "빠진 날을 건너뛰어 12/16 으로");
        Check(h && (*h)["rrule"].asString() == "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=2",
              "COUNT 5 - 3 = 2", h ? (*h)["rrule"].asString() : "");
        Check(h && !h->has("exdates"), "옮긴 날보다 앞선 exdates 는 지운다");
        Check(CountChildren(doc, "h1") == 1 && ChildDates(doc, "h1")[0] == "2026-12-21",
              "남은 회차는 12/21 하나");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 7}, "주간 회의") == 0 &&
                  CountViewsOn(doc, dc::Date{2026, 12, 16}, "주간 회의") == 1,
              "12/7 없음 · 12/16 있음");
    }

    // ⑤ 남는 회차가 없으면 머리를 두고 exdates 에 남긴다(웹 head-empty)
    {
        dc::Json doc = MakeDoc();
        doc["events"].push(MakeEvent("h1", "매주 월", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO;UNTIL=20261207"));
        Check(dc::DeleteEventOccurrenceFromDoc(&doc, "h1", "2026-12-07", now), "남는 회차 없음");
        const dc::Json* h = EventById(doc, "h1");
        Check(h && (*h)["date"].asString() == "2026-12-07", "머리 날짜는 그대로");
        Check(h && dc::IsExdate(*h, "2026-12-07"), "exdates 에 그 날짜를 적는다");
    }

    // 단일 일정에는 이 회차만 삭제가 없다
    {
        dc::Json single = MakeDoc();
        single["events"].push(MakeEvent("s1", "단일", "2026-12-15", ""));
        Check(!dc::DeleteEventOccurrenceFromDoc(&single, "s1", "2026-12-15", now),
              "반복 아닌 일정은 이 회차만 삭제 불가");
        Check(EventById(single, "s1") != nullptr, "실패 시 일정이 그대로 남는다");
    }
}

// ── 7) UpdateEventInDoc — 회차 재생성/정리 · exdates 보존 ────
static void TestUpdateRegeneratesSeries() {
    dc::Json doc = MakeDoc();
    dc::EventInput in;
    in.title = "주간 회의";
    in.date = "2026-12-01";
    in.kind = "work";
    in.rrule = "FREQ=WEEKLY;BYDAY=TU;COUNT=6";
    std::string err;
    Check(dc::AddEventToDoc(&doc, in, "2026-12-20T00:00:00.000Z", &err), "반복 일정 추가");
    const std::string headId = doc["events"].at(0)["id"].asString();
    Check(dc::RegenerateLocalSeries(&doc, headId, "2026-12-20T00:00:00.000Z", nullptr, 50) == 5,
          "처음 REGEN — COUNT 6 → 회차 5개");
    Check(CountChildren(doc, headId) == 5, "회차 5개 있음");

    // rrule 을 바꾼다 — 요일 2개 · COUNT 5
    {
        dc::EventInput up = in;
        up.rrule = "FREQ=WEEKLY;BYDAY=TU,TH;COUNT=5";
        const std::string now = "2026-12-21T01:00:00.000Z";
        Check(dc::UpdateEventInDoc(&doc, headId, up, now, false, &err), "rrule 변경 저장");
        Check(dc::EventsStamp(doc) == now, "meta.domains.events 갱신");
        const std::vector<std::string> dates = ChildDates(doc, headId);
        Check(dates.size() == 4, "새 규칙: 회차 4개", Num(static_cast<long long>(dates.size())));
        Check(dates.size() == 4 && dates[0] == "2026-12-03" && dates[1] == "2026-12-08" &&
                  dates[2] == "2026-12-10" && dates[3] == "2026-12-15",
              "새 규칙: 화·목 회차 날짜");
        bool dup = false;
        for (size_t i = 1; i < dates.size(); i++) {
            if (dates[i] == dates[i - 1]) dup = true;
        }
        Check(!dup, "새 규칙: 날짜 중복 없음");
        bool allLocal = true;
        for (const auto& e : doc["events"].items()) {
            if (!e["localSeries"].asBool()) continue;
            if (e["recurring"].asString() != headId || e["googleRecurringId"].asString() != headId) allLocal = false;
        }
        Check(allLocal, "회차에 recurring·googleRecurringId 가 머리 id");
    }

    // 제목만 바꿈 — 회차 id 는 그대로, 내용만 따라온다
    std::vector<std::string> idsBefore;
    {
        for (const auto& e : doc["events"].items()) {
            if (e["localSeries"].asBool()) idsBefore.push_back(e["id"].asString());
        }
        dc::EventInput up = in;
        up.title = "주간 회의(개편)";
        up.rrule = "FREQ=WEEKLY;BYDAY=TU,TH;COUNT=5";
        Check(dc::UpdateEventInDoc(&doc, headId, up, "2026-12-22T01:00:00.000Z", false, &err), "제목 변경");
        std::vector<std::string> idsAfter;
        bool titleSynced = true;
        for (const auto& e : doc["events"].items()) {
            if (e["localSeries"].asBool()) {
                idsAfter.push_back(e["id"].asString());
                if (e["title"].asString() != "주간 회의(개편)") titleSynced = false;
            }
        }
        Check(!idsBefore.empty() && idsBefore == idsAfter, "제목만 바꿔도 회차 id 유지");
        Check(titleSynced, "회차 제목이 머리에 맞춰진다");
        Check(CountChildren(doc, headId) == 4, "회차 수 그대로");
    }

    // 규칙을 줄인다 — 빠진 회차는 tombstone 과 함께 사라진다
    {
        const std::string oldId = doc["events"].items().size() > 0 ? idsBefore.back() : std::string();
        dc::EventInput up = in;
        up.title = "주간 회의(개편)";
        up.rrule = "FREQ=WEEKLY;BYDAY=TU,TH;UNTIL=20261208";
        Check(dc::UpdateEventInDoc(&doc, headId, up, "2026-12-23T01:00:00.000Z", false, &err), "UNTIL 로 줄이기");
        const std::vector<std::string> dates = ChildDates(doc, headId);
        Check(dates.size() == 2 && dates[0] == "2026-12-03" && dates[1] == "2026-12-08",
              "UNTIL: 12/3 · 12/8 회차만", Num(static_cast<long long>(dates.size())));
        Check(!oldId.empty() && HasTombstone(doc, oldId), "빠진 회차에 tombstone");
    }

    // exdates 를 넣고 제목을 고쳐도 exdates 가 살아 있고 그 날 회차는 안 생긴다
    {
        dc::Json* head = nullptr;
        for (auto& e : doc["events"].itemsMutable()) {
            if (e["id"].asString() == headId) head = &e;
        }
        dc::SetExdatesOnEvent(head, {"2026-12-08"});
        dc::EventInput up = in;
        up.title = "주간 회의(최종)";
        up.rrule = "FREQ=WEEKLY;BYDAY=TU,TH;COUNT=6";
        Check(dc::UpdateEventInDoc(&doc, headId, up, "2026-12-24T01:00:00.000Z", false, &err), "exdates 있는 머리 수정");
        const dc::Json* h = EventById(doc, headId);
        Check(h && h->has("exdates") && (*h)["exdates"].size() == 1 &&
                  (*h)["exdates"].at(0).asString() == "2026-12-08",
              "수정해도 exdates 가 보존된다");
        const std::vector<std::string> dates = ChildDates(doc, headId);
        Check(std::find(dates.begin(), dates.end(), "2026-12-08") == dates.end(),
              "exdates 날짜 회차는 만들지 않는다");
        Check(dates.size() == 4, "COUNT 6 중 exdate 1개 제외 → 회차 4개",
              Num(static_cast<long long>(dates.size())));
        Check(CountViewsOn(doc, dc::Date{2026, 12, 8}, "주간 회의(최종)") == 0, "exdates 날은 화면에 없다");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 10}, "주간 회의(최종)") == 1, "exdates 아닌 날은 보인다");
    }

    // 반복 끄기 — 회차 제거 + tombstone + exdates 정리
    {
        std::vector<std::string> childIds;
        for (const auto& e : doc["events"].items()) {
            if (e["localSeries"].asBool()) childIds.push_back(e["id"].asString());
        }
        dc::EventInput off = in;
        off.title = "주간 회의(최종)";
        off.rrule = "";
        Check(dc::UpdateEventInDoc(&doc, headId, off, "2026-12-25T01:00:00.000Z", false, &err), "반복 끄기");
        Check(CountChildren(doc, headId) == 0, "반복 끄면 회차 0개");
        bool tombAll = !childIds.empty();
        for (const auto& id : childIds) {
            if (!HasTombstone(doc, id)) tombAll = false;
        }
        Check(tombAll, "지운 회차에 tombstone");
        const dc::Json* h = EventById(doc, headId);
        Check(h && h->has("rrule") && (*h)["rrule"].asString().empty(), "머리 rrule 이 빈다");
        Check(h && !h->has("exdates"), "반복을 끄면 exdates 도 지운다");
        Check(doc["events"].size() == 1, "머리만 남는다", Num(static_cast<long long>(doc["events"].size())));
    }
}

// ── 8) exdates 보존 — 동기화 병합·내용 비교 ─────────────────
static void TestExdatesSyncPreserved() {
    dc::Json local = MakeDoc();
    dc::Json head = MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10");
    dc::SetExdatesOnEvent(&head, {"2026-12-14"});
    local["events"].push(head);
    local["events"].push(MakeChild("c1", "2026-12-09", "h1", "주간 회의"));

    dc::Json remote = local;
    remote["events"].push(MakeEvent("r_only", "폰에서 만든 일정", "2026-12-20", ""));

    // 이 PC 가 최신 — 이 PC 머리(exdates 포함)가 이긴다
    dc::EventMergeStat stat;
    dc::EventMergeOptions opt;
    opt.localNewer = true;
    dc::Json merged = dc::MergeEventListById(local["events"], remote["events"], dc::Json::Array(), &stat, opt);
    const dc::Json* mh = nullptr;
    bool hasRemoteOnly = false;
    for (const auto& e : merged.items()) {
        if (e["id"].asString() == "h1") mh = &e;
        if (e["id"].asString() == "r_only") hasRemoteOnly = true;
    }
    Check(mh && mh->has("exdates") && (*mh)["exdates"].size() == 1 &&
              (*mh)["exdates"].at(0).asString() == "2026-12-14",
          "병합(이 PC 최신): exdates 보존");
    Check(hasRemoteOnly, "병합: 서버에만 있는 일정도 살린다");

    // 서버가 최신이어도 이 PC 에서 고친 id 면 이 PC 것(exdates 포함)이 이긴다
    dc::EventMergeOptions opt2;
    opt2.localNewer = false;
    std::vector<std::string> changed{"h1"};
    opt2.changedIds = &changed;
    dc::Json merged2 = dc::MergeEventListById(local["events"], remote["events"], dc::Json::Array(), nullptr, opt2);
    const dc::Json* mh2 = nullptr;
    for (const auto& e : merged2.items()) {
        if (e["id"].asString() == "h1") mh2 = &e;
    }
    Check(mh2 && mh2->has("exdates") && (*mh2)["exdates"].at(0).asString() == "2026-12-14",
          "병합(고친 id): exdates 보존");

    // 올리기 문서에 exdates 가 그대로 실린다
    dc::Json up = dc::MergeEventsIntoRemote(remote, local, "2026-12-30T05:00:00.000Z");
    bool upHasEx = false;
    for (const auto& e : up["events"].items()) {
        if (e["id"].asString() == "h1") upHasEx = e.has("exdates") && e["exdates"].size() == 1 &&
                                                e["exdates"].at(0).asString() == "2026-12-14";
    }
    Check(upHasEx, "MergeEventsIntoRemote: exdates 보존");

    // 서버에서 받아도 exdates 가 남는다
    dc::Json adopted = MakeDoc();
    dc::AdoptRemoteEvents(&adopted, remote);
    bool adoptedHasEx = false;
    for (const auto& e : adopted["events"].items()) {
        if (e["id"].asString() == "h1") adoptedHasEx = e.has("exdates") && e["exdates"].size() == 1;
    }
    Check(adoptedHasEx, "AdoptRemoteEvents: exdates 보존");

    // 내용 비교가 exdates 차이를 알아챈다
    dc::Json a = MakeDoc();
    a["events"].push(MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10"));
    dc::Json b = a;
    dc::Json bh = MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10");
    dc::SetExdatesOnEvent(&bh, {"2026-12-14"});
    b["events"] = dc::Json::Array();
    b["events"].push(bh);
    Check(!dc::SameEventsContent(a, b), "EventsContentText: exdates 가 다르면 내용이 다르다");
    dc::Json c = a;
    Check(dc::SameEventsContent(a, c), "EventsContentText: 같으면 같다");
}

// ── 9) 화면 표시 — exdates · 겹침 없음 · 레이아웃 ────────────
static void TestViewsAndLayout() {
    dc::Json doc = MakeDoc();
    dc::Json head = MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10");
    doc["events"].push(head);
    const dc::Date horizon{2027, 1, 31};
    Check(dc::RegenerateLocalSeries(&doc, "h1", "2026-12-20T00:00:00.000Z", &horizon, 50) == 9,
          "화면 테스트 준비: 회차 9개");

    // 머리+회차가 겹쳐 두 번 보이지 않는다
    {
        int total = 0;
        bool dupDate = false;
        std::vector<std::string> seen;
        for (int d = 7; d <= 20; d++) {
            const dc::Date day{2026, 12, d};
            for (const auto& v : dc::EventsOnDay(doc, day)) {
                if (v.title != "주간 회의") continue;
                total++;
                if (std::find(seen.begin(), seen.end(), v.startKey) != seen.end()) dupDate = true;
                seen.push_back(v.startKey);
            }
        }
        Check(total == 4 && !dupDate, "12/7~12/20 겹침 없이 4회차만 보인다", Num(total));
        Check(CountViewsOn(doc, dc::Date{2026, 12, 7}, "주간 회의") == 1, "첫 회차 한 번만");
        Check(CountViewsOn(doc, dc::Date{2026, 12, 9}, "주간 회의") == 1, "회차 한 번만");
    }

    // 이 회차만 빼면 그 날만 사라진다
    dc::DeleteEventOccurrenceFromDoc(&doc, "h1", "2026-12-14", "2026-12-20T01:00:00.000Z");
    Check(CountViewsOn(doc, dc::Date{2026, 12, 14}, "주간 회의") == 0, "뺀 날은 화면에서 사라진다");
    Check(CountViewsOn(doc, dc::Date{2026, 12, 16}, "주간 회의") == 1, "그 옆 회차는 그대로");

    // 머리에 exdates 만 있고 저장 회차가 남아 있어도 그 날은 안 그린다(방어)
    {
        dc::Json d2 = MakeDoc();
        dc::Json h2 = MakeEvent("h2", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10");
        dc::SetExdatesOnEvent(&h2, {"2026-12-09"});
        d2["events"].push(h2);
        d2["events"].push(MakeChild("c9", "2026-12-09", "h2", "주간 회의"));
        Check(CountViewsOn(d2, dc::Date{2026, 12, 9}, "주간 회의") == 0,
              "exdates 날의 저장 회차는 그리지 않는다");
        Check(CountViewsOn(d2, dc::Date{2026, 12, 7}, "주간 회의") == 1, "머리 회차는 그대로");
    }

    // 웹 일정수첩 v1.48 호환 — 머리 날짜가 exdates 에 있어도 머리는 그 날 보인다(머리만 빼기는 머리를 옮긴다)
    {
        dc::Json d3 = MakeDoc();
        dc::Json h3 = MakeEvent("h3", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10");
        dc::SetExdatesOnEvent(&h3, {"2026-12-07"});
        d3["events"].push(h3);
        Check(CountViewsOn(d3, dc::Date{2026, 12, 7}, "주간 회의") == 1,
              "머리 날짜가 exdates 에 있어도 머리는 보인다(웹 호환)");
    }

    // 격자·목록 레이아웃 — 뺀 날은 목록에 줄이 없고, 있는 날은 줄이 하나
    {
        vc::Frame fNo = BuildFrame(doc, dc::Date{2026, 12, 30}, dc::Date{2026, 12, 14});
        bool hasRowNo = false;
        for (const auto& r : fNo.rows) {
            if (r.title == L"주간 회의") hasRowNo = true;
        }
        Check(!hasRowNo, "목록: 뺀 날엔 줄이 없다");
        vc::Frame fYes = BuildFrame(doc, dc::Date{2026, 12, 30}, dc::Date{2026, 12, 16});
        int rowsYes = 0;
        for (const auto& r : fYes.rows) {
            if (r.title == L"주간 회의") rowsYes++;
        }
        Check(rowsYes == 1, "목록: 있는 날엔 줄이 하나", Num(rowsYes));
        // 칸 막대도 겹치지 않는다
        int barsOn16 = 0;
        for (const auto& c : fYes.cells) {
            if (c.date == dc::Date{2026, 12, 16}) {
                for (const auto& b : c.bars) {
                    if (b.label == L"주간 회의") barsOn16++;
                }
            }
        }
        Check(barsOn16 == 1, "격자 막대: 12/16 에 하나", Num(barsOn16));
    }
}

// ── 10) 미리보기 1줄 ───────────────────────────────────────
static void TestPreviewLine() {
    dc::RepeatSettings s;
    s.mode = "weekly";
    s.byday = {1, 3};
    const dc::Date mon{2026, 12, 7};
    Check(dc::RepeatSummaryKo(s, mon) == "매주 월·수 · 계속 반복", "요약: 매주 월·수 · 계속 반복",
          dc::RepeatSummaryKo(s, mon));

    s.mode = "biweekly";
    s.endMode = "count";
    s.count = 10;
    Check(dc::RepeatSummaryKo(s, mon) == "격주 월·수 · 총 10회", "요약: 격주 월·수 · 총 10회",
          dc::RepeatSummaryKo(s, mon));

    s.mode = "weekly";
    s.endMode = "until";
    s.until = "2027-03-31";
    Check(dc::RepeatSummaryKo(s, mon) == "매주 월·수 · 2027-03-31까지", "요약: 종료 날짜까지",
          dc::RepeatSummaryKo(s, mon));

    s.mode = "monthly";
    s.byday.clear();
    s.endMode = "never";
    Check(dc::RepeatSummaryKo(s, dc::Date{2026, 12, 15}) == "매월 15일 · 계속 반복", "요약: 매월 15일");
    s.mode = "yearly";
    Check(dc::RepeatSummaryKo(s, dc::Date{2026, 2, 7}) == "매년 2월 7일 · 계속 반복", "요약: 매년 2월 7일");
    s.mode = "daily";
    Check(dc::RepeatSummaryKo(s, mon) == "매일 · 계속 반복", "요약: 매일");
    s.mode = "none";
    Check(dc::RepeatSummaryKo(s, mon) == "반복 안 함", "요약: 반복 안 함");

    s.mode = "weekly";
    s.byday = {1, 3};
    s.endMode = "count";
    s.count = 3;
    {
        const std::string p = dc::RepeatPreview(s, mon);
        Check(p == "매주 월·수 · 총 3회 — 12/7(월), 12/9(수), 12/14(월)",
              "미리보기: 횟수 3 — 회차 3개까지", p);
    }
    s.endMode = "never";
    {
        const std::string p = dc::RepeatPreview(s, mon);
        Check(p.find("매주 월·수 · 계속 반복 — 12/7(월), 12/9(수), 12/14(월) …") == 0,
              "미리보기: 계속 반복은 … 로 이어짐", p);
    }
    s.endMode = "until";
    s.until = "2026-12-01";
    {
        const std::string p = dc::RepeatPreview(s, mon);
        Check(p.find("회차 없음") != std::string::npos, "미리보기: 종료 날짜가 시작 전이면 회차 없음", p);
    }
    {
        dc::RepeatSettings none;
        Check(dc::RepeatPreview(none, mon) == "반복 안 함", "미리보기: 반복 안 함");
        const std::string invalid = dc::RepeatPreview(s, dc::Date{});
        Check(!invalid.empty(), "미리보기: 시작 날짜가 없어도 줄은 나온다");
    }
}

// ── 11) 배선 · 버전 · 문서 ─────────────────────────────────
static void TestWiring() {
    const std::string apph = ReadSrc("native/src/app.h");
    const std::string rc = ReadSrc("native/app.rc");
    const std::string sync = ReadSrc("native/src/sync_core.h");
    const std::string dialogs = ReadSrc("native/src/dialogs.cpp");
    const std::string nativeview = ReadSrc("native/src/native_view.cpp");
    const std::string readme = ReadSrc("README.md");
    const std::string notes = ReadSrc("변경사항-v1.0.45.md");

    Check(apph.find("#define DC_APP_VERSION L\"1.0.45\"") != std::string::npos, "app.h 버전 1.0.45");
    Check(apph.find("DialogDeleteRepeatChoice") != std::string::npos, "app.h 에 삭제 범위 대화상자 선언");
    Check(rc.find("1,0,45,0") != std::string::npos && rc.find("1.0.45.0") != std::string::npos,
          "app.rc 버전 1.0.45.0");
    Check(rc.find("1,0,44,0") == std::string::npos && rc.find("1.0.44.0") == std::string::npos,
          "app.rc 에 예전 버전이 남지 않았다");

    Check(sync.find("ReadExdates") != std::string::npos && sync.find("IsExdate") != std::string::npos,
          "sync_core 에 exdates 도우미");
    Check(sync.find("DeleteEventOccurrenceFromDoc") != std::string::npos &&
              sync.find("DeleteEventSeriesFromDoc") != std::string::npos,
          "sync_core 에 회차·시리즈 삭제 함수");
    Check(sync.find("SetEventExdatesInDoc") != std::string::npos, "sync_core 에 exdates 설정 함수");
    Check(sync.find("RegenerateLocalSeries") != std::string::npos, "sync_core 에 회차 재생성 함수");
    Check(sync.find("RruleIsSimpleEditable") != std::string::npos &&
              sync.find("ResolveEditedRrule") != std::string::npos,
          "sync_core 에 특수 RRULE 판정·원문 보존 함수");
    Check(sync.find("BuildRruleFor") != std::string::npos && sync.find("RepeatPreview") != std::string::npos,
          "sync_core 에 반복 설정 생성·미리보기");
    Check(sync.find("WeekStartMonday") != std::string::npos, "sync_core 에 월요일 시작 주 계산");

    // 수정 창 UI — 반복 확장 컨트롤
    Check(dialogs.find("ID_ADD_REPEAT_END") != std::string::npos &&
              dialogs.find("ID_ADD_REPEAT_UNTIL") != std::string::npos &&
              dialogs.find("ID_ADD_REPEAT_UNTIL_CAL") != std::string::npos &&
              dialogs.find("ID_ADD_REPEAT_COUNT") != std::string::npos,
          "dialogs: 반복 끝 컨트롤(종료 날짜·횟수)");
    Check(dialogs.find("ID_ADD_DAY_BASE") != std::string::npos &&
              dialogs.find("ToggleChip(hwnd, ID_ADD_DAY_BASE + i") != std::string::npos,
          "dialogs: 요일 토글 7개");
    Check(dialogs.find("AddRefreshRepeat") != std::string::npos &&
              dialogs.find("dc::RepeatPreview") != std::string::npos &&
              dialogs.find("st.preview") != std::string::npos,
          "dialogs: 미리보기 1줄");
    Check(dialogs.find("yRepeatDays") != std::string::npos && dialogs.find("yRepeatEnd") != std::string::npos &&
              dialogs.find("yPreview") != std::string::npos,
          "dialogs: 반복 확장 줄 배치");
    Check(dialogs.find("CBN_SELCHANGE") != std::string::npos && dialogs.find("EN_CHANGE") != std::string::npos,
          "dialogs: 반복 칸 변경(콤보·입력) 반영");
    Check(dialogs.find("시작 날짜 요일은 첫 회차") != std::string::npos, "dialogs: 시작 요일 필수 포함 주석");
    Check(dialogs.find("dc::ResolveEditedRrule") != std::string::npos &&
              dialogs.find("dc::RruleIsSimpleEditable") != std::string::npos,
          "dialogs: 특수 RRULE 원문 보존에 RruleIsSimpleEditable·ResolveEditedRrule");

    // 삭제 3갈래 — 이 회차만 / 전체 시리즈 / 취소, 단일 일정은 예/아니오 그대로
    Check(dialogs.find("DeleteScopeDialogImpl") != std::string::npos &&
              dialogs.find("이 회차만 삭제") != std::string::npos &&
              dialogs.find("전체 반복 삭제") != std::string::npos &&
              dialogs.find("이 일정을 삭제할까요?") != std::string::npos,
          "dialogs: 삭제 범위 대화상자 + 단일 일정 예/아니오 유지");
    Check(dialogs.find("dc::DeleteEventOccurrenceFromDoc(&g_app.doc, g_add->editId") != std::string::npos &&
              dialogs.find("dc::DeleteEventSeriesFromDoc(&g_app.doc, g_add->editId") != std::string::npos,
          "dialogs: 삭제 버튼이 회차/시리즈 함수를 부른다");

    const size_t delCase = nativeview.find("case NA_DELETE:");
    Check(delCase != std::string::npos, "native_view: NA_DELETE");
    if (delCase != std::string::npos) {
        const size_t next = nativeview.find("case NA_", delCase + 10);
        const std::string block = nativeview.substr(delCase, next == std::string::npos ? 2500 : next - delCase);
        Check(block.find("DialogDeleteRepeatChoice") != std::string::npos,
              "native_view NA_DELETE: 범위 고르기");
        Check(block.find("DeleteEventOccurrenceFromDoc") != std::string::npos &&
                  block.find("DeleteEventSeriesFromDoc") != std::string::npos,
              "native_view NA_DELETE: 회차/시리즈 삭제 배선");
        Check(block.find("ev.startKey") != std::string::npos, "native_view NA_DELETE: 회차 날짜는 목록 뷰에서");
    }

    Check(readme.find("v1.0.45") != std::string::npos, "README v1.0.45");
    Check(notes.find("1.0.45") != std::string::npos && notes.find("exdates") != std::string::npos,
          "변경사항-v1.0.45.md 작성");
}

// ── 12) v1.0.44 · v1.0.43 · v1.0.42 회귀 없음 ───────────────
static void TestRegression() {
    // v1.0.44 — 이전달/다음달 칸 클릭 이동
    {
        const dc::Date today{2026, 12, 30};
        const vc::DayClickResult r = vc::DayCellClick(today, 0, dc::Date{2027, 1, 1});
        Check(r.valid && r.switchedMonth && r.monthShift == 1, "v1.0.44: 다음달 칸 클릭 이동");
        vc::Frame f;
        vc::FrameInput in;
        in.w = 1200;
        in.h = 820;
        in.dpi = 96;
        in.fontScale = 100;
        in.today = today;
        in.selected = today;
        in.showTodos = true;
        in.showMemo = true;
        in.panelTab = 0;
        in.doc = nullptr;
        vc::BuildFrame(&f, in);
        Check(!f.cells.empty(), "v1.0.44: 달력 격자 그대로");
    }
    // v1.0.43 — 목록 완료 체크(회차 id → 머리 done)
    {
        dc::Json doc = MakeDoc();
        doc["events"].push(MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10"));
        doc["events"].push(MakeChild("c1", "2026-12-09", "h1", "주간 회의"));
        const std::string now = "2026-12-30T06:00:00.000Z";
        bool done = false;
        Check(dc::ToggleEventDoneInDoc(&doc, "c1", now, &done), "v1.0.43: 회차 id 로 완료 토글");
        Check(done && EventById(doc, "h1") && (*EventById(doc, "h1"))["done"].asBool(),
              "v1.0.43: 머리 done 이 바뀐다");
        Check(dc::EventsStamp(doc) == now, "v1.0.43: 토글도 스탬프 갱신");
    }
    // v1.0.42 — 메모 추가·메모 탭
    {
        dc::Json doc = MakeDoc();
        std::string err;
        dc::MemoInput mi;
        mi.title = "메모";
        mi.body = "본문";
        dc::AddMemoToDoc(&doc, mi, "2026-12-30T06:10:00.000Z", &err);
        dc::TodoInput ti;
        ti.text = "할 일";
        ti.kind = "work";
        dc::AddTodoToDoc(&doc, ti, "2026-12-30T06:10:00.000Z", &err);
        const vc::Frame todo = BuildFrame(doc, dc::Date{2026, 12, 30}, dc::Date{2026, 12, 30}, 0);
        Check(todo.todoShown && !todo.todoRows.empty(), "v1.0.42: 할 일 탭 그대로");
        const vc::Frame memo = BuildFrame(doc, dc::Date{2026, 12, 30}, dc::Date{2026, 12, 30}, 1);
        Check(memo.panelTabMemo && !memo.memoRows.empty(), "v1.0.42: 메모 탭 그대로");
    }
    // v1.0.17 — 반복 회차 id 로 수정해도 머리가 바뀐다
    {
        dc::Json doc = MakeDoc();
        doc["events"].push(MakeEvent("h1", "주간 회의", "2026-12-07", "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10"));
        doc["events"].push(MakeChild("c1", "2026-12-09", "h1", "주간 회의"));
        dc::EventInput in;
        in.title = "주간 회의(수정)";
        in.date = "2026-12-07";
        in.kind = "work";
        in.rrule = "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10";
        std::string err;
        Check(dc::UpdateEventInDoc(&doc, "c1", in, "2026-12-30T06:20:00.000Z", false, &err),
              "v1.0.17: 회차 id 로 와도 머리를 고친다", err);
        Check(EventById(doc, "h1") && (*EventById(doc, "h1"))["title"].asString() == "주간 회의(수정)",
              "v1.0.17: 머리 제목 변경");
    }
}

int main() {
    TestRruleParseBuild();
    TestOccurrenceMath();
    TestSpecialRrule();
    TestExdateHelpers();
    TestDeleteSeriesByChildId();
    TestDeleteOccurrenceOnly();
    TestUpdateRegeneratesSeries();
    TestExdatesSyncPreserved();
    TestViewsAndLayout();
    TestPreviewLine();
    TestWiring();
    TestRegression();

    std::printf("\nv1.0.45 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
