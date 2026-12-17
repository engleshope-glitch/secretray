// v1.0.36 단위 테스트 — 상단 헤더(월 이동 줄) 정렬 개선
//
//   김진현 님 피클 요청(2026-12-18 · 단톡방 674~675)
//     "바탕화면 달력은 제일 위 2026년 12월 이라고 되있는 부분이 너무 한쪽으로 치우쳐져있어
//      달력의 중간으로 배치하고 양쪽 화살표(월 이동)하는 버튼을 여백을 줘서 공간을 주면 좋겟고
//      오늘날짜로 돌아오는 버튼은 달력의 오른쪽 끝에 배치하면 좋겠어"
//
//   확인하는 것
//     1  제목(`2026년 12월` + `이 달 N건`)이 **달력 칸의 가로 가운데**에 선다(창 전체 기준이 아니다)
//     2  ◀ · ▶ 는 제목 좌우에 **같은 여백**(가운데 정렬일 때 Dp(18), 좁으면 줄이되 Dp(6) 이상)
//     3  `오늘` 단추는 **달력 칸의 오른쪽 끝**(툴바 아이콘 줄은 넘지 않는다)에 선다
//     4  어떤 창 폭·DPI·글자 크기·패널 배치에서도 머리말 단추가 겹치지 않고 머리말 안에 있다
//     5  아주 좁은 창에서는 왼쪽 차례로 물러서되(제목 `12월`), 오늘은 그래도 달력 오른쪽 끝
//     6  넓은 창에서 예전(v1.0.32)처럼 한쪽에 몰리지 않는다 — 실제 배치(목록이 오른쪽)에서 확인
//
//   g++ -std=c++17 -O2 -o test_v1036 tests/test_v1036.cpp native/src/core.cpp native/src/json.cpp \
//       native/src/astro.cpp native/src/terms.cpp native/src/lunar.cpp native/src/holidays.cpp
#include <algorithm>
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/font_core.h"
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

static dc::Json Ev(const char* id, const char* date, const char* time, const char* title,
                   const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("endDate", dc::Json(""));
    e.set("time", dc::Json(time));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("memo", dc::Json(""));
    e.set("rrule", dc::Json(""));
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
    for (int d = 1; d <= 26; d++) {
        char date[16];
        std::snprintf(date, sizeof(date), "2026-12-%02d", d);
        events.push(Ev(("e" + Num(d)).c_str(), date, "09:00", "일정", "work"));
    }
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    cats.push(Cat("work", "업무", "blue"));
    cats.push(Cat("personal", "개인", "green"));
    cats.push(Cat("anniversary", "기념일", "rose"));
    doc.set("eventCategories", cats);
    doc.set("deletedEvents", dc::Json::Array());
    return doc;
}

static const dc::Date kToday{2026, 12, 18};

static vc::Frame Build(const dc::Json& doc, int w, int h, int dpi = 96, int scale = 100,
                       int z0 = vc::ZoneCenter, int z1 = vc::ZoneHidden,
                       int z2 = vc::ZoneRight, bool showTodos = false) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = scale;
    in.fontFamily = fc::kFaceRound;
    in.today = kToday;
    in.selected = kToday;
    in.monthShift = 0;
    in.eventFilter = "all";
    in.showTodos = showTodos;
    in.clickThrough = false;
    in.layout.zone[vc::kPanelCalendar] = z0;
    in.layout.zone[vc::kPanelTodo] = z1;
    in.layout.zone[vc::kPanelList] = z2;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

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

// 오늘 단추가 설 수 있는 달력 칸 오른쪽 한계 — 툴바 아이콘 줄 왼쪽(Dp(6) 띄움)과 달력 오른쪽 중 작은 쪽
static int NavLimit(const vc::Frame& f, int dpi) {
    const int calR = f.calShown ? f.calPanel.r : f.header.r;
    return std::min(calR, f.rSearch.l - vc::DpAt(6, dpi));
}

// ── 1) 실제 배치(목록이 오른쪽) — 제목 가운데 · 화살표 여백 · 오늘 오른쪽 끝 ──
static void TestWideRealLayout() {
    const dc::Json doc = Doc();
    const int dpis[] = {96, 120, 144, 168};
    for (int dpi : dpis) {
        for (int widthDp : {820, 1200, 1640, 1920}) {
            const int w = vc::DpAt(widthDp, dpi);
            const int h = vc::DpAt(900, dpi);
            const vc::Frame f = Build(doc, w, h, dpi, 100, vc::ZoneCenter, vc::ZoneHidden,
                                      vc::ZoneRight, false);
            const std::string tag = "실배치 " + Num(widthDp) + "dp DPI " + Num(dpi);
            Check(f.calShown && f.listShown, "달력·목록 패널이 보인다 (" + tag + ")");
            Check(f.navCentered, "넓은 창은 제목이 달력 가운데 (" + tag + ")");

            const int calCx = (f.calPanel.l + f.calPanel.r) / 2;
            Check(std::abs(f.rTitle.cx() - calCx) <= 1,
                  "제목이 달력 칸 가로 가운데 (" + tag + ")",
                  Num(f.rTitle.cx()) + " vs " + Num(calCx));

            const int gL = f.rTitle.l - f.rPrev.r;
            const int gR = f.rNext.l - f.rTitle.r;
            Check(gL == gR, "◀·제목·▶ 간격 좌우 같다 (" + tag + ")", Num(gL) + " / " + Num(gR));
            Check(gL >= vc::DpAt(12, dpi), "화살표와 제목 사이 여백이 넉넉하다 (" + tag + ")",
                  Num(gL));

            const int limit = NavLimit(f, dpi);
            Check(f.rToday.r == limit - vc::DpAt(4, dpi),
                  "오늘 단추 오른쪽 끝 = 달력 칸 오른쪽 끝 (" + tag + ")",
                  Num(f.rToday.r) + " vs " + Num(limit));
            Check(f.rToday.r <= f.rSearch.l, "오늘 단추가 툴바 아이콘을 침범하지 않는다 (" + tag + ")");
            Check(f.rToday.l > f.rNext.r, "오늘 단추는 ▶ 오른쪽 (" + tag + ")");
            Check(f.titleCompact.empty(), "넓은 창에서는 '2026년 12월' 그대로 (" + tag + ")");

            // 머리말 안에 있고 겹치지 않는다
            const std::vector<HeadItem> items = HeaderItems(f);
            for (size_t i = 0; i + 1 < items.size(); i++) {
                Check(items[i].rc.r <= items[i + 1].rc.l + 1,
                      std::string("머리말 단추가 겹치지 않는다: ") + items[i].name + " ↔ " +
                          items[i + 1].name + " (" + tag + ")");
            }
            Check(f.rPrev.l >= f.calPanel.l, "◀ 가 달력 칸 왼쪽 안 (" + tag + ")");
            Check(f.rToday.b <= f.catRow.t + 1, "오늘 단추가 분류 칩 줄 위 (" + tag + ")");
        }
    }
}

// ── 2) 다섯 가지 패널 배치에서도 같은 규칙 ─────────────────────
static void TestLayouts() {
    const dc::Json doc = Doc();
    struct Z { int a, b, c; bool todo; };
    const Z zs[5] = {
        {vc::ZoneCenter, vc::ZoneRight, vc::ZoneBottom, true},
        {vc::ZoneCenter, vc::ZoneRight, vc::ZoneRight, true},
        {vc::ZoneCenter, vc::ZoneRight, vc::ZoneHidden, true},
        {vc::ZoneCenter, vc::ZoneHidden, vc::ZoneBottom, false},
        {vc::ZoneLeft, vc::ZoneRight, vc::ZoneBottom, true},
    };
    for (int i = 0; i < 5; i++) {
        const std::string tag = "배치 " + Num(i);
        const vc::Frame f = Build(doc, 1200, 820, 96, 100, zs[i].a, zs[i].b, zs[i].c, zs[i].todo);
        Check(f.navCentered, "제목이 달력 가운데 (" + tag + ")");
        Check(std::abs(f.rTitle.cx() - (f.calPanel.l + f.calPanel.r) / 2) <= 1,
              "제목 중심 = 달력 중심 (" + tag + ")",
              Num(f.rTitle.cx()) + " vs " + Num((f.calPanel.l + f.calPanel.r) / 2));
        const int limit = NavLimit(f, 96);
        Check(f.rToday.r == limit - vc::DpAt(4, 96), "오늘 단추가 달력 오른쪽 끝 (" + tag + ")",
              Num(f.rToday.r) + " vs " + Num(limit));
        Check(f.rTitle.l - f.rPrev.r == f.rNext.l - f.rTitle.r, "화살표 간격 좌우 같다 (" + tag + ")");
        const std::vector<HeadItem> items = HeaderItems(f);
        for (size_t k = 0; k + 1 < items.size(); k++) {
            Check(items[k].rc.r <= items[k + 1].rc.l + 1,
                  std::string("겹치지 않는다: ") + items[k].name + " ↔ " + items[k + 1].name +
                      " (" + tag + ")");
        }
    }
}

// ── 3) 창 폭 · DPI · 글자 크기 전수 — 겹침·잘림 없음 ───────────
static void TestMatrix() {
    const dc::Json doc = Doc();
    const int widths[] = {380, 400, 420, 548, 620, 820, 1200, 1600, 1920};
    const int dpis[] = {96, 120, 144, 168};
    const int scales[] = {85, 100, 115, 130};
    int centered = 0, fallback = 0;
    for (int widthDp : widths) {
        for (int dpi : dpis) {
            const int w = vc::DpAt(widthDp, dpi);
            for (int scale : scales) {
                for (int todo = 0; todo < 2; todo++) {
                    const std::string tag = "창 " + Num(widthDp) + "dp DPI " + Num(dpi) +
                                            " 글자 " + Num(scale) + "% 할일 " + Num(todo);
                    const vc::Frame f = Build(doc, w, vc::DpAt(620, dpi), dpi, scale,
                                              vc::ZoneCenter, todo ? vc::ZoneRight : vc::ZoneHidden,
                                              vc::ZoneBottom, todo != 0);
                    if (f.navCentered) centered++; else fallback++;
                    Check(!f.rPrev.empty() && !f.rNext.empty() && !f.rToday.empty(),
                          "단추가 있다 (" + tag + ")");
                    Check(f.rTitle.w() > 0, "제목 자리가 있다 (" + tag + ")", Num(f.rTitle.w()));
                    // 차례 — ◀ → 제목 → ▶ → 오늘
                    Check(f.rPrev.r <= f.rTitle.l + 1, "◀ 다음 제목 (" + tag + ")");
                    Check(f.rTitle.r <= f.rNext.l + 1, "제목 다음 ▶ (" + tag + ")");
                    Check(f.rNext.r <= f.rToday.l + 1, "▶ 다음 오늘 (" + tag + ")");
                    // 머리말 안에 있고 오늘은 툴바를 넘지 않는다
                    Check(f.rPrev.l >= f.header.l - 1, "◀ 가 머리말 안 (" + tag + ")");
                    Check(f.rToday.l >= f.header.l - 1 && f.rToday.r <= f.header.r + 1,
                          "오늘 단추가 머리말 안 (" + tag + ")");
                    const int limit = NavLimit(f, dpi);
                    Check(f.rToday.r <= limit + 1 && f.rToday.r >= limit - vc::DpAt(4, dpi) - 1,
                          "오늘 단추가 오른쪽 끝 (" + tag + ")",
                          Num(f.rToday.r) + " vs " + Num(limit));
                    Check(f.rToday.r <= f.rSearch.l + 1, "오늘 단추가 🔍 왼쪽 (" + tag + ")");
                    // 아홉 개 단추 모두 겹치지 않는다
                    const std::vector<HeadItem> items = HeaderItems(f);
                    for (size_t i = 0; i + 1 < items.size(); i++) {
                        Check(items[i].rc.r <= items[i + 1].rc.l + 1,
                              std::string("겹치지 않는다: ") + items[i].name + " ↔ " +
                                  items[i + 1].name + " (" + tag + ")",
                              Num(items[i].rc.r) + " > " + Num(items[i + 1].rc.l));
                    }
                    if (f.navCentered) {
                        Check(std::abs(f.rTitle.cx() - (f.calPanel.l + f.calPanel.r) / 2) <= 1,
                              "가운데 정렬이면 제목이 달력 가운데 (" + tag + ")",
                              Num(f.rTitle.cx()) + " vs " +
                                  Num((f.calPanel.l + f.calPanel.r) / 2));
                        const int gL = f.rTitle.l - f.rPrev.r;
                        const int gR = f.rNext.l - f.rTitle.r;
                        Check(gL == gR, "화살표 간격 좌우 같다 (" + tag + ")", Num(gL) + " / " + Num(gR));
                        Check(gL >= vc::DpAt(6, dpi) - 1 && gL <= vc::DpAt(18, dpi),
                              "화살표 간격 Dp(6)~Dp(18) (" + tag + ")", Num(gL));
                    }
                }
            }
        }
    }
    Check(centered > 0 && fallback > 0, "넓은 창은 가운데 · 좁은 창은 왼쪽 차례가 모두 있다",
          Num(centered) + " / " + Num(fallback));
}

// ── 4) 아주 좁은 창 — 왼쪽 차례, 제목 `12월`, 오늘은 오른쪽 끝 ──
static void TestNarrow() {
    const dc::Json doc = Doc();
    const vc::Frame f = Build(doc, 380, 560, 96, 100, vc::ZoneCenter, vc::ZoneHidden,
                              vc::ZoneBottom, false);
    Check(!f.navCentered, "380dp 창은 왼쪽 차례로 물러선다");
    Check(f.titleCompact == L"12월", "좁은 창 제목은 '12월'");
    const int compactW = vc::MeasureTextPx(f.titleMonth, 18);
    Check(compactW <= f.rTitle.w(), "줄인 제목이 제목 자리에 들어간다",
          Num(compactW) + " > " + Num(f.rTitle.w()));
    Check(f.rPrev.l >= f.calPanel.l, "◀ 가 달력 칸 안에서 시작");
    Check(f.rNext.r <= f.rToday.l - 1, "▶ 와 오늘 사이에 틈이 있다");
    const int limit = NavLimit(f, 96);
    Check(f.rToday.r == limit - vc::DpAt(2, 96) || f.rToday.r == limit - vc::DpAt(1, 96) ||
              f.rToday.r == limit - vc::DpAt(4, 96),
          "좁아도 오늘은 오른쪽 끝", Num(f.rToday.r) + " vs " + Num(limit));
    Check(f.rTitle.l - f.rPrev.r == f.rNext.l - f.rTitle.r,
          "왼쪽 차례에서도 화살표 간격은 좌우 같다");
}

int main() {
    TestWideRealLayout();
    TestLayouts();
    TestMatrix();
    TestNarrow();
    std::printf("\nv1.0.36 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
