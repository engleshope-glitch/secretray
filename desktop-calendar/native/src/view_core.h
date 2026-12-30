// 화면 배치·내용 계산 — Win32 비의존 (Linux 에서 단위 테스트·미리보기로 그대로 실행)
//
//   v1.0.12 에서 native_view.cpp 의 '배치·내용' 부분을 이 파일로 떼어 냈다.
//   이유: 실기기에서 문제가 된 것은 대부분 **기하(잘림·겹침·이어짐·여백)** 였는데,
//   Windows PC 가 없으면 눈으로 확인할 방법이 없었다. 이제 같은 함수를 Linux 에서 돌려
//   qa/layout_dump 로 좌표를 뽑고, preview_native.py 가 **실제 좌표 그대로** 그림을 그린다.
//   (색과 글꼴만 미리보기 쪽에서 흉내 낸다.)
//
//   v1.0.15 의 화면 — 일정수첩 v1.28 · 일정관리 v1.2.11 의 머리·분류 탭을 따른다.
//     1째 줄: [‹] "2026년 12월" [›]        [오늘 / 24]        [◐ %] [📌] [⚙] [↻]
//             · `오늘` 칸은 **분홍 채움 없는 투명 바탕 + 글자색 1px 테두리** 두 줄 네모
//             · 화살표는 둥근 바탕 없이 글자만
//     2째 줄: 분류 칩 줄 — `전체 12건` · `● 업무 5건` … (eventCategories 그대로, 누르면 거르기)
//     격자  : 오늘 = 칸 전체 파스텔 반투명 채움 · 고른 날 = 한 단계 진한 채움 + 1px 테두리
//             종일 = **배경 없이** 왼쪽 색 막대 + 글자 / 시간 일정 = **분류색 알약** + 흰 글자
//             여러 날 = 아주 옅은 색 띠(이어짐) + 분류색 글자
//     완료  : 제목에 취소선 + 흐림 (일정수첩·일정관리의 is-done 규칙)
//
//   v1.0.16 — 오른쪽 **`할 일` 패널**.
//     · 달력 본체 오른쪽에 나란히, 패널 폭은 창의 30%(최소 208 · 최대 352).
//     · 달력이 340px 보다 좁아지면(창이 아주 좁으면) 패널은 **숨김** — 배치가 찌그러지지 않는다.
//     · 머리말의 `☑` 로 켜고 끈다(settings.ini 의 `todoPanel`).
//
//   v1.0.20 — 세 패널의 **자리**와 경계 너비.
//     · 달력 · 할 일 · 일정 목록을 각각 왼쪽/가운데/오른쪽/아래/숨김 중 한 칸에 둔다(PanelLayout).
//       기본값은 v1.0.16~19 와 같은 화면(달력 가운데 · 할 일 오른쪽 · 일정 목록 아래).
//     · 경계(스플리터)는 마우스로 끌어 너비를 바꾸고 settings.ini 에 남긴다(splitL/splitR/splitB).
//     · 머리말과 분류 칩 줄은 늘 창 위쪽에 있다(달력을 어디로 옮겨도 그대로 쓸 수 있게).
//
//   v1.0.19 — 실기기 피드백 세 가지 + 클릭 통과 안내.
//     1. 분류 칩 이름이 `전... 20건` 으로 잘렸다 → 칩 폭을 **실제 글자 폭**(MeasureTextPx)으로 재고,
//        줄에 다 못 넣으면 **둘째 줄로 접는다**. 두 칩 줄(달력 위·할 일 패널) 끝에 **＋ 분류** 단추(v1.0.22).
//     2. 종일 일정 = 둥근 박스, 시간 일정 = 앞 세로 막대 (v1.0.18 의 반대).
//     3. 박스 안 글자를 **수직 정중앙**에 — 글자의 잉크 상자를 기준으로 맞춘다(native_view 의 DrawTextInk).
//     4. 마우스 클릭 통과 중에는 맨 아래에 단축키 안내 줄(잉크가 아니라 설정이 켜졌을 때만).
#pragma once

#include <algorithm>
#include <cstdlib>
#include <string>
#include <vector>

#include "core.h"
#include "event_cat_core.h"
#include "font_core.h"
#include "holidays.h"
#include "json.h"
#include "palette_core.h"
#include "sync_core.h"
#include "terms.h"
#include "todo_core.h"

namespace vc {

// 분류 색 팔레트 길이 — v1.0.21: 6 → 24 · v1.0.40: 프리셋 48 + 직접 고른 색 32칸.
//   프리셋(이름·값은 dc::ColorDefs())은 [0, kPresetCount), 직접 고른 #RRGGBB 색은
//   문서 순서대로 kPresetCount + 0..31 에 채운다(FillCustomColors). 화면 코드는 둘을 같은 번호로 쓴다.
inline constexpr int kPresetCount = dc::ColorCountValue;
inline constexpr int kCustomSlots = 32;
inline constexpr int kPaletteCount = kPresetCount + kCustomSlots;

// ── 색 ─────────────────────────────────────────────
struct VColor {
    int r = 0, g = 0, b = 0;
    VColor() = default;
    VColor(int rr, int gg, int bb) : r(rr), g(gg), b(bb) {}
};

struct Palette {
    bool dark = true;
    VColor bg1, bg2;       // 카드 그라데이션
    VColor text, muted, line;
    VColor accent, accentSoft;
    VColor sunday, saturday, term;
    VColor hover, selFill;   // 머리말 버튼·선택한 날
    VColor bar[kPaletteCount];        // 분류의 기본 색(테두리·막대·칩) — v1.0.21: 24색
    VColor barText[kPaletteCount];    // (v1.0.17 부터 쓰지 않음 — 시간 일정도 barFg 글씨)
    VColor barFg[kPaletteCount];      // 글자·왼쪽 막대·분류 점(밝은 색)
    VColor barSoft[kPaletteCount];    // 여러 날 띠(아주 옅은 색)
    VColor todayFill;        // 오늘 칸 파스텔 채움
    VColor selRing;          // 고른 날 테두리
    VColor chipFill;         // 고른 분류 칩 바탕
    VColor addBtn;
    VColor onAddBtn;
    VColor divider;
    VColor panel;          // v1.0.16: 오른쪽 할 일 패널 판(카드보다 살짝 다른 톤)
};

// v1.0.15 디자인 — 일정수첩 v1.28 의 분류 색을 그대로 옮긴다.
//   · 시간 일정 = 연한 분류색 바탕(아주 옅게) + 얇은 분류색 테두리 + 분류색 글씨 (v1.0.17)
//   · 종일·시간 글씨 = 분류의 밝은 색(barFg) — 배경 없이도 분류를 알아본다
//   · 여러 날 띠 = 같은 분류색을 아주 옅게(카드 위에 겹쳐도 '채운 알약'으로 보이지 않게)
//
//   v1.0.21 — 6색 → 24색. 색 이름·RGB 는 palette_core.h 한 곳에 있고, 여기서는 그것을
//   화면 팔레트(밝은 카드/어두운 카드)로 옮기기만 한다. 0~5 번 값은 v1.0.20 과 같다.
inline Palette PaletteFor(bool dark) {
    Palette p;
    p.dark = dark;
    if (dark) {
        p.bg1 = VColor(36, 41, 58);
        p.bg2 = VColor(21, 25, 37);
        p.text = VColor(238, 242, 250);
        p.muted = VColor(152, 163, 186);
        p.line = VColor(160, 172, 198);
        p.accent = VColor(126, 152, 240);
        p.accentSoft = VColor(96, 122, 208);
        p.sunday = VColor(232, 138, 140);
        p.saturday = VColor(134, 172, 232);
        p.term = VColor(128, 180, 156);
        p.hover = VColor(255, 255, 255);
        p.selFill = VColor(126, 152, 240);
        p.divider = VColor(160, 174, 200);
        p.todayFill = VColor(126, 152, 240);
        p.selRing = VColor(126, 152, 240);
        p.chipFill = VColor(255, 255, 255);
        p.addBtn = VColor(90, 104, 154);
        p.onAddBtn = VColor(255, 255, 255);
        p.panel = VColor(46, 52, 72);
    } else {
        p.bg1 = VColor(255, 255, 255);
        p.bg2 = VColor(241, 243, 249);
        p.text = VColor(28, 34, 48);
        p.muted = VColor(110, 120, 140);
        p.line = VColor(110, 122, 146);
        p.accent = VColor(70, 92, 158);
        p.accentSoft = VColor(90, 104, 154);
        p.sunday = VColor(198, 72, 80);
        p.saturday = VColor(44, 102, 180);
        p.term = VColor(38, 124, 100);
        p.hover = VColor(30, 45, 80);
        p.selFill = VColor(90, 104, 154);
        p.divider = VColor(80, 96, 126);
        p.todayFill = VColor(70, 92, 158);
        p.selRing = VColor(70, 92, 158);
        p.chipFill = VColor(30, 45, 80);
        p.addBtn = VColor(90, 104, 154);
        p.onAddBtn = VColor(255, 255, 255);
        p.panel = VColor(245, 246, 251);
    }
    const dc::ColorDef* defs = dc::ColorDefs();
    for (int i = 0; i < kPresetCount; i++) {
        const int* b = defs[i].bar;
        const int* fg = dark ? defs[i].fgDark : defs[i].fgLight;
        p.bar[i] = VColor(b[0], b[1], b[2]);
        p.barText[i] = VColor(250, 252, 255);   // 알약 위 글씨는 늘 흰색
        p.barFg[i] = VColor(fg[0], fg[1], fg[2]);
        // 여러 날 띠 — 분류색을 카드 색 쪽으로 아주 옅게 섞는다(채운 알약으로 보이지 않게).
        p.barSoft[i] = VColor((b[0] + p.bg1.r * 2) / 3, (b[1] + p.bg1.g * 2) / 3,
                              (b[2] + p.bg1.b * 2) / 3);
    }
    return p;
}

// ── 화면 상태 규칙 (Win32 비의존 — 앱과 미리보기·테스트가 같은 함수를 쓴다) ─────────
//
//   1) 배경이 거의 투명하면 카드가사라지고 **바탕화면이 그대로 보인다**.
//      v1.0.12 실기기(2026-12-05 · 투명도 0%): 시스템이 '라이트'라 글자가 짙은 색으로 나왔는데
//      바탕화면이 어두워서 **속이 빈 윤곽선**처럼 보였다(밝은 halo 만 남아 테두리처럼 보임).
//      → 투명도 55% 미만에서는 **바탕화면 밝기**에 맞춰 글자색을 고른다(밝은 바탕이면 짙은 글씨).
inline int DesktopPaletteThreshold() { return 55; }

inline bool UseOnDesktopPalette(int opacity) {
    int o = opacity;
    if (o < 0) o = 0;
    if (o > 100) o = 100;
    return o < DesktopPaletteThreshold();
}

// 화면에 실제로 쓸 팔레트 — 카드가 보이면 테마대로, 거의 투명하면 바탕화면 대비로.
inline Palette PaletteForView(bool themeDark, int opacity, bool desktopDark) {
    if (UseOnDesktopPalette(opacity)) return PaletteFor(desktopDark);
    return PaletteFor(themeDark);
}

// ── v1.0.40: 직접 고른 #RRGGBB 색 — 문서에 있는 만큼 팔레트 뒤 칸에 채운다 ─────────────
//   eventCategories → todoCategories → events 순서로 배열을 훑어 처음 보는 헥스 색에
//   kPresetCount + 0, 1, 2 … 를 준다. 번호 계산(ColorSlotOf)과 팔레트 채우기(FillCustomColors)가
//   **같은 순서**를 쓰므로 어느 쪽에서 불러도 같은 칸을 가리킨다.
inline void CollectCustomColors(const dc::Json& doc, std::vector<std::string>* out) {
    if (!out) return;
    out->clear();
    const char* keys[3] = {"eventCategories", "todoCategories", "events"};
    for (const char* key : keys) {
        const dc::Json& arr = doc[key];
        if (!arr.isArray()) continue;
        for (const auto& item : arr.items()) {
            if (!item.isObject()) continue;
            const std::string c = dc::NormalizeHexColor(item["color"].asString());
            if (c.empty()) continue;
            bool seen = false;
            for (const auto& e : *out) {
                if (e == c) { seen = true; break; }
            }
            if (seen) continue;
            if (static_cast<int>(out->size()) >= kCustomSlots) break;
            out->push_back(c);
        }
    }
}

// 색 토큰(프리셋 이름 또는 #RRGGBB) → 팔레트 칸 [0, kPaletteCount). 모르는 색이면 -1.
inline int ColorSlotOf(const dc::Json& doc, const std::string& color) {
    if (dc::IsHexColor(color)) {
        const std::string norm = dc::NormalizeHexColor(color);
        std::vector<std::string> colors;
        CollectCustomColors(doc, &colors);
        for (size_t i = 0; i < colors.size(); i++) {
            if (colors[i] == norm) return kPresetCount + static_cast<int>(i);
        }
        return -1;
    }
    const int idx = dc::ColorIndexByName(color);
    return idx >= 0 ? idx : -1;
}

// 팔레트의 직접 고른 색 칸(kPresetCount ~)을 문서의 #RRGGBB 색으로 채운다.
inline void FillCustomColors(Palette* p, const dc::Json& doc) {
    if (!p) return;
    std::vector<std::string> colors;
    CollectCustomColors(doc, &colors);
    for (size_t i = 0; i < colors.size(); i++) {
        dc::ColorDef def;
        if (!dc::ColorDefFromHex(colors[i], &def)) continue;
        const int slot = kPresetCount + static_cast<int>(i);
        const int* b = def.bar;
        const int* fg = p->dark ? def.fgDark : def.fgLight;
        p->bar[slot] = VColor(b[0], b[1], b[2]);
        p->barText[slot] = VColor(250, 252, 255);
        p->barFg[slot] = VColor(fg[0], fg[1], fg[2]);
        p->barSoft[slot] = VColor((b[0] + p->bg1.r * 2) / 3, (b[1] + p->bg1.g * 2) / 3,
                                  (b[2] + p->bg1.b * 2) / 3);
    }
}

//   1-b) 글자색 고정 (v1.0.14)
inline constexpr int TextColorAuto() { return 0; }
inline constexpr int TextColorWhite() { return 1; }
inline constexpr int TextColorBlack() { return 2; }

inline bool IsTextColorMode(int mode) { return mode >= TextColorAuto() && mode <= TextColorBlack(); }

inline Palette PaletteForTextMode(int textMode) {
    if (textMode == TextColorWhite()) return PaletteFor(true);    // 어두운 카드 + 흰 글씨
    if (textMode == TextColorBlack()) return PaletteFor(false);   // 밝은 카드 + 짙은 글씨
    return PaletteFor(false);
}

inline Palette PaletteForViewEx(bool themeDark, int opacity, bool desktopDark, int textMode) {
    if (textMode == TextColorWhite() || textMode == TextColorBlack()) return PaletteForTextMode(textMode);
    return PaletteForView(themeDark, opacity, desktopDark);
}

//   2) 마우스 클릭 통과(WS_EX_TRANSPARENT)는 **바탕화면 고정**에서만 뜻이 있다.
constexpr int ModeDesktopValue() { return 0; }   // app.h 의 MODE_DESKTOP 과 같다(static_assert 로 확인)

inline bool ClickThroughAllowed(int mode) { return mode == ModeDesktopValue(); }

//   3) v1.0.15 — 가장자리(테두리) 잡기.
//      실기기: "아래쪽 테두리를 끌어도 세로 크기가 안 바뀐다".
//      창은 `WS_POPUP | WS_THICKFRAME` 이지만 `WM_NCCALCSIZE` 가 0 을 돌려주어
//      **비클라이언트 영역이 없다**. 이때는 WM_NCHITTEST 의 HTBOTTOM 만으로는
//      시스템이 크기 조절 루프를 시작하지 않는 경우가 있어(특히 레이어드 창),
//      같은 계산을 WM_LBUTTONDOWN 에서도 써서 `WM_NCLBUTTONDOWN(HTBOTTOM…)` 을 직접 보낸다.
//      그래서 판정 규칙을 여기(순수 함수)에 두고 앱·테스트가 같은 값을 쓴다.
enum EdgeCode {
    EdgeNone = 0,
    EdgeLeft, EdgeRight, EdgeTop, EdgeBottom,
    EdgeTopLeft, EdgeTopRight, EdgeBottomLeft, EdgeBottomRight,
};

inline bool EdgeIsVerticalResize(EdgeCode e) {
    return e == EdgeTop || e == EdgeBottom || e == EdgeTopLeft || e == EdgeTopRight ||
           e == EdgeBottomLeft || e == EdgeBottomRight;
}

inline bool EdgeIsHorizontalResize(EdgeCode e) {
    return e == EdgeLeft || e == EdgeRight || e == EdgeTopLeft || e == EdgeBottomLeft ||
           e == EdgeTopRight || e == EdgeBottomRight;
}

// 창 안 좌표 (x, y) 가 가장자리 잡기 영역인가. border 는 Dp(8) 정도.
//   · 창이 아주 작으면 테두리가 화면을 다 먹지 않게 border 를 줄인다(1/3 까지).
//   · 모서리는 변보다 우선한다(모서리에서 대각선으로 크기 조절).
inline EdgeCode EdgeAt(int x, int y, int w, int h, int border) {
    if (w <= 0 || h <= 0) return EdgeNone;
    int b = border;
    const int lim = std::min(w, h) / 3;
    if (b > lim) b = lim;
    if (b < 2) b = std::min(2, std::min(w, h) / 2);
    const bool left = x >= 0 && x < b;
    const bool right = x >= w - b && x < w;
    const bool top = y >= 0 && y < b;
    const bool bottom = y >= h - b && y < h;
    if (!left && !right && !top && !bottom) return EdgeNone;
    if (top && left) return EdgeTopLeft;
    if (top && right) return EdgeTopRight;
    if (bottom && left) return EdgeBottomLeft;
    if (bottom && right) return EdgeBottomRight;
    if (left) return EdgeLeft;
    if (right) return EdgeRight;
    if (top) return EdgeTop;
    return EdgeBottom;
}

// 바탕화면 고정(mode=0)에서도 **테두리 크기 조절은 뜻이 있다**(창을 활성화하지 않는다).
//   v1.0.14 는 고정 상태에서 모든 입력을 HTCLIENT 로 돌려 버려 테두리도 + 버튼도 눌리지 않았다.
inline bool ResizeAllowedInMode(int mode) { return mode >= 0 && mode <= 2; }

// ── v1.0.18: 창 사각형(화면 좌표) 계산 ─────────────────
//   v1.0.17 실기기: "창 크기 조절이 안 되고 화면을 클릭할 때마다 작아진다".
//   원인 두 가지를 여기서 없앤다.
//     ① 테두리 판정을 **클라이언트 좌표 + 창 크기**로 섞어 계산했다. 창에 테두리(7px)가 남아 있으면
//        클라이언트 x 는 최대 605 인데 오른쪽 판정은 x >= 610 이어서 **오른쪽·아래 테두리는
//        영원히 잡히지 않았다**. → 화면 좌표와 창 사각형만 쓰면 테두리 유무와 상관없이 같은 곳을 잡는다.
//     ② 리사이즈를 **현재 사각형** 기준으로 계산하면 그리는 도중 창이 1px 이라도 달라질 때 오차가 쌓인다.
//        → 시작 사각형 + 커서 이동량으로만 새 사각형을 만든다(같은 입력이면 언제나 같은 결과).
struct WinRect {
    int l = 0, t = 0, r = 0, b = 0;
    int w() const { return r - l; }
    int h() const { return b - t; }
    bool empty() const { return r <= l || b <= t; }
};

inline WinRect MakeWinRect(int l, int t, int w, int h) {
    WinRect out;
    out.l = l;
    out.t = t;
    out.r = l + w;
    out.b = t + h;
    return out;
}

inline WinRect WinRectOf(int l, int t, int r, int b) {
    WinRect out;
    out.l = l;
    out.t = t;
    out.r = r;
    out.b = b;
    return out;
}

// 화면 좌표가 창의 어느 테두리인가 (테두리 폭 border 는 Dp(8)).
inline EdgeCode EdgeAtScreen(int sx, int sy, const WinRect& win, int border) {
    if (win.empty()) return EdgeNone;
    return EdgeAt(sx - win.l, sy - win.t, win.w(), win.h(), border);
}

// 리사이즈 한 번의 결과 — **시작 사각형 + 커서 이동량**만 쓴다.
//   minW/minH 는 창 크기 기준 최소값. bounds 는 화면(가상 화면) 사각형 —
//   키우는 쪽 테두리만 안쪽으로 자르고, 붙잡은 반대쪽 모서리는 움직이지 않는다.
inline WinRect ResizeWindowRect(const WinRect& start, EdgeCode e, int dx, int dy,
                                int minW, int minH, const WinRect& bounds) {
    WinRect out = start;
    if (minW < 1) minW = 1;
    if (minH < 1) minH = 1;
    const bool leftEdge = (e == EdgeLeft || e == EdgeTopLeft || e == EdgeBottomLeft);
    const bool rightEdge = (e == EdgeRight || e == EdgeTopRight || e == EdgeBottomRight);
    const bool topEdge = (e == EdgeTop || e == EdgeTopLeft || e == EdgeTopRight);
    const bool bottomEdge = (e == EdgeBottom || e == EdgeBottomLeft || e == EdgeBottomRight);

    if (leftEdge) {
        out.l = start.l + dx;
        if (out.r - out.l < minW) out.l = out.r - minW;
        if (!bounds.empty() && out.l < bounds.l) out.l = std::min(bounds.l, out.r - minW);
    } else if (rightEdge) {
        out.r = start.r + dx;
        if (out.r - out.l < minW) out.r = out.l + minW;
        if (!bounds.empty() && out.r > bounds.r) out.r = std::max(bounds.r, out.l + minW);
    }
    if (topEdge) {
        out.t = start.t + dy;
        if (out.b - out.t < minH) out.t = out.b - minH;
        if (!bounds.empty() && out.t < bounds.t) out.t = std::min(bounds.t, out.b - minH);
    } else if (bottomEdge) {
        out.b = start.b + dy;
        if (out.b - out.t < minH) out.b = out.t + minH;
        if (!bounds.empty() && out.b > bounds.b) out.b = std::max(bounds.b, out.t + minH);
    }
    return out;
}

// 저장해 둔 창 사각형을 지금 화면 안으로 맞춘다 — 모니터를 바꿨거나 해상도가 줄었을 때.
//   크기는 화면보다 크지 않게 줄이고, 위치는 화면 안에 들어오게 민다.
inline WinRect FitWindowToBounds(const WinRect& want, const WinRect& bounds, int minW, int minH) {
    WinRect out = want;
    if (bounds.empty()) return out;
    if (minW < 1) minW = 1;
    if (minH < 1) minH = 1;
    const int maxW = std::max(minW, bounds.w());
    const int maxH = std::max(minH, bounds.h());
    if (out.w() > maxW) out.r = out.l + maxW;
    if (out.h() > maxH) out.b = out.t + maxH;
    if (out.w() < minW) out.r = out.l + minW;
    if (out.h() < minH) out.b = out.t + minH;
    if (out.r > bounds.r) {
        out.l -= (out.r - bounds.r);
        out.r = bounds.r;
    }
    if (out.b > bounds.b) {
        out.t -= (out.b - bounds.b);
        out.b = bounds.b;
    }
    if (out.l < bounds.l) {
        out.r += (bounds.l - out.l);
        out.l = bounds.l;
    }
    if (out.t < bounds.t) {
        out.b += (bounds.t - out.t);
        out.t = bounds.t;
    }
    return out;
}

// 분류 → 팔레트 번호(0~23). eventCategories 의 색 이름을 먼저 본다.
//   Bar·Chip 이 같은 규칙을 쓴다. (v1.0.21 — 6색 → 24색, 이름 표는 palette_core.h)
inline const dc::Json& EmptyJsonDoc() {
    static const dc::Json kEmpty;
    return kEmpty;
}

inline int PaletteIndexOf(const dc::Json& doc, const dc::EventView& ev) {
    std::string color = ev.color.empty() ? dc::KindColor(doc, ev.kind) : ev.color;
    const int slot = ColorSlotOf(doc, color);   // v1.0.40 — 프리셋 48색 또는 직접 고른 #RRGGBB 칸
    if (slot >= 0) return slot;
    if (ev.kind == "personal") return 1;
    if (ev.kind == "anniversary") return 2;
    unsigned h = 0;
    for (char c : ev.kind) h = (h * 31u + static_cast<unsigned char>(c)) & 0x7FFFFFFFu;
    return static_cast<int>(h % static_cast<unsigned>(kPresetCount));
}

// 분류 자체의 색(칩) — 일정 하나의 color 가 아니라 **eventCategories 의 color** 를 따른다.
//   (칩은 분류를 대표하므로, 그 분류의 아무 일정 색을 가져오면 안 된다)
inline int CategoryColorIndex(const dc::Json& doc, const std::string& kind) {
    std::string color = dc::KindColor(doc, kind);
    const int slot = ColorSlotOf(doc, color);   // v1.0.40 — 직접 고른 #RRGGBB 도 자기 칸을 갖는다
    if (slot >= 0) return slot;
    // 모르는 색 이름(다른 앱이 새로 만든 색 등)은 v1.0.20 과 같이 첫 색으로 둔다.
    if (kind == "personal") return 1;
    if (kind == "anniversary") return 2;
    return 0;
}

// ── 기하 ────────────────────────────────────────────
struct VRect {
    int l = 0, t = 0, r = 0, b = 0;
    int w() const { return r - l; }
    int h() const { return b - t; }
    int cx() const { return (l + r) / 2; }
    int cy() const { return (t + b) / 2; }
    bool empty() const { return r <= l || b <= t; }
};

inline int DpAt(int value, int dpi) { return (value * (dpi > 0 ? dpi : 96)) / 96; }

// ── 오른쪽 `할 일` 패널 폭 (v1.0.16) ──────────────────
//   창 폭의 30%, 최소 208 · 최대 352. 달력에 340px 가 남지 않으면 **0(숨김)**.
//   앱(배치·토글 넓히기)·미리보기·테스트가 같은 함수를 쓴다.
inline int TodoPanelWidth(int winW, int dpi) {
    const int pad = DpAt(16, dpi);
    const int gap = DpAt(12, dpi);
    int pw = winW * 30 / 100;
    if (pw < DpAt(208, dpi)) pw = DpAt(208, dpi);
    if (pw > DpAt(352, dpi)) pw = DpAt(352, dpi);
    if (winW - pad * 2 - gap - pw < DpAt(340, dpi)) pw = 0;
    return pw;
}

// 패널을 켰을 때 달력이 340px 이상 남는 최소 창 폭 — 토글이 창을 이만큼 넓힌다.
inline int TodoPanelMinWindowWidth(int dpi) {
    return DpAt(340, dpi) + DpAt(208, dpi) + DpAt(12, dpi) + DpAt(16, dpi) * 2;
}

// ══════════════════════════════════════════════════════════
// v1.0.20 — 세 패널(달력 · 할 일 · 일정 목록)의 자리
// ══════════════════════════════════════════════════════════
//
//   실기기 요청(정정 포함):
//     "할 일 ↔ 일정 목록 두 개만 맞바꾸는 것이 아니라, **달력 · 할 일 · 일정 목록 세 패널의
//      자리를 직접 고를 수 있게** 해 달라. 각 경계선(스플리터)도 함께 저장·동작해야 한다."
//
//   그래서 **자리(zone)** 라는 하나의 규칙으로 정리했다:
//     · 창 안쪽을 왼쪽 기둥 · 가운데 · 오른쪽 기둥 · 아래 줄 네 칸으로 나눈다.
//     · 세 패널이 각각 그중 한 칸을 차지한다(숨김도 고를 수 있다).
//     · **가운데는 정확히 하나** — 나머지 둘은 왼쪽·오른쪽·아래·숨김 중에서 고른다.
//     · 경계는 마우스로 끌어 너비를 바꾸고 settings.ini 에 남긴다(splitL/splitR/splitB).
//
//   기본값: 달력 가운데 · 할 일 오른쪽 · 일정 목록 아래  (v1.0.16~19 와 같은 화면)
enum PanelZone {
    ZoneHidden = 0,
    ZoneCenter = 1,
    ZoneLeft = 2,
    ZoneRight = 3,
    ZoneBottom = 4,
};

// 패널 번호 — Settings::panelZone 과 같은 순서
constexpr int kPanelCalendar = 0;
constexpr int kPanelTodo = 1;
constexpr int kPanelList = 2;
constexpr int kPanelMemo = 3;      // v1.0.42 — 메모 패널(별도 자리일 때)
constexpr int kPanelCount = 4;

// 아래에서 정의하는 값·함수를 먼저 알려 둔다(자리 계산이 칩 폭·기본 너비를 쓴다).
inline int MeasureTextPx(const std::wstring& s, int px);
inline int TodoPanelAutoWidth(int winW, int dpi);

inline bool ZoneIsDock(int z) { return z == ZoneLeft || z == ZoneRight || z == ZoneBottom; }

inline const wchar_t* ZoneLabel(int z) {
    switch (z) {
        case ZoneCenter: return L"가운데";
        case ZoneLeft: return L"왼쪽";
        case ZoneRight: return L"오른쪽";
        case ZoneBottom: return L"아래";
        default: return L"숨김";
    }
}

inline bool IsPanelZone(int z) {
    return z >= ZoneHidden && z <= ZoneBottom;
}

struct PanelLayout {
    int zone[kPanelCount] = {ZoneCenter, ZoneRight, ZoneBottom, ZoneHidden};
    int splitL = 0, splitR = 0, splitB = 0;   // 0 = 자동
};

// ── v1.0.42: 메모 위치 ─────────────────────────────────
//   0 탭     — 할 일 패널 안의 탭 (기본 · 오른쪽 패널의 `할 일 | 메모`)
//   1 오른쪽 — 별도 메모 패널, 오른쪽 기둥
//   2 왼쪽   — 별도 메모 패널, 왼쪽 기둥
//   3 아래   — 별도 메모 패널, 아래 줄
enum MemoPosition {
    MemoPosTab = 0,
    MemoPosRight = 1,
    MemoPosLeft = 2,
    MemoPosBottom = 3,
    MemoPosCount = 4,
};

inline bool IsMemoPosition(int p) { return p >= 0 && p < MemoPosCount; }

inline int NormalizeMemoPosition(int p) { return IsMemoPosition(p) ? p : MemoPosTab; }

inline const char* MemoPositionKey(int p) {
    switch (NormalizeMemoPosition(p)) {
        case MemoPosRight: return "right";
        case MemoPosLeft: return "left";
        case MemoPosBottom: return "bottom";
        default: return "tab";
    }
}

inline int MemoPositionFromKey(const std::string& key, int fallback = MemoPosTab) {
    if (key == "tab") return MemoPosTab;
    if (key == "right") return MemoPosRight;
    if (key == "left") return MemoPosLeft;
    if (key == "bottom") return MemoPosBottom;
    return NormalizeMemoPosition(fallback);
}

inline const wchar_t* MemoPositionLabel(int p) {
    switch (NormalizeMemoPosition(p)) {
        case MemoPosRight: return L"오른쪽 별도 칸";
        case MemoPosLeft: return L"왼쪽";
        case MemoPosBottom: return L"아래쪽";
        default: return L"할 일 패널 탭";
    }
}

// 메모 위치 → 차지하는 칸(탭이면 숨김 = 별도 칸 없음)
inline int MemoPositionZone(int p) {
    switch (NormalizeMemoPosition(p)) {
        case MemoPosRight: return ZoneRight;
        case MemoPosLeft: return ZoneLeft;
        case MemoPosBottom: return ZoneBottom;
        default: return ZoneHidden;
    }
}

// 규칙에 맞게 바로잡는다 — 앱·설정 창·미리보기·테스트가 **같은 함수**를 쓴다.
//   ① 달력은 숨길 수 없다(달력이 없는 달력 프로그램은 뜻이 없다)
//   ② 가운데는 정확히 하나 — 없으면 마지막 패널이 가운데로 온다
//   ③ 같은 자리를 둘이 차지할 수 없다 — 앞 순서(달력 → 할 일 → 일정 목록)가 이긴다
inline PanelLayout NormalizeLayout(PanelLayout L) {
    for (int i = 0; i < kPanelCount; i++) {
        if (!IsPanelZone(L.zone[i])) L.zone[i] = ZoneHidden;
    }
    // ① 달력은 숨길 수 없다 — 늘 가운데.
    L.zone[kPanelCalendar] = ZoneCenter;
    // ② 가운데는 달력 하나 — 다른 패널은 가운데를 차지할 수 없다.
    bool used[5] = {false, false, false, false, false};
    used[ZoneCenter] = true;
    // ③ 같은 자리를 둘이 쓸 수 없다. 메모(명시한 자리) → 할 일 → 일정 목록 순.
    //    (v1.0.42 — 메모를 별도 자리로 고르면 그 자리를 먼저 잡고, 그 자리에 있던 패널은 숨는다)
    const int order[kPanelCount] = {kPanelMemo, kPanelTodo, kPanelList};
    for (int k = 0; k < 3; k++) {
        const int i = order[k];
        const int z = L.zone[i];
        if (z == ZoneHidden) continue;
        if (z == ZoneCenter || used[z]) {
            L.zone[i] = ZoneHidden;
            continue;
        }
        used[z] = true;
    }
    if (L.splitL < 0) L.splitL = 0;
    if (L.splitR < 0) L.splitR = 0;
    if (L.splitB < 0) L.splitB = 0;
    return L;
}

// 자주 쓰는 배치 — 설정 창의 '배치 프리셋'. 한국어 이름은 화면에 그대로 쓴다.
enum LayoutPreset {
    PresetDefault = 0,     // 달력 가운데 · 할 일 오른쪽 · 일정 목록 아래
    PresetSwap = 1,        // 달력 가운데 · 일정 목록 오른쪽 · 할 일 아래
    PresetThree = 2,       // 할 일 왼쪽 · 달력 가운데 · 일정 목록 오른쪽
    PresetWide = 3,        // 달력 가운데 · 할 일 왼쪽 · 일정 목록 아래
    PresetListOnly = 4,    // 달력 가운데 · 할 일 숨김 · 일정 목록 오른쪽
    PresetCompact = 5,     // 달력 가운데 · 할 일 숨김 · 일정 목록 아래
    PresetCount = 6,
};

inline const wchar_t* PresetName(int preset) {
    switch (preset) {
        case PresetSwap: return L"맞바꿈 — 일정 목록 오른쪽 · 할 일 아래";
        case PresetThree: return L"세로 3단 — 할 일 왼쪽 · 달력 가운데 · 일정 목록 오른쪽";
        case PresetWide: return L"할 일 왼쪽 · 일정 목록 아래";
        case PresetListOnly: return L"간단 — 일정 목록만 오른쪽(할 일 숨김)";
        case PresetCompact: return L"기본(할 일 숨김)";
        default: return L"기본 — 할 일 오른쪽 · 일정 목록 아래";
    }
}

inline PanelLayout PresetLayout(int preset) {
    PanelLayout L;
    switch (preset) {
        case PresetSwap:
            L.zone[kPanelCalendar] = ZoneCenter;
            L.zone[kPanelTodo] = ZoneBottom;
            L.zone[kPanelList] = ZoneRight;
            break;
        case PresetThree:
            L.zone[kPanelCalendar] = ZoneCenter;
            L.zone[kPanelTodo] = ZoneLeft;
            L.zone[kPanelList] = ZoneRight;
            break;
        case PresetWide:
            L.zone[kPanelCalendar] = ZoneCenter;
            L.zone[kPanelTodo] = ZoneLeft;
            L.zone[kPanelList] = ZoneBottom;
            break;
        case PresetListOnly:
            L.zone[kPanelCalendar] = ZoneCenter;
            L.zone[kPanelTodo] = ZoneHidden;
            L.zone[kPanelList] = ZoneRight;
            break;
        case PresetCompact:
            L.zone[kPanelCalendar] = ZoneCenter;
            L.zone[kPanelTodo] = ZoneHidden;
            L.zone[kPanelList] = ZoneBottom;
            break;
        default:
            L = PanelLayout();
            break;
    }
    return L;
}

// 지금 배치와 같은 프리셋이 있으면 그 번호, 없으면 -1.
inline int PresetOfLayout(const PanelLayout& L) {
    for (int i = 0; i < PresetCount; i++) {
        const PanelLayout p = PresetLayout(i);
        if (p.zone[kPanelCalendar] == L.zone[kPanelCalendar] &&
            p.zone[kPanelTodo] == L.zone[kPanelTodo] && p.zone[kPanelList] == L.zone[kPanelList] &&
            p.zone[kPanelMemo] == L.zone[kPanelMemo]) {
            return i;
        }
    }
    return -1;
}

// ── 경계(스플리터)의 최소·최대 ────────────────────────
//   너무 좁으면 패널 내용이 뭉개지고, 너무 넓으면 가운데가 사라진다.
inline int DockMinWidth(int dpi) { return DpAt(180, dpi); }
inline int CenterMinWidth(int dpi) { return DpAt(288, dpi); }
inline int DockMinHeight(int dpi) { return DpAt(112, dpi); }
inline int CenterMinHeight(int dpi) { return DpAt(210, dpi); }

// 달력이 가운데 칸에 있을 때 필요한 **최소 높이** — 칸마다 일정 막대가 한 줄은 서야 한다.
//   (380×560 최소 창에서 아래 목록이 자리를 너무 먹으면 격자가 납작해져 막대가 사라졌다 — v1.0.20)
inline int CalendarMinHeight(int dpi) {
    const int barsTop = DpAt(4, dpi) + DpAt(22, dpi) + DpAt(1, dpi);
    //   v1.0.24 — 막대 높이·간격은 BarLaneMetrics 가 정하지만, **줄 간격은 예전과 같은
    //   Dp(15)+Dp(2)** 이므로(막대만 1px 크고 간격이 1px 작다) 이 최소 높이는 그대로다.
    const int cellH = barsTop + DpAt(3, dpi) + DpAt(15, dpi) + DpAt(2, dpi);
    return DpAt(20, dpi) + DpAt(4, dpi) + 6 * cellH;   // 요일 줄 + 간격 + 격자 6줄
}

// 스플리터를 잡는 띠의 두께(양쪽으로 이만큼) — 커서·클릭 판정에 쓴다.
inline int SplitterBand(int dpi) { return DpAt(5, dpi); }

// 자리 계산 결과 — 실제로 그려질 패널과 경계 띠.
struct ZoneBoxes {
    VRect left, right, bottom, center;
    VRect splitL, splitR, splitB;   // 빈 사각형 = 그 경계가 없다
    VRect panelBox[kPanelCount];              // 패널별(달력·할 일·일정 목록·메모) 실제 자리
    int zone[kPanelCount] = {ZoneCenter, ZoneRight, ZoneBottom, ZoneHidden};   // 밀려나 숨은 패널은 ZoneHidden
    int gap = 0;
};

// 창 안쪽 사각형(content)을 네 칸으로 나눈다.
//
//   · 왼쪽/오른쪽 기둥은 **가운데 위아래 전체**를 쓴다(달력이든 할 일이든 목록이든).
//   · 아래 줄은 **가운데 폭**만 쓴다(양옆 기둥을 침범하지 않는다 — 지금 화면과 같은 결).
//   · 자리가 모자라면 ① 기둥·아래 줄을 줄이고 ② 그래도 모자라면 **덜 중요한 패널부터 숨긴다**.
//     우선순위: 달력(절대 숨기지 않음) > 일정 목록 > 할 일.
//     (v1.0.15~19 에서 목록은 늘 있었고 할 일 패널만 선택이었다 — 그 순서를 지킨다.)
inline ZoneBoxes ComputeZones(const VRect& content, int dpi, PanelLayout L, int winH = 0,
                              int minCenterH = 0, int winW = 0) {
    ZoneBoxes out;
    out.gap = 12;
    const int gap = DpAt(out.gap, dpi);
    for (int i = 0; i < kPanelCount; i++) out.zone[i] = L.zone[i];

    const int cw = content.w();
    const int ch = content.h();
    if (cw <= 0 || ch <= 0) {
        for (int i = 0; i < kPanelCount; i++) out.zone[i] = ZoneHidden;
        out.center = content;
        return out;
    }

    int leftPanel = -1, rightPanel = -1, bottomPanel = -1;
    for (int i = 0; i < kPanelCount; i++) {
        if (out.zone[i] == ZoneLeft) leftPanel = i;
        if (out.zone[i] == ZoneRight) rightPanel = i;
        if (out.zone[i] == ZoneBottom) bottomPanel = i;
    }

    // 기본 크기 — 사용자가 끌어서 정한 값이 우선, 없으면 그 패널에 어울리는 값
    //   할 일 패널의 기본 폭은 **창 폭의 30%**(208~352) — v1.0.16 부터 쓰던 값 그대로.
    const int W = winW > 0 ? winW : cw;
    auto autoWidth = [&](int panel) {
        if (panel == kPanelTodo || panel == kPanelMemo) return TodoPanelAutoWidth(W, dpi);
        if (panel == kPanelList) return DpAt(300, dpi);
        return DpAt(320, dpi);   // 달력
    };
    //   아래 줄의 기본 높이는 **창 높이에 따라** 달라진다(예전 footerH 규칙 그대로):
    //   낮은 창(560)에서 196px 를 주면 달력 칸에 일정 막대가 한 줄도 서지 못한다.
    const int H = winH > 0 ? winH : content.h();
    auto autoHeight = [&](int panel) {
        if (panel == kPanelTodo || panel == kPanelMemo)
            return H < DpAt(620, dpi) ? DpAt(200, dpi) : DpAt(280, dpi);
        //   달력이 아래 줄에 오면 **칸마다 막대 한 줄은 서는 높이**를 기본으로 준다(v1.0.20).
        if (panel == kPanelCalendar) return CalendarMinHeight(dpi) + DpAt(24, dpi);
        if (H < DpAt(620, dpi)) return DpAt(140, dpi);
        if (H < DpAt(700, dpi)) return DpAt(160, dpi);
        return DpAt(196, dpi);   // 일정 목록(예전 footerH 와 같다)
    };
    auto softMinW = [&](int panel) {
        return panel == kPanelCalendar ? DpAt(232, dpi) : DockMinWidth(dpi);
    };
    auto hardMinW = [&](int panel) noexcept {
        return panel == kPanelCalendar ? DpAt(168, dpi) : DpAt(120, dpi);
    };
    auto softMinH = [&](int panel) {
        return panel == kPanelCalendar ? DpAt(190, dpi) : DockMinHeight(dpi);
    };
    auto hardMinH = [&](int panel) {
        return panel == kPanelCalendar ? DpAt(140, dpi) : DpAt(72, dpi);
    };

    int leftW = leftPanel >= 0 ? (L.splitL > 0 ? DpAt(L.splitL, dpi) : autoWidth(leftPanel)) : 0;
    int rightW = rightPanel >= 0 ? (L.splitR > 0 ? DpAt(L.splitR, dpi) : autoWidth(rightPanel)) : 0;
    int bottomH = bottomPanel >= 0 ? (L.splitB > 0 ? DpAt(L.splitB, dpi) : autoHeight(bottomPanel)) : 0;
    if (leftW > cw * 55 / 100) leftW = cw * 55 / 100;
    if (rightW > cw * 55 / 100) rightW = cw * 55 / 100;

    const int needW = CenterMinWidth(dpi);
    const int needH = minCenterH > 0 ? minCenterH : CenterMinHeight(dpi);

    auto fitsW = [&]() {
        return (leftW > 0 ? leftW + gap : 0) + (rightW > 0 ? rightW + gap : 0) + needW <= cw;
    };

    // 기둥을 줄여 가운데를 확보한다(넓은 쪽부터, 하한까지).
    auto shrinkW = [&](bool hard) {
        for (int guard = 0; guard < 200; guard++) {
            if (fitsW()) return true;
            const int over = (leftW > 0 ? leftW + gap : 0) + (rightW > 0 ? rightW + gap : 0) +
                             needW - cw;
            const int lLimit = leftPanel >= 0 ? (hard ? hardMinW(leftPanel) : softMinW(leftPanel)) : 0;
            const int rLimit =
                rightPanel >= 0 ? (hard ? hardMinW(rightPanel) : softMinW(rightPanel)) : 0;
            if (rightW >= leftW && rightW > rLimit) {
                rightW -= std::min(over, rightW - rLimit);
            } else if (leftW > lLimit) {
                leftW -= std::min(over, leftW - lLimit);
            } else if (rightW > rLimit) {
                rightW -= std::min(over, rightW - rLimit);
            } else {
                return false;
            }
        }
        return false;
    };
    //   ① 부드러운 하한까지 줄인다 ② 그래도 모자라면 **덜 중요한 패널을 숨긴다**
    //   ③ 그다음에야 단단한 하한까지 줄인다(달력을 납작하게 만들기 전에 숨기는 편이 낫다).
    auto dropDock = [&]() {
        int pick = -1;
        for (int cand : {kPanelTodo, kPanelMemo, kPanelList}) {
            if (out.zone[cand] == ZoneLeft || out.zone[cand] == ZoneRight) {
                pick = cand;
                break;
            }
        }
        if (pick < 0) return false;
        out.zone[pick] = ZoneHidden;
        if (pick == leftPanel) {
            leftPanel = -1;
            leftW = 0;
        }
        if (pick == rightPanel) {
            rightPanel = -1;
            rightW = 0;
        }
        shrinkW(false);
        return true;
    };
    shrinkW(false);
    for (int attempt = 0; attempt < 2 && !fitsW(); attempt++) {
        if (!dropDock()) break;
    }
    if (!fitsW()) {
        shrinkW(true);
        for (int attempt = 0; attempt < 2 && !fitsW(); attempt++) {
            if (!dropDock()) break;
        }
    }

    // 세로 — 아래 줄이 가운데를 먹으면 줄인다.
    //   ① 달력이 가운데면 '막대 한 줄이 서는 높이'(needH)를 **부드러운 하한까지만** 줄여 맞춘다.
    //   ② 그래도 모자라면 단단한 하한(CenterMinHeight)만 지킨다 — 목록을 쉽게 숨기지 않는다.
    //   ③ 그것도 안 되면(아주 낮은 창) 덜 중요한 패널부터 숨긴다.
    auto fitsNeed = [&](int need) {
        return (bottomH > 0 ? bottomH + gap : 0) + need <= ch;
    };
    auto shrinkTo = [&](int need, bool hard) {
        if (bottomPanel < 0) return fitsNeed(need);
        const int limit = hard ? hardMinH(bottomPanel) : softMinH(bottomPanel);
        for (int guard = 0; guard < 64 && !fitsNeed(need) && bottomH > limit; guard++) {
            const int over = bottomH + gap + need - ch;
            bottomH -= std::min(over, bottomH - limit);
        }
        return fitsNeed(need);
    };
    auto dropBottom = [&]() {
        int pick = -1;
        for (int cand : {kPanelTodo, kPanelMemo, kPanelList}) {
            if (out.zone[cand] == ZoneBottom) {
                pick = cand;
                break;
            }
        }
        if (pick < 0) return false;
        out.zone[pick] = ZoneHidden;
        if (pick == bottomPanel) {
            bottomPanel = -1;
            bottomH = 0;
        }
        return true;
    };
    if (bottomH > 0) {
        shrinkTo(needH, false);
        shrinkTo(CenterMinHeight(dpi), false);
        for (int attempt = 0; attempt < 2 && !fitsNeed(CenterMinHeight(dpi)); attempt++) {
            if (!dropBottom()) break;
        }
        if (!fitsNeed(CenterMinHeight(dpi))) {
            shrinkTo(CenterMinHeight(dpi), true);
            for (int attempt = 0; attempt < 2 && !fitsNeed(CenterMinHeight(dpi)); attempt++) {
                if (!dropBottom()) break;
            }
        }
    }

    int cl = content.l, cr = content.r, ct = content.t, cb = content.b;
    // 아래 줄에 **달력**이 오면 그 줄은 창 폭 전체를 쓰고(달력은 넓어야 쓸모가 있다),
    // 기둥(할 일·목록)은 그 위에 선다. 아래 줄이 목록·할 일이면 전처럼 가운데 폭만 쓴다.
    const bool bottomIsCalendar = (bottomPanel == kPanelCalendar) && bottomH > 0;
    if (bottomIsCalendar) {
        out.bottom = VRect{content.l, content.b - bottomH, content.r, content.b};
        out.splitB = VRect{content.l, content.b - bottomH - gap, content.r,
                           content.b - bottomH};
        cb = content.b - bottomH - gap;
    }
    if (leftW > 0) {
        out.left = VRect{content.l, ct, content.l + leftW, cb};
        out.splitL = VRect{content.l + leftW, ct, content.l + leftW + gap, cb};
        cl = content.l + leftW + gap;
    }
    if (rightW > 0) {
        out.right = VRect{content.r - rightW, ct, content.r, cb};
        out.splitR = VRect{content.r - rightW - gap, ct, content.r - rightW, cb};
        cr = content.r - rightW - gap;
    }
    if (bottomH > 0 && !bottomIsCalendar) {
        out.bottom = VRect{cl, content.b - bottomH, cr, content.b};
        out.splitB = VRect{cl, content.b - bottomH - gap, cr, content.b - bottomH};
        cb = content.b - bottomH - gap;
    }
    out.center = VRect{cl, ct, cr, cb};

    // 패널 번호별 자리 — 가운데/왼쪽/오른쪽/아래 중 자기 칸을 받는다.
    for (int i = 0; i < kPanelCount; i++) {
        out.panelBox[i] = VRect{};
        switch (out.zone[i]) {
            case ZoneCenter: out.panelBox[i] = out.center; break;
            case ZoneLeft: out.panelBox[i] = out.left; break;
            case ZoneRight: out.panelBox[i] = out.right; break;
            case ZoneBottom: out.panelBox[i] = out.bottom; break;
            default: break;
        }
    }
    return out;
}

// ── 글자 크기(px) 계산 — 앱의 글꼴 만들기와 **한 곳**에서 맞춘다 (v1.0.25) ──
//
//   v1.0.24 까지 앱은 `MakeFont` 안에서 `Dp(px * fs / 100)` 로, 배치는 `DpR(10 * fs / 100)` 로
//   각각 계산했다. 두 식은 지금까지 같은 값을 냈지만 **한 곳에 두지 않으면** 반올림 규칙이
//   갈라지는 순간 배치(막대 높이)와 실제 글꼴이 어긋난다 — 115% 에서 막대가 모자란 원인을
//   찾을 때 가장 먼저 의심해야 하는 자리라, 두 곳이 같은 함수를 쓰게 바꿨다.
//     · 배율은 **몫**(v1.0.15 부터의 값) — 10px × 115% = 11.5 → 11px.
//     · DPI 는 **반올림**(util.cpp `Dp` 의 MulDiv 와 같다) — 125% DPI 에서 0.5px 를 잃지 않게.
//     · 최소 8px (GDI 가 8px 아래를 잘 그리지 못한다).
inline int ScaledFontPx(int basePx, int fontScale, int dpi) {
    const int d = dpi > 0 ? dpi : 96;
    int px = basePx * fontScale / 100;
    if (px < 1) px = 1;
    int h = (px * d + 48) / 96;
    return h < 8 ? 8 : h;
}

// 달력 막대 글자(10px 기준)의 픽셀 크기 — MakeFont(10) 과 같은 값.
inline int BarFontPx(int fontScale, int dpi) { return ScaledFontPx(10, fontScale, dpi); }

// ── 막대 글자의 **잉크 높이** 표 (v1.0.25) ──────────────────────
//
//   실기기 제보(2026-12-09): "글자 크기 **115%** 로 두면 일정 막대 글자가 칸을 벗어나 잘린다".
//   100%·130% 는 멀쩡하고 115% 에서만 생기는 이유는 **잉크가 글자 px 보다 1~2줄 더 나오기** 때문이다.
//   나눔스퀘어라운드를 실제로 그려 재 보면 10px → 10줄인데 **11px → 12줄**(받침·ㅜ·ㅠ·이모지)이다.
//   v1.0.24 의 막대 높이는 `글자 + 5px`(115% 에서 16px)이라, 잉크 12줄 + 테두리 2줄이면
//   남는 여백이 1px 뿐 — 반 픽셀만 틀어져도 테두리에 닿거나 넘친다.
//
//   그래서 막대 높이를 **잉크에서 거꾸로** 잡는다: 잉크 + 위아래 여백 2px 씩 + 테두리 1px 씩.
//   표는 글꼴 파일에서 잰 값(px 8~48)이고, 앱·미리보기·테스트가 같이 쓴다.
//   GDI 는 lfHeight=-px 일 때 em 이 px 의 약 90.5%(어센트 850·디센트 255/1000)라 실제 잉크는
//   이 표보다 크지 않다 → 표는 **안전한 쪽**이다.
//
//   v1.0.26 — 표가 **글씨체마다** 하나씩 있다(font_core.h). 글씨체를 바꾸면 같은 글자 크기에서도
//     잉크가 1~3줄 달라지므로, 막대 높이도 그 글씨체의 표에서 거꾸로 잡아야 한다.
//     여기 남은 이름들은 기본 글씨체(나눔스퀘어라운드)의 표 — v1.0.25 와 **같은 값**이다.
inline const unsigned char* const kBarInkRows = fc::kInk0;
constexpr int kBarInkMinPx = fc::kInkMinPx;
constexpr int kBarInkMaxPx = fc::kInkMaxPx;

// 글자 px → 잉크 줄 수(기본 글씨체). 표 밖의 크기는 `px + 2`(넉넉한 쪽)로 본다.
inline int BarInkRows(int fontPx) { return fc::InkRows(fc::kFaceRound, fontPx); }
// 글씨체별 — 앱은 늘 이쪽을 쓴다.
inline int BarInkRowsFor(int face, int fontPx) { return fc::InkRows(face, fontPx); }

// 달력 막대 한 줄의 높이·간격 — **잉크 높이에서 거꾸로** 정한다 (v1.0.24 → v1.0.25).
//
//   v1.0.24: 글자 + 5px (100% 16px · 115% 16px · 130% 18px)
//   v1.0.25: 잉크 + 2px 여백 ×2 + 테두리 1px ×2 = **잉크 + 6px**
//     85% 16 · 100% 16 · **115% 18** · 130% 19 (96dpi 기준) — 100% 는 그대로다.
//   줄 간격(pitch)은 v1.0.23 값(Dp(15)+Dp(2))을 그대로 두고, 막대가 그 안에 안 들어갈 때만 늘린다
//   → 글자 크기를 키우지 않은 사용자는 **한 줄에 서는 막대 수가 그대로**다.
struct BarLane {
    int barH = 16;    // 막대 높이(테두리 포함)
    int barGap = 1;   // 다음 줄까지의 간격
    int pitch = 17;   // barH + barGap
    int fontPx = 10;  // 막대 글자 크기(native_view.cpp MakeFont(10) 과 같은 값)
    int inkH = 10;    // 그 글자로 실제 칠해지는 줄 수(테두리·여백 제외)
};

//   v1.0.26 — 세 번째 인자 `face` 가 곧 '설정에서 고른 글씨체'(font_core.h).
//     기본값(0 = 나눔스퀘어라운드)은 v1.0.25 와 **완전히 같은 값**을 낸다(회귀 없음).
inline BarLane BarLaneMetrics(int fontScale, int dpi, int face = fc::kFaceRound) {
    const int d = dpi > 0 ? dpi : 96;
    auto DpR = [d](int v) { return (v * d + 48) / 96; };
    auto DpOld = [d](int v) { return DpAt(v, d); };   // v1.0.23 까지의 배치(내림) — 줄 수 기준
    BarLane lane;
    lane.fontPx = BarFontPx(fontScale, d);
    lane.inkH = fc::InkRows(face, lane.fontPx);
    //  테두리 1px(DPI 반올림) 씩 + 위아래 여백 **2px** 씩 — 잉크가 상자 안에서 절대 닿지 않는다.
    //    여백은 DPI 로 키우지 않는다: 잉크 표가 이미 넣넉하고(GDI 는 em 이 px 의 90.5%),
    //    DPI 로 키우면 150% 화면의 좀은 창에서 막대 한 줄이 통째로 사라진다(회귀 확인).
    const int kBorder = DpR(1);
    const int kPadY = 2;
    const int need = std::max(DpR(16), lane.inkH + (kPadY + kBorder) * 2);
    int pitch = DpOld(15) + DpOld(2);
    if (need + 1 > pitch) pitch = need + 1;   // 글자가 커서 예전 간격으로는 안 들어갈 때만 늘린다
    lane.barH = need;
    lane.pitch = pitch;
    lane.barGap = pitch - lane.barH;
    return lane;
}

// 칸이 너무 좁아 막대 한 줄도 못 서면 **여백을 1px 씩 줄여** 한 줄은 서게 한다 (v1.0.25).
//   예: 150% DPI · 글자 115% · 좁은 창(620) — 칸 안쪽 25px 인데 막대+간격이 26px 이라
//   일정이 **통째로 `+N` 으로 밀려** 아무것도 안 보였다. 잉크 + 테두리 + 1px 까지 줄이고,
//   그래도 안 되면 그대로 둔다(칸이 정말 작은 경우).
inline BarLane FitLaneToHeight(BarLane lane, int availH, int dpi) {
    const int d = dpi > 0 ? dpi : 96;
    const int border = (1 * d + 48) / 96;
    const int minBar = lane.inkH + border * 2 + 2;   // 위아래 1px 씩은 남긴다
    while (lane.barH > minBar && availH > 0 && (availH / lane.pitch) < 1) {
        lane.barH--;
        lane.barGap = 1;
        lane.pitch = lane.barH + lane.barGap;
    }
    return lane;
}

// 달력 격자에 설 수 있는 막대 줄 수 — 칩 줄을 두 줄로 접을지 판단할 때 쓴다.
inline int GridLanesForHeight(int gridH, int dpi, int fontScale = 100,
                             int face = fc::kFaceRound) {
    if (gridH <= 0) return 0;
    const int cellH = gridH / 6;
    const int barsTop = DpAt(4, dpi) + DpAt(22, dpi) + DpAt(1, dpi);
    const BarLane lane = BarLaneMetrics(fontScale, dpi, face);
    if (lane.pitch <= 0) return 0;
    const int lanes = (cellH - DpAt(3, dpi) - barsTop) / lane.pitch;
    return lanes > 0 ? lanes : 0;
}

// ── 할 일 패널 폭 (자동값) ─────────────────────────
//   자리 계산이 쓰는 값과 같은 규칙 — 창 폭의 30%(208~352).
inline int TodoPanelAutoWidth(int winW, int dpi) {
    int pw = winW * 30 / 100;
    if (pw < DpAt(208, dpi)) pw = DpAt(208, dpi);
    if (pw > DpAt(352, dpi)) pw = DpAt(352, dpi);
    return pw;
}

// 달력 막대의 모양 (v1.0.19 — v1.0.15~18 과 **반대**)
//   Stripe — 시간 지정      : 배경 없이 **앞 작은 세로 색 막대** + 글자
//   Pill   — 종일(하루)      : **둥근 반투명 바탕 + 얇은 테두리 박스**
//   Soft   — 여러 날(종일)   : 같은 박스가 이어지는 모양(칸 경계에서는 테두리를 열어 둔다)
//
//   v1.0.15~18 은 종일=Stripe · 시간=Pill 이었다(실기기에서 반대로 바꿔 달라고 했다 — v1.0.19).
enum BarStyle {
    BarStripe = 0,
    BarPill = 1,
    BarSoft = 2,
};

// 막대가 '상자(배경+테두리)' 인가 — 종일·여러 날은 상자, 시간 일정은 세로 막대만.
inline bool BarStyleIsBox(int style) { return style == BarPill || style == BarSoft; }

struct Bar {
    VRect rc;
    VRect run;             // 이 주 안에서 이 일정이 이어지는 전체 구간(글자를 한 번만 그릴 때)
    bool first = false;    // 이 주에서 처음 보이는 조각인가
    std::string id;
    std::wstring label;
    bool pill = true;      // 색을 채우는가(시간 일정) — v1.0.15 부터 Pill 만 참
    bool done = false;
    bool flatLeft = false;   // 앞 칸에서 이어짐 → 왼쪽 모서리 각지게
    bool flatRight = false;  // 다음 칸으로 이어짐 → 오른쪽 모서리 각지게
    bool timed = false;      // 시간 지정
    int style = BarStripe;
    int colorIndex = 0;
};

struct Cell {
    dc::Date date;
    VRect rc;
    bool inMonth = false;
    bool isToday = false;
    bool isSelected = false;
    int col = 0, row = 0;
    std::wstring mark;         // 공휴일/24절기 (날짜 숫자 오른쪽)
    bool markIsHoliday = false;
    VRect markRc;
    std::vector<Bar> bars;
    int hiddenCount = 0;
    int moreY = -1;         // '+N' 을 그릴 y (자리가 있을 때만)
};

struct Row {
    VRect rc, del, dot;
    VRect check;          // v1.0.43 — 완료 체크 상자(누르면 완료↔미완료, 본문 클릭과 분리)
    std::wstring time, title, kind;
    std::string id;
    int colorIndex = 0;
    bool done = false, timed = false, important = false;
    bool highlight = false;   // v1.0.32 — 검색에서 찾은 일정(잠깐 강조)
};

// v1.0.43 — 일정 목록 한 줄에서 누른 자리 구분.
//   체크 상자(완료 토글) · ×(삭제) · 본문(수정 창)을 같은 규칙으로 나눠
//   앱(native_view.cpp 의 hots)과 테스트가 같은 판정을 쓴다.
enum EventRowHit {
    EventRowHitNone = 0,
    EventRowHitCheck = 1,    // 완료 체크 상자 — 팝업을 열지 않고 완료↔미완료
    EventRowHitBody = 2,     // 줄 본문 — 일정 수정 창
    EventRowHitDelete = 3,   // × — 삭제 창
};

inline bool RectHasPoint(const VRect& r, int x, int y) {
    return !r.empty() && x >= r.l && x < r.r && y >= r.t && y < r.b;
}

inline EventRowHit EventRowHitAt(const Row& row, int x, int y) {
    if (RectHasPoint(row.check, x, y)) return EventRowHitCheck;
    if (RectHasPoint(row.del, x, y)) return EventRowHitDelete;
    if (RectHasPoint(row.rc, x, y)) return EventRowHitBody;
    return EventRowHitNone;
}

// 상단 분류 칩 (v1.0.15) — 일정수첩 v1.28 의 `.cal-cat` 알약
struct Chip {
    VRect rc;
    std::string id;        // "all" 또는 분류 id(eventCategories)
    std::wstring name;     // "전체" / "업무"
    int count = 0;
    bool on = false;
    bool isAll = false;
    int colorIndex = 0;
    int row = 0;           // v1.0.19 — 접힌 줄(0 = 첫 줄)
    int nameW = 0;         // v1.0.19 — 이 칩에서 이름에 쓸 수 있는 폭(px)
};

// 칩을 놓기 전의 한 줄짜리 재료
struct ChipItem {
    std::string id;
    std::wstring name;
    int count = 0;
    bool isAll = false;
    int colorIndex = 0;
};

// 칩 배치의 여백·글꼴 — 달력 줄과 할 일 패널이 조금씩 다르다(그리는 쪽과 같은 상수).
struct ChipSpec {
    int padX = 9;
    int dotW = 11;
    int countGap = 6;
    int gap = 5;
    int rowGap = 4;
    int chipFont = 11;
    int countFont = 10;
    int chipH = 28;
    int manageW = 28;
    int manageGap = 6;
    int rowsMax = 2;
};

struct ChipPlaceResult {
    std::vector<Chip> chips;
    int hidden = 0;
    int rows = 1;
    int rowH = 0;       // rows * chipH + (rows-1)*rowGap
};

// 칩들을 줄에 놓는다 — 폭은 **실제 글자 폭**(MeasureTextPx)으로 잰다(v1.0.19).
//   한 줄에 안 들어가면 둘째 줄로 접고(rowsMax), 첫 줄 끝에는 ＋ 단추 자리를 비워 둔다.
//   reserveEnd = 줄 끝에 `…` 자리(16px)를 비워 둔다(남는 칩이 있을 때만).
inline std::wstring Utf8ToWidePure(const std::string& s);   // 정의는 아래(FilterLabelOf 가 먼저 쓴다)

// ── v1.0.27: 분류 칩 **여러 개 고르기** ─────────────
//   요청(김진현 님, 2026-12-10): "칩을 2개·3개 이상 다중 선택해 여러 분류의 일정을 함께 보고 싶다.
//   '전체'를 누르면 모두, 개별 칩을 누르면 토글."
//   그래서 설정 값(eventFilter)은 `all` 또는 **분류 id 를 쉼표로 이은 문자열**이다(옛 값 `work`
//   그대로 읽힌다 — 한 개짜리 조합이다). 규칙은 이 네 함수 하나에 모아 두고, 칩·달력·목록·
//   머리줄이 모두 같은 함수를 쓴다(한 곳만 고쳐 규칙이 갈라지지 않게).
inline bool FilterIsAll(const std::string& f) { return f.empty() || f == "all"; }

// 이 분류(id)가 지금 보이는 조합에 들어 있는가. 조합이 '전체'면 늘 참.
inline bool FilterHasKind(const std::string& f, const std::string& id) {
    if (FilterIsAll(f)) return true;
    size_t at = 0;
    while (at <= f.size()) {
        size_t comma = f.find(',', at);
        if (comma == std::string::npos) comma = f.size();
        if (comma > at && f.compare(at, comma - at, id) == 0) return true;
        if (comma >= f.size()) break;
        at = comma + 1;
    }
    return false;
}

inline std::vector<std::string> FilterKinds(const std::string& f) {
    std::vector<std::string> out;
    if (FilterIsAll(f)) return out;
    size_t at = 0;
    while (at <= f.size()) {
        size_t comma = f.find(',', at);
        if (comma == std::string::npos) comma = f.size();
        if (comma > at) out.push_back(f.substr(at, comma - at));
        if (comma >= f.size()) break;
        at = comma + 1;
    }
    return out;
}

inline std::string FilterJoin(const std::vector<std::string>& kinds) {
    std::string out;
    for (const auto& k : kinds) {
        if (k.empty()) continue;
        bool dup = false;
        size_t at = 0;   // 같은 분류가 두 번 들어가지 않게
        while (!out.empty() && at <= out.size()) {
            size_t comma = out.find(',', at);
            if (comma == std::string::npos) comma = out.size();
            if (comma > at && out.compare(at, comma - at, k) == 0) dup = true;
            if (comma >= out.size()) break;
            at = comma + 1;
        }
        if (dup) continue;
        if (!out.empty()) out += ',';
        out += k;
    }
    return out.empty() ? std::string("all") : out;
}

// 칩을 눌렀을 때 — '전체'(id 없음)면 모두, 켜져 있던 칩이면 끄고, 꺼져 있던 칩이면 더한다.
//   마지막 하나를 끄면 '전체'로 돌아간다(보이는 일정이 갑자기 0건이 되지 않게).
inline std::string FilterToggle(const std::string& f, const std::string& id) {
    if (id.empty() || id == "all") return "all";   // '전체' 칩
    std::vector<std::string> kinds = FilterKinds(f);
    auto it = std::find(kinds.begin(), kinds.end(), id);
    if (it != kinds.end()) kinds.erase(it);
    else kinds.push_back(id);
    return FilterJoin(kinds);
}

// 문서에 있는 분류만 남기고 **칩 순서**(분류 순서)로 맞춘다 — 머리줄 이름도 순서가 안정된다.
inline std::string FilterNormalize(const std::string& f,
                                   const std::vector<std::pair<std::string, std::wstring>>& cats) {
    if (FilterIsAll(f)) return "all";
    std::vector<std::string> kinds;
    for (const auto& c : cats) {
        if (FilterHasKind(f, c.first)) kinds.push_back(c.first);
    }
    return FilterJoin(kinds);
}

// 고른 분류들의 이름을 한 줄로 — "업무 · 개인". (전체면 빈 문자열)
inline std::wstring FilterLabelOf(const std::string& f,
                                 const std::vector<std::pair<std::string, std::wstring>>& cats) {
    if (FilterIsAll(f)) return std::wstring();
    std::wstring out;
    for (const auto& c : cats) {
        if (!FilterHasKind(f, c.first)) continue;
        if (!out.empty()) out += L" · ";
        out += c.second;
    }
    if (out.empty()) out = Utf8ToWidePure(f);
    return out;
}

inline ChipPlaceResult PlaceChips(const std::vector<ChipItem>& items, const std::string& filter,
                                  int left, int right, int top, const ChipSpec& spec,
                                  bool reserveEnd) {
    ChipPlaceResult out;
    const int manageW = spec.manageW;
    const int manageGap = spec.manageGap;
    auto countText = [](int n) { return std::to_wstring(n) + L"건"; };
    int row = 0, x = left;
    int usedRows = 1;
    int hidden = 0;
    for (const auto& p : items) {
        const int countW = MeasureTextPx(countText(p.count), spec.countFont);
        const int fixed = spec.padX * 2 + (p.isAll ? 0 : spec.dotW) + spec.countGap;
        int w = fixed + MeasureTextPx(p.name, spec.chipFont) + countW + 1;
        bool placed = false;
        for (int guard = 0; guard < 4 && !placed; guard++) {
            const int limit = ((row == 0) ? (right - manageW - manageGap) : right) -
                              (reserveEnd ? 16 : 0);
            if (x + w <= limit) {
                placed = true;
                break;
            }
            if (x > left) {
                if (row + 1 >= spec.rowsMax) break;
                row += 1;
                x = left;
                if (row + 1 > usedRows) usedRows = row + 1;
                continue;
            }
            const int room = limit - left;
            if (room < 44) break;
            w = room;   // 이름 하나가 줄보다 길다 — 그리는 쪽(말줄임)이 줄여 그린다
            placed = true;
        }
        if (!placed) {
            hidden += 1;
            continue;
        }
        Chip c;
        c.id = p.id;
        c.name = p.name;
        c.count = p.count;
        c.isAll = p.isAll;
        // '전체'가 켜져 있으면 개별 칩은 꺼진 상태(눌러서 좁힐 수 있다는 뜻).
        c.on = p.isAll ? FilterIsAll(filter) : (!FilterIsAll(filter) && FilterHasKind(filter, p.id));
        c.colorIndex = p.colorIndex;
        c.row = row;
        c.nameW = std::max(0, w - fixed - countW);
        const int chipTop = top + row * (spec.chipH + spec.rowGap);
        c.rc = VRect{x, chipTop, x + w, chipTop + spec.chipH};
        out.chips.push_back(c);
        x += w + spec.gap;
    }
    out.hidden = hidden;
    out.rows = usedRows;
    out.rowH = usedRows * spec.chipH + (usedRows - 1) * spec.rowGap;
    return out;
}

// 오른쪽 `할 일` 패널의 한 줄 (v1.0.16)
struct TodoRow {
    VRect rc;
    VRect box;      // 완료 체크 네모
    VRect title;    // 본문
    VRect meta;     // "업무 · 12/10 마감"
    VRect star;     // ★ 중요
    VRect del;      // × 삭제
    std::wstring text;
    std::wstring metaText;
    std::string id;
    int colorIndex = 0;
    bool done = false;
    bool pinned = false;
    bool overdue = false;   // 마감일이 오늘보다 앞 — 붉게
};

// v1.0.42 — 메모 패널의 한 줄(제목·미리보기·고정·수정 시각)
struct MemoRow {
    VRect rc;
    VRect pin;
    VRect title;
    VRect preview;
    VRect stamp;
    std::wstring titleText;
    std::wstring previewText;
    std::wstring stampText;
    std::string id;
    std::string stampIso;
    bool pinned = false;
};

struct Frame {
    int w = 0, h = 0, dpi = 96, fontScale = 100;
    VRect card, header, catRow, week, grid, footer, footerTitle, list, addBtn;
    VRect rPrev, rNext, rTitle, rToday, rOpacity, rPin, rSettings, rSync, rTodo;
    VRect rSearch;            // v1.0.32 — 🔍 검색 단추(머리말 아이콘 줄)
    bool navCentered = true;  // v1.0.36 — 제목이 달력 가운데인가(좁은 창은 왼쪽 차례)
    int cellW = 0, cellH = 0;
    int numSize = 20, numTop = 3, numLeft = 7;
    int barH = 16, barGap = 3, barInset = 5, barsTop = 25;
    int rowHeight = 34, listVisible = 0, listTotal = 0, listScroll = 0;
    int timeW = 86, titleX = 92;   // 목록의 시간 열·제목 시작(글자 크기에 따라)
    int listCheckW = 0;            // v1.0.43 — 목록 줄 맨 앞 완료 체크 상자 자리(px)
    int listKindW = 56;            // v1.0.20 — 분류 이름 자리(좁은 기둥에서는 0)
    int monthW = 60, yearW = 30;
    int chipH = 28;
    int todayNum = 0;              // `오늘 / {날짜}` 의 날짜 숫자
    std::string filter = "all";    // 지금 고른 분류 칩
    std::vector<Cell> cells;
    std::vector<Row> rows;
    std::vector<Chip> chips;
    int chipsHidden = 0;           // 자리가 없어 못 그린 칩 수
    int catRows = 1;               // v1.0.19 — 분류 칩 줄이 몇 줄로 접혔나(1~2)
    VRect catManage;               // v1.0.19 — 달력 분류 칩 줄 끝의 분류 단추 (v1.0.22 — ＋ 글리프)
    std::vector<dc::EventView> monthEvents;
    std::vector<dc::EventView> dayEvents;
    bool anniversaryList = false;   // v1.0.23 — 기념일 칩을 고르면 목록은 '다가오는 기념일'
    std::wstring titleMonth, titleYear;   // "12월" · "2026" (다른 곳에서 쓰는 값)
    std::wstring titleLabel;              // "2026년 12월" (실제로 그리는 문자열)
    std::wstring titleCompact;            // v1.0.32 — 아주 좁은 창에서는 "12월" (자리가 모자랄 때)
    int monthCount = 0;                   // v1.0.23 — 제목 아래 "이 달 20건"
    std::wstring monthCountLabel;
    std::wstring headline;                // "12월 5일 (토) · 오늘 · 일정 2개"
    std::wstring filterLabel;             // v1.0.23 — 지금 고른 분류 이름("업무") · 전체면 빈 값
    int filterCount = 0;                  // v1.0.27 — 고른 분류 개수(2개 이상이면 다중 선택)
    int hiddenByFilter = 0;               // v1.0.23 — 분류 때문에 목록에서 숨은 그 날 일정 수

    // ── v1.0.20: 세 패널의 자리 ─────────────────────
    int layoutZone[kPanelCount] = {ZoneCenter, ZoneRight, ZoneBottom, ZoneHidden};
    VRect calPanel;                // 달력 패널(요일 줄 + 격자)
    VRect todoPanel;               // 할 일 패널
    VRect listPanel;               // 일정 목록 패널
    VRect splitL, splitR, splitB;  // 경계를 잡는 띠(빈 사각형 = 없음)
    int splitBand = 5;             // 띠 두께(px)
    // 지금 실제로 잡혀 있는 너비·높이 — 끌기를 시작할 때의 값으로 쓴다.
    int leftColW = 0, rightColW = 0, bottomRowH = 0;
    bool calShown = true, listShown = true;

    // ── 오른쪽 `할 일` 패널 (v1.0.16) — v1.0.42: `할 일 | 메모` 탭 · 메모 패널 ──
    bool todoShown = false;        // 이 패널 상자(panel)가 보이는가(할 일 또는 메모 탭)
    bool sideTabs = false;         // v1.0.42 — 머리에 `할 일 | 메모` 탭이 있는가
    bool panelTabMemo = false;     // v1.0.42 — 지금 패널에 메모가 보이는가
    VRect panelTabTodoRc, panelTabMemoRc;   // 탭을 누르는 자리
    VRect panelSearch;             // v1.0.42 — 메모 검색 단추(메모 머리의 🗑 옆)
    bool memoShown = false;        // v1.0.42 — 메모 목록(패널 또는 별도 칸)이 보이는가
    bool memoSeparate = false;     // v1.0.42 — 별도 메모 칸(탭이 아닌 자리)
    VRect memoBox;                 // 메모 패널 전체 상자
    VRect memoHead, memoTitleRc, memoAdd, memoTrash, memoSearch, memoList;
    int memoRowH = 0, memoVisible = 0, memoTotal = 0, memoScroll = 0;
    std::wstring memoCountText;
    std::vector<MemoRow> memoRows;
    VRect panel, panelHead, panelTitle, panelAdd, panelChips, panelList;
    VRect panelTrash;              // v1.0.38 — 할 일 보관함(todoTrash) 단추 (머리말 ＋ 옆)
    VRect panelChipsManage;        // v1.0.19 — 할 일 분류 칩 줄 끝의 분류 단추 (v1.0.22 — ＋)
    int todoChipRows = 1;          // v1.0.19 — 할 일 칩 줄이 몇 줄로 접혔나(1~2)
    int todoRowH = 0, todoVisible = 0, todoTotal = 0, todoScroll = 0;
    int todoUndone = 0, todoDone = 0, todoChipsHidden = 0;
    std::wstring todoTitle;     // "할 일"
    std::wstring todoCount;     // "4" (남은 일)
    std::string todoFilter = "all";
    std::vector<Chip> todoChips;
    std::vector<TodoRow> todoRows;

    // ── v1.0.19: 마우스 클릭 통과 안내 줄 ─────────────────
    //   클릭 통과 중에는 마우스로 아무것도 누를 수 없어 **단축키만** 남는다.
    //   카드 맨 아래에 어떤 단축키가 있는지 은은하게 적어 둔다(켜졌을 때만 자리를 차지한다).
    bool hintShown = false;
    VRect hintRc;
    std::wstring hintText;
};

// ══════════════════════════════════════════════════════════
// v1.0.31 — 안내 토스트(잠깐 뜨는 한 줄)의 자리
// ══════════════════════════════════════════════════════════
//
//   실기기(2026-12-11 · 창이 넓고 일정 목록이 **오른쪽 기둥**): 분류 칩을 누르면 뜨는 안내
//   토스트가 **분류 칩 줄 위에 겹쳐** 칩(`전체 · 업무 · 개인 · 기념일`)과 `＋` 를 가렸다.
//   원인은 자리를 `L.footer.t`(일정 목록 패널의 **위 끝**)에 매단 것 — 목록이 오른쪽 기둥으로
//   가면 그 값이 머리말 바로 아래라, 토스트가 `footer.t − 높이 − 10` 만큼 위로 올라가 칩 줄을 덮었다.
//
//   → 이제 토스트는 **창 아래 끝**(가로 가운데)에 붙는다. 어느 패널 배치에서도 머리말·분류 칩
//     줄과 겹치지 않도록, 아래 끝에서 `Dp(12)` 띄운 자리를 기준으로 하고 **칩 줄 아래**로 한 번 더
//     조인다(아주 낮은 창에서도 칩을 가리지 않는다).
//     · 일정 목록이 **아래 줄**에 있으면 그 줄 바로 위(= 달력 격자의 맨 아랫줄 위)에 둔다 —
//       v1.0.30 이 쓰던 자리 그대로라 목록의 줄을 가리지 않는다.
//     · 클릭 통과 안내 줄이 있으면 그 줄 **위**로 올린다.
//   앱(DrawToast) · 픽셀 미리보기 · 테스트가 모두 이 함수를 쓴다 — 자리가 갈라지지 않게.
inline VRect ToastRect(const Frame& f, int toastH) {
    const int dpi = f.dpi > 0 ? f.dpi : 96;
    const int h = toastH > 0 ? toastH : DpAt(30, dpi);

    // 가로 — 창 가운데(예전 `w = L.w − Dp(80)`). 아주 좁은 창에서는 여백을 줄인다.
    int sideMargin = DpAt(40, dpi);
    int w = f.w - sideMargin * 2;
    if (w < DpAt(120, dpi)) {
        sideMargin = DpAt(8, dpi);
        w = f.w - sideMargin * 2;
    }
    if (w < 0) w = 0;

    // 아래 끝 — 창 아래에서 Dp(12).
    int bottom = f.h - DpAt(12, dpi);
    if (f.hintShown && !f.hintRc.empty()) bottom = std::min(bottom, f.hintRc.t - DpAt(6, dpi));
    // 일정 목록이 **아래 줄**이면 그 줄을 가리지 않는다(= 달력 격자의 맨 아랫줄 위).
    if (f.listShown && f.layoutZone[kPanelList] == ZoneBottom && !f.footer.empty() &&
        f.footer.t > f.header.b) {
        bottom = std::min(bottom, f.footer.t - DpAt(10, dpi));
    }
    int y = bottom - h;

    // 안전선 — 어떤 경우에도 머리말·분류 칩 줄 **아래**.
    const int safeTop = (f.catRow.b > 0 ? f.catRow.b : f.header.b) + DpAt(8, dpi);
    if (y < safeTop) y = safeTop;
    if (y + h > f.h) y = std::max(0, f.h - h);   // 아주 낮은 창 — 창 안에 남긴다

    const int x = (f.w - w) / 2;
    return VRect{x, y, x + w, y + h};
}

// ══════════════════════════════════════════════════════════
// v1.0.36 — 머리말의 **월 이동 줄**(◀ · 2026년 12월 · ▶ … 오늘)
// ══════════════════════════════════════════════════════════
//
//   김진현 님(2026-12-18 · 단톡방 674~675): `2026년 12월` 이 왼쪽에 너무 붙어 좁아 보이고,
//   화살표·`오늘` 이 한쪽에 모여 있어 답답했다.
//
//   → 이제 제목(`2026년 12월` + `이 달 N건`)은 **달력 칸의 가로 가운데**,
//     양쪽 화살표(`◀`·`▶`)는 제목과 넉넉한 여백(Dp(18))을 두고 **좌우 대칭**으로,
//     `오늘` 단추는 **달력 칸의 오른쪽 끝**(툴바 아이콘 줄은 넘지 않는다)에 선다.
//   · 창이 좁아 가운데 정렬이 안 되면 제목을 줄여 보고, 그래도 안 되면 왼쪽 차례로 물러선다.
//     (그때도 `오늘` 은 달력 오른쪽 끝에 둔다 — 겹치면 `오늘`·제목을 차례로 줄인다.)
//   앱(DrawHeader·히트테스트) · 픽셀 미리보기 · 단위 테스트가 이 함수 하나를 쓴다.
struct HeaderNavGroup {
    VRect prev, title, next, today;
    bool centered = true;       // 제목이 달력 가운데 — 아니면 좁은 창의 왼쪽 차례
    int gapNav = 0;             // ◀ · 제목 · ▶ 사이 (가운데일 때 양쪽 같다)
    int gapToday = 0;           // ▶ ↔ 오늘
    int needW = 0;              // 가운데 정렬에 필요한 폭
    int availW = 0;             // 달력 칸 ~ 툴바 아이콘 줄 왼쪽
};

inline HeaderNavGroup HeaderNav(int calL, int calR, int iconLimit, int top, int bottom, int cy,
                                int navW, int todaySize, int titleNeed, int compactNeed, int dpi) {
    HeaderNavGroup g;
    const int dp = dpi > 0 ? dpi : 96;
    auto D = [dp](int v) { return DpAt(v, dp); };
    if (navW <= 0) navW = D(30);
    if (todaySize <= 0) todaySize = D(38);
    const int rightLimit = std::min(calR, iconLimit);
    g.availW = std::max(0, rightLimit - calL);
    const int edge = D(4);
    const int gapNavWant = D(18);
    const int gapNavMin = D(6);
    const int gapTodayMin = D(8);
    const int titleWanted = std::max(D(40), titleNeed);
    g.needW = navW * 2 + titleWanted + gapNavWant * 2 + todaySize + gapTodayMin;

    const int hNav = std::min(navW, std::max(D(12), bottom - top));
    const int navY = cy - hNav / 2;
    const int tdH = std::max(D(20), std::min(todaySize, std::max(D(20), bottom - top)));

    // 오늘 단추 — 달력 칸의 오른쪽 끝 (툴바 아이콘 줄 왼쪽을 넘지 않는다)
    int todayR = rightLimit - edge;
    int todayL = todayR - todaySize;
    if (todayL < calL + edge) {
        todayL = calL + edge;
        if (todayR < todayL) todayR = todayL;
    }
    const int cx = (calL + calR) / 2;

    // ── ① 달력 가운데 정렬 ─────────────────────────────
    bool placed = false;
    {
        int tw = titleWanted;
        const int halfL = (tw + 1) / 2;
        const int halfR = tw - halfL;
        int maxGapL = cx - (calL + edge) - navW - halfL;
        int maxGapR = (todayL - gapTodayMin) - cx - halfR - navW;
        int maxGap = std::min(maxGapL, maxGapR);
        int gap = std::min(gapNavWant, maxGap);
        if (gap < gapNavMin) {
            // 제목을 조금 줄여 양쪽 여백을 지킨다
            const int shrink = 2 * (gapNavMin - maxGap);
            const int smaller = titleWanted - shrink;
            if (smaller >= std::max(D(32), compactNeed)) {
                tw = smaller;
                const int hL = (tw + 1) / 2;
                const int hR = tw - hL;
                maxGapL = cx - (calL + edge) - navW - hL;
                maxGapR = (todayL - gapTodayMin) - cx - hR - navW;
                maxGap = std::min(maxGapL, maxGapR);
                gap = std::min(gapNavWant, maxGap);
                if (gap < gapNavMin) tw = 0;
            } else {
                tw = 0;
            }
        }
        if (tw > 0 && gap >= 0) {
            placed = true;
            g.centered = true;
            g.gapNav = gap;
            const int tl = cx - tw / 2;
            g.title = VRect{tl, top, tl + tw, bottom};
            g.prev = VRect{g.title.l - gap - navW, navY, g.title.l - gap, navY + hNav};
            g.next = VRect{g.title.r + gap, navY, g.title.r + gap + navW, navY + hNav};
            g.today = VRect{todayL, cy - tdH / 2, todayR, cy - tdH / 2 + tdH};
            g.gapToday = g.today.l - g.next.r;
        }
    }

    // ── ② 좁은 창 — 왼쪽 차례로 물러선다 (오늘은 그래도 오른쪽 끝) ──
    if (!placed) {
        g.centered = false;
        struct Trial { int todayW; int gap; int ed; };
        const Trial trials[] = {
            {todaySize, D(4), D(2)},
            {std::min(todaySize, D(30)), D(4), D(2)},
            {std::min(todaySize, D(28)), D(2), D(1)},
            {std::min(todaySize, D(24)), D(1), 0},
        };
        int chosen = 0;
        for (int i = 0; i < 4; i++) {
            const Trial& t = trials[i];
            const int tR = rightLimit - t.ed;
            const int tL = std::max(calL + t.ed, tR - t.todayW);
            const int titleL = calL + t.ed + navW + t.gap;
            const int room = (tL - gapTodayMin) - t.gap - navW - titleL;
            chosen = i;
            if (room >= compactNeed) break;
        }
        const Trial& t = trials[chosen];
        int tR = rightLimit - t.ed;
        int tL = std::max(calL + t.ed, tR - t.todayW);
        if (tR < tL) tR = tL;
        const int titleL = calL + t.ed + navW + t.gap;
        const int room = std::max(0, (tL - gapTodayMin) - t.gap - navW - titleL);
        const int tw = std::min(titleWanted, room);
        g.gapNav = t.gap;
        g.prev = VRect{calL + t.ed, navY, calL + t.ed + navW, navY + hNav};
        g.title = VRect{titleL, top, titleL + tw, bottom};
        g.next = VRect{g.title.r + t.gap, navY, g.title.r + t.gap + navW, navY + hNav};
        g.today = VRect{tL, cy - tdH / 2, tR, cy - tdH / 2 + tdH};
        g.gapToday = g.today.l - g.next.r;
    }
    return g;
}

struct FrameInput {
    int w = 0, h = 0, dpi = 96, fontScale = 100;
    // v1.0.26 — 설정에서 고른 글씨체(fc::Face). 막대 높이·여백이 이 글씨체의 잉크에서 나온다.
    int fontFamily = fc::kFaceRound;
    dc::Date today, selected;
    int monthShift = 0, listScroll = 0;
    bool showHoliday = true, showTerms = true;
    std::string eventFilter = "all";   // "all" 또는 분류 id
    bool showTodos = false;            // v1.0.16: 할 일 패널
    int todoScroll = 0;
    std::string todoFilter = "all";
    // v1.0.42 — 메모 표시(기본 false: 예전 호출·시험은 그대로) · 메모 위치 · 탭 상태 · 스크롤
    bool showMemo = false;
    std::string memoPosition = "tab";  // tab · right · left · bottom
    int panelTab = 1;                  // 0 할 일 · 1 메모
    int memoScroll = 0;
    bool clickThrough = false;         // v1.0.19: 마우스 클릭 통과 → 아래에 단축키 안내
    PanelLayout layout;                // v1.0.20: 세 패널의 자리·경계 너비
    std::string highlightId;           // v1.0.32: 검색에서 찾은 일정(목록에서 잠깐 강조)
    const dc::Json* doc = nullptr;
};

// v1.0.32 — `target` 이 보이도록 하는 달 이동 값(monthShift).
//   달력은 `today 월 + monthShift` 를 그리므로, 검색에서 찾은 날짜로 **바로 이동**할 때 쓴다.
inline int MonthShiftFor(const dc::Date& today, const dc::Date& target) {
    if (!today.valid() || !target.valid()) return 0;
    return (target.y - today.y) * 12 + (target.m - today.m);
}

// v1.0.44 — 달력 칸(이전달·다음달 칸 포함)을 눌렀을 때의 결과.
//   김진현 님 피클 요청(단톡방 #3447 · #3448)
//     "하나 더 12월에서 1월쪽 날짜를 클릭하면 클릭이 안되는데 클릭 되면서 넘어가게 해줄 수 있어?"
//     "당연히 그 반대도 되어야하고"
//   지금 보고 있는 달(오늘 + curShift) 밖의 칸을 누르면 그 달로 넘어가고(연도 올림·내림 포함),
//   누른 그 날짜를 고른다. 같은 달 칸이면 달 이동 없이 그 날만 고른다(기존 동작 그대로).
struct DayClickResult {
    bool valid = false;
    dc::Date date;
    int monthShift = 0;
    bool switchedMonth = false;
};

inline DayClickResult DayCellClick(const dc::Date& today, int curShift, const dc::Date& clicked) {
    DayClickResult r;
    if (!today.valid() || !clicked.valid()) return r;
    r.valid = true;
    r.date = clicked;
    r.monthShift = MonthShiftFor(today, clicked);
    r.switchedMonth = (r.monthShift != curShift);
    return r;
}

// v1.0.44 — 칸 하나의 param(날짜 숫자 y*10000 + m*100 + d)과 날짜 사이의 변환.
inline int DayCellParam(const dc::Date& d) { return d.y * 10000 + d.m * 100 + d.d; }
inline dc::Date DayCellParamToDate(int param) {
    return dc::Date{param / 10000, (param / 100) % 100, param % 100};
}

// v1.0.44 — 더블클릭으로 일정 추가 창을 열 날짜.
//   이전달/다음달 칸을 눌러 달이 막 넘어간 자리에서 더블클릭이 오면(같은 자리 · 더블클릭 시간 안),
//   새 달에서 그 자리에 새로 놓인 엉뚱한 칸이 아니라 **처음 누른 날**로 일정 추가 창을 연다.
inline dc::Date DblClickDayTarget(bool justSwitchedMonth, bool sameSpot, const dc::Date& switchedDay,
                                  const dc::Date& hitNow) {
    if (justSwitchedMonth && sameSpot && switchedDay.valid()) return switchedDay;
    return hitNow;
}

inline const wchar_t* WeekdayKoShort(int wd) {
    static const wchar_t* kNames[7] = {L"일", L"월", L"화", L"수", L"목", L"금", L"토"};
    if (wd < 0 || wd > 6) return L"";
    return kNames[wd];
}

// UTF-8 → wstring (Win32 없이) — 미리보기·테스트에서도 같은 함수를 쓴다.
inline std::wstring Utf8ToWidePure(const std::string& s) {
    std::wstring out;
    out.reserve(s.size());
    size_t i = 0;
    while (i < s.size()) {
        unsigned char c = static_cast<unsigned char>(s[i]);
        unsigned cp = 0;
        int extra = 0;
        if (c < 0x80) {
            cp = c;
        } else if ((c & 0xE0) == 0xC0) {
            cp = c & 0x1F;
            extra = 1;
        } else if ((c & 0xF0) == 0xE0) {
            cp = c & 0x0F;
            extra = 2;
        } else if ((c & 0xF8) == 0xF0) {
            cp = c & 0x07;
            extra = 3;
        } else {
            i++;
            continue;
        }
        if (i + static_cast<size_t>(extra) >= s.size()) break;
        for (int k = 1; k <= extra; k++) {
            unsigned char cc = static_cast<unsigned char>(s[i + static_cast<size_t>(k)]);
            if ((cc & 0xC0) != 0x80) {
                cp = 0;
                extra = 0;
                break;
            }
            cp = (cp << 6) | (cc & 0x3F);
        }
        i += static_cast<size_t>(extra) + 1;
        if (cp == 0) continue;
        if (cp <= 0xFFFF) {
            out.push_back(static_cast<wchar_t>(cp));
        } else if (cp <= 0x10FFFF) {
            cp -= 0x10000;
            out.push_back(static_cast<wchar_t>(0xD800 + (cp >> 10)));
            out.push_back(static_cast<wchar_t>(0xDC00 + (cp & 0x3FF)));
        }
    }
    return out;
}

inline std::wstring ShortenW(const std::string& utf8, size_t maxChars) {
    std::wstring w = Utf8ToWidePure(utf8);
    for (auto& ch : w) {
        if (ch == L'\n' || ch == L'\r' || ch == L'\t') ch = L' ';
    }
    if (w.size() <= maxChars) return w;
    if (maxChars == 0) return std::wstring();
    return w.substr(0, maxChars - 1) + L"…";
}

// 글자 폭 어림 — 배치(view_core)는 GDI 없이 돌아야 해서 글꼴을 잴 수 없다.
//   한글·CJK 는 전각(1em), 숫자·라틴은 0.56em 으로 본다. 말줄임은 그리는 쪽이 맡는다.
inline int TextWidthEstimate(const std::wstring& s, int px) {
    int w = 0;
    for (wchar_t ch : s) {
        if (ch >= 0x1100) w += px;
        else if (ch == L' ') w += px * 30 / 100;
        else w += px * 56 / 100;
    }
    return w;
}

// v1.0.19 — **실제 글자 폭**을 재는 함수를 꽂을 수 있게 한다.
//
//   실기기에서 분류 칩 이름이 `전... 20건` 처럼 잘렸다. 원인은 어림값이 1~3px 모자랐기 때문이다:
//   배치는 어림값으로 칩 폭을 정하는데, 그리는 쪽은 GDI 로 **실제 폭**을 재서 말줄임(DT_END_ELLIPSIS)
//   을 넣는다. 한 픽셀만 모자라도 `전체` → `전…` 이 된다.
//   → 앱(native_view)은 GDI 로 재는 함수를 꽂고, 테스트는 가짜 자를 꽂는다.
//     꽂지 않으면(미리보기 덤프) 어림값을 쓴다 — 어림값은 라틴을 조금 넉넉히 보므로 안전한 쪽이다.
using TextMeasureFn = int (*)(const wchar_t* text, int px);
inline TextMeasureFn& TextMeasureHook() {
    static TextMeasureFn fn = nullptr;
    return fn;
}
inline void SetTextMeasureHook(TextMeasureFn fn) { TextMeasureHook() = fn; }

// px = 글꼴 높이(px, MakeFont 의 값과 같다). 실제 자가 있으면 그 값, 없으면 어림값.
inline int MeasureTextPx(const std::wstring& s, int px) {
    if (s.empty() || px <= 0) return 0;
    TextMeasureFn fn = TextMeasureHook();
    if (fn) {
        const int w = fn(s.c_str(), px);
        if (w > 0) return w;
    }
    return TextWidthEstimate(s, px);
}

// 하단 머리줄 — "%s" 로 요일을 넣다가 인코딩이 깨지던 자리(v1.0.11 의 `12월 5일 ( Ň)`).
//   이제는 문자열을 그대로 이어 붙인다.
inline std::wstring DateHeadline(const dc::Date& d, int count, bool isToday) {
    std::wstring s = std::to_wstring(d.m);
    s += L"월 ";
    s += std::to_wstring(d.d);
    s += L"일 (";
    s += WeekdayKoShort(dc::WeekdayOf(d));
    s += L")";
    if (isToday) s += L" · 오늘";
    if (count > 0) {
        s += L" · 일정 ";
        s += std::to_wstring(count);
        s += L"개";
    } else {
        s += L" · 일정 없음";
    }
    return s;
}

// ── 격자에 보이는 일정을 요일 칸마다 줄(lane)에 배치 ─────────────
//   같은 주 안에서 겹치지 않는 가장 위 줄에 넣고, 이어지는 날은 그 줄을 그대로 쓴다.
namespace detail {

struct WeekItem {
    const dc::EventView* ev = nullptr;
    int colStart = 0, colEnd = 0;
    size_t order = 0;
};

}  // namespace detail

// v1.0.19 — 마우스 클릭 통과 중의 단축키 안내.
//
//   클릭 통과(clickThrough)가 켜지면 마우스로는 아무것도 누를 수 없다 → 화면 맨 아래에
//   **실제로 등록되는 단축키**만 은은하게 적어 둔다(window.cpp WindowRegisterHotkey 와 같은 키):
//     Ctrl+Alt+D 클릭 통과 해제 · Ctrl+Alt+N 일정 추가 · Ctrl+Alt+T 할 일 추가 · Ctrl+Alt+R 복구
//   · 폭에 들어가는 만큼만 붙이고, 남으면 `…`(좁은 380 창에서도 잘리지 않는다)
inline std::vector<std::wstring> ShortcutHintSegments() {
    return {L"Ctrl+Alt+D 해제", L"Ctrl+Alt+N 일정 추가", L"Ctrl+Alt+T 할 일 추가",
            L"Ctrl+Alt+R 복구"};
}

inline std::wstring HintText(bool clickThrough, int width, int px) {
    if (!clickThrough) return std::wstring();
    const std::wstring prefix = L"클릭 통과 중";
    const std::wstring sep = L"  ·  ";
    const std::vector<std::wstring> segs = ShortcutHintSegments();
    std::wstring out;
    size_t used = 0;
    for (size_t i = 0; i < segs.size(); i++) {
        const std::wstring next = out.empty() ? segs[i] : out + sep + segs[i];
        if (MeasureTextPx(prefix + L"  " + next, px) > width) break;
        out = next;
        used = i + 1;
    }
    if (out.empty()) return prefix;
    std::wstring text = prefix + L"  " + out;
    if (used < segs.size()) text += L"  …";
    return text;
}

// ══════════════════════════════════════════════════════════
// 배치 — 머리말 · 분류 칩(늘 창 위) → 세 패널(자리대로)
// ══════════════════════════════════════════════════════════
inline void BuildFrame(Frame* out, const FrameInput& in) {
    if (!out) return;
    Frame f;
    f.w = in.w;
    f.h = in.h;
    f.dpi = in.dpi > 0 ? in.dpi : 96;
    f.fontScale = in.fontScale > 0 ? in.fontScale : 100;
    const int dpi = f.dpi;
    const int fs = f.fontScale;
    auto Dp = [dpi](int v) { return DpAt(v, dpi); };
    auto Dps = [dpi, fs](int v) { return DpAt(v * fs / 100, dpi); };

    const int pad = Dp(16);
    const bool compact = in.h < Dp(640);
    // v1.0.23 — 제목 아래 `이 달 N건` 한 줄이 늘었으므로, 글자를 크게 쓰면(fontScale>110) 머리말을 그만큼 높인다.
    const int headerH = (compact ? Dp(40) : Dp(46)) + (fs > 110 ? Dp(10) : 0);
    const int chipH = (compact ? Dp(24) : Dp(28)) * fs / 100;
    const int weekH = compact ? Dp(20) : Dp(22);

    f.card = VRect{0, 0, in.w, in.h};
    f.header = VRect{pad, pad, std::max(pad + 40, in.w - pad), pad + headerH};
    const int contentL = pad;
    const int contentR = std::max(pad + 40, in.w - pad);

    // ── 보고 있는 달 ────────────────────────────────
    int year = in.today.y;
    int month = in.today.m + in.monthShift;
    while (month > 12) {
        month -= 12;
        year += 1;
    }
    while (month < 1) {
        month += 12;
        year -= 1;
    }
    f.titleMonth = std::to_wstring(month) + L"월";
    f.titleYear = std::to_wstring(year);
    f.titleLabel = std::to_wstring(year) + L"년 " + std::to_wstring(month) + L"월";

    const dc::Date first{year, month, 1};
    const int offset = dc::WeekdayOf(first);
    const dc::Date gridStart = dc::AddDays(first, -offset);
    const dc::Date gridEnd = dc::AddDays(gridStart, 41);
    const dc::Date monthLast{year, month, dc::DaysInMonth(year, month)};

    // ── 분류 칩 줄 (일정수첩 eventCategories 그대로) ────
    std::vector<std::pair<std::string, std::wstring>> cats;   // (id, 이름)
    std::vector<int> catColors;
    {
        const dc::Json& doc = in.doc ? *in.doc : EmptyJsonDoc();
        for (const auto& c : dc::EventCatsAlive(doc)) {
            cats.emplace_back(c.id, Utf8ToWidePure(c.name));
            const int idx = CategoryColorIndex(doc, c.id);   // v1.0.21 — 24색
            catColors.push_back(idx);
        }
    }

    std::vector<dc::EventView> allMonth;
    if (in.doc) allMonth = dc::BuildEventViews(*in.doc, gridStart, gridEnd, 600);
    auto inViewedMonth = [&](const dc::EventView& ev) {
        return !(ev.end < first) && !(monthLast < ev.start);
    };
    // ── 분류 칩 집계 (v1.0.23 — 폰·웹과 같은 **전체 일정 누계**) ─────────
    //   실기기(2026-12-08): 칩이 **그 달** 건수를 세어 12월에 `기념일 0건` 으로 보였고, 폰의
    //   `전체 39 · 업무 15 · 개인 18 · 기념일 6` 과 달라 "동기화가 안 됐다"고 판단하게 됐다.
    //   → 칩은 문서 전체 누계(폰 일정관리·웹 일정수첩과 같다), 제목 아래에 `이 달 20건` 을 따로 적는다.
    int allCount = 0;
    std::vector<int> catCount(cats.size(), 0);
    if (in.doc) {
        const dc::Json& evs = (*in.doc)["events"];
        if (evs.isArray()) {
            for (const auto& e : evs.items()) {
                if (!dc::EventIsValid(e)) continue;
                const std::string id = e["id"].asString();
                if (!id.empty() && dc::IsDeleted(*in.doc, id)) continue;
                allCount++;
                std::string kind = e["kind"].asString();
                if (kind.empty()) kind = "work";
                for (size_t i = 0; i < cats.size(); i++) {
                    if (cats[i].first == kind) catCount[i]++;
                }
            }
        }
    }
    // 제목 아래 `이 달 N건` — 달력에 그 달 보이는 수(칩 집계와 역할이 다르다)
    int monthCount = 0;
    for (const auto& ev : allMonth) {
        if (!inViewedMonth(ev)) continue;
        monthCount++;
    }
    f.monthCount = monthCount;
    f.monthCountLabel = L"이 달 " + std::to_wstring(monthCount) + L"건";

    std::string filter = FilterNormalize(in.eventFilter, cats);
    f.filter = filter;
    f.filterCount = static_cast<int>(FilterKinds(filter).size());   // v1.0.27 — 몇 개 분류를 보는가

    // ── 패널의 자리 (v1.0.20 → v1.0.42 메모) ─────────────
    //   · 메모 표시 ON/OFF · 메모 위치(탭 / 오른쪽 / 왼쪽 / 아래)를 여기서 자리로 옮긴다.
    //   · 탭이면 메모는 할 일 패널 상자 안에 함께 산다(할 일을 꺼 두었어도 메모 탭이 있으면 상자는 보인다).
    //   · 별도 칸이면 그 자리를 먼저 잡고, 같은 자리에 있던 패널은 규칙(NormalizeLayout)에 따라 숨는다.
    const int memoPos = NormalizeMemoPosition(MemoPositionFromKey(in.memoPosition, MemoPosTab));
    const bool memoOn = in.showMemo;
    const bool memoInTab = memoOn && memoPos == MemoPosTab;
    const bool memoWantsDock = memoOn && memoPos != MemoPosTab;
    const bool todoBoxWanted = in.showTodos || memoInTab;
    PanelLayout lay = NormalizeLayout(in.layout);
    if (!todoBoxWanted) lay.zone[kPanelTodo] = ZoneHidden;
    lay.zone[kPanelMemo] = memoWantsDock ? MemoPositionZone(memoPos) : ZoneHidden;
    lay = NormalizeLayout(lay);
    f.layoutZone[kPanelCalendar] = lay.zone[kPanelCalendar];
    f.layoutZone[kPanelTodo] = lay.zone[kPanelTodo];
    f.layoutZone[kPanelList] = lay.zone[kPanelList];
    f.layoutZone[kPanelMemo] = lay.zone[kPanelMemo];

    // ── 칩 배치 (v1.0.19 — 실제 글자 폭·두 줄 접기·＋ 단추 자리) ──────
    const int catRowTop = f.header.b + Dp(4);
    const int manageW = chipH;
    const int hintH = in.clickThrough ? Dp(22) : 0;
    const int bodyBottom = in.h - pad - (hintH > 0 ? hintH + Dp(2) : 0);

    std::vector<ChipItem> chipItems;
    {
        ChipItem all;
        all.id = "all";
        all.name = L"전체";
        all.count = allCount;
        all.isAll = true;
        chipItems.push_back(all);
        for (size_t i = 0; i < cats.size(); i++) {
            ChipItem c;
            c.id = cats[i].first;
            c.name = cats[i].second;
            c.count = catCount[i];
            c.colorIndex = i < catColors.size() ? catColors[i] : 0;
            chipItems.push_back(c);
        }
    }
    ChipSpec calSpec;
    calSpec.padX = Dp(9);
    calSpec.dotW = Dp(11);
    calSpec.countGap = Dp(6);
    calSpec.gap = Dp(5);
    calSpec.rowGap = Dp(4);
    calSpec.chipFont = Dps(11);
    calSpec.countFont = Dps(10);
    calSpec.chipH = chipH;
    calSpec.manageW = manageW;
    calSpec.manageGap = Dp(6);
    calSpec.rowsMax = 2;

    // 달력이 가운데 칸이면 그만큼은 남긴다(아래 목록이 격자를 납작하게 만들지 않게).
    const int calMinH = (lay.zone[kPanelCalendar] == ZoneCenter) ? CalendarMinHeight(dpi) : 0;

    // 칩 줄이 r 줄일 때 그 아래에 남는 자리 — 패널 자리와 격자 줄 수를 재는 데 쓴다.
    auto zonesForRows = [&](int rows, bool reserveEnd) {
        const int rowH = rows * chipH + (rows - 1) * Dp(4);
        const VRect content{contentL, catRowTop + rowH + Dp(4), contentR, bodyBottom};
        ZoneBoxes zb = ComputeZones(content, dpi, lay, in.h, calMinH, in.w);
        return zb;
    };

    // ── 칩 줄의 좌우 끝 = **달력 패널의 폭**(v1.0.21) ─────────
    //   실기기(2026-12-08): 분류 칩 줄이 창 끝까지 늘어나, 칩 줄 끝의 단추가 오른쪽 `할 일` 패널
    //   위(= 창 맨 오른쪽)까지 밀려 있었다. 칩 줄은 달력 칸에 속하므로, 달력 칸의 좌우 끝을
    //   먼저 재서 그 안에 칩과 분류 단추를 둔다. 패널 자리를 어떻게 바꿔도(왼쪽/가운데/오른쪽/아래)
    //   달력 칸의 오른쪽 끝이 곧 단추 자리다.
    //   · 가로 폭은 칩 줄이 몇 줄로 접히든 달라지지 않으므로 1줄 기준으로 한 번만 잰다.
    const VRect calBoxForChips = zonesForRows(1, false).panelBox[kPanelCalendar];
    const int chipL = (!calBoxForChips.empty() && calBoxForChips.l > contentL) ? calBoxForChips.l
                                                                              : contentL;
    const int chipR = (!calBoxForChips.empty() && calBoxForChips.r < contentR) ? calBoxForChips.r
                                                                              : contentR;

    ChipPlaceResult calChips = PlaceChips(chipItems, filter, chipL, chipR, catRowTop, calSpec,
                                          false);
    int finalRows = calSpec.rowsMax;
    if (calChips.rows > 1) {
        // 두 줄로 접었더니 정작 **일정 막대가 설 자리**가 없어지면(최소 크기 380×560) 한 줄로.
        ZoneBoxes zb2 = zonesForRows(calChips.rows, false);
        const VRect calBox = zb2.panelBox[kPanelCalendar];
        const int gridH2 = calBox.h() - weekH - Dp(4);
        ZoneBoxes zb1 = zonesForRows(1, false);
        const int gridH1 = zb1.panelBox[kPanelCalendar].h() - weekH - Dp(4);
        if (GridLanesForHeight(gridH2, dpi, fs, in.fontFamily) < 2 &&
            GridLanesForHeight(gridH1, dpi, fs, in.fontFamily) > 0) {
            finalRows = 1;
        }
    }
    if (calChips.hidden > 0) {
        calChips = PlaceChips(chipItems, filter, chipL, chipR, catRowTop, calSpec, true);
    }
    if (calChips.rows > finalRows) {
        calSpec.rowsMax = finalRows;
        calChips = PlaceChips(chipItems, filter, chipL, chipR, catRowTop, calSpec,
                              calChips.hidden > 0);
    }
    f.chips = calChips.chips;
    f.chipsHidden = calChips.hidden;
    f.catRows = calChips.rows;
    f.chipH = chipH;
    f.catRow = VRect{chipL, catRowTop, chipR, catRowTop + calChips.rowH};
    // 분류 단추는 칩 줄(달력 칸)의 오른쪽 끝에 붙는다 — 창 끝이 아니다(v1.0.21).
    //   v1.0.22 — 글리프만 톱니(⚙)에서 ＋ 로 바뀌고 자리·크기(28×28)는 그대로다.
    f.catManage = VRect{chipR - manageW, catRowTop, chipR, catRowTop + chipH};

    // ── 패널 자리 확정 ───────────────────────────────
    const VRect content{contentL, f.catRow.b + Dp(4), contentR, bodyBottom};
    ZoneBoxes zones = ComputeZones(content, dpi, lay, in.h, calMinH, in.w);
    f.calPanel = zones.panelBox[kPanelCalendar];
    f.todoPanel = zones.panelBox[kPanelTodo];
    f.listPanel = zones.panelBox[kPanelList];
    const VRect memoDockBox = zones.panelBox[kPanelMemo];
    f.layoutZone[kPanelCalendar] = zones.zone[kPanelCalendar];
    f.layoutZone[kPanelTodo] = zones.zone[kPanelTodo];
    f.layoutZone[kPanelList] = zones.zone[kPanelList];
    f.layoutZone[kPanelMemo] = zones.zone[kPanelMemo];
    f.splitL = zones.splitL;
    f.splitR = zones.splitR;
    f.splitB = zones.splitB;
    f.leftColW = zones.left.w();
    f.rightColW = zones.right.w();
    f.bottomRowH = zones.bottom.h();
    f.splitBand = SplitterBand(dpi);
    f.calShown = (zones.zone[kPanelCalendar] != ZoneHidden) && !f.calPanel.empty();
    f.listShown = (zones.zone[kPanelList] != ZoneHidden) && !f.listPanel.empty();

    // ── 달력 패널: 요일 줄 + 격자 ─────────────────────
    if (f.calShown) {
        f.week = VRect{f.calPanel.l, f.calPanel.t, f.calPanel.r, f.calPanel.t + weekH};
        f.grid = VRect{f.calPanel.l, f.week.b + Dp(4), f.calPanel.r, f.calPanel.b};
    }

    // ── 일정 목록 패널: 머리줄 + 줄들 ─────────────────
    if (f.listShown) {
        const int titleHutf = f.listPanel.w() < Dp(300) ? Dp(30) : Dp(34);
        f.footer = f.listPanel;
        f.footerTitle = VRect{f.footer.l, f.footer.t, f.footer.r, f.footer.t + titleHutf};
        f.list = VRect{f.footer.l, f.footerTitle.b + Dp(2), f.footer.r, f.footer.b};
        const int addW = f.listPanel.w() < Dp(360) ? Dp(30) : Dp(78);
        f.addBtn = VRect{f.footer.r - addW, f.footerTitle.t + Dp(3), f.footer.r,
                         f.footerTitle.t + std::min(Dp(31), titleHutf - Dp(2))};
        if (f.addBtn.b <= f.addBtn.t) f.addBtn.b = f.addBtn.t + Dp(24);
    }

    // ── 머리말 1째 줄 ────────────────────────────────
    //   왼쪽 62%: ‹ "2026년 12월" › · 가운데: [오늘/날짜] · 오른쪽: 아이콘들 · 맨 끝: ↻
    const int headerW = f.header.w();
    const int cy = f.header.cy();
    const int navW = Dp(30);
    const int btnH = Dp(28);
    const int iconGap = Dp(2);

    int opW = Dps(58);
    // v1.0.32 — 아이콘 줄에 🔍 검색이 하나 더 붙었다(오른쪽부터 ↻ ⚙ 📌 ☑ ◐ 🔍).
    int rightW = opW + btnH * 5 + iconGap * 5;
    if (headerW - rightW - Dp(46) < Dp(150)) {
        opW = btnH;
        rightW = opW + btnH * 5 + iconGap * 5;
    }
    f.rSync = VRect{f.header.r - btnH, cy - btnH / 2, f.header.r, cy + btnH / 2};
    f.rSettings = VRect{f.rSync.l - iconGap - btnH, cy - btnH / 2, f.rSync.l - iconGap,
                        cy + btnH / 2};
    f.rPin = VRect{f.rSettings.l - iconGap - btnH, cy - btnH / 2, f.rSettings.l - iconGap,
                   cy + btnH / 2};
    f.rTodo = VRect{f.rPin.l - iconGap - btnH, cy - btnH / 2, f.rPin.l - iconGap, cy + btnH / 2};
    f.rOpacity = VRect{f.rTodo.l - iconGap - opW, cy - btnH / 2, f.rTodo.l - iconGap, cy + btnH / 2};
    f.rSearch = VRect{f.rOpacity.l - iconGap - btnH, cy - btnH / 2, f.rOpacity.l - iconGap,
                      cy + btnH / 2};

    // ── v1.0.36: ◀ · 2026년 12월 · ▶ … 오늘 — 제목은 **달력 가운데**, 오늘은 **달력 오른쪽 끝**
    //   (vc::HeaderNav) — 달력 칸의 좌우 끝을 기준으로 재고, 툴바 아이콘 줄은 넘지 않는다.
    const int titleLabelW = MeasureTextPx(f.titleLabel, Dps(18));
    const int titleNeed = std::max(titleLabelW, MeasureTextPx(f.monthCountLabel, Dps(11))) + Dp(6);
    const int compactNeed = MeasureTextPx(f.titleMonth, Dps(18)) + Dp(4);
    const int navRight = f.rSearch.l - Dp(6);
    const int calL = f.calShown ? f.calPanel.l : f.header.l;
    const int calR = f.calShown ? f.calPanel.r : f.header.r;
    // v1.0.32 — `오늘` 단추도 글자 크기를 따른다(v1.0.26 부터 글자를 크게 쓰면 두 줄이 붙었다).
    const int todaySize = std::max(Dp(30), std::min(Dp(52), Dp(38) * fs / 100));
    const HeaderNavGroup nav = HeaderNav(calL, calR, navRight, f.header.t, f.header.b, cy, navW,
                                        todaySize, titleNeed, compactNeed, dpi);
    f.rPrev = nav.prev;
    f.rTitle = nav.title;
    f.rNext = nav.next;
    f.rToday = nav.today;
    f.navCentered = nav.centered;
    // v1.0.32 — 자리가 모자라면 `2026년 12월` 대신 `12월` (달 이름이 먼저다 — 연도보다 급하다)
    if (nav.title.w() < titleLabelW) f.titleCompact = f.titleMonth;
    f.monthW = MeasureTextPx(L"00월", Dps(18));
    f.yearW = MeasureTextPx(L"0000", Dps(11));
    f.todayNum = in.today.valid() ? in.today.d : 0;

    // ── 할 일 / 메모 패널의 틀 ─────────────────────────────
    //   (v1.0.42) 메모가 탭이면 할 일 패널 상자를 같이 쓰고, 별도 칸이면 memoBox 를 따로 잡는다.
    const bool todoBoxShown = (zones.zone[kPanelTodo] != ZoneHidden) && !f.todoPanel.empty();
    const bool memoSepShown = memoWantsDock && (zones.zone[kPanelMemo] != ZoneHidden) &&
                              !memoDockBox.empty();
    if (todoBoxShown) {
        f.todoShown = true;
        f.panel = f.todoPanel;
        f.panelHead = VRect{f.panel.l + Dp(12), f.panel.t + Dp(9), f.panel.r - Dp(12),
                            f.panel.t + Dp(9) + Dp(28)};
        const int addW = f.panel.w() < Dp(240) ? Dp(30) : Dp(66);
        f.panelAdd = VRect{f.panel.r - Dp(12) - addW, f.panel.t + Dp(9), f.panel.r - Dp(12),
                           f.panel.t + Dp(9) + Dp(26)};
        const int trashW = Dp(28);
        f.panelTrash = VRect{f.panelAdd.l - Dp(6) - trashW, f.panel.t + Dp(9), f.panelAdd.l - Dp(6),
                             f.panel.t + Dp(9) + Dp(26)};
        f.panelSearch = VRect{f.panelTrash.l - Dp(4) - trashW, f.panel.t + Dp(9),
                              f.panelTrash.l - Dp(4), f.panel.t + Dp(9) + Dp(26)};
        f.panelTitle = VRect{f.panelHead.l, f.panelHead.t, f.panelTrash.l - Dp(6), f.panelHead.b};
        // 탭 — 메모 표시 ON · 탭 위치 · 할 일 패널도 켜져 있을 때 `할 일 | 메모`
        f.sideTabs = memoOn && memoInTab && in.showTodos;
        if (f.sideTabs) {
            const int avail = f.panelTitle.w();
            int tw = Dp(72);
            if (avail < tw * 2 + Dp(4)) tw = std::max(Dp(30), (avail - Dp(4)) / 2);
            f.panelTabTodoRc = VRect{f.panelTitle.l, f.panelHead.t, f.panelTitle.l + tw,
                                     f.panelHead.b};
            f.panelTabMemoRc = VRect{f.panelTabTodoRc.r + Dp(4), f.panelHead.t,
                                     std::min(f.panelTitle.r, f.panelTabTodoRc.r + Dp(4) + tw),
                                     f.panelHead.b};
            f.panelTabMemo = (in.panelTab == 1);
        } else {
            f.panelTabMemo = memoOn && memoInTab;   // 할 일을 꺼 둔 메모 전용 상자
        }
        f.panelChips = VRect{f.panel.l + Dp(8), f.panelHead.b + Dp(4), f.panel.r - Dp(8),
                             f.panelHead.b + Dp(4) + Dp(24)};
        f.panelList = VRect{f.panel.l + Dp(6), f.panelChips.b + Dp(8), f.panel.r - Dp(6),
                            f.panel.b - Dp(8)};
        f.todoTitle = L"할 일";
        f.todoRowH = Dp(42);
    }
    if (memoSepShown) {
        f.memoSeparate = true;
        f.memoBox = memoDockBox;
    }
    // 메모가 보이는 상자 — 탭이면 할 일 패널 상자, 별도 칸이면 memoBox.
    VRect memoViewBox;
    bool memoHasTabs = false;
    if (memoOn) {
        if (memoWantsDock && memoSepShown) {
            memoViewBox = memoDockBox;
        } else if (todoBoxShown && memoInTab && (!in.showTodos || in.panelTab == 1)) {
            memoViewBox = f.panel;
            memoHasTabs = f.sideTabs;
        }
    }
    if (!memoViewBox.empty()) {
        f.memoShown = true;
        f.memoBox = memoViewBox;
        f.memoHead = VRect{memoViewBox.l + Dp(12), memoViewBox.t + Dp(9), memoViewBox.r - Dp(12),
                           memoViewBox.t + Dp(9) + Dp(28)};
        const int addW = memoViewBox.w() < Dp(240) ? Dp(30) : Dp(66);
        f.memoAdd = VRect{memoViewBox.r - Dp(12) - addW, memoViewBox.t + Dp(9),
                          memoViewBox.r - Dp(12), memoViewBox.t + Dp(9) + Dp(26)};
        const int sW = Dp(28);
        f.memoTrash = VRect{f.memoAdd.l - Dp(6) - sW, memoViewBox.t + Dp(9), f.memoAdd.l - Dp(6),
                            memoViewBox.t + Dp(9) + Dp(26)};
        f.memoSearch = VRect{f.memoTrash.l - Dp(4) - sW, memoViewBox.t + Dp(9),
                             f.memoTrash.l - Dp(4), memoViewBox.t + Dp(9) + Dp(26)};
        const int titleL = memoHasTabs ? (f.panelTabMemoRc.r + Dp(6)) : (memoViewBox.l + Dp(12));
        f.memoTitleRc = VRect{titleL, memoViewBox.t + Dp(9),
                              std::max(titleL, f.memoSearch.l - Dp(6)),
                              memoViewBox.t + Dp(9) + Dp(28)};
        const int listTop = f.memoHead.b + Dp(6);
        f.memoList = VRect{memoViewBox.l + Dp(6), listTop, memoViewBox.r - Dp(6),
                           memoViewBox.b - Dp(8)};
        // 탭이 있는 상자에서 메모가 보일 때는 할 일 칩 목록을 쓰지 않는다.
        if (todoBoxShown && memoViewBox.l == f.panel.l && memoViewBox.t == f.panel.t) {
            f.panelChips = VRect{};
            f.panelList = f.memoList;
        }
        f.memoRowH = Dp(58);
    }

    // ── 칸 크기 ─────────────────────────────────────
    f.cellW = f.grid.w() > 0 ? (f.grid.w()) / 7 : 0;
    f.cellH = f.grid.h() > 0 ? (f.grid.h()) / 6 : 0;
    // v1.0.24 — 막대 높이·간격을 글자 크기에서 거꾸로 정한다(위 BarLaneMetrics 설명).
    //   v1.0.25 — 칸이 너무 좁으면 한 줄이라도 서도록 여백을 줄인다(FitLaneToHeight).
    //     (막대가 시작하는 높이 barsTop 을 먼저 정해야 칸에 남는 높이를 알 수 있다)
    f.barInset = Dp(5);
    f.numSize = Dp(22);
    f.numTop = Dp(4);
    f.numLeft = Dp(7);
    f.barsTop = f.numTop + f.numSize + Dp(1);
    const BarLane laneFull = BarLaneMetrics(fs, dpi, in.fontFamily);
    const BarLane lane = FitLaneToHeight(laneFull, f.cellH - Dp(3) - f.barsTop, dpi);
    f.barH = lane.barH;
    f.barGap = lane.barGap;

    // ── 칸 ☞ 격자 ───────────────────────────────────
    const dc::Date selected = in.selected.valid() ? in.selected : in.today;

    f.cells.reserve(42);
    if (f.calShown) {
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 7; col++) {
                Cell c;
                c.date = dc::AddDays(gridStart, row * 7 + col);
                c.rc = VRect{f.grid.l + col * f.cellW, f.grid.t + row * f.cellH,
                             f.grid.l + (col + 1) * f.cellW, f.grid.t + (row + 1) * f.cellH};
                c.inMonth = (c.date.m == month && c.date.y == year);
                c.col = col;
                c.row = row;
                c.isToday = (c.date == in.today);
                c.isSelected = (c.date == selected) && c.inMonth;
                c.markRc = VRect{c.rc.l + f.numLeft + f.numSize + Dp(4), c.rc.t + f.numTop + Dp(1),
                                 c.rc.r - Dp(6), c.rc.t + f.numTop + f.numSize - Dp(1)};
                f.cells.push_back(c);
            }
        }
    }

    if (in.doc && f.calShown) {
        f.monthEvents.clear();
        for (const auto& ev : allMonth) {
            if (!FilterHasKind(filter, ev.kind)) continue;   // v1.0.27 — 고른 여러 분류의 합집합
            f.monthEvents.push_back(ev);
        }

        for (auto& c : f.cells) {
            if (!c.inMonth) continue;
            if (in.showHoliday) {
                std::string h = dc::HolidayNameOf(c.date);
                if (!h.empty()) {
                    c.mark = vc::Utf8ToWidePure(h);
                    c.markIsHoliday = true;
                }
            }
            if (c.mark.empty() && in.showTerms) {
                std::string t = dc::SolarTermOf(c.date);
                if (!t.empty()) c.mark = vc::Utf8ToWidePure(t);
            }
            if (!c.mark.empty()) {
                int room = c.markRc.w();
                size_t fit = room > Dp(10) ? static_cast<size_t>(room / Dp(10)) : 0;
                if (fit < 1) {
                    c.mark.clear();
                } else if (c.mark.size() > fit) {
                    c.mark = c.mark.substr(0, fit > 1 ? fit - 1 : 1) + L"…";
                }
            }
        }
    }

    // ── 주마다 줄(lane) 배치 ─────────────────────────
    //   v1.0.28 — 분류별 **달력 표시 우선순위** 표를 한 번 만든다(막대 정렬·그 날 목록이 함께 쓴다).
    //   v1.0.30 — **하단고정**(EventPriorityBottomFixed)은 위 밴드가 아니라 **칸 바닥 밴드**에 놓는다.
    const dc::EventPriorityMap catPrio = in.doc ? dc::EventPrioritiesOf(*in.doc) : dc::EventPriorityMap();
    if (f.calShown) {
        const int pitch = f.barH + f.barGap;
        const int lanesMax = std::max(0, (f.cellH - Dp(3) - f.barsTop) / pitch);
        for (int row = 0; row < 6; row++) {
            const std::string fromKey = dc::FormatIso(f.cells[static_cast<size_t>(row * 7)].date);
            const std::string toKey = dc::FormatIso(f.cells[static_cast<size_t>(row * 7 + 6)].date);

            std::vector<detail::WeekItem> items;
            for (size_t i = 0; i < f.monthEvents.size(); i++) {
                const dc::EventView& ev = f.monthEvents[i];
                if (ev.endKey < fromKey || ev.startKey > toKey) continue;
                detail::WeekItem it;
                it.ev = &ev;
                it.order = i;
                int cs = 0, ce = 6;
                for (int col = 0; col < 7; col++) {
                    if (f.cells[static_cast<size_t>(row * 7 + col)].date >= ev.start) {
                        cs = col;
                        break;
                    }
                }
                for (int col = 6; col >= 0; col--) {
                    if (f.cells[static_cast<size_t>(row * 7 + col)].date <= ev.end) {
                        ce = col;
                        break;
                    }
                }
                it.colStart = cs;
                it.colEnd = ce;
                items.push_back(it);
            }
            // v1.0.28 — **분류 표시 우선순위가 첫 번째 열쇠**다.
            //   제일 위(top) 분류의 일정이 이 주의 윗줄(lane 0)부터 자리를 잡고, 기본이 그 아래,
            //   제일 아래(bottom)가 마지막 줄에 놓인다. 같은 우선순위 안에서는 v1.0.24 까지의 규칙
            //   (시작일 → 종일·여러 날 먼저 → 끝일 긴 것 먼저 → 시각 → 제목)을 그대로 둔다.
            std::sort(items.begin(), items.end(), [&](const detail::WeekItem& a,
                                                      const detail::WeekItem& b) {
                const int apri = catPrio.rankOf(a.ev->kind);
                const int bpri = catPrio.rankOf(b.ev->kind);
                if (apri != bpri) return apri < bpri;
                if (a.ev->startKey != b.ev->startKey) return a.ev->startKey < b.ev->startKey;
                const bool ap = a.ev->multiDay || !a.ev->timed;
                const bool bp = b.ev->multiDay || !b.ev->timed;
                if (ap != bp) return ap;
                if (a.ev->endKey != b.ev->endKey) return a.ev->endKey > b.ev->endKey;
                if (a.ev->time != b.ev->time) return a.ev->time < b.ev->time;
                if (a.ev->title != b.ev->title) return a.ev->title < b.ev->title;
                return a.order < b.order;
            });

            // ── v1.0.30: 바닥 밴드(하단고정) ──────────────────────────────
            //   그 주에서 **하단고정 분류뿐**을 따로 채워 보아 몇 줄이 필요한지 센다.
            //   정렬에서 이 값(3)이 맨 뒤라 하단고정 일정은 items 끝에 모여 있다.
            //   밴드는 **그 주 한 줄에 하나**이므로 여러 날에 걸친 하단고정 일정도 같은 높이로 이어진다.
            //   위 밴드가 쓸 수 있는 줄은 `lanesMax - pinNeed` → 두 밴드는 절대 겹치지 않는다.
            int pinNeed = 0;
            size_t pinFirst = 0;   // 이 주에서 첫 하단고정 항목(정렬상 맨 뒤에 몰려 있다)
            while (pinFirst < items.size() &&
                   !dc::EventPriorityIsBottomFixed(catPrio.rankOf(items[pinFirst].ev->kind))) {
                pinFirst++;
            }
            {
                // 바닥부터(lane n-1 → 0) 채우는 방식으로, 하단고정이 다 들어가는 **가장 낮은 밴드**를 찾는다.
                //   밴드가 낮을수록 하단고정이 더 많이 칸 바닥에 붙는다(한 건뿐이면 n=1 → 딱 바닥).
                auto pinFits = [&](int n) {
                    std::vector<int> used(7, 0);
                    for (size_t k = items.size(); k-- > 0;) {
                        if (!dc::EventPriorityIsBottomFixed(catPrio.rankOf(items[k].ev->kind))) {
                            continue;
                        }
                        bool placed = false;
                        for (int lane = n - 1; lane >= 0 && !placed; lane--) {
                            bool free = true;
                            for (int col = items[k].colStart; col <= items[k].colEnd; col++) {
                                if (used[static_cast<size_t>(col)] & (1 << lane)) {
                                    free = false;
                                    break;
                                }
                            }
                            if (!free) continue;
                            for (int col = items[k].colStart; col <= items[k].colEnd; col++) {
                                used[static_cast<size_t>(col)] |= (1 << lane);
                            }
                            placed = true;
                        }
                        if (!placed) return false;
                    }
                    return true;
                };
                for (int n = 1; n <= lanesMax; n++) {
                    if (pinFits(n)) {
                        pinNeed = n;
                        break;
                    }
                }
                //   하단고정 일정이 하나도 없는 주 — 밴드 자체를 만들지 않는다(v1.0.29 화면 그대로).
                if (pinFirst >= items.size()) pinNeed = 0;
                //   밴드에 다 들어가지 못하는 경우(하단고정이 너무 많다)에도 바닥은 지킨다.
                else if (pinNeed == 0) pinNeed = lanesMax;
            }
            //   이 주에 위 밴드에 그릴 일정이 함께 있으면 **위 밴드에 한 줄은 남긴다** —
            //   칸이 낮아(줄이 둘) 하단고정 두 건이 위 일정을 전부 밀어내는 일을 막는다.
            //   이렇게 줄이면 밴드에 다 못 들어가는데, 그때는 **정렬 앞쪽(종일·시작이른 것)이
            //   맨 아래를 가져간다**(아래 assign 의 `pinDeepFromFirst`).
            const int pinNeedFull = pinNeed;
            if (pinNeed > 0 && pinFirst > 0 && lanesMax >= 2 && pinNeed > lanesMax - 1) {
                pinNeed = lanesMax - 1;
            }
            const bool pinDeepFromFirst = pinNeed < pinNeedFull;
            //   바닥 밴드의 자리 — 맨 아랫줄의 **아래 끝이 칸 바닥(3px 안쪽)** 에 딱 붙는다.
            //   글자 크기·배율·글씨체가 달라져 barH·barGap 이 바뀌어도 칸 바닥에서 거꾸로 세므로 그대로다.
            const int cellBottomY = f.cells[static_cast<size_t>(row * 7)].rc.b - Dp(3);
            const int pinTopY = cellBottomY - (pinNeed > 0 ? pinNeed * pitch - f.barGap : 0);

            auto assign = [&](int lanes) {
                for (int col = 0; col < 7; col++) {
                    Cell& c = f.cells[static_cast<size_t>(row * 7 + col)];
                    c.bars.clear();
                    c.hiddenCount = 0;
                    c.moreY = f.cells[static_cast<size_t>(row * 7)].rc.t + f.barsTop + lanes * pitch;
                }
                std::vector<int> usedTop(7, 0);   // 위 밴드가 쓴 줄
                std::vector<int> usedPin(7, 0);   // 바닥 밴드가 쓴 줄(칸이 달라도 겹치지 않게 따로 센다)
                std::vector<int> laneOf(items.size(), -1);
                std::vector<bool> isPin(items.size(), false);
                //   위 밴드 = 위에서부터(lane 0..), 바닥 밴드 = **바닥에서부터**(pinNeed-1..0).
                //   그래서 하단고정이 한 건뿐인 칸은 그 밴드가 몇 줄이든 늘 칸 바닥에 닿는다.
                //   바닥 밴드는 **정렬의 뒤쪽 부터** 채워, 화면에서는 정렬 순서대로 위→아래가 된다.
                for (size_t k = 0; k < items.size(); k++) {
                    const bool pin = dc::EventPriorityIsBottomFixed(catPrio.rankOf(items[k].ev->kind));
                    isPin[k] = pin;
                }
                auto placeOne = [&](size_t k, int lane) {
                    const bool pin = isPin[k];
                    std::vector<int>& used = pin ? usedPin : usedTop;
                    bool free = true;
                    for (int col = items[k].colStart; col <= items[k].colEnd; col++) {
                        if (used[static_cast<size_t>(col)] & (1 << lane)) {
                            free = false;
                            break;
                        }
                    }
                    if (free) {
                        for (int col = items[k].colStart; col <= items[k].colEnd; col++) {
                            used[static_cast<size_t>(col)] |= (1 << lane);
                        }
                        laneOf[k] = lane;
                    }
                    return free;
                };
                for (size_t k = 0; k < items.size(); k++) {
                    if (isPin[k]) continue;
                    for (int lane = 0; lane < lanes; lane++) {
                        if (placeOne(k, lane)) break;
                    }
                }
                if (pinDeepFromFirst) {
                    // 정렬 앞쪽부터 깊은 줄 → 다 못 들어가면 뒤쪽이 +N 으로 밀린다.
                    for (size_t k = 0; k < items.size(); k++) {
                        if (!isPin[k]) continue;
                        for (int lane = pinNeed - 1; lane >= 0; lane--) {
                            if (placeOne(k, lane)) break;
                        }
                    }
                } else {
                    for (size_t k = items.size(); k-- > 0;) {
                        if (!isPin[k]) continue;
                        for (int lane = pinNeed - 1; lane >= 0; lane--) {
                            if (placeOne(k, lane)) break;
                        }
                    }
                }
                int hidden = 0;
                for (size_t k = 0; k < items.size(); k++) {
                    const dc::EventView& ev = *items[k].ev;
                    const int lane = laneOf[k];
                    const Cell& firstCell =
                        f.cells[static_cast<size_t>(row * 7 + items[k].colStart)];
                    const Cell& lastCell = f.cells[static_cast<size_t>(row * 7 + items[k].colEnd)];
                    const VRect run{ev.startKey < dc::FormatIso(firstCell.date)
                                        ? firstCell.rc.l
                                        : firstCell.rc.l + f.barInset,
                                    firstCell.rc.t,
                                    ev.endKey > dc::FormatIso(lastCell.date)
                                        ? lastCell.rc.r
                                        : lastCell.rc.r - f.barInset,
                                    firstCell.rc.t};
                    int firstInMonth = -1;
                    for (int col = items[k].colStart; col <= items[k].colEnd; col++) {
                        if (f.cells[static_cast<size_t>(row * 7 + col)].inMonth) {
                            firstInMonth = col;
                            break;
                        }
                    }
                    if (firstInMonth < 0) firstInMonth = items[k].colStart;
                    for (int col = items[k].colStart; col <= items[k].colEnd; col++) {
                        Cell& c = f.cells[static_cast<size_t>(row * 7 + col)];
                        if (lane < 0) {
                            c.hiddenCount += 1;
                            hidden += 1;
                            continue;
                        }
                        const std::string cellKey = dc::FormatIso(c.date);
                        Bar b;
                        b.id = ev.id;
                        b.run = VRect{run.l, run.t, run.r, run.b};
                        b.first = (col == firstInMonth);
                        if (ev.timed && !ev.multiDay) {
                            b.style = BarStripe;
                        } else if (ev.multiDay) {
                            b.style = BarSoft;
                        } else {
                            b.style = BarPill;
                        }
                        b.pill = BarStyleIsBox(b.style);
                        b.timed = ev.timed;
                        b.done = ev.done;
                        b.colorIndex = PaletteIndexOf(*in.doc, ev);
                        b.flatLeft = ev.startKey < cellKey;
                        b.flatRight = ev.endKey > cellKey;
                        b.label = ShortenW(ev.title, 14);
                        int left = b.flatLeft ? c.rc.l : c.rc.l + f.barInset;
                        int right = b.flatRight ? c.rc.r : c.rc.r - f.barInset;
                        // v1.0.30 — 하단고정은 칸 바닥 밴드, 나머지는 예전처럼 위에서부터.
                        int top = isPin[k] ? pinTopY + lane * pitch
                                           : c.rc.t + f.barsTop + lane * pitch;
                        b.rc = VRect{left, top, right, top + f.barH};
                        if (b.rc.w() < Dp(6)) b.rc.r = b.rc.l + Dp(6);
                        b.run = VRect{run.l, b.rc.t, run.r, b.rc.b};
                        c.bars.push_back(b);
                    }
                }
                return hidden;
            };

            if (lanesMax < 1) continue;
            // v1.0.30 — 위 밴드는 `전체 줄 − 바닥 밴드 줄` 만 쓴다(하단고정이 없으면 예전 그대로).
            int lanes = std::max(0, lanesMax - pinNeed);
            int hidden = assign(lanes);
            if (hidden > 0) {
                // `+N` 자리 — 위 밴드에 두 줄 이상 남을 때만 한 줄을 비운다(한 줄짜리 칸은 그대로 둔다).
                if (lanes >= (pinNeed > 0 ? 2 : 3)) {
                    lanes -= 1;
                    assign(lanes);
                }
            }
            int moreY = f.cells[static_cast<size_t>(row * 7)].rc.t + f.barsTop + lanes * pitch;
            for (int col = 0; col < 7; col++) {
                Cell& c = f.cells[static_cast<size_t>(row * 7 + col)];
                // `+N` 은 바닥 밴드 **위**까지만 — 밴드가 있으면 그 자리를 넘지 않는다.
                const int limit = pinNeed > 0 ? pinTopY - Dp(1) : c.rc.b;
                c.moreY = (c.inMonth && c.hiddenCount > 0 && moreY + Dp(11) <= limit) ? moreY : -1;
            }
        }
    }

    for (auto& c : f.cells) {
        std::sort(c.bars.begin(), c.bars.end(), [](const Bar& a, const Bar& b) {
            if (a.rc.t != b.rc.t) return a.rc.t < b.rc.t;
            return a.rc.l < b.rc.l;
        });
    }

    // ── 일정 목록 ───────────────────────────────────
    //   v1.0.23 — 기념일 칩을 고르면 목록은 **다가오는 기념일**(오늘부터 1년)을 보여 준다.
    //   실기기(2026-12-08): 생일·기일처럼 해마다 돌아오는 기념일은 12월 화면에 0건이라
    //   "기념일이 동기화되지 않았다"고 보였다(폰 일정관리 기념일 탭은 D-day 목록으로 보여 준다).
    //   칩의 숫자는 달력 규칙대로 그 달 건수로 두고, 목록만 폰과 같게 '다가오는 기념일'로.
    f.anniversaryList = (filter == "anniversary");
    if (in.doc) {
        if (f.anniversaryList) {
            const dc::Date until = dc::AddDays(in.today, 366);
            const std::string todayKey = dc::FormatIso(in.today);
            std::vector<dc::EventView> year = dc::BuildEventViews(*in.doc, in.today, until, 600);
            for (const auto& ev : year) {
                if (ev.kind != "anniversary") continue;
                if (ev.endKey < todayKey) continue;
                f.dayEvents.push_back(ev);
            }
        } else {
            f.dayEvents = dc::EventsOnDay(*in.doc, selected, 100);
            const int beforeFilter = static_cast<int>(f.dayEvents.size());
            if (!FilterIsAll(filter)) {
                std::vector<dc::EventView> keep;
                for (const auto& ev : f.dayEvents) {
                    if (FilterHasKind(filter, ev.kind)) keep.push_back(ev);   // v1.0.27 — 합집합
                }
                f.dayEvents = keep;
            }
            f.hiddenByFilter = beforeFilter - static_cast<int>(f.dayEvents.size());
            // v1.0.28 — 그 날 목록도 분류 표시 우선순위(제일 위 → 기본 → 제일 아래).
            //   같은 우선순위 안에서는 v1.0.27 까지의 순서(EventsOnDay: 시작일 → 시각 → 분류 → 제목)를
            //   그대로 둔다(stable_sort).
            std::stable_sort(f.dayEvents.begin(), f.dayEvents.end(),
                             [&](const dc::EventView& a, const dc::EventView& b) {
                                 return catPrio.rankOf(a.kind) < catPrio.rankOf(b.kind);
                             });
        }
    }
    f.listTotal = static_cast<int>(f.dayEvents.size());
    f.rowHeight = Dp(36);
    f.timeW = Dps(98);
    f.titleX = Dps(104);
    f.listKindW = 56;
    if (f.listPanel.w() > 0 && f.listPanel.w() < Dp(440)) {
        f.timeW = Dp(64);
        f.titleX = Dp(70);
        f.listKindW = 0;
    }
    if (f.listPanel.w() > 0 && f.listPanel.w() < Dp(300)) {
        f.timeW = Dp(46);
        f.titleX = Dp(50);
        f.listKindW = 0;
    }
    // v1.0.43 — 줄 맨 앞에 완료 체크 상자 자리를 내주고 시간 열·제목을 그만큼 오른쪽으로 민다.
    //   시간 열의 글자 폭은 예전 그대로(늘어난 자리는 체크 상자 자리만큼).
    f.listCheckW = Dp(22);
    f.timeW += f.listCheckW;
    f.titleX += f.listCheckW;
    if (f.listShown) {
        f.listVisible = std::max(1, f.list.h() / f.rowHeight);
    } else {
        f.listVisible = 0;
    }
    int maxScroll = std::max(0, f.listTotal - f.listVisible);
    f.listScroll = std::min(std::max(0, in.listScroll), maxScroll);

    for (int i = 0; i < f.listVisible; i++) {
        int index = f.listScroll + i;
        if (index >= f.listTotal) break;
        const dc::EventView& ev = f.dayEvents[static_cast<size_t>(index)];
        Row r;
        r.rc = VRect{f.list.l, f.list.t + i * f.rowHeight, f.list.r,
                     f.list.t + (i + 1) * f.rowHeight};
        r.del = VRect{r.rc.r - Dp(26), r.rc.cy() - Dp(11), r.rc.r - Dp(2), r.rc.cy() + Dp(11)};
        // v1.0.43 — 완료 체크 상자: 줄 맨 앞 16×16. 누르면 팝업 없이 완료↔미완료.
        r.check = VRect{r.rc.l + Dp(2), r.rc.cy() - Dp(8), r.rc.l + Dp(18), r.rc.cy() + Dp(8)};
        r.dot = VRect{r.rc.l + f.listCheckW + Dp(3), r.rc.t + Dp(8),
                      r.rc.l + f.listCheckW + Dp(9), r.rc.b - Dp(8)};
        if (f.anniversaryList) {
            // 다가오는 기념일 — 폰 기념일 탭처럼 `D-61 · 2.07` (시간이 적혀 있어도 D-day 를 먼저)
            const int days = dc::DaysBetween(in.today, ev.start);
            r.time = days <= 0 ? L"오늘" : (L"D-" + std::to_wstring(days));
            r.time += L" · ";
            r.time += std::to_wstring(ev.start.m) + L"." +
                      (ev.start.d < 10 ? L"0" : L"") + std::to_wstring(ev.start.d);
        } else if (ev.timed) {
            std::wstring t = Utf8ToWidePure(ev.time);
            if (!ev.endTime.empty()) t += L"–" + Utf8ToWidePure(ev.endTime);
            r.time = t;
        } else if (ev.multiDay) {
            auto md = [](const std::string& key) {
                return std::to_wstring(std::atoi(key.substr(5, 2).c_str())) + L"/" +
                       std::to_wstring(std::atoi(key.substr(8, 2).c_str()));
            };
            r.time = md(ev.startKey) + L"–" + md(ev.endKey);
        } else {
            r.time = L"종일";
        }
        r.title = Utf8ToWidePure(ev.title);
        r.kind = Utf8ToWidePure(dc::KindLabel(*in.doc, ev.kind));
        r.id = ev.id;
        r.done = ev.done;
        r.timed = ev.timed;
        r.important = ev.important;
        r.highlight = (!in.highlightId.empty() && ev.id == in.highlightId);   // v1.0.32
        r.colorIndex = PaletteIndexOf(*in.doc, ev);
        f.rows.push_back(r);
    }

    // ── 할 일 패널의 내용 ─────────────────────────────
    if (f.todoShown && !f.panelTabMemo && in.doc) {
        const std::vector<dc::TodoItem> items = dc::TodoItemsOf(*in.doc);
        std::vector<dc::TodoCategory> cats2 = dc::TodoCategoriesWithUsed(*in.doc);
        // v1.0.40 — 직접 고른 #RRGGBB 할 일 분류 색도 문서 순서의 커스텀 칸에 맞춘다.
        for (auto& tc : cats2) {
            const int slot = ColorSlotOf(*in.doc, tc.color);
            if (slot >= 0) tc.colorIndex = slot;
        }
        const dc::TodoCounts counts = dc::CountTodos(items);
        f.todoUndone = counts.undone;
        f.todoDone = counts.done;
        f.todoCount = std::to_wstring(counts.undone);

        std::vector<int> catCount2(cats2.size(), 0);
        for (const auto& t : items) {
            if (t.done) continue;
            for (size_t i = 0; i < cats2.size(); i++) {
                if (cats2[i].id == t.kind) catCount2[i]++;
            }
        }
        std::string filter2 = in.todoFilter.empty() ? "all" : in.todoFilter;
        if (filter2 != "all") {
            bool found = false;
            for (const auto& c : cats2) {
                if (c.id == filter2) found = true;
            }
            if (!found) filter2 = "all";
        }
        f.todoFilter = filter2;

        // ── 할 일 분류 칩 ──────────────────────────────
        std::vector<ChipItem> titems;
        {
            ChipItem all;
            all.id = "all";
            all.name = L"전체";
            all.count = counts.undone;
            all.isAll = true;
            titems.push_back(all);
            for (size_t i = 0; i < cats2.size(); i++) {
                ChipItem c;
                c.id = cats2[i].id;
                c.name = Utf8ToWidePure(cats2[i].name);
                c.count = catCount2[i];
                c.colorIndex = cats2[i].colorIndex;
                titems.push_back(c);
            }
        }
        ChipSpec tspec;
        tspec.padX = Dp(8);
        tspec.dotW = Dp(8);
        tspec.countGap = Dp(4);
        tspec.gap = Dp(4);
        tspec.rowGap = Dp(3);
        tspec.chipFont = Dps(10);     // g_fonts.chipN
        tspec.countFont = Dps(10);
        tspec.chipH = f.panelChips.h();
        // v1.0.22 — 두 칩 줄의 단추가 같은 글리프(＋)가 되어, 할 일 쪽도 **정사각**으로 맞춘다.
        //   v1.0.21 까지는 20×24(세로로 긴 알약)여서 ＋ 가 옆으로 짜부라져 보였다.
        tspec.manageW = Dp(24);
        tspec.manageGap = Dp(5);
        tspec.rowsMax = 2;
        ChipPlaceResult tchips = PlaceChips(titems, filter2, f.panelChips.l, f.panelChips.r,
                                            f.panelChips.t, tspec, false);
        f.todoChips = tchips.chips;
        f.todoChipsHidden = tchips.hidden;
        f.todoChipRows = tchips.rows;
        f.panelChips.b = f.panelChips.t + tchips.rowH;
        f.panelChipsManage = VRect{f.panelChips.r - tspec.manageW, f.panelChips.t, f.panelChips.r,
                                   f.panelChips.t + tspec.chipH};
        f.panelList.t = f.panelChips.b + Dp(8);
        if (f.panelList.b <= f.panelList.t) f.panelList.b = f.panelList.t;

        // 거른 목록 — 순서는 dc::TodoItemsOf(미완료 먼저 · ★ 먼저 · 최근 위)
        std::vector<dc::TodoItem> shown;
        for (const auto& t : items) {
            if (filter2 != "all" && t.kind != filter2) continue;
            shown.push_back(t);
        }
        f.todoTotal = static_cast<int>(shown.size());
        f.todoVisible = std::max(1, f.panelList.h() / f.todoRowH);
        const int maxScroll2 = std::max(0, f.todoTotal - f.todoVisible);
        f.todoScroll = std::min(std::max(0, in.todoScroll), maxScroll2);
        for (int i = 0; i < f.todoVisible; i++) {
            const int index = f.todoScroll + i;
            if (index >= f.todoTotal) break;
            const dc::TodoItem& t = shown[static_cast<size_t>(index)];
            TodoRow r;
            r.rc = VRect{f.panelList.l, f.panelList.t + i * f.todoRowH, f.panelList.r,
                         f.panelList.t + (i + 1) * f.todoRowH};
            r.box = VRect{r.rc.l + Dp(6), r.rc.t + Dp(7), r.rc.l + Dp(22), r.rc.t + Dp(23)};
            r.star = VRect{r.rc.r - Dp(46), r.rc.t + Dp(6), r.rc.r - Dp(30), r.rc.t + Dp(22)};
            r.del = VRect{r.rc.r - Dp(24), r.rc.t + Dp(4), r.rc.r - Dp(4), r.rc.t + Dp(24)};
            r.title = VRect{r.box.r + Dp(9), r.rc.t + Dp(3), r.star.l - Dp(4), r.rc.t + Dp(23)};
            r.meta = VRect{r.box.r + Dp(9), r.rc.t + Dp(22), r.star.l - Dp(4), r.rc.t + Dp(39)};
            r.id = t.id;
            r.done = t.done;
            r.pinned = t.pinned;
            r.text = Utf8ToWidePure(t.text);
            std::wstring meta = Utf8ToWidePure(dc::TodoKindLabel(*in.doc, t.kind));
            /* v1.0.35: 반복·알림 — `업무 · 매일 · 12.18~12.20 · 08:30` (할일관리·일정수첩과 같은 규칙) */
            const std::string rep = t.repeatLabel();
            if (!rep.empty()) {
                meta += L" · ";
                meta += Utf8ToWidePure(rep);
            }
            /* v1.0.34: 기간(시작일·종료일)이 있으면 `12.18~12.20` · `12.18~` 로, 종료일만 있으면
               예전처럼 `12/20 마감` 으로 적는다(일정수첩 웹 v1.36 과 같은 규칙). */
            const std::string period = dc::TodoPeriodLabel(t);
            if (!period.empty()) {
                meta += L" · ";
                meta += Utf8ToWidePure(period);
                r.overdue = !t.done && !t.dueDate.empty() && t.dueDate < dc::FormatIso(in.today);
            } else if (!t.dueDate.empty()) {
                meta += L" · ";
                meta += std::to_wstring(std::atoi(t.dueDate.substr(5, 2).c_str()));
                meta += L"/";
                meta += std::to_wstring(std::atoi(t.dueDate.substr(8, 2).c_str()));
                meta += L" 마감";
                r.overdue = !t.done && t.dueDate < dc::FormatIso(in.today);
            }
            if (!t.alertClock.empty()) {
                meta += L" · ";
                meta += Utf8ToWidePure(t.alertClock);
            }
            r.metaText = meta;
            r.colorIndex = 0;
            for (const auto& c : cats2) {
                if (c.id == t.kind) r.colorIndex = c.colorIndex;
            }
            f.todoRows.push_back(r);
        }
    }

    // ── v1.0.42: 메모 목록의 내용 ───────────────────────
    if (f.memoShown && in.doc) {
        const std::vector<dc::MemoItem> items = dc::MemoItemsOf(*in.doc);
        f.memoTotal = static_cast<int>(items.size());
        f.memoCountText = std::to_wstring(items.size());
        f.memoVisible = std::max(1, f.memoList.h() / f.memoRowH);
        const int maxScrollM = std::max(0, f.memoTotal - f.memoVisible);
        f.memoScroll = std::min(std::max(0, in.memoScroll), maxScrollM);
        for (int i = 0; i < f.memoVisible; i++) {
            const int index = f.memoScroll + i;
            if (index >= f.memoTotal) break;
            const dc::MemoItem& m = items[static_cast<size_t>(index)];
            MemoRow r;
            r.rc = VRect{f.memoList.l, f.memoList.t + i * f.memoRowH, f.memoList.r,
                         f.memoList.t + (i + 1) * f.memoRowH};
            r.id = m.id;
            r.pinned = m.pinned;
            const int padL = r.rc.l + Dp(8);
            r.pin = VRect{padL, r.rc.t + Dp(7), padL + Dp(16), r.rc.t + Dp(23)};
            const int textL = padL + (m.pinned ? Dp(20) : 0);
            r.stamp = VRect{r.rc.r - Dp(62), r.rc.t + Dp(6), r.rc.r - Dp(8), r.rc.t + Dp(24)};
            r.title = VRect{textL, r.rc.t + Dp(5), r.stamp.l - Dp(4), r.rc.t + Dp(25)};
            r.preview = VRect{textL, r.rc.t + Dp(25), r.rc.r - Dp(10), r.rc.t + Dp(44)};
            std::string t = m.displayTitle();
            if (t.empty()) t = "(빈 메모)";
            r.titleText = Utf8ToWidePure(t);
            std::string pv = m.summary();
            for (char& ch : pv) {
                if (ch == '\n' || ch == '\r' || ch == '\t') ch = ' ';
            }
            r.previewText = Utf8ToWidePure(pv);
            r.stampIso = m.updatedAt;
            f.memoRows.push_back(r);
        }
    }

    // v1.0.23 — 분류 칩을 고른 상태를 **머리줄에도** 적는다. 실기기(2026-12-08): `업무` 칩이
    //   켜진 화면을 보고 "개인 일정 4건이 동기화되지 않았다"고 오해했다(그 칩의 색만으로는 눈에 안 띈다).
    f.filterLabel.clear();
    if (!FilterIsAll(filter)) {
        f.filterLabel = FilterLabelOf(filter, cats);   // v1.0.27 — 여러 개면 "업무 · 개인"
    }
    if (f.listShown) {
        f.headline = f.anniversaryList
                         ? (L"다가오는 기념일 " + std::to_wstring(f.listTotal) + L"건 (오늘부터 1년)")
                         : DateHeadline(selected, f.listTotal, selected == in.today);
    } else {
        f.headline = f.anniversaryList
                         ? (L"다가오는 기념일 " + std::to_wstring(f.listTotal) + L"건 (오늘부터 1년)")
                         : DateHeadline(selected, f.listTotal, selected == in.today);
    }
    if (!f.anniversaryList && !f.filterLabel.empty()) {
        f.headline += L" · ";
        f.headline += f.filterLabel;
        f.headline += (f.filterCount > 1 ? L" 보는 중" : L"만 보는 중");
    }

    if (hintH > 0) {
        f.hintShown = true;
        f.hintRc = VRect{contentL, bodyBottom + Dp(2), contentR, bodyBottom + Dp(2) + hintH};
        f.hintText = HintText(in.clickThrough, f.hintRc.w(), Dps(11));
    }

    *out = f;
}

}  // namespace vc
