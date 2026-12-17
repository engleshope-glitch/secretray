// v1.0.22 단위 테스트 — ① 분류 칩 줄 끝 단추의 글리프(톱니 → ＋) ② 두 칩 줄 단추의 통일
//                        ③ ＋ 가 칩·머리말 단추와 겹치지 않고 2차 단추로 읽히는가
//
//   김진현 님 요청(2026-12-08): "달력 영역의 일정 분류 관리 버튼(⚙)을 ＋ 로 바꿔 주세요."
//     · 자리(달력 패널 오른쪽 끝 · 28×28)와 동작(분류 관리 창)은 v1.0.21 그대로 두고 **글리프만** 바꾼다.
//     · 할 일 패널에도 같은 자리에 같은 단추가 있으므로 함께 ＋ 로 맞춘다(같은 자리·같은 동작).
//       다만 할 일 쪽은 20×24(세로로 긴 알약)여서 ＋ 가 짜부라져 보였다 → 24×24 정사각.
//     · 같은 화면에 `+ 일정`(목록 머리 · 강조색 알약)·`+ 할 일`(패널 머리 · 강조색 알약)가 있으므로
//       칩 줄 단추는 **테두리만 있는 작은 네모 + 흐린 ＋** 로 두어 2차 단추로 읽히게 한다.
//       여기서는 그 둘이 서로 다른 줄에 있고 모양(정사각 vs 알약)이 다르다는 것을 숫자로 확인한다.
//
//   g++ -std=c++17 -O2 -o test_v122 tests/test_v122.cpp native/src/core.cpp \
//       native/src/json.cpp native/src/astro.cpp native/src/terms.cpp \
//       native/src/lunar.cpp native/src/holidays.cpp
#include <cmath>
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
                   const char* title, const char* kind, const char* color = "") {
    dc::Json e = dc::Json::Object();
    e.set("id", dc::Json(id));
    e.set("date", dc::Json(date));
    e.set("time", dc::Json(time));
    e.set("endDate", dc::Json(endDate));
    e.set("endTime", dc::Json(""));
    e.set("title", dc::Json(title));
    e.set("kind", dc::Json(kind));
    e.set("color", dc::Json(color));
    e.set("done", dc::Json(false));
    e.set("rrule", dc::Json(""));
    return e;
}

// 분류 8개짜리 문서 — 좁은 창에서 칩이 둘째 줄로 접히는 화면까지 본다.
static dc::Json MakeDoc(int extraCats = 0) {
    dc::Json doc = dc::Json::Object();
    dc::Json events = dc::Json::Array();
    events.push(Ev("e1", "2026-12-05", "", "", "종일 일정", "work", "blue"));
    events.push(Ev("e2", "2026-12-05", "", "09:00", "시간 일정", "personal", "green"));
    events.push(Ev("e3", "2026-12-03", "2026-12-06", "", "여러 날 일정", "work", "blue"));
    doc.set("events", events);
    dc::Json cats = dc::Json::Array();
    const char* ids[4] = {"work", "personal", "anniversary", "site"};
    const char* names[4] = {"업무", "개인", "기념일", "현장"};
    const char* colors[4] = {"blue", "green", "rose", "teal"};
    for (int i = 0; i < 4; i++) {
        dc::Json c = dc::Json::Object();
        c.set("id", dc::Json(ids[i]));
        c.set("name", dc::Json(names[i]));
        c.set("color", dc::Json(colors[i]));
        cats.push(c);
    }
    for (int i = 0; i < extraCats; i++) {
        dc::Json c = dc::Json::Object();
        const std::string id = "custom" + std::to_string(i);
        const std::string name = "맞춤분류" + std::to_string(i);
        c.set("id", dc::Json(id.c_str()));
        c.set("name", dc::Json(name.c_str()));
        c.set("color", dc::Json("violet"));
        cats.push(c);
    }
    doc.set("eventCategories", cats);
    dc::Json todos = dc::Json::Array();
    for (int i = 0; i < 3; i++) {
        dc::Json t = dc::Json::Object();
        t.set("id", dc::Json(("t" + std::to_string(i)).c_str()));
        t.set("text", dc::Json(("할 일 " + std::to_string(i)).c_str()));
        t.set("kind", dc::Json(i % 2 == 0 ? "work" : "personal"));
        t.set("done", dc::Json(false));
        t.set("createdAt", dc::Json("2026-12-01T00:00:00.000Z"));
        todos.push(t);
    }
    doc.set("todos", todos);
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

static bool Overlap(const vc::VRect& a, const vc::VRect& b) {
    if (a.empty() || b.empty()) return false;
    return a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
}

int main() {
    // ── 1) ＋ 도형 — 가운데가 채워지고 네 귀퉁이는 비어 있다 ──────────
    {
        const int sizes[] = {20, 24, 28, 36};
        for (int size : sizes) {
            const int arm = dc::PlusArmFor(size);
            const int thick = dc::PlusThickFor(size);
            const std::string tag = " (size " + std::to_string(size) + ")";
            Check(arm >= 3, "＋ 팔 길이가 있다" + tag, std::to_string(arm));
            Check(thick >= 2, "＋ 팔 굵기가 있다" + tag, std::to_string(thick));
            Check(thick < arm, "＋ 팔이 네모가 아니다(굵기 < 길이)" + tag,
                  std::to_string(thick) + " vs " + std::to_string(arm));
            Check(arm * 2 + 1 <= size - 2, "＋ 가 단추 안에 여백을 두고 들어간다" + tag,
                  std::to_string(arm * 2 + 1) + " vs " + std::to_string(size));

            const double cx = 50.5, cy = 50.5;
            Check(dc::PlusCoverage(50.0, 50.0, cx, cy, arm, thick) > 0.99, "가운데는 채워진다" + tag);
            Check(dc::PlusCoverage(50.0 + arm - 1.0, 50.0, cx, cy, arm, thick) > 0.9,
                  "오른쪽 팔 끝까지 채워진다" + tag);
            Check(dc::PlusCoverage(50.0, 50.0 - arm + 1.0, cx, cy, arm, thick) > 0.9,
                  "위쪽 팔 끝까지 채워진다" + tag);
            Check(dc::PlusCoverage(50.0 + arm + 1.0, 50.0, cx, cy, arm, thick) <= 0.0,
                  "팔 끝을 넘으면 비어 있다" + tag);
            // 네 귀퉁이(대각선)는 비어 있다 — 이 점이 '톱니/원판'과 ＋ 를 가르는 자리다
            Check(dc::PlusCoverage(50.0 + arm - 1.0, 50.0 + arm - 1.0, cx, cy, arm, thick) <= 0.0,
                  "귀퉁이는 비어 있다" + tag);
            Check(dc::PlusCoverage(50.0 - arm + 1.0, 50.0 + arm - 1.0, cx, cy, arm, thick) <= 0.0,
                  "반대 귀퉁이도 비어 있다" + tag);
            // 팔 두께만큼은 채워지고 그 밖은 비어 있다(가로 팔)
            Check(dc::PlusCoverage(50.0 + arm - 1.0, 50.0 + thick, cx, cy, arm, thick) <= 0.0,
                  "가로 팔 바깥은 비어 있다" + tag);
            // 위·아래·좌·우 대칭 (중심 50.5 기준 — 101 - x 가 거울점)
            const double xr = 50.0 + arm - 1.0;
            const double r = dc::PlusCoverage(xr, 50.0, cx, cy, arm, thick);
            const double l = dc::PlusCoverage(101.0 - xr, 50.0, cx, cy, arm, thick);
            Check(std::fabs(r - l) < 0.01, "좌우가 같다" + tag,
                  std::to_string(r) + " vs " + std::to_string(l));
        }
        // v1.0.20 의 톱니와 확실히 다르다 — 같은 자리(대각선)에서 톱니는 차 있고 ＋ 는 비어 있다.
        const double arm = dc::PlusArmFor(28), thick = dc::PlusThickFor(28);
        const double plusDiag = dc::PlusCoverage(50.0 + 6.0, 50.0 + 6.0, 50.5, 50.5, arm, thick);
        const double gearDiag = dc::GearCoverage(50.0 + 6.0, 50.0 + 6.0, 50.5, 50.5, 10.0, 7.6, 3.4, 8);
        Check(plusDiag <= 0.0 && gearDiag > 0.5, "＋ 는 톱니와 다른 도형이다",
              std::to_string(plusDiag) + " vs " + std::to_string(gearDiag));
    }

    // ── 2) 두 칩 줄 단추 — 같은 ＋ · 정사각 · 줄 오른쪽 끝 ──────────────
    {
        const dc::Json doc = MakeDoc();
        int calSeen = 0, todoSeen = 0;
        for (int i = 0; i < vc::PresetCount; i++) {
            const vc::PanelLayout P = vc::PresetLayout(i);
            for (int width : {1200, 900, 620, 548}) {
                const vc::Frame f = Build(doc, width, 700, P);
                const std::string tag = "프리셋 " + std::to_string(i) + " · 폭 " +
                                        std::to_string(width);
                if (f.calShown && !f.catManage.empty()) {
                    calSeen++;
                    Check(f.catManage.w() == f.catManage.h(), "달력 분류 단추는 정사각 " + tag,
                          std::to_string(f.catManage.w()) + "×" + std::to_string(f.catManage.h()));
                    Check(f.catManage.r == f.calPanel.r, "달력 분류 단추는 달력 패널 오른쪽 끝 " + tag,
                          std::to_string(f.catManage.r) + " vs " + std::to_string(f.calPanel.r));
                    Check(dc::PlusArmFor(f.catManage.w()) * 2 + 1 <= f.catManage.w() - 2,
                          "＋ 가 달력 단추 안에 들어간다 " + tag);
                }
                if (f.todoShown && !f.panelChipsManage.empty()) {
                    todoSeen++;
                    Check(f.panelChipsManage.w() == f.panelChipsManage.h(),
                          "할 일 분류 단추도 정사각(v1.0.22) " + tag,
                          std::to_string(f.panelChipsManage.w()) + "×" +
                              std::to_string(f.panelChipsManage.h()));
                    Check(f.panelChipsManage.r == f.panelChips.r,
                          "할 일 분류 단추는 칩 줄 오른쪽 끝 " + tag);
                    Check(f.panelChipsManage.r <= f.panel.r, "할 일 단추가 패널 안 " + tag);
                    Check(dc::PlusArmFor(f.panelChipsManage.w()) * 2 + 1 <=
                              f.panelChipsManage.w() - 2,
                          "＋ 가 할 일 단추 안에 들어간다 " + tag);
                }
                // 칩이 단추를 가리지 않는다(첫 줄은 단추 왼쪽까지만)
                bool clear = true;
                for (const auto& c : f.chips) {
                    if (c.row == 0 && c.rc.r > f.catManage.l) clear = false;
                }
                Check(clear, "달력 칩이 ＋ 를 가리지 않는다 " + tag);
                bool tclear = true;
                for (const auto& c : f.todoChips) {
                    if (c.row == 0 && c.rc.r > f.panelChipsManage.l) tclear = false;
                }
                Check(tclear, "할 일 칩이 ＋ 를 가리지 않는다 " + tag);
            }
        }
        Check(calSeen > 0 && todoSeen > 0, "달력·할 일 두 칩 줄 단추를 모두 확인했다",
              std::to_string(calSeen) + " · " + std::to_string(todoSeen));
    }

    // ── 3) ＋ 는 2차 단추 — 머리말의 `+ 일정`·`+ 할 일`(강조색 알약)과 다른 줄·다른 모양 ──
    {
        const dc::Json doc = MakeDoc();
        vc::PanelLayout L;   // 기본 배치(달력 가운데 · 할 일 오른쪽 · 목록 아래)
        const vc::Frame f = Build(doc, 1200, 700, L);
        Check(f.todoShown && !f.panelAdd.empty() && !f.panelChipsManage.empty(),
              "할 일 패널의 머리말 단추와 칩 줄 단추가 모두 있다");
        Check(f.panelAdd.b <= f.panelChips.t, "머리말 단추는 칩 줄 **위** 줄에 있다",
              std::to_string(f.panelAdd.b) + " vs " + std::to_string(f.panelChips.t));
        Check(!Overlap(f.panelAdd, f.panelChipsManage), "두 단추가 겹치지 않는다");
        Check(f.panelAdd.w() >= f.panelAdd.h() * 2, "머리말 단추는 글자가 든 알약(가로로 길다)",
              std::to_string(f.panelAdd.w()) + "×" + std::to_string(f.panelAdd.h()));
        Check(f.panelChipsManage.w() == f.panelChipsManage.h(),
              "칩 줄 단추는 정사각(글자 없이 ＋ 만)");
        Check(f.panelChipsManage.h() <= f.panelAdd.h(), "칩 줄 단추가 머리말 단추보다 크지 않다",
              std::to_string(f.panelChipsManage.h()) + " vs " + std::to_string(f.panelAdd.h()));
        // 달력 쪽 — 목록 머리의 `+ 일정` 은 아래층 목록에 있고, 칩 줄 단추는 위쪽이다.
        Check(f.addBtn.t > f.catManage.b + 100, "달력 칩 줄 ＋ 와 `+ 일정` 은 서로 멀리 있다",
              std::to_string(f.catManage.b) + " → " + std::to_string(f.addBtn.t));
        Check(!Overlap(f.addBtn, f.catManage), "달력 ＋ 와 `+ 일정` 이 겹치지 않는다");
        Check(f.addBtn.w() >= f.addBtn.h() * 2, "`+ 일정` 은 글자가 든 알약",
              std::to_string(f.addBtn.w()) + "×" + std::to_string(f.addBtn.h()));
    }

    // ── 4) 좁은 창에서 칩이 두 줄로 접혀도 ＋ 는 제자리 ─────────────────
    {
        const dc::Json doc = MakeDoc(4);   // 분류 8개 → 620 폭에서 둘째 줄
        vc::PanelLayout L;
        const vc::Frame f = Build(doc, 620, 700, L);
        Check(f.catRows >= 2 || f.chipsHidden > 0, "좁은 창에서 칩이 접히거나 숨는다",
              std::to_string(f.catRows));
        Check(f.catManage.r == f.calPanel.r && f.catManage.w() == f.catManage.h(),
              "접혀도 ＋ 는 달력 패널 끝의 정사각");
        bool clear = true;
        for (const auto& c : f.chips) {
            if (c.row == 0 && c.rc.r > f.catManage.l) clear = false;
        }
        Check(clear, "둘째 줄로 접혀도 첫 줄 칩이 ＋ 를 침범하지 않는다");
        Check(f.catRow.r <= f.calPanel.r, "칩 줄이 달력 패널을 넘지 않는다");
    }

    // ── 5) 144dpi — ＋ 도 단추와 함께 커진다(비율 유지) ────────────────
    {
        const dc::Json doc = MakeDoc();
        vc::PanelLayout L;
        const vc::Frame f96 = Build(doc, 1200, 700, L, 96);
        const vc::Frame f144 = Build(doc, 1200, 700, L, 144);
        Check(f144.catManage.w() > f96.catManage.w(), "144dpi 에서 단추가 커진다",
              std::to_string(f96.catManage.w()) + " → " + std::to_string(f144.catManage.w()));
        Check(dc::PlusArmFor(f144.catManage.w()) > dc::PlusArmFor(f96.catManage.w()),
              "＋ 도 함께 커진다(비율 32%)");
        Check(f144.catManage.w() == f144.catManage.h(), "144dpi 에서도 정사각");
        Check(f144.panelChipsManage.w() == f144.panelChipsManage.h(),
              "144dpi 에서도 할 일 단추가 정사각");
    }

    std::printf("\nv1.0.22 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
