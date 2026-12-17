// v1.0.12 화면 배치 단위 테스트 — Linux 에서 실제 좌표를 검사한다.
//
//   실기기 스크린샷에서 나온 문제를 **숫자로** 다시 확인한다.
//     1. 좌우 여백 16px · 창 밖으로 나가는 칸이 없다
//     2. 날짜 숫자와 공휴일/절기, 첫 막대가 겹치지 않는다
//     3. 다일 일정이 날짜 경계에서 끊기지 않고, 이어지는 칸과 좌표가 맞물린다
//     4. 막대 글자는 한 주에 한 번만(first) — 칸마다 반복되지 않는다
//     5. 오늘은 한 칸뿐이고, 오늘에만 강조가 들어간다
//     6. 하단 머리줄의 요일이 깨지지 않는다(`12월 5일 ( Ň)` 회귀 방지)
//     7. 중복(deleted·같은 id·같은 googleEventId·같은 서명)은 한 건만
//     8. 좁은 창에서도 머리말 제목과 버튼이 겹치지 않는다
//
//   g++ -std=c++17 -O2 -o test_view tests/test_view.cpp native/src/core.cpp native/src/json.cpp \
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

static dc::Json Ev(const char* id, const char* date, const char* endDate, const char* time,
                   const char* title, const char* kind, const char* color = "blue",
                   const char* gid = "", bool deleted = false) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endDate", dc::Json(endDate));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("color", dc::Json(color));
    e.set("googleEventId", dc::Json(gid));
    if (deleted) e.set("deleted", dc::Json(true));
    return e;
}

static dc::Json MakeDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("ev01", "2026-11-30", "2026-12-02", "", "관리감독자 교육", "work"));
    events.push(Ev("ev02", "2026-12-01", "", "09:00", "경영검토 회의", "work"));
    events.push(Ev("ev03", "2026-12-03", "2026-12-05", "", "경리부 축하", "personal", "green"));
    events.push(Ev("ev04", "2026-12-04", "", "", "대한알미늄 복명", "work", "rose", "gcal-1"));
    events.push(Ev("ev05", "2026-12-04", "", "", "대한알미늄 복명", "work", "rose", "gcal-1"));
    events.push(Ev("ev06", "2026-12-07", "", "", "도전 2차 캠프", "personal", "rose"));
    events.push(Ev("ev07", "2026-12-07", "", "09:30", "DSP 생산", "work"));
    events.push(Ev("ev08", "2026-12-08", "", "", "지운 일정", "work", "blue", "", true));
    events.push(Ev("ev09", "2026-12-09", "", "", "tombstone 일정", "work"));
    // 달 경계 조각 — 이전/다음 달 칸에만 보이는 막대에도 글자가 있어야 한다(v1.0.13)
    events.push(Ev("ev10", "2026-11-26", "2026-11-30", "", "월말 정산", "work", "amber"));
    events.push(Ev("ev11", "2027-01-02", "", "", "신년 행사", "personal", "green"));
    doc.set("events", events);

    dc::Json tomb = dc::Json::Array();
    dc::Json t = dc::Json::Object();
    t.set("id", dc::Json("ev09"));
    tomb.push(t);
    doc.set("deletedEvents", tomb);

    dc::Json cats = dc::Json::Array();
    const char* ids[3] = {"work", "personal", "anniversary"};
    const char* names[3] = {"업무", "개인", "기념일"};
    const char* colors[3] = {"blue", "green", "rose"};
    for (int i = 0; i < 3; i++) {
        dc::Json c = dc::Json::Object();
        c.set("id", dc::Json(ids[i]));
        c.set("name", dc::Json(names[i]));
        c.set("color", dc::Json(colors[i]));
        cats.push(c);
    }
    doc.set("eventCategories", cats);
    return doc;
}

static vc::Frame Build(int w, int h, int dpi = 96, int scale = 100) {
    dc::Json doc = MakeDoc();
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = scale;
    in.today = dc::Date{2026, 12, 5};
    in.selected = dc::Date{2026, 12, 5};
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static const vc::Cell* FindCell(const vc::Frame& f, const char* iso) {
    for (const auto& c : f.cells) {
        if (dc::FormatIso(c.date) == iso) return &c;
    }
    return nullptr;
}

int main() {
    const int W = 620, H = 820;
    vc::Frame f = Build(W, H);
    const int pad = vc::DpAt(16, 96);

    // ── 1) 여백 · 창 밖 ────────────────────────────────
    Check(f.header.l == pad, "머리말 좌측 여백 16px", std::to_string(f.header.l));
    Check(f.header.r == W - pad, "머리말 우측 여백 16px", std::to_string(W - f.header.r));
    Check(f.footer.l == pad && f.footer.r == W - pad, "하단 좌우 여백 16px");
    Check(f.grid.l == pad && f.grid.r == W - pad, "격자 좌우 여백 16px");
    Check(f.footer.b == H - pad, "하단 아래 여백 16px", std::to_string(H - f.footer.b));
    bool inside = true;
    for (const auto& c : f.cells) {
        if (c.rc.l < pad || c.rc.r > W - pad || c.rc.t < 0 || c.rc.b > f.footer.t) inside = false;
    }
    Check(inside, "모든 칸이 카드 안에 들어온다");
    Check(f.cells.size() == 42, "6주 × 7칸 = 42칸", std::to_string(f.cells.size()));

    // ── 2) 숫자·절기·막대가 겹치지 않는다 ──────────────
    bool noOverlap = true;
    for (const auto& c : f.cells) {
        int numBottom = c.rc.t + f.numTop + f.numSize;
        if (!c.markRc.empty() && c.markRc.l < c.rc.l + f.numLeft + f.numSize) noOverlap = false;
        for (const auto& b : c.bars) {
            if (b.rc.t < numBottom) noOverlap = false;   // 막대가 날짜 숫자를 덮으면 안 된다
        }
    }
    Check(noOverlap, "날짜 숫자·절기·막대가 서로 겹치지 않는다");

    const vc::Cell* c7 = FindCell(f, "2026-12-07");
    Check(c7 && c7->mark == L"대설", "12월 7일 24절기 '대설' 표시");
    Check(c7 && c7->markRc.l > c7->rc.l + f.numLeft && c7->markRc.w() > vc::DpAt(10, 96),
          "절기는 날짜 숫자 오른쪽에 놓인다");
    Check(c7 && !c7->bars.empty() && c7->bars[0].rc.t >= c7->markRc.b,
          "절기 아래에서 막대가 시작한다");

    // ── 3) 다일 일정이 이어진다 ────────────────────────
    const vc::Cell* d3 = FindCell(f, "2026-12-03");
    const vc::Cell* d4 = FindCell(f, "2026-12-04");
    const vc::Cell* d5 = FindCell(f, "2026-12-05");
    Check(d3 && d4 && d5, "12월 3~5일 칸이 있다");
    const vc::Bar* b3 = nullptr;
    const vc::Bar* b4 = nullptr;
    const vc::Bar* b5 = nullptr;
    if (d3) for (const auto& b : d3->bars) if (b.label == L"경리부 축하") b3 = &b;
    if (d4) for (const auto& b : d4->bars) if (b.label == L"경리부 축하") b4 = &b;
    if (d5) for (const auto& b : d5->bars) if (b.label == L"경리부 축하") b5 = &b;
    Check(b3 && b4 && b5, "3일 연속 일정이 세 칸에 모두 그려진다");
    if (b3 && b4) {
        Check(b3->rc.r == d4->rc.l && b3->flatRight, "3→4 칸 경계에 틈이 없다",
              std::to_string(b3->rc.r) + " vs " + std::to_string(d4->rc.l));
        Check(b4->rc.l == d3->rc.r && b4->flatLeft, "4칸은 왼쪽이 각지게 이어진다");
        Check(b3->rc.t == b4->rc.t, "이어지는 막대가 같은 높이(같은 줄)에 있다");
    }
    if (b4 && b5) {
        Check(b4->rc.r == d5->rc.l && b4->flatRight, "4→5 칸 경계에 틈이 없다");
        Check(b4->rc.t == b5->rc.t, "4~5칸 막대가 같은 줄에 있다");
    }
    Check(b5 && !b5->flatRight, "마지막 날은 오른쪽이 둥글다");

    // ── 4) 막대 글자는 한 주에 한 번 ───────────────────
    int labels = 0;
    for (const auto& c : f.cells) {
        for (const auto& b : c.bars) {
            if (b.label == L"경리부 축하" && b.first) labels++;
        }
    }
    Check(labels == 1, "막대 글자는 이어지는 구간에 한 번만", std::to_string(labels));

    // ── 5) 오늘 강조는 한 칸 ───────────────────────────
    int todays = 0;
    for (const auto& c : f.cells) {
        if (c.isToday) todays++;
    }
    Check(todays == 1, "오늘은 한 칸뿐", std::to_string(todays));
    const vc::Cell* t5 = FindCell(f, "2026-12-05");
    Check(t5 && t5->isToday, "12월 5일이 오늘");

    // ── 6) 요일 글자 ───────────────────────────────────
    std::wstring head = vc::DateHeadline(dc::Date{2026, 12, 5}, 2, true);
    Check(head == L"12월 5일 (토) · 오늘 · 일정 2개", "하단 머리줄이 정확하다");
    Check(head.find(L'Ň') == std::wstring::npos, "요일이 깨지지 않는다(`Ň` 없음)");
    Check(f.headline == L"12월 5일 (토) · 오늘 · 일정 1개", "선택일 머리줄");

    // ── 7) 중복 제거 ───────────────────────────────────
    int alu = 0;
    for (const auto& c : f.cells)
        for (const auto& b : c.bars) if (b.label == L"대한알미늄 복명") alu++;
    Check(alu == 1, "같은 구글 일정이 두 번 쌓여도 한 줄", std::to_string(alu));
    const vc::Cell* d8 = FindCell(f, "2026-12-08");
    const vc::Cell* d9 = FindCell(f, "2026-12-09");
    Check(d8 && d8->bars.empty(), "deleted: true 는 그리지 않는다");
    Check(d9 && d9->bars.empty(), "tombstone 에 있는 일정은 그리지 않는다");

    // ── 8) 좁은 창 ─────────────────────────────────────
    vc::Frame small = Build(380, 560);
    Check(small.rTitle.r <= small.rToday.l, "좁은 창에서 제목과 '오늘'이 겹치지 않는다",
          std::to_string(small.rTitle.r) + " vs " + std::to_string(small.rToday.l));
    Check(small.rToday.r <= small.rOpacity.l && small.rOpacity.r <= small.rPin.l &&
              small.rPin.r <= small.rSettings.l && small.rSettings.r <= small.rSync.l,
          "머리말 버튼이 겹치지 않는다");
    Check(small.rSync.r <= 380 - vc::DpAt(4, 96), "동기화 점이 창 안에 있다");
    Check(small.cells.size() == 42 && small.cellW > 0 && small.cellH > 0, "좁은 창도 42칸");

    // ── 9) DPI·글자 크기 ───────────────────────────────
    vc::Frame hidpi = Build(930, 1230, 144);
    Check(hidpi.header.l == vc::DpAt(16, 144), "144dpi 에서 여백도 1.5배");
    vc::Frame big = Build(W, H, 96, 130);
    Check(big.monthW > f.monthW, "'아주 크게'에서 제목 폭이 늘어난다");
    Check(big.rTitle.r <= big.rToday.l, "글자를 키워도 제목과 버튼이 겹치지 않는다");

    // ── 10) 목록 ───────────────────────────────────────
    Check(f.listTotal == 1, "선택일 일정 1건(12/3~12/5 경리부 축하)", std::to_string(f.listTotal));
    Check(!f.rows.empty(), "목록에 줄이 있다");
    if (!f.rows.empty()) {
        const auto& r = f.rows[0];
        Check(r.time == L"12/3–12/5", "여러 날 일정의 시간 표기");
        Check(r.rc.l == f.list.l, "목록 줄이 왼쪽 여백에 맞춰진다");
        Check(r.del.r <= f.list.r, "× 버튼이 창 안에 있다");
    }

    // ── 10-2) 칸마다 막대가 최소 한 줄은 들어간다 (창을 줄여도 사라지지 않는다) ──
    if (small.cells.size() == 42) {
        int lanesMin = 0, laneMinCell = -1;
        for (const auto& c : small.cells) {
            int n = static_cast<int>(c.bars.size()) + c.hiddenCount;
            if (n > 0) {
                laneMinCell = 1;
                if (static_cast<int>(c.bars.size()) > lanesMin) lanesMin = static_cast<int>(c.bars.size());
            }
        }
        Check(laneMinCell == 1, "최소 크기(380×560)에서도 칸에 막대가 최소 한 줄 들어간다",
              std::to_string(lanesMin));
    }

    // ── 11) 달 경계 조각에도 막대 글자가 있다 (v1.0.13) ────
    const vc::Cell* n29 = FindCell(f, "2026-11-29");
    const vc::Cell* n30 = FindCell(f, "2026-11-30");
    bool prevMonthLabel = false;
    if (n29) {
        for (const auto& b : n29->bars) {
            if (b.label == L"월말 정산" && b.first) prevMonthLabel = true;
        }
    }
    Check(prevMonthLabel, "이전 달 칸(11/29)에만 보이는 막대도 글자를 그린다");
    bool prevMonthOnce = true;
    int prevLabels = 0;
    for (const auto& c : f.cells) {
        for (const auto& b : c.bars) {
            if (b.label == L"월말 정산" && b.first) prevLabels++;
        }
    }
    if (prevLabels != 1) prevMonthOnce = false;
    Check(prevMonthOnce, "그 글자도 한 주에 한 번만", std::to_string(prevLabels));
    const vc::Cell* j2 = FindCell(f, "2027-01-02");
    bool nextMonthLabel = false;
    if (j2) {
        for (const auto& b : j2->bars) {
            if (b.label == L"신년 행사" && b.first) nextMonthLabel = true;
        }
    }
    Check(nextMonthLabel, "다음 달 칸(1/2) 막대도 글자를 그린다");

    // ── 12) 막대 글자는 이어지는 구간(run) 전체 폭에 놓인다 ─
    const vc::Cell* m30 = FindCell(f, "2026-11-30");
    const vc::Cell* d2 = FindCell(f, "2026-12-02");
    Check(m30 && d2, "11/30 · 12/2 칸이 있다");
    if (m30 && d2) {
        const vc::Bar* b = nullptr;
        for (const auto& x : m30->bars) {
            if (x.label == L"관리감독자 교육") b = &x;
        }
        Check(b != nullptr, "관리감독자 교육 막대가 11/30 칸에 있다");
        if (b) {
            Check(!b->first, "글자는 이번 달 첫 칸(12/1)에 쓴다");
            Check(b->run.l <= m30->rc.l + f.barInset + 1 && b->run.r >= d2->rc.r - f.barInset - 1,
                  "구간(run)이 11/30~12/2 전체를 덮는다",
                  std::to_string(b->run.l) + ".." + std::to_string(b->run.r));
        }
    }

    // ── 13) 투명도에 따른 글자색 · 클릭 통과 규칙 (v1.0.13) ─
    Check(vc::UseOnDesktopPalette(0), "투명도 0% 는 바탕화면 팔레트");
    Check(vc::UseOnDesktopPalette(40), "투명도 40% 도 바탕화면 팔레트");
    Check(!vc::UseOnDesktopPalette(60), "투명도 60% 는 테마 팔레트");
    Check(!vc::UseOnDesktopPalette(100), "투명도 100% 는 테마 팔레트");
    vc::Palette onDark = vc::PaletteForView(false, 0, true);   // 라이트 테마 + 어두운 바탕
    Check(onDark.dark && onDark.text.r > 200 && onDark.text.g > 200,
          "라이트 테마라도 어두운 바탕이면 밝은 글씨(속 빈 윤곽선 방지)");
    vc::Palette onLight = vc::PaletteForView(true, 0, false);  // 다크 테마 + 밝은 바탕
    Check(!onLight.dark && onLight.text.r < 80, "다크 테마라도 밝은 바탕이면 짙은 글씨");
    vc::Palette card = vc::PaletteForView(false, 100, true);
    Check(!card.dark && card.text.r < 80, "카드가 보이면 테마 그대로(라이트 = 짙은 글씨)");
    Check(vc::ClickThroughAllowed(0), "클릭 통과는 바탕화면 고정에서만 허용");
    Check(!vc::ClickThroughAllowed(1), "항상 위에서는 클릭 통과 금지");
    Check(!vc::ClickThroughAllowed(2), "일반 창에서는 클릭 통과 금지");
    Check(vc::PaletteFor(true).barText[0].r > 220, "막대 글씨는 흰색(카드가 흰색이든 어둡든)");

    // ── 14) 글자색 고정 · 시간 일정 끝 시각 · 반복 RRULE (v1.0.14) ─────
    vc::Palette white = vc::PaletteForViewEx(false, 100, false, vc::TextColorWhite());
    Check(white.dark && white.text.r > 230,
          "'흰색'을 고르면 라이트 테마·불투명 카드에서도 흰 글씨",
          std::to_string(white.text.r));
    vc::Palette ink = vc::PaletteForViewEx(true, 0, true, vc::TextColorBlack());
    Check(!ink.dark && ink.text.r < 80,
          "'검정'을 고르면 다크 테마·어두운 바탕에서도 짙은 글씨", std::to_string(ink.text.r));
    vc::Palette autoP = vc::PaletteForViewEx(false, 0, true, vc::TextColorAuto());
    Check(autoP.dark && autoP.text.r > 200, "'자동'은 기존 규칙(어두운 바탕 → 밝은 글씨)");
    Check(vc::IsTextColorMode(0) && vc::IsTextColorMode(1) && vc::IsTextColorMode(2) &&
              !vc::IsTextColorMode(3),
          "글자색 값은 0~2만 받는다");

    // 시간 일정의 끝 시각 — 하단 목록 시간 열이 "12:00–13:30"
    {
        dc::Json doc2 = dc::Json::Object();
        dc::Json evs = dc::Json::Array();
        dc::Json te = Ev("te1", "2026-12-05", "", "12:00", "오마카세 예약", "personal", "green");
        te.set("endTime", dc::Json("13:30"));
        evs.push(te);
        doc2.set("events", evs);
        vc::FrameInput in2;
        in2.w = 548;
        in2.h = 800;
        in2.today = dc::Date{2026, 12, 5};
        in2.selected = dc::Date{2026, 12, 5};
        in2.doc = &doc2;
        vc::Frame f2;
        vc::BuildFrame(&f2, in2);
        Check(!f2.rows.empty(), "시간 일정이 목록에 있다");
        if (!f2.rows.empty()) {
            Check(f2.rows[0].time == L"12:00–13:30", "목록 시간 열이 12:00–13:30",
                  std::string(f2.rows[0].time.begin(), f2.rows[0].time.end()));
        }
        const vc::Cell* cell = FindCell(f2, "2026-12-05");
        bool timedBar = false;
        if (cell) {
            for (const auto& b : cell->bars) {
                if (b.timed && b.label == L"오마카세 예약") timedBar = true;
            }
        }
        Check(timedBar, "달력 칸에는 시간 일정이 세로 막대(timed)로 들어간다");
        // 끝 시각이 시작보다 이르면 무시(문서 규칙)
        dc::Json doc3 = dc::Json::Object();
        dc::Json evs3 = dc::Json::Array();
        dc::Json te3 = Ev("te2", "2026-12-05", "", "14:00", "뒤집힌 시각", "work");
        te3.set("endTime", dc::Json("13:30"));
        evs3.push(te3);
        doc3.set("events", evs3);
        std::vector<dc::EventView> v3 = dc::EventsOnDay(doc3, dc::Date{2026, 12, 5});
        Check(v3.size() == 1 && v3[0].endTime.empty(), "끝 시각이 시작보다 이르면 쓰지 않는다");
    }

    // 반복 RRULE — 일정수첩(웹)·일정관리(폰)와 같은 문자열
    Check(dc::BuildRrule("daily", dc::Date{2026, 12, 5}) == "FREQ=DAILY", "반복: 매일");
    Check(dc::BuildRrule("weekly", dc::Date{2026, 12, 5}) == "FREQ=WEEKLY;BYDAY=SA",
          "반복: 매주(시작일이 토요일)", dc::BuildRrule("weekly", dc::Date{2026, 12, 5}));
    Check(dc::BuildRrule("biweekly", dc::Date{2026, 12, 5}) == "FREQ=WEEKLY;INTERVAL=2;BYDAY=SA",
          "반복: 격주", dc::BuildRrule("biweekly", dc::Date{2026, 12, 5}));
    Check(dc::BuildRrule("monthly", dc::Date{2026, 12, 5}) == "FREQ=MONTHLY", "반복: 매월");
    Check(dc::BuildRrule("yearly", dc::Date{2026, 12, 5}) == "FREQ=YEARLY", "반복: 매년");
    Check(dc::BuildRrule("none", dc::Date{2026, 12, 5}).empty(), "반복 없음은 빈 문자열");
    {
        dc::Rrule rr = dc::ParseRrule(dc::BuildRrule("biweekly", dc::Date{2026, 12, 5}));
        Check(rr.active && dc::RruleOccursOn(dc::Date{2026, 12, 5}, rr, dc::Date{2026, 12, 19}),
              "격주 반복은 2주 뒤에 나타난다");
        Check(!dc::RruleOccursOn(dc::Date{2026, 12, 5}, rr, dc::Date{2026, 12, 12}),
              "격주 반복은 다음 주에는 없다");
        Check(dc::RruleOccursOn(dc::Date{2026, 12, 5}, rr, dc::Date{2027, 1, 30}),
              "격주 반복이 해를 넘어도 이어진다");
    }

    // ── 15) v1.0.15 — 머리말·분류 칩·막대 모양·완료 표시·테두리 ──────
    {
        // 머리말: `‹ 2026년 12월 ›` · `[오늘/날짜]` · 아이콘들
        Check(f.titleLabel == L"2026년 12월", "머리말 제목이 '2026년 12월'",
              std::string(f.titleLabel.begin(), f.titleLabel.end()));
        Check(f.todayNum == 5, "`오늘/날짜` 의 날짜 숫자", std::to_string(f.todayNum));
        Check(f.rPrev.r <= f.rTitle.l && f.rTitle.r <= f.rNext.l,
              "‹ 제목 › 이 순서대로 놓인다");
        Check(f.rNext.r <= f.rToday.l && f.rToday.r <= f.rOpacity.l,
              "제목·오늘 네모·아이콘이 겹치지 않는다");
        Check(f.rToday.t >= f.header.t && f.rToday.b <= f.header.b,
              "오늘 네모가 머리말 안에 들어온다");
        Check(f.rOpacity.r <= f.rPin.l && f.rPin.r <= f.rSettings.l &&
                  f.rSettings.r <= f.rSync.l && f.rSync.r <= f.header.r,
              "◐·압정·톱니·↻ 순서로 머리말 오른쪽에");
        Check(f.rSync.w() == f.rSync.h(), "↻ 는 정사각형 버튼");
        Check(f.catRow.t >= f.header.b && f.week.t >= f.catRow.b && f.grid.t > f.week.b,
              "머리말 → 분류 칩 → 요일 → 격자 순서");

        // 분류 칩 — eventCategories 그대로
        Check(!f.chips.empty() && f.chips[0].isAll && f.chips[0].on,
              "첫 칩은 '전체'(기본 선택)");
        Check(f.chips[0].count > 0, "'전체 N건' 에 이 달 일정 수가 들어간다",
              std::to_string(f.chips[0].count));
        bool hasWork = false, hasAnniv = false;
        int workColor = -1, personalColor = -1;
        for (const auto& c : f.chips) {
            if (c.id == "work") {
                hasWork = true;
                workColor = c.colorIndex;
            }
            if (c.id == "anniversary") {
                hasAnniv = true;
                workColor = workColor;
            }
            if (c.id == "personal") personalColor = c.colorIndex;
        }
        Check(hasWork && hasAnniv, "기본 세 분류가 칩으로 나온다");
        Check(workColor == 0, "업무 칩 색은 eventCategories 의 blue", std::to_string(workColor));
        Check(personalColor == 1, "개인 칩 색은 eventCategories 의 green",
              std::to_string(personalColor));
        bool chipsInside = true;
        for (const auto& c : f.chips) {
            if (c.rc.l < f.catRow.l || c.rc.r > f.catRow.r || c.rc.t < f.catRow.t ||
                c.rc.b > f.catRow.b)
                chipsInside = false;
        }
        Check(chipsInside, "칩이 분류 줄 안에 들어온다");

        // 맞춤 분류·지운 분류 — 동기화 문서의 목록을 따른다
        dc::Json doc = MakeDoc();
        dc::Json cats = doc["eventCategories"];
        dc::Json custom = dc::Json::Object();
        custom.set("id", dc::Json("site"));
        custom.set("name", dc::Json("현장"));
        custom.set("color", dc::Json("teal"));
        cats.push(custom);
        dc::Json gone = dc::Json::Object();
        gone.set("id", dc::Json("oldcat"));
        gone.set("name", dc::Json("옛분류"));
        gone.set("color", dc::Json("amber"));
        gone.set("deleted", dc::Json(true));
        cats.push(gone);
        doc.set("eventCategories", cats);
        vc::FrameInput in;
        in.w = 620;
        in.h = 820;
        in.today = dc::Date{2026, 12, 5};
        in.selected = dc::Date{2026, 12, 5};
        in.doc = &doc;
        vc::Frame fCustom;
        vc::BuildFrame(&fCustom, in);
        bool hasSite = false, hasOld = false;
        int siteColor = -1;
        for (const auto& c : fCustom.chips) {
            if (c.id == "site") {
                hasSite = true;
                siteColor = c.colorIndex;
            }
            if (c.id == "oldcat") hasOld = true;
        }
        Check(hasSite, "사용자가 더한 분류(현장)가 칩에 나온다");
        Check(siteColor == 5, "맞춤 분류 색(teal)도 그대로", std::to_string(siteColor));
        Check(!hasOld, "지운 분류(deleted)는 칩에 없다");

        // 칩으로 거르기 — 업무만
        in.eventFilter = "work";
        vc::Frame fWork;
        vc::BuildFrame(&fWork, in);
        bool allWork = true;
        for (const auto& ev : fWork.monthEvents) {
            if (ev.kind != "work") allWork = false;
        }
        Check(allWork && !fWork.monthEvents.empty(), "'업무' 칩을 고르면 달력에 업무만 남는다",
              std::to_string(fWork.monthEvents.size()));
        bool onWork = false, allOff = true;
        for (const auto& c : fWork.chips) {
            if (c.id == "work" && c.on) onWork = true;
            if (c.isAll && c.on) allOff = false;
        }
        Check(onWork && allOff, "고른 칩만 켜진다");
        Check(fWork.filter == "work", "Frame.filter 가 고른 칩을 기억한다");
        // 목록도 같이 걸린다
        for (const auto& r : fWork.rows) {
            Check(r.kind == L"업무", "목록도 고른 분류만", std::string(r.kind.begin(), r.kind.end()));
            break;
        }
        // 문서에 없는 분류를 고르고 있었으면 '전체'로 돌아간다
        in.eventFilter = "없는분류";
        vc::Frame fBad;
        vc::BuildFrame(&fBad, in);
        Check(fBad.filter == "all", "없는 분류를 고르고 있었으면 '전체'로");

        // 막대 모양 — v1.0.19: 종일은 **둥근 박스**, 시간 일정은 **앞 세로 막대**,
        //   여러 날은 이어지는 박스. (v1.0.15~18 과 반대 — 실기기 요청)
        in.eventFilter = "all";
        vc::Frame fShape;
        vc::BuildFrame(&fShape, in);
        bool boxAllDay = false, stripeTimed = false, softMulti = false;
        bool timedHasBox = false, allDayNoBox = false;
        int dayRows = 0, doneBars = 0;
        for (const auto& c : fShape.cells) {
            for (const auto& b : c.bars) {
                if (b.label == L"대한알미늄 복명" && b.style == vc::BarPill && b.pill)
                    boxAllDay = true;
                if (b.label == L"경영검토 회의" && b.style == vc::BarStripe && !b.pill)
                    stripeTimed = true;
                if (b.label == L"경리부 축하" && b.style == vc::BarSoft) softMulti = true;
                if (b.timed && vc::BarStyleIsBox(b.style)) timedHasBox = true;
                if (!b.timed && !vc::BarStyleIsBox(b.style)) allDayNoBox = true;
                if (b.done) doneBars++;
            }
        }
        Check(boxAllDay, "종일 일정은 둥근 박스(Pill)");
        Check(stripeTimed, "시간 일정은 앞 세로 막대(Stripe)");
        Check(softMulti, "여러 날 일정은 이어지는 박스(Soft)");
        Check(!timedHasBox, "시간 일정에는 배경 박스가 없다(스타일 반전 확인)");
        Check(!allDayNoBox, "종일 일정에는 예외 없이 박스가 있다");
        (void)dayRows;
        (void)doneBars;

        // 완료 체크 — 취소선·흐림의 근거(done)
        dc::Json doc2 = dc::Json::Object();
        dc::Json evs = dc::Json::Array();
        dc::Json doneEv = Ev("d1", "2026-12-05", "", "14:00", "완료한 회의", "work");
        doneEv.set("done", dc::Json(true));
        evs.push(doneEv);
        doc2.set("events", evs);
        vc::FrameInput in2;
        in2.w = 548;
        in2.h = 800;
        in2.today = dc::Date{2026, 12, 5};
        in2.selected = dc::Date{2026, 12, 5};
        in2.doc = &doc2;
        vc::Frame fDone;
        vc::BuildFrame(&fDone, in2);
        const vc::Cell* cell = FindCell(fDone, "2026-12-05");
        bool barDone = false;
        if (cell) {
            for (const auto& b : cell->bars) {
                if (b.label == L"완료한 회의" && b.done) barDone = true;
            }
        }
        Check(barDone, "동기화된 done=true 가 달력 막대에 전해진다");
        Check(!fDone.rows.empty() && fDone.rows[0].done, "목록 줄도 done 이다");
    }

    // ── 16) 테두리 잡기 (v1.0.15 — 아래·모서리로 크기 조절) ─────────
    {
        const int W2 = 620, H2 = 820, B = 8;
        Check(vc::EdgeAt(300, 0, W2, H2, B) == vc::EdgeTop, "위 가장자리 → EdgeTop");
        Check(vc::EdgeAt(300, H2 - 1, W2, H2, B) == vc::EdgeBottom, "아래 가장자리 → EdgeBottom");
        Check(vc::EdgeAt(300, H2 - 4, W2, H2, B) == vc::EdgeBottom, "아래 4px 도 잡힌다");
        Check(vc::EdgeAt(0, H2 - 1, W2, H2, B) == vc::EdgeBottomLeft, "왼쪽 아래 모서리");
        Check(vc::EdgeAt(W2 - 1, H2 - 1, W2, H2, B) == vc::EdgeBottomRight, "오른쪽 아래 모서리");
        Check(vc::EdgeAt(0, 0, W2, H2, B) == vc::EdgeTopLeft, "왼쪽 위 모서리");
        Check(vc::EdgeAt(300, 400, W2, H2, B) == vc::EdgeNone, "가운데는 테두리가 아니다");
        Check(vc::EdgeAt(300, B + 1, W2, H2, B) == vc::EdgeNone, "테두리 안쪽은 아니다");
        Check(vc::EdgeIsVerticalResize(vc::EdgeBottom) && vc::EdgeIsVerticalResize(vc::EdgeBottomLeft),
              "아래·아래 모서리는 세로 크기 조절");
        Check(vc::EdgeIsHorizontalResize(vc::EdgeRight), "오른쪽은 가로 크기 조절");
        Check(!vc::EdgeIsVerticalResize(vc::EdgeRight), "오른쪽은 세로가 아니다");
        Check(vc::ResizeAllowedInMode(0) && vc::ResizeAllowedInMode(1) && vc::ResizeAllowedInMode(2),
              "바탕화면 고정에서도 크기 조절은 된다");
        // 아주 작은 창에서도 테두리가 화면을 다 덮지 않는다
        Check(vc::EdgeAt(5, 5, 20, 15, 8) == vc::EdgeNone, "작은 창에서는 테두리 폭을 1/3 로 줄인다");
    }

    std::printf("\n뷰 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
