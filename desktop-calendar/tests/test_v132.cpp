// v1.0.32 단위 테스트 — ① 머리말 `◀ · 2026년 12월 · ▶ · 오늘` 그룹   ② 일정 검색
//
//   김진현 님 피클 요청(2026-12-11)
//     ① "상단의 ◀ · 2026년 12월 · ▶ · 오늘 이 가로로 멀리 흩어져 있다 — 한 그룹으로 모아 달라."
//     ② "🔍 검색을 넣어 제목·내용·메모로 일정을 찾아 그 날짜로 이동하게 해 달라."
//
//   확인하는 것
//     [머리말]
//       · 넷이 **차례대로** 서고 사이 간격이 정해진 값(Dp(5)·Dp(12))이다
//       · 창이 넓어져도 **한 덩어리** — 폭이 늘어나지 않는다(620 ↔ 1200 ↔ 1600)
//       · 어떤 창 폭·DPI·글자 크기에서도 **서로 겹치지 않고** 머리말 안에 있다
//       · 아주 좁으면 `오늘` 만 가운데 빈 곳으로 — 그래도 겹치지 않는다
//       · v1.0.31 식(머리말 폭 62%)은 넓은 창에서 정말 흩어진다(회귀 근거)
//     [검색]
//       · 제목(앞·중간) · 메모 · 분류 · 날짜(여러 표기) · 시각으로 찾는다
//       · 띄어 쓴 말은 모두 들어 있어야 한다 · 영문 대소문자 무시
//       · 지운 일정은 찾지 않는다 · 빈 말은 결과 없음
//       · 반복·기념일은 **오늘에서 가장 가까운 회차**로 이동한다
//       · 차례 — 맞은 자리가 좋은 것 → 오늘에서 가까운 날
//       · 검색 창의 줄 자리 — 누른 y 가 그 줄로, 스크롤이 범위를 벗어나지 않는다
//       · 찾은 일정은 그 날 목록에서 **강조**된다
//
//   g++ -std=c++17 -O2 -o test_v132 tests/test_v132.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <algorithm>
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/font_core.h"
#include "../native/src/search_core.h"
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

static std::string Num(int v) { return std::to_string(v); }

// ── 문서 만들기 ──────────────────────────────────────
static dc::Json Ev(const char* id, const char* date, const char* time, const char* title,
                   const char* kind, const char* memo = "", const char* rrule = "") {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("endDate", dc::Json(""));
    e.set("time", dc::Json(time));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("memo", dc::Json(memo));
    e.set("rrule", dc::Json(rrule));
    e.set("important", dc::Json(false));
    e.set("done", dc::Json(false));
    e.set("deleted", dc::Json(false));
    e.set("recurring", dc::Json(""));
    e.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    return e;
}

static dc::Json Cat(const char* id, const char* name, const char* color) {
    dc::Json c = dc::Json::Object();
    c.set("id", dc::Json(id));
    c.set("name", dc::Json(name));
    c.set("color", dc::Json(color));
    c.set("createdAt", dc::Json("2026-01-01T00:00:00.000Z"));
    c.set("updatedAt", dc::Json("2026-01-01T00:00:00.000Z"));
    return c;
}

static dc::Json Doc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-11", "14:00", "도전 3차 강평 일고", "work",
                   "임팩트비전 드라이버 10장"));
    events.push(Ev("e2", "2026-12-11", "09:00", "경영검토 회의", "work", "자재 발주 확인"));
    events.push(Ev("e3", "2026-12-11", "", "월급", "personal"));
    events.push(Ev("e4", "1990-02-07", "", "김진현 생일", "anniversary"));
    events.push(Ev("e5", "2026-12-13", "10:30", "주간 점검", "personal", "Golf Round 준비"));
    events.push(Ev("e6", "2026-01-05", "08:00", "주간 미팅", "work", "", "FREQ=WEEKLY"));
    events.push(Ev("e7", "2026-12-20", "", "지운 일정 강평", "work"));
    events.push(Ev("e8", "2026-12-21", "", "지운표시 강평", "work"));
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    cats.push(Cat("work", "업무", "blue"));
    cats.push(Cat("personal", "개인", "green"));
    cats.push(Cat("anniversary", "기념일", "rose"));
    doc.set("eventCategories", cats);
    dc::Json tomb = dc::Json::Array();
    dc::Json t1 = dc::Json::Object();
    t1.set("id", dc::Json("e7"));
    t1.set("at", dc::Json("2026-12-10T00:00:00.000Z"));
    tomb.push(t1);
    doc.set("deletedEvents", tomb);
    // e8 — deleted:true (다른 앱이 남긴 표시)
    for (auto& e : doc["events"].itemsMutable()) {
        if (e["id"].asString() == "e8") e.set("deleted", dc::Json(true));
    }
    return doc;
}

static const dc::Date kToday{2026, 12, 11};

static const srch::Hit* Find(const std::vector<srch::Hit>& hits, const std::string& id) {
    for (const auto& h : hits) {
        if (h.id == id) return &h;
    }
    return nullptr;
}

// ── 프레임 ───────────────────────────────────────────
struct Zones {
    int z0 = vc::ZoneCenter, z1 = vc::ZoneRight, z2 = vc::ZoneBottom;
};

static vc::Frame Build(const dc::Json& doc, int w, int h, int dpi = 96, int scale = 100,
                       const Zones& zones = Zones(), const std::string& highlight = "",
                       const dc::Date& selected = kToday) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = scale;
    in.fontFamily = fc::kFaceRound;
    in.today = kToday;
    in.selected = selected;
    in.monthShift = 0;
    in.eventFilter = "all";
    in.showTodos = false;
    in.clickThrough = false;
    in.highlightId = highlight;
    in.layout.zone[vc::kPanelCalendar] = zones.z0;
    in.layout.zone[vc::kPanelTodo] = zones.z1;
    in.layout.zone[vc::kPanelList] = zones.z2;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static bool OverlapX(const vc::VRect& a, const vc::VRect& b) {
    if (a.empty() || b.empty()) return false;
    return a.l < b.r && b.l < a.r;
}

// 머리말의 누를 것들 — 왼쪽부터 차례
struct HeadItem {
    const char* name;
    vc::VRect rc;
};

static std::vector<HeadItem> HeaderItems(const vc::Frame& f) {
    std::vector<HeadItem> items = {
        {"◀", f.rPrev},   {"제목", f.rTitle},  {"▶", f.rNext},
        {"오늘", f.rToday}, {"🔍", f.rSearch},  {"◐", f.rOpacity},
        {"☑", f.rTodo},    {"📌", f.rPin},      {"⚙", f.rSettings},
        {"↻", f.rSync},
    };
    std::sort(items.begin(), items.end(),
              [](const HeadItem& a, const HeadItem& b) { return a.rc.l < b.rc.l; });
    return items;
}

// ══════════════════════════════════════════════════════
// ① 머리말 그룹
// ══════════════════════════════════════════════════════
static void TestHeaderGroup() {
    const dc::Json doc = Doc();
    // 창 폭은 **dp** 로 적고 DPI 만큼만 키운다 — 앱의 최소 창 폭이 Dp(380) 이므로
    //   380px · 144DPI 같은 (실제로 없는) 창은 시험하지 않는다.
    const int widths[] = {380, 400, 420, 548, 620, 820, 1200, 1600, 1920};
    const int dpis[] = {96, 120, 144, 168};
    const int scales[] = {85, 100, 115, 130};

    for (int widthDp : widths) {
        for (int dpi : dpis) {
            const int w = vc::DpAt(widthDp, dpi);
            for (int scale : scales) {
                const std::string tag = "창 " + Num(widthDp) + "dp(px " + Num(w) + ") DPI " +
                                        Num(dpi) + " 글자 " + Num(scale) + "%";
                const vc::Frame f = Build(doc, w, vc::DpAt(620, dpi), dpi, scale);

                // 넷이 차례대로 — ◀ → 제목 → ▶ → 오늘
                Check(f.rPrev.r <= f.rTitle.l + 1, "◀ 다음에 제목 (" + tag + ")");
                Check(f.rTitle.r <= f.rNext.l + 1, "제목 다음에 ▶ (" + tag + ")");
                // v1.0.36 — 오늘은 달력 오른쪽 끝, ▶ 는 그 왼쪽
                Check(f.rNext.r <= f.rToday.l + 1, "▶ 다음에 오늘 (" + tag + ")");
                Check(!f.rPrev.empty() && !f.rNext.empty() && !f.rToday.empty(),
                      "화살표·오늘 단추가 있다 (" + tag + ")");
                Check(f.rTitle.w() > 0, "제목 자리가 있다 (" + tag + ")", Num(f.rTitle.w()));

                // 머리말 안 — 잘리지 않는다
                Check(f.rPrev.l >= f.header.l - 1, "◀ 가 머리말 안 (" + tag + ")");
                Check(f.rSearch.r <= f.header.r + 1, "🔍 가 머리말 안 (" + tag + ")");
                Check(f.rSync.r <= f.header.r + 1, "↻ 가 머리말 안 (" + tag + ")");
                Check(f.rToday.l >= f.header.l - 1 && f.rToday.r <= f.header.r + 1,
                      "오늘 단추가 머리말 안 (" + tag + ")");

                // 서로 겹치지 않는다 — 누를 것 아홉 개 모두
                const std::vector<HeadItem> items = HeaderItems(f);
                for (size_t i = 0; i + 1 < items.size(); i++) {
                    const bool ok = items[i].rc.r <= items[i + 1].rc.l + 1;
                    Check(ok, std::string("머리말 단추가 겹치지 않는다: ") + items[i].name + " ↔ " +
                                  items[i + 1].name + " (" + tag + ")",
                          Num(items[i].rc.r) + " > " + Num(items[i + 1].rc.l));
                }

                // 가운데 정렬일 때: 화살표·제목 사이 간격은 양쪽이 같고 Dp(6)~Dp(18)
                if (f.navCentered) {
                    const int gapWant = vc::DpAt(18, dpi);
                    const int gapMin = vc::DpAt(6, dpi);
                    const int g1 = f.rTitle.l - f.rPrev.r;
                    const int g2 = f.rNext.l - f.rTitle.r;
                    Check(g1 == g2, "◀·제목·▶ 사이 간격이 같다 (" + tag + ")", Num(g1) + " / " + Num(g2));
                    Check(g1 >= gapMin - 1 && g1 <= gapWant,
                          "간격이 Dp(6)~Dp(18) (" + tag + ")", Num(g1));
                }
            }
        }
    }

    // ── v1.0.36: 제목은 달력 가운데, 오늘은 달력 오른쪽 끝 ─────────────
    {
        const vc::Frame a = Build(doc, 620, 620);
        const vc::Frame b = Build(doc, 1200, 620);
        const vc::Frame c = Build(doc, 1600, 620);
        if (a.navCentered) {
            Check(std::abs(a.rTitle.cx() - (a.calPanel.l + a.calPanel.r) / 2) <= 1,
                  "620 창 제목이 달력 가로 가운데",
                  Num(a.rTitle.cx()) + " vs " + Num((a.calPanel.l + a.calPanel.r) / 2));
        }
        Check(std::abs(b.rTitle.cx() - (b.calPanel.l + b.calPanel.r) / 2) <= 1,
              "1200 창 제목이 달력 가로 가운데");
        Check(std::abs(c.rTitle.cx() - (c.calPanel.l + c.calPanel.r) / 2) <= 1,
              "1600 창 제목이 달력 가로 가운데");
        Check(b.rTitle.cx() > a.rTitle.cx() && c.rTitle.cx() > b.rTitle.cx(),
              "창이 넓어지면 제목도 달력 가운데를 따라간다");
        // 오늘 단추는 달력 칸의 오른쪽 끝(툴바 아이콘 줄은 넘지 않는다)
        const int cLimit = std::min(c.calPanel.r, c.rSearch.l - vc::DpAt(6, 96)) - vc::DpAt(4, 96);
        Check(c.rToday.r == cLimit, "넓은 창에서 오늘 단추가 달력 오른쪽 끝",
              Num(c.rToday.r) + " vs " + Num(cLimit));
        Check(c.rToday.r <= c.rSearch.l, "오늘 단추가 🔍 왼쪽");
        const int g1 = c.rTitle.l - c.rPrev.r;
        const int g2 = c.rNext.l - c.rTitle.r;
        Check(g1 == g2 && g1 >= vc::DpAt(18, 96), "화살표와 제목 사이 여백이 넉넉하다", Num(g1));
        Check(c.rToday.l - c.rNext.r > vc::DpAt(12, 96), "넓은 창에서 오늘은 ▶ 왼쪽 멀리(달력 끝)");
        Check(c.rToday.cx() > c.w / 2, "넓은 창에서 오늘 단추가 오른쪽 절반에 있다");
    }

    // ── 자리가 모자라면 제목은 `12월` (달 이름이 먼저) ────────────────
    {
        const vc::Frame wide = Build(doc, 1600, 620);
        Check(wide.titleCompact.empty(), "넓은 창에서는 '2026년 12월' 그대로");
        const vc::Frame narrow = Build(doc, 380, 560);
        Check(narrow.titleCompact == L"12월", "최소 폭에서는 제목이 '12월'",
              std::string(narrow.titleCompact.begin(), narrow.titleCompact.end()));
        const int compactW = vc::MeasureTextPx(narrow.titleCompact, 18);
        Check(compactW <= narrow.rTitle.w(), "줄인 제목이 제목 자리에 들어간다",
              Num(compactW) + " > " + Num(narrow.rTitle.w()));
    }

    // ── 회귀 근거 — v1.0.31 식(머리말 폭 62%)은 넓은 창에서 흩어진다 ──
    {
        const vc::Frame c = Build(doc, 1600, 620);
        const int headerW = c.header.w();
        const int oldLeftW = headerW * 62 / 100;
        const int oldPrevR = c.header.l + vc::DpAt(30, 96);
        const int oldNextL = c.header.l + oldLeftW - vc::DpAt(30, 96);
        Check(c.rNext.l < oldNextL,
              "v1.0.32 의 ▶ 가 v1.0.31 보다 왼쪽(가깝다)",
              Num(c.rNext.l) + " < " + Num(oldNextL));
        Check(oldNextL - oldPrevR > vc::DpAt(400, 96),
              "v1.0.31 은 ◀ 와 ▶ 사이가 400px 넘게 벌어진다(제보 화면과 같은 원인)",
              Num(oldNextL - oldPrevR));
    }

    // ── 아주 좁은 창 — 왼쪽 차례로 물러서고, 오늘은 그래도 오른쪽 끝 ──
    {
        const vc::Frame f = Build(doc, vc::DpAt(380, 144), vc::DpAt(620, 144), 144, 130);
        Check(!f.navCentered, "아주 좁은 창에서는 왼쪽 차례로 물러선다");
        Check(!f.rToday.empty(), "좁은 창에서도 오늘 단추가 있다", Num(f.rToday.w()));
        Check(f.rNext.r <= f.rToday.l + 1, "좁은 창에서 오늘은 ▶ 오른쪽",
              Num(f.rNext.r) + " > " + Num(f.rToday.l));
        Check(f.rToday.r <= f.rSearch.l + 1, "좁은 창에서 오늘은 🔍 왼쪽",
              Num(f.rToday.r) + " > " + Num(f.rSearch.l));
        const int limit = std::min(f.calPanel.r, f.rSearch.l - vc::DpAt(6, 144));
        Check(f.rToday.r <= limit + 1 && f.rToday.r >= limit - vc::DpAt(4, 144) - 1,
              "좁아도 오늘 단추는 달력 칸 오른쪽 끝",
              Num(f.rToday.r) + " vs " + Num(limit));
    }

    // ── 분류 칩 줄·격자와 겹치지 않는다(머리말 높이 그대로) ──
    {
        const vc::Frame f = Build(doc, 1200, 620);
        Check(f.rPrev.b <= f.catRow.t + 1, "◀ 가 분류 칩 줄 위(머리말 안)");
        Check(f.rToday.b <= f.catRow.t + 1, "오늘 단추가 분류 칩 줄 위");
        Check(f.rSearch.b <= f.catRow.t + 1, "🔍 가 분류 칩 줄 위");
    }

    // ── 세 패널 배치 5가지에서도 같은 규칙 ──
    {
        Zones zs[5];
        zs[0] = Zones{vc::ZoneCenter, vc::ZoneRight, vc::ZoneBottom};
        zs[1] = Zones{vc::ZoneCenter, vc::ZoneRight, vc::ZoneRight};
        zs[2] = Zones{vc::ZoneCenter, vc::ZoneRight, vc::ZoneHidden};
        zs[3] = Zones{vc::ZoneCenter, vc::ZoneHidden, vc::ZoneBottom};
        zs[4] = Zones{vc::ZoneLeft, vc::ZoneRight, vc::ZoneBottom};
        for (int i = 0; i < 5; i++) {
            const vc::Frame f = Build(doc, 1200, 620, 96, 100, zs[i]);
            const std::vector<HeadItem> items = HeaderItems(f);
            bool ok = true;
            for (size_t k = 0; k + 1 < items.size(); k++) {
                if (items[k].rc.r > items[k + 1].rc.l + 1) ok = false;
            }
            Check(ok, "배치 " + Num(i) + " 에서도 머리말 단추가 겹치지 않는다");
            Check(f.navCentered, "넓은 창(배치 " + Num(i) + ") 에서는 제목이 달력 가운데");
        }
    }
}

// ══════════════════════════════════════════════════════
// ② 일정 검색
// ══════════════════════════════════════════════════════
static void TestSearch() {
    const dc::Json doc = Doc();

    // 빈 말 — 결과 없음
    Check(srch::SearchEvents(doc, "", kToday).empty(), "빈 검색어는 결과 없음");
    Check(srch::SearchEvents(doc, "   ", kToday).empty(), "띄어쓰기만 있는 검색어는 결과 없음");

    // 제목 — 앞에서 맞으면 점수가 더 높다
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "경영", kToday);
        Check(hits.size() == 1, "제목 앞머리로 찾는다", Num(static_cast<int>(hits.size())));
        if (!hits.empty()) {
            Check(hits[0].id == "e2", "찾은 일정이 경영검토 회의");
            Check(hits[0].field == srch::kFieldTitle, "맞은 자리가 제목");
            Check(hits[0].score >= 100, "앞에서 맞으면 100점 이상", Num(hits[0].score));
            Check(hits[0].dateKey == "2026-12-11", "날짜가 그 날", hits[0].dateKey);
        }
    }
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "회의", kToday);
        Check(hits.size() == 1 && hits[0].id == "e2", "제목 가운데로도 찾는다");
        if (!hits.empty()) Check(hits[0].score == 80, "가운데 맞으면 80점", Num(hits[0].score));
    }

    // 메모
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "발주", kToday);
        Check(hits.size() == 1 && hits[0].id == "e2", "메모로 찾는다");
        if (!hits.empty()) {
            Check(hits[0].field == srch::kFieldMemo, "맞은 자리가 메모");
            Check(hits[0].snippet.find("발주") != std::string::npos, "발췌에 그 말이 보인다",
                  hits[0].snippet);
        }
    }

    // 분류 이름
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "기념일", kToday);
        Check(hits.size() == 1 && hits[0].id == "e4", "분류 이름으로 찾는다(기념일)",
              Num(static_cast<int>(hits.size())));
    }

    // 날짜 — 여러 표기
    {
        const std::vector<srch::Hit> a = srch::SearchEvents(doc, "12월 13일", kToday);
        Check(a.size() == 1 && a[0].id == "e5", "'12월 13일' 로 찾는다");
        const std::vector<srch::Hit> b = srch::SearchEvents(doc, "12/13", kToday);
        Check(b.size() == 1 && b[0].id == "e5", "'12/13' 로 찾는다");
        const std::vector<srch::Hit> c = srch::SearchEvents(doc, "2026-12-13", kToday);
        Check(c.size() == 1 && c[0].id == "e5", "'2026-12-13' 로 찾는다");
        const std::vector<srch::Hit> d = srch::SearchEvents(doc, "12월13일", kToday);
        Check(d.size() == 1 && d[0].id == "e5", "'12월13일'(붙여 쓰기)로도 찾는다");
    }

    // 시각
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "14:00", kToday);
        Check(hits.size() == 1 && hits[0].id == "e1", "시각으로 찾는다");
        const std::vector<srch::Hit> h2 = srch::SearchEvents(doc, "14시", kToday);
        Check(h2.size() == 1 && h2[0].id == "e1", "'14시' 로도 찾는다");
    }

    // 띄어 쓴 말은 모두(AND)
    {
        const std::vector<srch::Hit> yes = srch::SearchEvents(doc, "경영 회의", kToday);
        Check(yes.size() == 1 && yes[0].id == "e2", "두 말이 모두 들어간 일정을 찾는다");
        const std::vector<srch::Hit> no = srch::SearchEvents(doc, "경영 월급", kToday);
        Check(no.empty(), "둘 중 하나만 들어가면 찾지 않는다");
    }

    // 영문 대소문자 무시
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "golf", kToday);
        Check(hits.size() == 1 && hits[0].id == "e5", "영문은 대소문자를 가리지 않는다");
        const std::vector<srch::Hit> up = srch::SearchEvents(doc, "GOLF", kToday);
        Check(up.size() == 1 && up[0].id == "e5", "대문자로 쳐도 찾는다");
    }

    // 지운 일정은 찾지 않는다
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "강평", kToday);
        Check(hits.size() == 1 && hits[0].id == "e1", "지운 일정(tombstone·deleted)은 빠진다",
              Num(static_cast<int>(hits.size())));
        Check(Find(hits, "e7") == nullptr && Find(hits, "e8") == nullptr,
              "tombstone(e7)·deleted(e8) 둘 다 빠진다");
    }

    // 기념일 — 몇 년 전에 저장해도 **올해 회차**로
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "생일", kToday);
        Check(hits.size() == 1, "기념일을 찾는다");
        if (!hits.empty()) {
            Check(hits[0].recurring, "기념일은 반복으로 본다");
            Check(hits[0].date.y == 2027, "오늘(12/11) 뒤의 회차 — 2027년 2월 7일",
                  hits[0].dateKey);
            Check(hits[0].date.m == 2 && hits[0].date.d == 7, "달·일은 그대로", hits[0].dateKey);
        }
    }

    // 반복 일정 — 오늘 뒤 가장 가까운 회차(2026-12-14 월요일)
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "주간 미팅", kToday);
        Check(hits.size() == 1, "반복 일정을 찾는다");
        if (!hits.empty()) {
            Check(hits[0].dateKey == "2026-12-14", "오늘 뒤 첫 회차로 이동", hits[0].dateKey);
            Check(dc::WeekdayOf(hits[0].date) == 1, "2026-12-14 는 월요일");
            Check(hits[0].recurring, "반복 표시");
        }
    }

    // 차례 — 점수 높은 것 먼저, 같은 점수면 오늘에서 가까운 날
    {
        const std::vector<srch::Hit> hits = srch::SearchEvents(doc, "일", kToday);
        bool ordered = true;
        for (size_t i = 0; i + 1 < hits.size(); i++) {
            if (hits[i].score < hits[i + 1].score) ordered = false;
            if (hits[i].score == hits[i + 1].score) {
                const int d1 = std::abs(dc::DaysBetween(kToday, hits[i].date));
                const int d2 = std::abs(dc::DaysBetween(kToday, hits[i + 1].date));
                if (d1 > d2) ordered = false;
            }
        }
        Check(ordered, "점수 → 오늘에서 가까운 날 차례", Num(static_cast<int>(hits.size())));
    }

    // 최대 개수
    {
        dc::Json many = Doc();
        dc::Json& events = many["events"];
        for (int i = 0; i < 60; i++) {
            events.push(Ev(("m" + Num(i)).c_str(), "2026-12-05", "", "반복 업무 일정", "work"));
        }
        const std::vector<srch::Hit> hits = srch::SearchEvents(many, "업무", kToday, 10);
        Check(hits.size() == 10, "max 개수만큼만 돌려준다", Num(static_cast<int>(hits.size())));
    }

    // 날짜 → 달 이동 값
    {
        Check(vc::MonthShiftFor(kToday, dc::Date{2027, 2, 7}) == 2, "2027-02 는 +2 달");
        Check(vc::MonthShiftFor(kToday, dc::Date{2025, 11, 30}) == -13, "2025-11 은 -13 달");
        Check(vc::MonthShiftFor(kToday, kToday) == 0, "같은 달은 0");
    }

    // 글자 자르기 — UTF-8 중간에서 끊지 않는다
    {
        const std::string s = "가나다라마";
        Check(srch::Utf8Count(s) == 5, "글자 수 5");
        Check(srch::Utf8Prefix(s, 2) == "가나", "앞 두 글자");
        const std::string snip = srch::Snippet("앞부분 자재 발주 확인 뒷부분", 10, 4, 8);
        Check(snip.find("발주") != std::string::npos, "발췌에 맞은 말이 남는다", snip);
    }
}

// ── 검색 창의 줄 자리 ─────────────────────────────────
static void TestSearchDialog() {
    const int dpis[] = {96, 120, 144, 168};
    for (int dpi : dpis) {
        const srch::DialogMetrics m = srch::DialogLayout(dpi);
        const std::string tag = "DPI " + Num(dpi);
        Check(m.w > 0 && m.h > 0, "검색 창 크기 (" + tag + ")");
        Check(m.field.x >= 0 && m.field.r() <= m.w, "입력칸이 창 안 (" + tag + ")");
        Check(m.field.h >= vc::DpAt(34, dpi), "입력칸이 손가락으로 누를 만한 높이 (" + tag + ")");
        Check(m.list.y > m.field.b(), "목록이 입력칸 아래 (" + tag + ")");
        Check(m.list.b() < m.close.y, "목록이 닫기 단추 위 (" + tag + ")");
        Check(m.close.r() <= m.w && m.close.b() <= m.h, "닫기 단추가 창 안 (" + tag + ")");
        Check(m.rows >= 4, "줄이 4개 이상 보인다 (" + tag + ")", Num(m.rows));
        Check(m.list.h >= m.rows * m.rowH, "목록 높이가 보이는 줄을 담는다 (" + tag + ")");

        // y → 줄 번호, 줄 → y 가 서로 맞는다 (RowTopY 는 전체 번호, RowIndexAtY 는 보이는 번호)
        for (int scroll : {0, 3}) {
            for (int i = 0; i < m.rows; i++) {
                const int top = srch::RowTopY(m, scroll + i, scroll);
                const int y = top + m.rowH / 2;
                if (y < m.list.y || y >= m.list.b()) continue;
                const int got = srch::RowIndexAtY(m, y);
                Check(got == i, "누른 y 가 그 줄로 (" + tag + ", scroll " + Num(scroll) + ")",
                      Num(got) + " vs " + Num(i));
                Check(top == m.list.y + i * m.rowH, "줄 자리가 스크롤 만큼만 밀린다 (" + tag + ")",
                      Num(top) + " vs " + Num(m.list.y + i * m.rowH));
            }
        }
        Check(srch::RowIndexAtY(m, m.list.y - 1) == -1, "목록 위는 줄이 아니다 (" + tag + ")");
        Check(srch::RowIndexAtY(m, m.close.y) == -1, "닫기 단추 자리는 줄이 아니다 (" + tag + ")");

        // 스크롤 범위
        Check(srch::ClampScroll(-5, 30, m) == 0, "스크롤은 0 아래로 안 간다 (" + tag + ")");
        Check(srch::ClampScroll(999, 30, m) == 30 - m.rows, "스크롤 최대 (" + tag + ")");
        Check(srch::ClampScroll(999, 3, m) == 0, "결과가 적으면 스크롤 없음 (" + tag + ")");
        // 고른 줄이 보이게
        Check(srch::ScrollToShow(0, 12, 30, m) == 12 - m.rows + 1, "아래로 고르면 따라 내려간다 (" + tag + ")");
        Check(srch::ScrollToShow(10, 2, 30, m) == 2, "위로 고르면 따라 올라간다 (" + tag + ")");
        Check(srch::ScrollToShow(0, 0, 3, m) == 0, "결과가 적으면 그대로 (" + tag + ")");
    }
}

// ── 찾은 일정은 그 날 목록에서 강조된다 ─────────────────
static void TestHighlight() {
    const dc::Json doc = Doc();
    const vc::Frame f = Build(doc, 1200, 620, 96, 100, Zones(), "e2");
    int highlighted = 0;
    int wrong = 0;
    for (const auto& r : f.rows) {
        if (!r.highlight) continue;
        highlighted++;
        if (r.id != "e2") wrong++;
    }
    Check(highlighted == 1, "목록에서 한 줄만 강조된다", Num(highlighted));
    Check(wrong == 0, "강조는 찾은 일정(e2)에만");
    // 강조가 없으면 아무 줄도 강조되지 않는다
    const vc::Frame g = Build(doc, 1200, 620, 96, 100, Zones(), "");
    int none = 0;
    for (const auto& r : g.rows) {
        if (r.highlight) none++;
    }
    Check(none == 0, "강조하지 않으면 아무 줄도 강조되지 않는다");
}

int main() {
    TestHeaderGroup();
    TestSearch();
    TestSearchDialog();
    TestHighlight();
    std::printf("\nv1.0.32 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
