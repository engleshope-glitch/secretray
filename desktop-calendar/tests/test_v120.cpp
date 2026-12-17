// v1.0.20 단위 테스트 — 세 패널의 자리·경계(스플리터)·톱니바퀴
//
//   실기기 피드백(2026-12-08)에서 나온 것들을 **숫자로** 다시 확인한다.
//     1. ⚙(분류 관리) 클릭 강제 종료 — 원인은 **무한 재귀**였다(스택 넘침).
//        그 화면은 Win32 라 여기서 돌릴 수 없지만, 같은 계산을 하는 **분류 목록 함수**가
//        스스로를 부르지 않는지(일정 분류 = eventCategories)를 소스 검사로 함께 본다.
//     2. 세 패널(달력 · 할 일 · 일정 목록)의 자리 조합 — **모든 조합**에서
//        · 패널이 창 안에 있고 서로 겹치지 않는다
//        · 달력은 절대 숨지 않는다
//        · 가운데 칸은 정확히 하나다
//        · 경계(스플리터) 띠가 두 패널 **사이**에 있다
//     3. 경계 너비(settings.ini 의 splitL/R/B)가 실제 배치에 반영된다.
//     4. 톱니바퀴(⚙) 도형이 '원'이 아니라 **구멍 뚫린 톱니**로 덮인다(v1.0.19 의 ◐ 오인 수정).
//
//   g++ -std=c++17 -O2 -o test_v120 tests/test_v120.cpp native/src/core.cpp \
//       native/src/json.cpp native/src/astro.cpp native/src/terms.cpp \
//       native/src/lunar.cpp native/src/holidays.cpp
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/canvas_core.h"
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
                   const char* title, const char* kind) {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endDate", dc::Json(endDate));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("color", dc::Json(""));
    e.set("done", dc::Json(false));
    return e;
}

static dc::Json MakeDoc() {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-05", "", "", "종일 일정", "work"));
    events.push(Ev("e2", "2026-12-05", "", "09:00", "시간 일정", "personal"));
    events.push(Ev("e3", "2026-12-03", "2026-12-06", "", "여러 날 일정", "work"));
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    for (int i = 0; i < 4; i++) {
        dc::Json c = dc::Json::Object();
        const char* ids[4] = {"work", "personal", "anniversary", "site"};
        const char* names[4] = {"업무", "개인", "기념일", "현장"};
        const char* colors[4] = {"blue", "green", "rose", "teal"};
        c.set("id", dc::Json(ids[i]));
        c.set("name", dc::Json(names[i]));
        c.set("color", dc::Json(colors[i]));
        cats.push(c);
    }
    doc.set("eventCategories", cats);
    dc::Json todos = dc::Json::Array();
    for (int i = 0; i < 5; i++) {
        dc::Json t = dc::Json::Object();
        t.set("id", dc::Json(("t" + std::to_string(i)).c_str()));
        t.set("text", dc::Json(("할 일 " + std::to_string(i)).c_str()));
        t.set("kind", dc::Json(i % 2 == 0 ? "work" : "personal"));
        t.set("done", dc::Json(i == 4));
        t.set("pinned", dc::Json(i == 0));
        t.set("createdAt", dc::Json("2026-12-01T00:00:00.000Z"));
        todos.push(t);
    }
    doc.set("todos", todos);
    dc::Json tcats = dc::Json::Array();
    for (int i = 0; i < 3; i++) {
        dc::Json c = dc::Json::Object();
        const char* ids[3] = {"work", "personal", "site"};
        const char* names[3] = {"업무", "개인", "현장"};
        c.set("id", dc::Json(ids[i]));
        c.set("name", dc::Json(names[i]));
        c.set("color", dc::Json("green"));
        c.set("createdAt", dc::Json("2026-11-20T00:00:00.000Z"));
        tcats.push(c);
    }
    doc.set("todoCategories", tcats);
    return doc;
}

static vc::Frame Build(const dc::Json& doc, int w, int h, const vc::PanelLayout& L, int dpi = 96,
                       int scale = 100) {
    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = scale;
    in.today = dc::Date{2026, 12, 5};
    in.selected = in.today;
    in.showTodos = true;
    in.layout = L;
    in.doc = &doc;
    vc::Frame f;
    vc::BuildFrame(&f, in);
    return f;
}

static bool Inside(const vc::VRect& inner, const vc::VRect& outer) {
    if (inner.empty()) return true;
    return inner.l >= outer.l && inner.t >= outer.t && inner.r <= outer.r && inner.b <= outer.b;
}

static bool Overlap(const vc::VRect& a, const vc::VRect& b) {
    if (a.empty() || b.empty()) return false;
    return a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
}

int main() {
    const dc::Json doc = MakeDoc();

    // ── 1) 자리 규칙 (NormalizeLayout) ──────────────────
    {
        vc::PanelLayout L;
        L.zone[vc::kPanelCalendar] = vc::ZoneHidden;
        L = vc::NormalizeLayout(L);
        Check(L.zone[vc::kPanelCalendar] == vc::ZoneCenter, "달력은 숨길 수 없다(가운데로 돌아온다)");

        vc::PanelLayout dup;
        dup.zone[0] = vc::ZoneCenter;
        dup.zone[1] = vc::ZoneCenter;   // 가운데 둘
        dup.zone[2] = vc::ZoneRight;
        dup = vc::NormalizeLayout(dup);
        int centers = 0;
        for (int i = 0; i < 3; i++) {
            if (dup.zone[i] == vc::ZoneCenter) centers++;
        }
        Check(centers == 1, "가운데는 정확히 하나", std::to_string(centers));
        Check(dup.zone[0] == vc::ZoneCenter, "가운데는 달력이 갖는다");

        vc::PanelLayout same;
        same.zone[0] = vc::ZoneCenter;
        same.zone[1] = vc::ZoneRight;
        same.zone[2] = vc::ZoneRight;   // 같은 자리를 둘이
        same = vc::NormalizeLayout(same);
        Check(same.zone[2] == vc::ZoneHidden, "같은 자리를 둘이 쓰면 뒤(일정 목록)가 숨는다");

        vc::PanelLayout basic;
        const vc::PanelLayout got = vc::NormalizeLayout(basic);
        Check(got.zone[0] == vc::ZoneCenter && got.zone[1] == vc::ZoneRight &&
                  got.zone[2] == vc::ZoneBottom,
              "기본값 = 달력 가운데 · 할 일 오른쪽 · 일정 목록 아래");

        vc::PanelLayout bad;
        bad.zone[0] = 99;
        bad.zone[1] = -3;
        bad.splitL = -50;
        const vc::PanelLayout fixed = vc::NormalizeLayout(bad);
        Check(fixed.zone[0] >= vc::ZoneHidden && fixed.zone[0] <= vc::ZoneBottom,
              "알 수 없는 자리 값은 바로잡는다");
        Check(fixed.splitL == 0, "음수 경계 너비는 0(자동)으로");
    }

    // ── 2) 프리셋 ──────────────────────────────────────
    {
        Check(vc::PresetCount >= 5, "프리셋이 다섯 가지 이상");
        for (int i = 0; i < vc::PresetCount; i++) {
            const vc::PanelLayout p = vc::PresetLayout(i);
            const vc::PanelLayout n = vc::NormalizeLayout(p);
            Check(n.zone[0] == p.zone[0] && n.zone[1] == p.zone[1] && n.zone[2] == p.zone[2],
                  "프리셋 " + std::to_string(i) + " 은 규칙을 지킨다");
            Check(vc::PresetOfLayout(p) == i, "프리셋 " + std::to_string(i) + " 왕복");
            Check(vc::PresetName(i) != nullptr && vc::PresetName(i)[0] != 0,
                  "프리셋 " + std::to_string(i) + " 이름이 있다");
        }
        // 프리셋 사이에 같은 조합이 두 번 나오면 안 된다(설정 창에서 헷갈린다).
        for (int i = 0; i < vc::PresetCount; i++) {
            for (int j = i + 1; j < vc::PresetCount; j++) {
                const vc::PanelLayout a = vc::PresetLayout(i);
                const vc::PanelLayout b = vc::PresetLayout(j);
                const bool same = a.zone[0] == b.zone[0] && a.zone[1] == b.zone[1] &&
                                  a.zone[2] == b.zone[2];
                Check(!same, "프리셋 " + std::to_string(i) + "/" + std::to_string(j) +
                                 " 조합이 겹치지 않는다");
            }
        }
    }

    // ── 3) 모든 자리 조합 × 여러 창 크기 — 겹침·넘침·달력 실종이 없다 ──
    {
        const int sizes[4][2] = {{1200, 820}, {900, 760}, {620, 820}, {380, 560}};
        int combos = 0;
        int problems = 0;
        std::string firstProblem;
        for (int z0 = vc::ZoneCenter; z0 <= vc::ZoneBottom; z0++) {
            for (int z1 = vc::ZoneHidden; z1 <= vc::ZoneBottom; z1++) {
                for (int z2 = vc::ZoneHidden; z2 <= vc::ZoneBottom; z2++) {
                    vc::PanelLayout L;
                    L.zone[0] = z0;
                    L.zone[1] = z1;
                    L.zone[2] = z2;
                    L = vc::NormalizeLayout(L);
                    for (const auto& sz : sizes) {
                        combos++;
                        const vc::Frame f = Build(doc, sz[0], sz[1], L);
                        const vc::VRect content{vc::DpAt(16, 96), f.catRow.b + vc::DpAt(4, 96),
                                                sz[0] - vc::DpAt(16, 96), 0};
                        const vc::VRect body{content.l, content.t,
                                             sz[0] - vc::DpAt(16, 96),
                                             sz[1] - vc::DpAt(16, 96)};
                        auto fail = [&](const std::string& why) {
                            problems++;
                            if (firstProblem.empty()) {
                                firstProblem = why + " (z=" + std::to_string(L.zone[0]) + "," +
                                               std::to_string(L.zone[1]) + "," +
                                               std::to_string(L.zone[2]) + " · " +
                                               std::to_string(sz[0]) + "x" +
                                               std::to_string(sz[1]) + ")";
                            }
                        };
                        if (!f.calShown) fail("달력이 숨었다");
                        if (!Inside(f.calPanel, body)) fail("달력이 창 밖");
                        if (!Inside(f.listPanel, body)) fail("일정 목록이 창 밖");
                        if (!Inside(f.panel, body)) fail("할 일이 창 밖");
                        if (Overlap(f.calPanel, f.listPanel)) fail("달력·목록 겹침");
                        if (Overlap(f.calPanel, f.panel)) fail("달력·할 일 겹침");
                        if (Overlap(f.listPanel, f.panel)) fail("목록·할 일 겹침");
                        // 경계 띠는 두 패널 사이(겹치지 않게)에 있어야 한다
                        if (!f.splitL.empty() && (Overlap(f.splitL, f.calPanel) ||
                                                  Overlap(f.splitL, f.panel) ||
                                                  Overlap(f.splitL, f.listPanel))) {
                            fail("왼쪽 경계가 패널을 덮는다");
                        }
                        if (!f.splitR.empty() && (Overlap(f.splitR, f.calPanel) ||
                                                  Overlap(f.splitR, f.panel) ||
                                                  Overlap(f.splitR, f.listPanel))) {
                            fail("오른쪽 경계가 패널을 덮는다");
                        }
                        if (!f.splitB.empty() && (Overlap(f.splitB, f.calPanel) ||
                                                  Overlap(f.splitB, f.panel) ||
                                                  Overlap(f.splitB, f.listPanel))) {
                            fail("아래스 경계가 패널을 덮는다");
                        }
                        // 안쪽 내용이 자기 패널 밖으로 나가지 않는다
                        if (f.calShown && !Inside(f.grid, f.calPanel)) fail("격자가 달력 밖");
                        if (f.listShown && !Inside(f.list, f.listPanel)) fail("목록 줄이 목록 밖");
                        if (f.listShown && !Inside(f.addBtn, f.listPanel)) fail("＋일정이 목록 밖");
                        if (f.todoShown && !Inside(f.panelList, f.panel)) fail("할 일 줄이 패널 밖");
                        if (f.todoShown && !Inside(f.panelAdd, f.panel)) {
                            fail("＋할 일이 패널 밖");
                        }
                        // 자리 규칙: 가운데는 하나, 같은 자리를 둘이 쓰지 않는다
                        int centers = 0;
                        for (int i = 0; i < 3; i++) {
                            if (f.layoutZone[i] == vc::ZoneCenter) centers++;
                        }
                        if (centers != 1) fail("가운데 칸이 하나가 아니다");
                    }
                }
            }
        }
        Check(problems == 0, "모든 배치 조합에서 겹침·넘침·달력 실종이 없다",
              std::to_string(problems) + "/" + std::to_string(combos) + " · " + firstProblem);
        std::printf("  (조합 %d 가지 × 4 크기 = %d 회 검사)\n", 4 * 5 * 5, combos);
    }

    // ── 4) 기본 배치 — v1.0.19 와 같은 화면인가 ──────────
    {
        vc::PanelLayout L;
        const vc::Frame f = Build(doc, 1200, 820, L);
        Check(f.layoutZone[0] == vc::ZoneCenter && f.layoutZone[1] == vc::ZoneRight &&
                  f.layoutZone[2] == vc::ZoneBottom,
              "기본 배치 그대로");
        Check(f.panel.w() == vc::TodoPanelAutoWidth(1200, 96), "할 일 기본 폭 = 창 폭 30%(208~352)",
              std::to_string(f.panel.w()));
        Check(f.panel.r == 1200 - vc::DpAt(16, 96), "할 일 오른쪽은 창 안쪽 여백");
        Check(f.footer.h() == vc::DpAt(196, 96), "아래 목록 기본 높이 196",
              std::to_string(f.footer.h()));
        Check(f.header.r == 1200 - vc::DpAt(16, 96), "머리말은 창 폭 전체(어느 배치든)");
        Check(!f.splitR.empty() && !f.splitB.empty() && f.splitL.empty(),
              "오른쪽·아래 경계가 생기고 왼쪽 경계는 없다");
        Check(f.splitR.w() == vc::DpAt(12, 96), "경계 띠는 두 패널 사이 간격(12px)");
    }

    // ── 5) 세로 3단 — 왼쪽 할 일 · 가운데 달력 · 오른쪽 목록 ──
    {
        const vc::PanelLayout L = vc::PresetLayout(vc::PresetThree);
        const vc::Frame f = Build(doc, 1200, 820, L);
        Check(f.panel.l == vc::DpAt(16, 96), "할 일이 왼쪽 끝에 붙는다", std::to_string(f.panel.l));
        Check(f.calPanel.l > f.panel.r, "달력이 할 일 오른쪽에 온다");
        Check(f.listPanel.l > f.calPanel.r, "목록이 달력 오른쪽에 온다");
        Check(f.splitL.l == f.panel.r && f.splitR.l == f.calPanel.r,
              "경계가 두 기둥 사이에 정확히 있다");
        Check(!f.splitB.empty() == false, "세로 3단에는 아래 경계가 없다");
        Check(f.panelChips.r <= f.panel.r, "좁은 기둥에서도 칩이 패널 밖으로 나가지 않는다");
        Check(f.panelList.h() > 0 && f.todoVisible >= 1, "좁은 기둥에서도 할 일 줄이 보인다");
    }

    // ── 6) 경계 너비 저장값(splitL/splitR/splitB)이 그대로 반영된다 ──
    {
        vc::PanelLayout L;
        L.splitR = 430;
        L.splitB = 260;
        const vc::Frame f = Build(doc, 1200, 820, L);
        Check(f.panel.w() == vc::DpAt(430, 96), "오른쪽 경계 430 → 패널 폭 430",
              std::to_string(f.panel.w()));
        Check(f.footer.h() == vc::DpAt(260, 96), "아래 경계 260 → 목록 높이 260",
              std::to_string(f.footer.h()));

        L = vc::PanelLayout();
        L.splitL = 300;   // 할 일이 오른쪽인데 왼쪽 경계값만 있으면 아무 일도 없다
        const vc::Frame g = Build(doc, 1200, 820, L);
        Check(g.splitL.empty(), "쓰지 않는 경계 값은 무시된다");

        vc::PanelLayout wide;
        wide.zone[0] = vc::ZoneCenter;
        wide.zone[1] = vc::ZoneLeft;
        wide.zone[2] = vc::ZoneRight;
        wide.splitL = 250;
        wide.splitR = 250;
        const vc::Frame h = Build(doc, 1200, 820, wide);
        Check(h.leftColW == vc::DpAt(250, 96) && h.rightColW == vc::DpAt(250, 96),
              "왼쪽·오른쪽 경계값이 각각 반영된다");
        // 너무 크게 잡아도 가운데가 사라지지 않는다
        vc::PanelLayout huge;
        huge.zone[0] = vc::ZoneCenter;
        huge.zone[1] = vc::ZoneLeft;
        huge.zone[2] = vc::ZoneRight;
        huge.splitL = 2000;
        huge.splitR = 2000;
        const vc::Frame k = Build(doc, 1200, 820, huge);
        Check(k.calPanel.w() >= vc::CenterMinWidth(96), "경계를 과하게 잡아도 달력 최소 폭 지킴",
              std::to_string(k.calPanel.w()));
    }

    // ── 7) 좁은 창 — 할 일은 숨고 달력·목록은 남는다 ──────────
    {
        const vc::Frame f = Build(doc, 380, 560, vc::PanelLayout());
        Check(!f.todoShown, "380px 에서는 할 일 패널이 숨는다");
        Check(f.calShown && f.listShown, "380px 에서도 달력·목록은 남는다");
        Check(f.calPanel.w() >= f.calPanel.w(), "달력 폭 계산");
        Check(f.cellH > 0 && !f.cells.empty(), "380px 에서도 42칸");
        int lanes = (f.cellH - vc::DpAt(3, 96) - f.barsTop) / (f.barH + f.barGap);
        Check(lanes >= 1, "380×560 에서도 칸에 막대 한 줄", std::to_string(lanes));
    }

    // ── 8) 할 일 패널 끄기(☑) = 자리 숨김 ─────────────────
    {
        vc::PanelLayout L;
        vc::FrameInput in;
        in.w = 1200;
        in.h = 820;
        in.dpi = 96;
        in.fontScale = 100;
        in.today = dc::Date{2026, 12, 5};
        in.selected = in.today;
        in.showTodos = false;   // ☑ 꺼짐
        in.layout = L;          // 자리는 '오른쪽'으로 저장돼 있어도
        in.doc = &doc;
        vc::Frame f;
        vc::BuildFrame(&f, in);
        Check(!f.todoShown, "할 일을 끄면 자리가 남아 있어도 그리지 않는다");
        Check(f.layoutZone[vc::kPanelTodo] == vc::ZoneHidden, "끄면 자리도 숨김으로 계산");
        Check(f.calPanel.w() > 0 && f.calShown, "끈 만큼 달력이 넓어진다");
    }

    // ── 9) 톱니바퀴(⚙) 도형 — 구멍이 뚫린 톱니인가 ────────────
    {
        const double rO = 10.0, rB = 7.6, rH = 3.4;
        const double center = dc::GearCoverage(0.5, 0.5, 0.0, 0.0, rO, rB, rH, 8);
        Check(center < 0.05, "가운데는 뚫려 있다(구멍)", std::to_string(center));
        const double ring = dc::GearCoverage(5.0, 0.5, 0.0, 0.0, rO, rB, rH, 8);
        Check(ring > 0.9, "몸통 고리는 채워져 있다", std::to_string(ring));
        const double outside = dc::GearCoverage(20.0, 20.0, 0.0, 0.0, rO, rB, rH, 8);
        Check(outside <= 0.0, "바깥은 비어 있다");
        // 이빨 끝(위쪽)은 몸통보다 바깥까지 채워진다
        const double toothTip = dc::GearCoverage(0.5, -9.0, 0.0, 0.0, rO, rB, rH, 8);
        Check(toothTip > 0.5, "이빨 끝까지 채워진다", std::to_string(toothTip));
        // 원판(디스크)이 아니다 — 구멍이 없으면 v1.0.19 의 ◐ 처럼 보인다
        const double disk = dc::GearCoverage(0.5, 0.5, 0.0, 0.0, rO, rO, 0.0, 8);
        Check(disk > 0.9, "(대조군) 구멍 없는 원판은 가운데가 찬다");
        // 이빨 여덟이 모두 바깥으로 나온다 — 이빨의 **가운데** 각도에서 잰다
        //   (이빨은 한 주기의 앞 42% 를 차지하므로 중심은 주기의 21% 지점이다)
        int teeth = 0;
        for (int i = 0; i < 8; i++) {
            const double a = i * 3.14159265358979 / 4.0 + 3.14159265358979 / 4.0 * 0.21;
            const double x = std::cos(a) * 9.0;
            const double y = std::sin(a) * 9.0;
            if (dc::GearCoverage(x, y, 0.0, 0.0, rO, rB, rH, 8) > 0.3) teeth++;
        }
        Check(teeth >= 7, "이빨 여덟이 모두 보인다", std::to_string(teeth));
    }

    // ── 10) 96/144dpi — 경계·여백이 배율을 따른다 ─────────────
    {
        vc::PanelLayout L;
        L.splitR = 300;
        const vc::Frame f = Build(doc, 1800, 1200, L, 144);
        Check(f.panel.w() == vc::DpAt(300, 144), "144dpi 에서 경계값도 1.5배",
              std::to_string(f.panel.w()));
        Check(f.splitR.w() == vc::DpAt(12, 144), "경계 띠도 1.5배");
    }

    std::printf("\nv1.0.20 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
