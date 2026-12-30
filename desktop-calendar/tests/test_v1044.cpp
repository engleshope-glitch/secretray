// v1.0.44 단위 테스트 — 달력의 이전달/다음달 날짜 칸 클릭 → 그 달로 이동 + 그 날 선택
//
//   김진현 님 피클 요청(단톡방 #3447 · #3448)
//     "하나 더 12월에서 1월쪽 날짜를 클릭하면 클릭이 안되는데 클릭 되면서 넘어가게 해줄 수 있어?"
//     "당연히 그 반대도 되어야하고"
//
//   확인하는 것
//     1. 클릭 판정 규칙(DayCellClick) — 이전달/다음달 칸 → 그 달로 이동(연도 올림·내림 포함)+그 날 선택,
//        같은 달 칸이면 달 이동 없음(기존 동작), 잘못된 날짜는 무시
//     2. 실제 격자 — 12월 화면의 다음해 1월 칸 클릭 → 2027년 1월 화면 · 그 날 선택 · 그 날 일정 목록
//        1월 화면의 전년 12월 칸 클릭 → 2026년 12월 화면 · 그 날 선택 · 그 날 일정 목록
//     3. 윤년 — 2028년 2월→3월 1일, 3월→2월 29일 왕복 / 2027년(평년) 2월→3월→2월 28일
//     4. 당월 칸 클릭 회귀 없음 · 격자 42칸 모두 누를 수 있다(월 안/밖 구분 없이 hit-test)
//     5. 더블클릭 — 달이 막 넘어간 자리에서는 새 달의 다른 날이 아니라 처음 누른 날로 일정 추가 창
//     6. 배선 — hots(이전달/다음달 칸 포함) · NA_DAY(DayCellClick) · WM_LBUTTONDBLCLK(DblClickDayTarget) · 버전
//     7. v1.0.43(목록 완료 체크)·v1.0.42(메모·할 일) 회귀 없음
//
//   g++ -std=c++17 -O2 -o test_v1044 tests/test_v1044.cpp native/src/json.cpp native/src/core.cpp \
//       native/src/holidays.cpp native/src/terms.cpp native/src/lunar.cpp native/src/astro.cpp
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

static void AddEvent(dc::Json* doc, const std::string& title, const std::string& date,
                     const std::string& kind = "work") {
    dc::EventInput e;
    e.title = title;
    e.date = date;
    e.kind = kind;
    std::string err;
    dc::AddEventToDoc(doc, e, "2026-12-20T00:00:00.000Z", &err);
}

// 12월 · 1월 경계와 윤년 경계에 일정을 둔다
static dc::Json Doc() {
    dc::Json doc = MakeDoc();
    AddEvent(&doc, "송년회", "2026-12-31");
    AddEvent(&doc, "신정", "2027-01-01");
    AddEvent(&doc, "1월 첫째 주", "2027-01-04", "personal");
    AddEvent(&doc, "윤년 2월 29일", "2028-02-29", "anniversary");
    AddEvent(&doc, "3월 1일", "2028-03-01");
    AddEvent(&doc, "평년 2월 28일", "2027-02-28");
    return doc;
}

static vc::Frame Build(const dc::Json& doc, dc::Date today, dc::Date selected, int monthShift,
                       int w = 1200, int h = 820, bool showTodos = false, bool showMemo = false,
                       int panelTab = 0) {
    vc::Frame f;
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = 96;
    in.fontScale = 100;
    in.today = today;
    in.selected = selected;
    in.monthShift = monthShift;
    in.showTodos = showTodos;
    in.showMemo = showMemo;
    in.panelTab = panelTab;
    in.doc = &doc;
    vc::BuildFrame(&f, in);
    return f;
}

static const vc::Cell* CellOn(const vc::Frame& f, dc::Date d) {
    for (const auto& c : f.cells) {
        if (c.date == d) return &c;
    }
    return nullptr;
}

static bool HasRowTitle(const vc::Frame& f, const std::wstring& title) {
    for (const auto& r : f.rows) {
        if (r.title == title) return true;
    }
    return false;
}

static bool Inside(const vc::VRect& r, const vc::VRect& outer) {
    if (r.empty()) return false;
    return r.l >= outer.l && r.r <= outer.r && r.t >= outer.t && r.b <= outer.b;
}

// ── 1) 클릭 판정 규칙 ───────────────────────────────────
static void TestClickMath() {
    // 2026-12-30 에 12월을 보고 있을 때 — 다음해 1월 칸
    const dc::Date today{2026, 12, 30};
    {
        vc::DayClickResult r = vc::DayCellClick(today, 0, dc::Date{2027, 1, 1});
        Check(r.valid, "다음달 칸 클릭 — 유효");
        Check(r.switchedMonth, "다음달 칸 클릭 — 달이 넘어간다");
        Check(r.monthShift == 1, "12월 → 다음해 1월 (monthShift +1)", Num(r.monthShift));
        Check(r.date == dc::Date{2027, 1, 1}, "누른 그 날짜를 고른다");
    }
    {
        vc::DayClickResult r = vc::DayCellClick(today, 0, dc::Date{2027, 1, 31});
        Check(r.valid && r.monthShift == 1 && r.switchedMonth, "1월 말일 칸도 같은 달로(+1)");
    }
    {
        vc::DayClickResult r = vc::DayCellClick(today, 0, dc::Date{2026, 11, 29});
        Check(r.valid && r.monthShift == -1 && r.switchedMonth, "12월 → 전달 11월 (monthShift -1)");
        Check(r.date == dc::Date{2026, 11, 29}, "이전달 칸도 누른 날짜 그대로");
    }
    {
        vc::DayClickResult r = vc::DayCellClick(today, 0, dc::Date{2026, 12, 15});
        Check(r.valid && r.monthShift == 0 && !r.switchedMonth, "당월 칸 — 달 이동 없음");
        Check(r.date == dc::Date{2026, 12, 15}, "당월 칸 — 그 날 선택");
    }

    // 2027-01-15 에 1월을 보고 있을 때 — 전년 12월 칸 (반대 방향)
    const dc::Date jan{2027, 1, 15};
    {
        vc::DayClickResult r = vc::DayCellClick(jan, 0, dc::Date{2026, 12, 31});
        Check(r.valid && r.switchedMonth, "1월 → 전년 12월 칸 클릭 — 달이 넘어간다");
        Check(r.monthShift == -1, "1월 → 전년 12월 (monthShift -1)", Num(r.monthShift));
        Check(r.date == dc::Date{2026, 12, 31}, "1월 화면에서 12월 31일 선택");
    }
    {
        vc::DayClickResult r = vc::DayCellClick(jan, 0, dc::Date{2027, 2, 1});
        Check(r.valid && r.switchedMonth && r.monthShift == 1, "1월 → 다음달 2월 (+1)");
    }

    // 여러 해를 건너뛴 칸도 monthShift 공식이 그대로 맞는다
    {
        vc::DayClickResult r = vc::DayCellClick(today, 0, dc::Date{2028, 1, 1});
        Check(r.valid && r.monthShift == 13 && r.switchedMonth, "12월 → 2년 뒤 1월 (+13)", Num(r.monthShift));
        Check(r.monthShift == vc::MonthShiftFor(today, dc::Date{2028, 1, 1}), "MonthShiftFor 와 같다");
    }
    // 보고 있는 달이 이미 이동한 상태(curShift)에서도 목표 달은 '오늘 + 클릭한 날의 달'
    {
        vc::DayClickResult r = vc::DayCellClick(today, 5, dc::Date{2027, 1, 1});
        Check(r.valid && r.monthShift == 1 && r.switchedMonth, "어느 달을 보고 있든 클릭한 날의 달로");
        vc::DayClickResult same = vc::DayCellClick(today, 1, dc::Date{2027, 1, 6});
        Check(same.valid && same.monthShift == 1 && !same.switchedMonth, "이동한 달의 당월 칸 — 그대로");
    }

    // 잘못된 날짜
    {
        vc::DayClickResult bad = vc::DayCellClick(today, 0, dc::Date{2026, 13, 1});
        Check(!bad.valid, "잘못된 날짜(13월)는 무시");
        vc::DayClickResult bad2 = vc::DayCellClick(dc::Date{2026, 13, 1}, 0, dc::Date{2026, 12, 1});
        Check(!bad2.valid, "잘못된 오늘은 무시");
    }

    // param ↔ 날짜 변환
    {
        const dc::Date d{2027, 1, 5};
        Check(vc::DayCellParam(d) == 20270105, "param = y*10000 + m*100 + d", Num(vc::DayCellParam(d)));
        Check(vc::DayCellParamToDate(20270105) == d, "param → 날짜");
    }

    // 더블클릭 대상 — 달이 막 넘어간 자리면 처음 누른 날, 아니면 지금 눌린 칸
    {
        const dc::Date switched{2027, 1, 1};
        const dc::Date hitNew{2027, 1, 29};
        Check(vc::DblClickDayTarget(true, true, switched, hitNew) == switched,
              "달이 넘어간 자리의 더블클릭 → 처음 누른 날");
        Check(vc::DblClickDayTarget(true, false, switched, hitNew) == hitNew,
              "다른 자리 더블클릭 → 지금 눌린 칸");
        Check(vc::DblClickDayTarget(false, true, switched, hitNew) == hitNew,
              "달 이동 없는 더블클릭 → 지금 눌린 칸");
        Check(vc::DblClickDayTarget(true, true, dc::Date{2026, 13, 1}, hitNew) == hitNew,
              "처음 누른 날이 잘못됐으면 지금 칸");
    }
}

// ── 2) 실제 격자 — 12월 → 다음해 1월, 1월 → 전년 12월 ─────
static void TestYearBoundaryGrid() {
    const dc::Json doc = Doc();
    const dc::Date today{2026, 12, 30};

    // 12월 화면
    const vc::Frame dec = Build(doc, today, today, 0);
    Check(dec.cells.size() == 42, "격자 42칸", Num(dec.cells.size()));
    const vc::Cell* jan1 = CellOn(dec, dc::Date{2027, 1, 1});
    Check(jan1 != nullptr, "12월 격자에 다음해 1월 1일 칸이 있다");
    if (jan1) {
        Check(!jan1->inMonth, "1월 1일은 12월 화면에서 다음달 칸(흐림)");
        Check(Inside(jan1->rc, dec.grid), "다음달 칸 사각형이 격자 안에 있다");
        Check(!jan1->isSelected, "다음달 칸은 아직 선택 표시가 없다");

        vc::DayClickResult r = vc::DayCellClick(today, 0, jan1->date);
        Check(r.valid && r.switchedMonth && r.monthShift == 1, "1월 1일 클릭 → 2027년 1월로 이동");

        const vc::Frame jan = Build(doc, today, r.date, r.monthShift);
        Check(jan.titleLabel == L"2027년 1월", "화면 제목이 2027년 1월");
        const vc::Cell* sel = CellOn(jan, dc::Date{2027, 1, 1});
        Check(sel != nullptr && sel->inMonth, "이동한 달에서 1월 1일이 이번 달 칸");
        Check(sel != nullptr && sel->isSelected, "클릭한 날짜가 선택 하이라이트");
        Check(HasRowTitle(jan, L"신정"), "오른쪽 목록에 1월 1일 일정이 나온다");
        Check(!HasRowTitle(jan, L"송년회"), "다른 날 일정은 목록에 없다");
    }

    // 1월 화면 (monthShift +1) — 전년 12월 칸
    {
        const vc::Frame janView = Build(doc, today, dc::Date{2027, 1, 4}, 1);
        Check(janView.titleLabel == L"2027년 1월", "1월 화면 준비");
        const vc::Cell* dec31 = CellOn(janView, dc::Date{2026, 12, 31});
        Check(dec31 != nullptr && !dec31->inMonth, "1월 격자에 전년 12월 31일 칸(흐림)");
        if (dec31) {
            vc::DayClickResult r = vc::DayCellClick(today, 1, dec31->date);
            Check(r.valid && r.switchedMonth && r.monthShift == 0, "12월 31일 클릭 → 2026년 12월로 되돌아감");
            const vc::Frame decBack = Build(doc, today, r.date, r.monthShift);
            Check(decBack.titleLabel == L"2026년 12월", "화면 제목이 2026년 12월");
            const vc::Cell* sel = CellOn(decBack, dc::Date{2026, 12, 31});
            Check(sel != nullptr && sel->inMonth && sel->isSelected,
                  "되돌아간 달에서 12월 31일이 선택");
            Check(HasRowTitle(decBack, L"송년회"), "오른쪽 목록에 12월 31일 일정이 나온다");
        }
    }

    // 격자 42칸 모두 — 당월 칸은 달 그대로, 이전달/다음달 칸은 그 달로 이동
    int inCount = 0, outCount = 0;
    for (const auto& c : dec.cells) {
        Check(c.date.valid(), "모든 칸의 날짜가 유효");
        Check(Inside(c.rc, dec.grid), "모든 칸이 격자 안");
        const vc::DayClickResult r = vc::DayCellClick(today, 0, c.date);
        Check(r.valid, "모든 칸을 누를 수 있다", dc::FormatIso(c.date));
        Check(r.date == c.date, "누른 날짜 그대로", dc::FormatIso(c.date));
        if (c.inMonth) {
            inCount++;
            Check(r.monthShift == 0 && !r.switchedMonth, "당월 칸 — 달 이동 없음", dc::FormatIso(c.date));
        } else {
            outCount++;
            Check(r.switchedMonth, "이전달/다음달 칸 — 달이 넘어간다", dc::FormatIso(c.date));
            Check(r.monthShift == vc::MonthShiftFor(today, c.date), "그 날짜의 달로 이동",
                  dc::FormatIso(c.date));
        }
    }
    Check(inCount == 31, "12월 당월 칸 31개", Num(inCount));
    Check(outCount == 11, "이전달/다음달 칸 11개", Num(outCount));
}

// ── 3) 윤년 2월/3월 경계 ────────────────────────────────
static void TestLeapYearBoundary() {
    const dc::Json doc = Doc();

    // 2028년(윤년) 2월 화면 → 3월 1일 칸
    const dc::Date today{2028, 2, 10};
    {
        const vc::Frame feb = Build(doc, today, today, 0);
        Check(feb.titleLabel == L"2028년 2월", "2028년 2월 화면");
        Check(CellOn(feb, dc::Date{2028, 2, 29}) != nullptr, "윤년 2월 화면에 2월 29일 칸");
        const vc::Cell* mar1 = CellOn(feb, dc::Date{2028, 3, 1});
        Check(mar1 != nullptr && !mar1->inMonth, "2월 화면에 다음달 3월 1일 칸");
        if (mar1) {
            vc::DayClickResult r = vc::DayCellClick(today, 0, mar1->date);
            Check(r.valid && r.switchedMonth && r.monthShift == 1, "3월 1일 클릭 → 2028년 3월");
            const vc::Frame mar = Build(doc, today, r.date, r.monthShift);
            Check(mar.titleLabel == L"2028년 3월", "화면 제목 2028년 3월");
            const vc::Cell* sel = CellOn(mar, dc::Date{2028, 3, 1});
            Check(sel != nullptr && sel->inMonth && sel->isSelected, "3월 1일 선택 하이라이트");
            Check(HasRowTitle(mar, L"3월 1일"), "3월 1일 일정 목록");
        }
    }
    // 2028년 3월 화면 → 전달 2월 29일 칸 (윤년)
    {
        const vc::Frame mar = Build(doc, today, dc::Date{2028, 3, 1}, 1);
        const vc::Cell* feb29 = CellOn(mar, dc::Date{2028, 2, 29});
        Check(feb29 != nullptr && !feb29->inMonth, "3월 화면에 2월 29일 칸(흐림)");
        if (feb29) {
            vc::DayClickResult r = vc::DayCellClick(today, 1, feb29->date);
            Check(r.valid && r.switchedMonth && r.monthShift == 0, "2월 29일 클릭 → 2028년 2월");
            const vc::Frame feb = Build(doc, today, r.date, r.monthShift);
            const vc::Cell* sel = CellOn(feb, dc::Date{2028, 2, 29});
            Check(sel != nullptr && sel->inMonth && sel->isSelected, "2월 29일 선택 하이라이트");
            Check(HasRowTitle(feb, L"윤년 2월 29일"), "2월 29일 일정 목록");
        }
    }
    // 평년 2027년 2월 — 2월 29일이 없고, 3월 1일 → 2월 28일 왕복
    {
        const dc::Date day{2027, 2, 10};
        const vc::Frame feb = Build(doc, day, day, 0);
        Check(CellOn(feb, dc::Date{2027, 2, 29}) == nullptr, "평년 2월에는 29일 칸이 없다");
        const vc::Cell* mar1 = CellOn(feb, dc::Date{2027, 3, 1});
        Check(mar1 != nullptr && !mar1->inMonth, "평년 2월 화면에 3월 1일 칸");
        if (mar1) {
            vc::DayClickResult r = vc::DayCellClick(day, 0, mar1->date);
            Check(r.valid && r.switchedMonth && r.monthShift == 1, "평년 3월 1일 클릭 → 2027년 3월");
            const vc::Frame mar = Build(doc, day, r.date, r.monthShift);
            const vc::Cell* feb28 = CellOn(mar, dc::Date{2027, 2, 28});
            Check(feb28 != nullptr && !feb28->inMonth, "3월 화면에 2월 28일 칸");
            if (feb28) {
                vc::DayClickResult back = vc::DayCellClick(day, r.monthShift, feb28->date);
                Check(back.valid && back.switchedMonth && back.monthShift == 0,
                      "2월 28일 클릭 → 2027년 2월");
                const vc::Frame febBack = Build(doc, day, back.date, back.monthShift);
                const vc::Cell* sel = CellOn(febBack, dc::Date{2027, 2, 28});
                Check(sel != nullptr && sel->inMonth && sel->isSelected, "2월 28일 선택");
                Check(HasRowTitle(febBack, L"평년 2월 28일"), "2월 28일 일정 목록");
            }
        }
    }
}

// ── 5) 당월 셀 클릭 회귀 없음 ───────────────────────────
static void TestCurrentMonthRegression() {
    const dc::Json doc = Doc();
    const dc::Date today{2026, 12, 30};
    const vc::Frame before = Build(doc, today, today, 0);
    const vc::Cell* c15 = CellOn(before, dc::Date{2026, 12, 15});
    Check(c15 != nullptr && c15->inMonth, "12월 15일 당월 칸");
    if (c15) {
        vc::DayClickResult r = vc::DayCellClick(today, 0, c15->date);
        Check(r.valid && !r.switchedMonth && r.monthShift == 0, "당월 칸 클릭은 달 이동 없음");
        const vc::Frame after = Build(doc, today, r.date, r.monthShift);
        Check(after.titleLabel == before.titleLabel, "화면 제목 그대로");
        const vc::Cell* sel = CellOn(after, dc::Date{2026, 12, 15});
        Check(sel != nullptr && sel->isSelected, "그 날 선택 하이라이트");
        Check(!HasRowTitle(after, L"송년회"), "다른 날 일정은 안 나온다");
    }
}

// ── 6) 배선·버전 ─────────────────────────────────────────
static void TestWiring() {
    const std::string apph = ReadSrc("native/src/app.h");
    const std::string viewcore = ReadSrc("native/src/view_core.h");
    const std::string nativeview = ReadSrc("native/src/native_view.cpp");
    const std::string window = ReadSrc("native/src/window.cpp");
    const std::string rc = ReadSrc("native/app.rc");

    Check(viewcore.find("DayCellClick") != std::string::npos, "view_core 에 클릭 판정 함수");
    Check(viewcore.find("DayCellParam") != std::string::npos && viewcore.find("DayCellParamToDate") != std::string::npos,
          "view_core 에 param 변환 함수");
    Check(viewcore.find("DblClickDayTarget") != std::string::npos, "view_core 에 더블클릭 대상 함수");

    // hots — 이전달/다음달 칸까지 모두 NA_DAY 로 넣는다
    const size_t hotMark = nativeview.find("v1.0.44 — 이전달/다음달 칸");
    Check(hotMark != std::string::npos, "native_view hots 주석(v1.0.44)");
    if (hotMark != std::string::npos) {
        const size_t forPos = nativeview.find("for (const auto& c : g_frame.cells)", hotMark);
        const size_t end = forPos == std::string::npos
                               ? std::string::npos
                               : nativeview.find("for (const auto& c : g_frame.cells)", forPos + 10);
        const std::string block =
            nativeview.substr(hotMark, end == std::string::npos ? 600 : end - hotMark);
        Check(forPos != std::string::npos && block.find("NA_DAY") != std::string::npos,
              "칸 hit-test 가 NA_DAY");
        Check(block.find("if (!c.inMonth) continue") == std::string::npos,
              "이전달/다음달 칸을 건너뛰지 않는다");
        Check(block.find("vc::DayCellParam(c.date)") != std::string::npos, "칸 param 을 날짜에서 만든다");
    }
    // NA_DAY 동작 — 달 이동 + 선택
    const size_t dayCase = nativeview.find("case NA_DAY:");
    Check(dayCase != std::string::npos, "NA_DAY 동작 처리");
    if (dayCase != std::string::npos) {
        const size_t next = nativeview.find("case NA_", dayCase + 10);
        const std::string block = nativeview.substr(dayCase, next == std::string::npos ? 1200 : next - dayCase);
        Check(block.find("vc::DayCellClick(Today(), g_app.monthShift") != std::string::npos,
              "NA_DAY 가 DayCellClick 을 쓴다");
        Check(block.find("g_app.monthShift = r.monthShift") != std::string::npos, "그 달로 이동");
        Check(block.find("g_app.selected = r.date") != std::string::npos, "그 날짜 선택");
        Check(block.find("g_app.lastMonthSwitchClick = r.switchedMonth") != std::string::npos,
              "달이 넘어간 클릭 기록");
    }
    // 더블클릭 — 달이 넘어간 자리면 처음 누른 날
    const size_t dbl = window.find("case WM_LBUTTONDBLCLK:");
    Check(dbl != std::string::npos, "WM_LBUTTONDBLCLK 처리");
    if (dbl != std::string::npos) {
        const size_t next = window.find("case WM_MOUSEMOVE:", dbl);
        const std::string block = window.substr(dbl, next == std::string::npos ? 1500 : next - dbl);
        Check(block.find("vc::DblClickDayTarget(") != std::string::npos, "DblClickDayTarget 사용");
        Check(block.find("app.lastMonthSwitchClick") != std::string::npos, "달 이동 직후인지 본다");
        Check(block.find("GetDoubleClickTime()") != std::string::npos, "더블클릭 시간 안인지 본다");
        Check(block.find("DialogAddEvent(hwnd, day)") != std::string::npos, "일정 추가 창은 그 날짜로");
    }
    Check(apph.find("lastMonthSwitchClick") != std::string::npos, "app.h 에 더블클릭 기록 자리");

    // 버전 — v1.0.45 부터 다음 판에서도 돌 수 있게 "1.0.44 이상"과 app.rc·app.h 가 같은지만 본다.
    const size_t vpos = apph.find("#define DC_APP_VERSION L\"");
    std::string ver;
    if (vpos != std::string::npos) {
        const size_t a = apph.find('"', vpos);
        const size_t b = apph.find('"', a + 1);
        if (a != std::string::npos && b != std::string::npos) ver = apph.substr(a + 1, b - a - 1);
    }
    Check(ver >= "1.0.44" && !ver.empty(), "app.h 버전 1.0.44 이상", ver);
    std::string verComma;
    if (ver.size() >= 6) {
        verComma = ver.substr(0, 1) + "," + ver.substr(2, 1) + "," + ver.substr(4, 2) + ",0";
    }
    Check(!verComma.empty() && rc.find(verComma) != std::string::npos &&
              rc.find(ver + ".0") != std::string::npos,
          "app.rc 버전이 app.h 와 같다(" + verComma + " · " + ver + ".0)");
    Check(rc.find("1,0,43,0") == std::string::npos && rc.find("1.0.43.0") == std::string::npos,
          "app.rc 에 예전 버전이 남지 않았다");
}

// ── 7) v1.0.43 · v1.0.42 회귀 없음 ──────────────────────
static void TestRegression() {
    dc::Json doc = Doc();
    std::string err;
    dc::MemoInput mi;
    mi.title = "메모";
    mi.body = "본문";
    dc::AddMemoToDoc(&doc, mi, "2026-12-29T01:00:00.000Z", &err);
    dc::TodoInput ti;
    ti.text = "할 일";
    ti.kind = "work";
    dc::AddTodoToDoc(&doc, ti, "2026-12-29T01:00:00.000Z", &err);

    const dc::Date today{2026, 12, 30};
    const vc::Frame f = Build(doc, today, dc::Date{2026, 12, 31}, 0, 1200, 820, true, true, 0);
    // v1.0.43 — 목록 줄 완료 체크 상자
    Check(!f.rows.empty(), "12월 31일 목록 줄이 있다");
    for (const auto& r : f.rows) {
        Check(!r.check.empty() && Inside(r.check, r.rc), "v1.0.43 — 목록 체크 상자 그대로", r.id);
        Check(vc::EventRowHitAt(r, r.check.cx(), r.check.cy()) == vc::EventRowHitCheck,
              "v1.0.43 — 체크 상자 hit-test 그대로", r.id);
    }
    // v1.0.43 — 완료 토글 함수 그대로
    const std::string id = f.rows.empty() ? std::string() : f.rows[0].id;
    if (!id.empty()) {
        bool done = false;
        Check(dc::ToggleEventDoneInDoc(&doc, id, "2026-12-30T01:00:00.000Z", &done), "v1.0.43 — 완료 토글");
        const vc::Frame doneFrame = Build(doc, today, dc::Date{2026, 12, 31}, 0, 1200, 820, true, true, 0);
        bool seen = false;
        for (const auto& r : doneFrame.rows) {
            if (r.id == id) {
                seen = true;
                Check(r.done, "v1.0.43 — 완료 표시 줄");
            }
        }
        Check(seen, "v1.0.43 — 토글한 줄이 목록에 있다");
    }
    // v1.0.42 — 할 일 탭·메모 탭 그대로
    Check(f.todoShown && !f.panelTabMemo, "v1.0.42 — 할 일 탭 그대로");
    Check(!f.todoRows.empty(), "v1.0.42 — 할 일 줄 그대로");
    const vc::Frame memo = Build(doc, today, today, 0, 1200, 820, true, true, 1);
    Check(memo.panelTabMemo && !memo.memoRows.empty(), "v1.0.42 — 메모 탭·메모 줄 그대로");
    for (const char* pos : {"tab", "right", "left", "bottom"}) {
        vc::FrameInput in;
        in.w = 1200;
        in.h = 820;
        in.today = today;
        in.selected = today;
        in.showMemo = true;
        in.showTodos = true;
        in.panelTab = 1;
        in.memoPosition = pos;
        in.doc = &doc;
        vc::Frame fm;
        vc::BuildFrame(&fm, in);
        Check(!fm.memoRows.empty(), std::string("v1.0.42 — 메모 위치 ") + pos + " 그대로");
    }
}

int main() {
    TestClickMath();
    TestYearBoundaryGrid();
    TestLeapYearBoundary();
    TestCurrentMonthRegression();
    TestWiring();
    TestRegression();
    std::printf("\nv1.0.44 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
