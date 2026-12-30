// 네이티브 달력 화면 — 퍼픽셀 알파 캔버스에 직접 그린다 (v1.0.15)
//
//   배치·내용은 view_core.h 가 계산한다(Windows 없이 테스트·미리보기 가능).
//   이 파일은 그 좌표를 받아 **칠하고 글자를 얹는 일**만 한다.
//
//     ┌ ‹  2026년 12월  ›          (오늘)          ◐ ◉ ⚙ ↻ ┐
//     │  전체 12건   ● 업무 5건   ● 개인 4건   ● 기념일 3건   │
//     │  일   월   화   수   목   금   토                     │
//     │   [── 여러 날 일정(옅은 띠) ──]                      │
//     │   | 종일 일정(배경 없이)   [09:00 회의](알약)          │
//     ├──────────────────────────────────────────────────┤
//     │ 12월 5일 (토) · 오늘 · 일정 2개            [＋ 일정]   │
//     │ 09:00  업무 회의            업무   ×                  │
//     └──────────────────────────────────────────────────┘
//
//   · 카드 배경만 알파 = 투명도 → 0% 면 바탕화면이 그대로 비친다.
//   · 글자·막대는 알파 255 + 옅은 그림자 → 배경이 투명해도 읽힌다.
//   · v1.0.15: 종일은 **배경 없이** 왼쪽 색 막대 + 글자, 시간 일정은 **분류색 알약**.
//     (v1.0.14 는 반대였다 — 실기기 지적)
//   · 완료한 일정은 제목에 **취소선** + 흐림(일정수첩·일정관리의 is-done).
//   · 일정 글씨는 굵게 하지 않는다(굵게 하면 맑은 고딕이 뭉개져 보인다).
#include "app.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include "view_core.h"

namespace {

using vc::VRect;

vc::Palette g_pal;
bool g_dark = true;          // 테마(설정) 기준
bool g_onDesktop = false;    // 배경이 거의 투명 → 바탕화면 위에 글자만 뜬 상태
dc::Color ToC(const vc::VColor& c) { return dc::Rgb(c.r, c.g, c.b); }

// 팔레트는 언제나 vc::PaletteForViewEx 로 고른다(앱·미리보기·테스트가 같은 규칙).
void SyncPalette() {
    const bool systemDark = SystemUsesDarkTheme();
    g_dark = (g_app.st.theme == 2) || (g_app.st.theme == 0 && systemDark);
    g_onDesktop = vc::UseOnDesktopPalette(g_app.st.opacity);
    g_pal = vc::PaletteForViewEx(g_dark, g_app.st.opacity, g_app.desktopDark, g_app.st.textColor);
    vc::FillCustomColors(&g_pal, g_app.doc);   // v1.0.40 — 직접 고른 #RRGGBB 분류 색 칸을 채운다
}

// ── 글꼴 ────────────────────────────────────────────
// v1.0.20 — 둥근 글꼴(나눔스퀘어라운드).
//   굵은 글씨는 별도 이름(NanumSquareRound Bold)으로 등록되므로 **이름**으로 고른다
//   (UiFaceName/UiFaceWeight — fonts.cpp). 둥근 글꼴을 못 읽으면 예전처럼 맑은 고딕.
HFONT MakeFont(int px, int weight) {
    LOGFONTW lf = {};
    // v1.0.25 — 글자 크기 식은 **view_core.h 한 곳**이 정한다(배치의 BarFontPx 와 같은 값).
    //   v1.0.24 까지는 여기서 `Dp(px * fs / 100)` 로 따로 계산해, 반올림 규칙이 갈라지면
    //   막대 높이(배치)와 실제 글꼴이 어긋날 수 있었다 — 115% 잘림의 원인을 찾던 자리다.
    int height = vc::ScaledFontPx(px, g_app.st.fontScale, static_cast<int>(CurrentDpi()));
    lf.lfHeight = -height;
    const bool wantBold = weight >= FW_SEMIBOLD;
    lf.lfWeight = UiFaceWeight(wantBold);
    // 알파 마스크로 쓰므로 ClearType(색 부채꼴)이 아니라 회색조 안티앨리어싱을 쓴다.
    lf.lfQuality = ANTIALIASED_QUALITY;
    lf.lfCharSet = DEFAULT_CHARSET;
    lf.lfPitchAndFamily = DEFAULT_PITCH | FF_DONTCARE;
    wcscpy(lf.lfFaceName, UiFaceName(wantBold));
    HFONT f = CreateFontIndirectW(&lf);
    if (!f) {
        wcscpy(lf.lfFaceName, L"Malgun Gothic");
        lf.lfWeight = weight;
        f = CreateFontIndirectW(&lf);
    }
    if (!f) {
        wcscpy(lf.lfFaceName, L"Segoe UI");
        f = CreateFontIndirectW(&lf);
    }
    return f;
}

struct Fonts {
    HFONT title = nullptr;    // 2026년 12월
    HFONT btn = nullptr;      // 오늘 · + 일정
    HFONT week = nullptr;     // 일 월 화
    HFONT daynum = nullptr;   // 날짜 숫자
    HFONT mark = nullptr;     // 공휴일·절기·+N
    HFONT bar = nullptr;      // 달력 막대 글자
    HFONT list = nullptr;     // 목록 제목
    HFONT small = nullptr;    // 목록 시간·분류
    HFONT icon = nullptr;     // × · 오늘 칸
    HFONT chip = nullptr;     // 분류 칩
    HFONT chipN = nullptr;    // 분류 칩 건수
};

Fonts g_fonts;
int g_dpiCached = 0;
int g_scaleCached = 0;
int g_faceCached = -1;   // v1.0.26 — 글씨체가 바뀌면 글꼴을 다시 만든다

void SyncFonts() {
    if (g_dpiCached == static_cast<int>(CurrentDpi()) && g_scaleCached == g_app.st.fontScale &&
        g_faceCached == g_app.st.fontFace && g_fonts.title) {
        return;
    }
    g_dpiCached = static_cast<int>(CurrentDpi());
    g_scaleCached = g_app.st.fontScale;
    g_faceCached = g_app.st.fontFace;
    HFONT all[] = {g_fonts.title, g_fonts.btn, g_fonts.week, g_fonts.daynum, g_fonts.mark,
                   g_fonts.bar, g_fonts.list, g_fonts.small, g_fonts.icon, g_fonts.chip,
                   g_fonts.chipN};
    for (HFONT f : all) {
        if (f) DeleteObject(f);
    }
    // v1.0.15 — 일정 글씨는 Regular(굵게 하면 뭉개진다). 날짜 숫자·제목만 살짝 굵게.
    g_fonts.title = MakeFont(17, FW_BOLD);
    g_fonts.btn = MakeFont(12, FW_NORMAL);
    g_fonts.week = MakeFont(11, FW_NORMAL);
    g_fonts.daynum = MakeFont(15, FW_SEMIBOLD);
    g_fonts.mark = MakeFont(10, FW_NORMAL);   // v1.0.39 — 최소 글자 10px(9 → 10)
    g_fonts.bar = MakeFont(10, FW_NORMAL);
    g_fonts.list = MakeFont(13, FW_NORMAL);
    g_fonts.small = MakeFont(11, FW_NORMAL);
    g_fonts.icon = MakeFont(14, FW_NORMAL);
    g_fonts.chip = MakeFont(11, FW_NORMAL);
    g_fonts.chipN = MakeFont(10, FW_NORMAL);
}

// ── 배치 ────────────────────────────────────────────
vc::Frame g_frame;
bool g_frameValid = false;
int g_frameW = 0, g_frameH = 0;
int g_frameMonth = 0, g_frameDay = 0, g_frameScale = 0, g_frameDpi = 0;
int g_frameFace = -1;   // v1.0.26 — 배치를 만들 때 고른 글씨체(바뀌면 다시 배치)
std::string g_frameFilter;
bool g_frameTodos = false;
int g_frameTodoScroll = 0;
std::string g_frameTodoFilter;
bool g_frameClickThrough = false;   // v1.0.19 — 단축키 안내 줄(켜짐/꺼짐)
std::string g_frameHighlight;       // v1.0.32 — 강조 중인 일정 id(바뀌면 다시 배치)
int g_frameZone[4] = {-1, -1, -1, -1};  // v1.0.20 — 패널의 자리(v1.0.42 메모 포함)
int g_frameSplit[3] = {-1, -1, -1}; // v1.0.20 — 경계 너비
bool g_frameMemo = false;           // v1.0.42 — 메모 표시
std::string g_frameMemoPos;         // v1.0.42 — 메모 위치
int g_framePanelTab = -1;           // v1.0.42 — 패널 탭
int g_frameMemoScroll = -1;         // v1.0.42 — 메모 스크롤

dc::Date Today() {
    SYSTEMTIME st;
    GetLocalTime(&st);
    return dc::Date{st.wYear, st.wMonth, st.wDay};
}

int GdiMeasureAtPx(const wchar_t* text, int px);   // v1.0.19 — 실제 글자 폭(아래에서 정의)

void EnsureLayout(int w, int h) {
    vc::SetTextMeasureHook(&GdiMeasureAtPx);   // 칩 폭을 **실제 글자 폭**으로 재게 한다
    const dc::Date today = Today();
    const dc::Date selected = g_app.selected.valid() ? g_app.selected : today;
    const int monthKey = today.y * 12 + today.m + g_app.monthShift;
    const int selKey = selected.y * 10000 + selected.m * 100 + selected.d;
    const int dpi = static_cast<int>(CurrentDpi());
    if (g_frameValid && g_frameW == w && g_frameH == h && g_frameMonth == monthKey &&
        g_frameDay == selKey && g_frameScale == g_app.st.fontScale && g_frameDpi == dpi &&
        g_frameFace == g_app.st.fontFace &&
        g_frameFilter == g_app.st.eventFilter && g_frameTodos == g_app.st.todoPanel &&
        g_frameTodoScroll == g_app.todoScroll && g_frameTodoFilter == g_app.todoFilter &&
        g_frameClickThrough == g_app.st.clickThrough &&
        g_frameHighlight == g_app.highlightId &&
        g_frameZone[0] == g_app.st.panelZone[0] && g_frameZone[1] == g_app.st.panelZone[1] &&
        g_frameZone[2] == g_app.st.panelZone[2] && g_frameZone[3] == g_app.st.panelZone[3] &&
        g_frameSplit[0] == g_app.st.splitL &&
        g_frameSplit[1] == g_app.st.splitR && g_frameSplit[2] == g_app.st.splitB &&
        g_frameMemo == g_app.st.showMemo && g_frameMemoPos == g_app.st.memoPosition &&
        g_framePanelTab == g_app.panelTab && g_frameMemoScroll == g_app.memoScroll) {
        return;
    }

    vc::FrameInput in;
    in.w = w;
    in.h = h;
    in.dpi = dpi;
    in.fontScale = g_app.st.fontScale;
    in.fontFamily = g_app.st.fontFace;   // v1.0.26 — 막대 높이·여백은 그 글씨체의 잉크로
    in.today = today;
    in.selected = selected;
    in.monthShift = g_app.monthShift;
    in.listScroll = g_app.listScroll;
    in.showHoliday = g_app.st.showHoliday;
    in.showTerms = g_app.st.showTerms;
    in.eventFilter = g_app.st.eventFilter;
    in.showTodos = g_app.st.todoPanel;
    in.todoScroll = g_app.todoScroll;
    in.todoFilter = g_app.todoFilter;
    in.showMemo = g_app.st.showMemo;
    in.memoPosition = g_app.st.memoPosition;
    in.panelTab = g_app.panelTab;
    in.memoScroll = g_app.memoScroll;
    in.clickThrough = g_app.st.clickThrough;
    in.highlightId = g_app.highlightId;   // v1.0.32 — 검색에서 찾은 일정 강조
    in.layout = CurrentPanelLayout();   // v1.0.20 — 세 패널의 자리·경계 너비
    in.doc = &g_app.doc;
    vc::BuildFrame(&g_frame, in);
    g_app.st.eventFilter = g_frame.filter;   // 문서에 없는 분류를 고르고 있었으면 '전체'로

    g_frameValid = true;
    g_frameW = w;
    g_frameH = h;
    g_frameMonth = monthKey;
    g_frameDay = selKey;
    g_frameScale = g_app.st.fontScale;
    g_frameFace = g_app.st.fontFace;
    g_frameDpi = dpi;
    g_frameFilter = g_app.st.eventFilter;
    g_frameTodos = g_app.st.todoPanel;
    g_frameTodoScroll = g_app.todoScroll;
    g_frameTodoFilter = g_app.todoFilter;
    g_frameMemo = g_app.st.showMemo;
    g_frameMemoPos = g_app.st.memoPosition;
    g_framePanelTab = g_app.panelTab;
    g_frameMemoScroll = g_app.memoScroll;
    g_frameClickThrough = g_app.st.clickThrough;
    g_frameHighlight = g_app.highlightId;
    for (int i = 0; i < 4; i++) {
        g_frameZone[i] = g_app.st.panelZone[i];
    }
    g_frameSplit[0] = g_app.st.splitL;
    g_frameSplit[1] = g_app.st.splitR;
    g_frameSplit[2] = g_app.st.splitB;

    g_app.monthEvents = g_frame.monthEvents;
    g_app.dayEvents = g_frame.dayEvents;
    g_app.anniversaryList = g_frame.anniversaryList;
    g_app.listScroll = g_frame.listScroll;
    g_app.todoScroll = g_frame.todoScroll;
    g_app.todoFilter = g_frame.todoFilter;
    g_app.memoScroll = g_frame.memoScroll;

    // 누를 곳 — 뒤에 넣은 것(막대·×)이 칸보다 먼저 잡히도록 히트테스트는 역순으로 본다.
    g_app.hots.clear();
    g_app.hots.push_back(HotRect{RECT{g_frame.rPrev.l, g_frame.rPrev.t, g_frame.rPrev.r,
                                      g_frame.rPrev.b}, NA_PREV, "", 0});
    g_app.hots.push_back(HotRect{RECT{g_frame.rNext.l, g_frame.rNext.t, g_frame.rNext.r,
                                      g_frame.rNext.b}, NA_NEXT, "", 0});
    g_app.hots.push_back(HotRect{RECT{g_frame.rToday.l, g_frame.rToday.t, g_frame.rToday.r,
                                      g_frame.rToday.b}, NA_TODAY, "", 0});
    g_app.hots.push_back(HotRect{RECT{g_frame.rOpacity.l, g_frame.rOpacity.t, g_frame.rOpacity.r,
                                      g_frame.rOpacity.b}, NA_OPACITY, "", 0});
    g_app.hots.push_back(HotRect{RECT{g_frame.rPin.l, g_frame.rPin.t, g_frame.rPin.r,
                                      g_frame.rPin.b}, NA_PIN, "", 0});
    g_app.hots.push_back(HotRect{RECT{g_frame.rSettings.l, g_frame.rSettings.t,
                                      g_frame.rSettings.r, g_frame.rSettings.b}, NA_SETTINGS, "",
                                  0});
    g_app.hots.push_back(HotRect{RECT{g_frame.rSync.l, g_frame.rSync.t, g_frame.rSync.r,
                                      g_frame.rSync.b}, NA_SYNC, "", 0});
    g_app.hots.push_back(HotRect{RECT{g_frame.rTodo.l, g_frame.rTodo.t, g_frame.rTodo.r,
                                      g_frame.rTodo.b}, NA_TODO_TOGGLE, "", 0});
    // v1.0.32 — 🔍 검색
    g_app.hots.push_back(HotRect{RECT{g_frame.rSearch.l, g_frame.rSearch.t, g_frame.rSearch.r,
                                      g_frame.rSearch.b}, NA_SEARCH, "", 0});
    g_app.hots.push_back(HotRect{RECT{g_frame.addBtn.l, g_frame.addBtn.t, g_frame.addBtn.r,
                                      g_frame.addBtn.b}, NA_ADD, "", 0});
    for (const auto& chip : g_frame.chips) {
        g_app.hots.push_back(HotRect{RECT{chip.rc.l, chip.rc.t, chip.rc.r, chip.rc.b}, NA_FILTER,
                                     chip.id, 0});
    }
    // v1.0.19 — 분류 칩 줄 끝의 ＋ (칩 뒤에 넣어 단추가 먼저 잡히게 · v1.0.22 글리프만 바뀜)
    if (!g_frame.catManage.empty()) {
        g_app.hots.push_back(HotRect{RECT{g_frame.catManage.l, g_frame.catManage.t,
                                          g_frame.catManage.r, g_frame.catManage.b},
                                     NA_CAT_MANAGE, "", 0});
    }
    // v1.0.44 — 이전달/다음달 칸(흐리게 보이는 칸)까지 모두 누를 수 있다.
    //   누르면 그 달로 넘어가 그 날을 고른다(NA_DAY 에서 판단 — view_core.h DayCellClick).
    for (const auto& c : g_frame.cells) {
        const int param = vc::DayCellParam(c.date);
        g_app.hots.push_back(HotRect{RECT{c.rc.l, c.rc.t, c.rc.r, c.rc.b}, NA_DAY, "", param});
    }
    for (const auto& c : g_frame.cells) {
        for (const auto& b : c.bars) {
            g_app.hots.push_back(HotRect{RECT{b.rc.l, b.rc.t, b.rc.r, b.rc.b}, NA_EVENT, b.id, 0});
        }
    }
    for (const auto& r : g_frame.rows) {
        // v1.0.17 — 목록의 줄을 누르면 수정 창이 열린다(× 는 그 뒤에 넣어 먼저 잡힌다).
        g_app.hots.push_back(HotRect{RECT{r.rc.l, r.rc.t, r.rc.r, r.rc.b}, NA_EVENT, r.id, 0});
        g_app.hots.push_back(HotRect{RECT{r.del.l, r.del.t, r.del.r, r.del.b}, NA_DELETE, r.id,
                                     0});
        // v1.0.43 — 완료 체크 상자를 맨 뒤에 넣어 본문·× 보다 먼저 잡히게 한다(팝업을 열지 않는다).
        if (!r.check.empty()) {
            g_app.hots.push_back(HotRect{RECT{r.check.l, r.check.t, r.check.r, r.check.b},
                                         NA_EVENT_CHECK, r.id, 0});
        }
    }
    // v1.0.42 — 패널 머리 탭(`할 일 | 메모`)
    if (g_frame.sideTabs) {
        g_app.hots.push_back(HotRect{RECT{g_frame.panelTabTodoRc.l, g_frame.panelTabTodoRc.t,
                                          g_frame.panelTabTodoRc.r, g_frame.panelTabTodoRc.b},
                                     NA_PANEL_TAB, "", 0});
        g_app.hots.push_back(HotRect{RECT{g_frame.panelTabMemoRc.l, g_frame.panelTabMemoRc.t,
                                          g_frame.panelTabMemoRc.r, g_frame.panelTabMemoRc.b},
                                     NA_PANEL_TAB, "", 1});
    }
    // 오른쪽 할 일 패널 — 줄(수정)을 먼저 넣고 체크·별·× 를 뒤에 넣어 작은 버튼이 먼저 잡히게
    if (g_frame.todoShown && !g_frame.panelTabMemo) {
        g_app.hots.push_back(HotRect{RECT{g_frame.panelAdd.l, g_frame.panelAdd.t,
                                          g_frame.panelAdd.r, g_frame.panelAdd.b}, NA_TODO_ADD, "",
                                     0});
        // v1.0.38 — 할 일 보관함(🗑)
        g_app.hots.push_back(HotRect{RECT{g_frame.panelTrash.l, g_frame.panelTrash.t,
                                          g_frame.panelTrash.r, g_frame.panelTrash.b},
                                     NA_TODO_TRASH, "", 0});
        for (const auto& chip : g_frame.todoChips) {
            g_app.hots.push_back(HotRect{RECT{chip.rc.l, chip.rc.t, chip.rc.r, chip.rc.b},
                                         NA_TODO_FILTER, chip.id, 0});
        }
        if (!g_frame.panelChipsManage.empty()) {
            g_app.hots.push_back(HotRect{RECT{g_frame.panelChipsManage.l,
                                              g_frame.panelChipsManage.t,
                                              g_frame.panelChipsManage.r,
                                              g_frame.panelChipsManage.b},
                                         NA_TODO_CAT_MANAGE, "", 0});
        }
        for (const auto& r : g_frame.todoRows) {
            g_app.hots.push_back(HotRect{RECT{r.rc.l, r.rc.t, r.rc.r, r.rc.b}, NA_TODO_EDIT, r.id,
                                         0});
            g_app.hots.push_back(HotRect{RECT{r.box.l, r.box.t, r.box.r, r.box.b}, NA_TODO_CHECK,
                                         r.id, 0});
            g_app.hots.push_back(HotRect{RECT{r.star.l, r.star.t, r.star.r, r.star.b},
                                         NA_TODO_STAR, r.id, 0});
            g_app.hots.push_back(HotRect{RECT{r.del.l, r.del.t, r.del.r, r.del.b}, NA_TODO_DELETE,
                                         r.id, 0});
        }
    }
    // v1.0.42 — 메모 패널(탭 또는 별도 칸)
    if (g_frame.memoShown) {
        g_app.hots.push_back(HotRect{RECT{g_frame.memoAdd.l, g_frame.memoAdd.t,
                                          g_frame.memoAdd.r, g_frame.memoAdd.b},
                                     NA_MEMO_ADD, "", 0});
        g_app.hots.push_back(HotRect{RECT{g_frame.memoTrash.l, g_frame.memoTrash.t,
                                          g_frame.memoTrash.r, g_frame.memoTrash.b},
                                     NA_MEMO_TRASH, "", 0});
        g_app.hots.push_back(HotRect{RECT{g_frame.memoSearch.l, g_frame.memoSearch.t,
                                          g_frame.memoSearch.r, g_frame.memoSearch.b},
                                     NA_MEMO_SEARCH, "", 0});
        for (const auto& r : g_frame.memoRows) {
            g_app.hots.push_back(HotRect{RECT{r.rc.l, r.rc.t, r.rc.r, r.rc.b}, NA_MEMO_EDIT, r.id,
                                         0});
        }
    }
}

// ── 글자 ────────────────────────────────────────────
void DrawTxt(dc::Canvas& cv, const std::wstring& text, const VRect& rc, dc::Color c, HFONT font,
             UINT fmt, int alpha, bool shadow) {
    if (text.empty()) return;
    if (shadow) {
        const int opacity = g_app.st.opacity;
        if (opacity < 100) {
            int sa = 55 + (100 - opacity) * 65 / 100;
            if (sa > 130) sa = 130;
            cv.DrawTextC(text, rc.l, rc.t + Dp(1), rc.w(), rc.h(), ToC(g_pal.bg1), font, fmt, sa);
        }
    }
    cv.DrawTextC(text, rc.l, rc.t, rc.w(), rc.h(), c, font, fmt, alpha);
}

// v1.0.39 — 숫자 고정폭(tabular numerals).
//   GDI 는 OpenType `tnum` 기능을 켤 수 없어서, 숫자 하나하나를 **이 글꼴에서 가장 넓은 숫자(0~9)의 폭**에 맞춰
//   칸을 나누고 그 칸의 왼쪽에 그린다. 그래서 "1"과 "8"의 자리 폭이 같아 목록·머리말 숫자가 줄마다 흔들리지 않는다.
//   자리가 모자라면(말줄임이 필요한 경우) 그냥 원래 글꼴로 그린다.
int MeasureTnum(dc::Canvas& cv, const std::wstring& text, HFONT font) {
    if (text.empty()) return 0;
    int digitW = 0;
    for (wchar_t ch = L'0'; ch <= L'9'; ++ch) {
        digitW = std::max(digitW, cv.MeasureText(std::wstring(1, ch), font));
    }
    int total = 0;
    for (wchar_t ch : text) {
        const bool digit = ch >= L'0' && ch <= L'9';
        total += digit ? digitW : cv.MeasureText(std::wstring(1, ch), font);
    }
    return total;
}

void DrawTxtTnum(dc::Canvas& cv, const std::wstring& text, const VRect& rc, dc::Color c, HFONT font,
                 UINT fmt, int alpha, bool shadow) {
    if (text.empty()) return;
    int digitW = 0;
    for (wchar_t ch = L'0'; ch <= L'9'; ++ch) {
        digitW = std::max(digitW, cv.MeasureText(std::wstring(1, ch), font));
    }
    if (digitW <= 0) {
        DrawTxt(cv, text, rc, c, font, fmt, alpha, shadow);
        return;
    }
    std::vector<int> widths(text.size());
    int total = 0;
    for (size_t i = 0; i < text.size(); ++i) {
        const bool digit = text[i] >= L'0' && text[i] <= L'9';
        widths[i] = digit ? digitW : cv.MeasureText(std::wstring(1, text[i]), font);
        total += widths[i];
    }
    if (total > rc.w()) {   // 자리가 모자라면 원래 규칙(말줄임 등)에 맡긴다
        DrawTxt(cv, text, rc, c, font, fmt, alpha, shadow);
        return;
    }
    int x = rc.l;
    if ((fmt & DT_CENTER) == DT_CENTER) {
        x = rc.l + (rc.w() - total) / 2;
    } else if ((fmt & DT_RIGHT) == DT_RIGHT) {
        x = rc.r - total;
    }
    const UINT charFmt = DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOCLIP | DT_NOPREFIX;
    for (size_t i = 0; i < text.size(); ++i) {
        const std::wstring one(1, text[i]);
        const VRect chRc{x, rc.t, x + widths[i], rc.b};
        DrawTxt(cv, one, chRc, c, font, charFmt, alpha, shadow);
        x += widths[i];
    }
}

// v1.0.19 — 박스(종일 일정 막대) 안의 글자는 **잉크 상자**를 기준으로 세로 정중앙에 그린다.
//   DT_VCENTER 로 그리면 한글이 박스 위쪽에 붙어 보였다(실기기 피드백: `12/2 관리감독자 교육` 등).
void DrawTxtInk(dc::Canvas& cv, const std::wstring& text, const VRect& rc, dc::Color c, HFONT font,
                UINT fmt, int alpha, bool shadow) {
    if (text.empty()) return;
    if (shadow) {
        const int opacity = g_app.st.opacity;
        if (opacity < 100) {
            int sa = 55 + (100 - opacity) * 65 / 100;
            if (sa > 130) sa = 130;
            cv.DrawTextInkVC(text, rc.l, rc.t + Dp(1), rc.w(), rc.h(), ToC(g_pal.bg1), font, fmt, sa);
        }
    }
    cv.DrawTextInkVC(text, rc.l, rc.t, rc.w(), rc.h(), c, font, fmt, alpha);
}

// 완료한 일정 — 글자 가운데에 얇은 선 하나(취소선). 그리는 글자의 실제 폭만큼 긋는다.
void DrawStrike(dc::Canvas& cv, const std::wstring& text, HFONT font, const VRect& rc, UINT fmt,
                dc::Color c, int alpha) {
    if (text.empty()) return;
    int wText = cv.MeasureText(text, font);
    int limit = rc.w() - Dp(2);
    if (wText > limit) wText = limit;   // 말줄임된 만큼만
    if (wText <= 0) return;
    int x = rc.l;
    if ((fmt & DT_CENTER) == DT_CENTER) {
        x = rc.cx() - wText / 2;
    } else if ((fmt & DT_RIGHT) == DT_RIGHT) {
        x = rc.r - wText;
    }
    cv.HLine(x, rc.cy(), wText, c, alpha);
}

// ── 아이콘(도형으로) ─────────────────────────────────
void DrawChevron(dc::Canvas& cv, const VRect& r, bool left, dc::Color c, int alpha) {
    int cx = r.cx(), cy = r.cy();
    int w = Dp(3), h = Dp(5);
    if (left) {
        cv.FillTriangleC(cx + w, cy - h, cx + w, cy + h, cx - w, cy, c, alpha);
    } else {
        cv.FillTriangleC(cx - w, cy - h, cx - w, cy + h, cx + w, cy, c, alpha);
    }
}

// 바탕화면 고정 — 압정 모양(머리 + 목 + 바늘).
void DrawPin(dc::Canvas& cv, const VRect& r, dc::Color c, int alpha) {
    int cx = r.cx(), cy = r.cy();
    cv.FillCircleC(cx, cy - Dp(4), Dp(3), c, alpha);
    cv.FillRoundRectC(cx - Dp(4), cy - Dp(1), Dp(9), Dp(2), Dp(1), c, alpha);
    cv.FillRectC(cx - Dp(1), cy + Dp(1), Dp(2), Dp(4), c, alpha);
}

// 설정 — 톱니(가운데 구멍 + 8개 이빨).
//   v1.0.19 — 반지름을 받을 수 있게 했다(분류 칩 줄 끝의 작은 ⚙ 관리 단추).
// v1.0.20 — **진짜 톱니바퀴**.
//
//   v1.0.19 는 점 여덟 개를 원 둘레에 찍고 굵은 원을 겹쳐 '톱니'를 흉내 냈다. 실기기에서
//   그것이 **투명도 아이콘(◐)** 처럼 보였다(작은 원 + 삐죽삐죽한 점). 이제 반지름 세 개
//   (이빨 끝 · 몸통 · 가운데 구멍)로 그리는 해석적 도형(canvas_core GearCoverage)을 쓴다.
//   크기만 주면 어디서든 같은 모양이다 — 글꼴 글리프(⚙)를 쓰지 않으므로 네모(두부)가 될 일도 없다.
void DrawGearSized(dc::Canvas& cv, const VRect& r, dc::Color c, int alpha, int rad) {
    const int cx = r.cx(), cy = r.cy();
    if (rad < 4) rad = 4;
    const int rOuter = rad;
    //   비율은 14px(머리말)·18px(분류 관리 단추)에서 가장 톱니로 잘 읽히는 값 —
    //   몸통 0.76 · 구멍 0.34 (미리보기 native/qa/preview_native.py 와 같은 값).
    const int rBody = std::max(2, rad * 76 / 100);
    const int rHole = std::max(1, rad * 34 / 100);
    cv.FillGearC(cx, cy, rOuter, rBody, rHole, 8, c, alpha);
}

// 동기화 — ↻ (원호 + 화살촉). 글꼴 문자(⚐)가 네모로 보이던 전례가 있어 도형으로 그린다.
void DrawRefresh(dc::Canvas& cv, const VRect& r, dc::Color c, int alpha) {
    const int cx = r.cx(), cy = r.cy();
    const int rad = Dp(6);
    for (int deg = -50; deg <= 210; deg += 10) {
        double a = deg * 3.14159265358979 / 180.0;
        int px = cx + static_cast<int>(std::lround(std::cos(a) * rad));
        int py = cy + static_cast<int>(std::lround(std::sin(a) * rad));
        cv.FillCircleC(px, py, std::max(1, Dp(1) - 1), c, alpha);
    }
    // 화살촉 — 원호 끝(210°)에서 진행 방향(접선)으로
    double a = 210.0 * 3.14159265358979 / 180.0;
    const int ex = cx + static_cast<int>(std::lround(std::cos(a) * rad));
    const int ey = cy + static_cast<int>(std::lround(std::sin(a) * rad));
    const int tipX = ex + static_cast<int>(std::lround(-std::sin(a) * Dp(4)));
    const int tipY = ey + static_cast<int>(std::lround(std::cos(a) * Dp(4)));
    const int upX = ex + static_cast<int>(std::lround(std::cos(a) * Dp(3)));
    const int upY = ey + static_cast<int>(std::lround(std::sin(a) * Dp(3)));
    const int dnX = ex - static_cast<int>(std::lround(std::cos(a) * Dp(3)));
    const int dnY = ey - static_cast<int>(std::lround(std::sin(a) * Dp(3)));
    cv.FillTriangleC(tipX, tipY, upX, upY, dnX, dnY, c, alpha);
}

void DrawOpacityIcon(dc::Canvas& cv, const VRect& r) {
    int cx = r.cx(), cy = r.cy();
    int rad = Dp(5);
    int fill = 70 + g_app.st.opacity * 185 / 100;
    cv.FillHalfCircleC(cx, cy, rad, true, ToC(g_pal.accent), fill);
    cv.StrokeCircleC(cx, cy, rad, Dp(1), ToC(g_pal.accent), 210);
}

// 할 일 패널 — 목록 아이콘(세 줄 + 점 세 개). 글꼴 문자(☰)가 네모로 보이는 일이 있어 도형으로 그린다.
void DrawTodoIcon(dc::Canvas& cv, const VRect& r, dc::Color c, int alpha) {
    const int cx = r.cx();
    const int cy = r.cy();
    for (int i = 0; i < 3; i++) {
        const int y = cy - Dp(5) + i * Dp(5);
        cv.FillCircleC(cx - Dp(7), y, std::max(1, Dp(1)), c, alpha);
        cv.HLine(cx - Dp(4), y, i == 2 ? Dp(7) : Dp(10), c, alpha);
    }
}

// v1.0.32 — 검색 — 돋보기(원 + 손잡이). 글꼴 글리프(🔍)는 네모가 될 수 있어 도형으로 그린다.
void DrawSearchIcon(dc::Canvas& cv, const VRect& r, dc::Color c, int alpha) {
    const int cx = r.cx() - Dp(1);
    const int cy = r.cy() - Dp(1);
    const int rad = Dp(5);
    cv.StrokeCircleC(cx, cy, rad, std::max(1, Dp(1) + 1), c, alpha);
    // 손잡이 — 오른 아래 45°, 원 테두리에서 시작한다.
    const int ax = cx + rad * 7 / 10;
    const int ay = cy + rad * 7 / 10;
    const int bx = cx + rad * 13 / 10 + Dp(2);
    const int by = cy + rad * 13 / 10 + Dp(2);
    const int steps = std::max(4, Dp(6));
    for (int i = 0; i <= steps; i++) {
        const int px = ax + (bx - ax) * i / steps;
        const int py = ay + (by - ay) * i / steps;
        cv.FillCircleC(px, py, std::max(1, Dp(1)), c, alpha);
    }
}

// 별 — 채운 ★ (중요 표시)·테두리만. 글꼴 문자(★)가 네모로 보이는 경우가 있어 도형으로 그린다.
void DrawStar(dc::Canvas& cv, const VRect& r, dc::Color c, int alpha, bool filled) {
    const int cx = r.cx();
    const int cy = r.cy();
    const int R = Dp(6);
    const int r2 = Dp(3);
    const double kPi = 3.14159265358979;
    int px[10], py[10];
    for (int i = 0; i < 10; i++) {
        const double a = -kPi / 2.0 + i * kPi / 5.0;
        const double rad = (i % 2 == 0) ? R : r2;
        px[i] = cx + static_cast<int>(std::lround(std::cos(a) * rad));
        py[i] = cy + static_cast<int>(std::lround(std::sin(a) * rad));
    }
    if (filled) {
        for (int i = 0; i < 10; i++) {
            const int j = (i + 1) % 10;
            cv.FillTriangleC(cx, cy, px[i], py[i], px[j], py[j], c, alpha);
        }
        return;
    }
    for (int i = 0; i < 10; i++) {
        const int j = (i + 1) % 10;
        const int steps = 3;
        for (int s = 0; s < steps; s++) {
            const int x = px[i] + (px[j] - px[i]) * s / steps;
            const int y = py[i] + (py[j] - py[i]) * s / steps;
            cv.FillCircleC(x, y, std::max(1, Dp(1) - 1), c, alpha);
        }
    }
}

// 완료 체크 — 두 획(짧은 쪽 + 긴 쪽)을 점으로 이어 그린다.
void DrawTodoCheck(dc::Canvas& cv, const VRect& box, dc::Color c, int alpha) {
    const int x = box.l, y = box.t, w = box.w(), h = box.h();
    if (w <= 0 || h <= 0) return;
    auto dot = [&](int px, int py) {
        cv.FillCircleC(px, py, std::max(1, Dp(1)), c, alpha);
    };
    const int shortLen = w * 32 / 100;
    const int longLen = w * 58 / 100;
    for (int i = 0; i <= shortLen; i++) dot(x + w * 22 / 100 + i, y + h * 50 / 100 + i);
    for (int i = 0; i <= longLen; i++) {
        dot(x + w * 22 / 100 + shortLen + i, y + h * 50 / 100 + shortLen - i);
    }
}

// ── 머리말 ───────────────────────────────────────────
void DrawHeader(dc::Canvas& cv, const vc::Frame& L) {
    const vc::Palette& p = g_pal;

    // ‹ 2026년 12월 ›  — 화살표는 둥근 바탕 없이 글자만(일정수첩 v1.28)
    DrawChevron(cv, L.rPrev, true, ToC(p.text), 230);
    // v1.0.23 — 칩이 전체 누계가 되면서, 이 달 보이는 수는 제목 아래에 작게 적는다.
    {
        const int splitY = L.rTitle.t + L.rTitle.h() * 58 / 100;
        VRect titleRc{L.rTitle.l, L.rTitle.t, L.rTitle.r, splitY};
        // v1.0.32 — 자리가 좁으면 `12월` (Frame.titleCompact)
        const std::wstring titleText = L.titleCompact.empty() ? L.titleLabel : L.titleCompact;
        DrawTxtTnum(cv, titleText, titleRc, ToC(p.text), g_fonts.title,
                    DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS | DT_NOPREFIX, 255, true);
        VRect subRc{L.rTitle.l, splitY - Dp(1), L.rTitle.r, L.rTitle.b};
        DrawTxtTnum(cv, L.monthCountLabel, subRc, ToC(p.muted), g_fonts.chipN,
                    DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 215, true);
    }
    DrawChevron(cv, L.rNext, false, ToC(p.text), 230);

    // [오늘 / 24] — 분홍 채움 없는 **투명 바탕 + 얇은 테두리** 두 줄 네모
    {
        const int rad = Dp(11);
        cv.StrokeRoundRectC(L.rToday.l, L.rToday.t, L.rToday.w(), L.rToday.h(), rad,
                            ToC(p.text), 235, std::max(1, Dp(1)));
        // v1.0.32 — 좁은 창에서는 이 네모가 30px 까지 작아진다 → 두 줄을 **높이에 비례**해 나눈다.
        const int th = L.rToday.h();
        VRect top{L.rToday.l, L.rToday.t + th * 8 / 100, L.rToday.r, L.rToday.t + th * 45 / 100};
        VRect num{L.rToday.l, L.rToday.t + th * 45 / 100, L.rToday.r, L.rToday.b - th * 8 / 100};
        DrawTxt(cv, L"오늘", top, ToC(p.muted), g_fonts.chipN,
                DT_CENTER | DT_VCENTER | DT_SINGLELINE, 235, false);
        DrawTxtTnum(cv, std::to_wstring(L.todayNum), num, ToC(p.text), g_fonts.btn,
                    DT_CENTER | DT_VCENTER | DT_SINGLELINE, 255, false);
    }

    // ◐ 0% — 아이콘 (+ 글자는 자리가 있을 때)
    {
        VRect iconRc{L.rOpacity.l + Dp(3), L.rOpacity.t, L.rOpacity.l + Dp(16), L.rOpacity.b};
        DrawOpacityIcon(cv, iconRc);
        if (L.rOpacity.w() > Dp(30)) {
            wchar_t opBuf[16];
            swprintf(opBuf, 16, L"%d%%", g_app.st.opacity);
            VRect opText{L.rOpacity.l + Dp(18), L.rOpacity.t, L.rOpacity.r, L.rOpacity.b};
            DrawTxtTnum(cv, opBuf, opText, ToC(p.muted), g_fonts.small,
                        DT_LEFT | DT_VCENTER | DT_SINGLELINE, 235, false);
        }
    }

    // ☑ 할 일 패널 — 켜 두면 강조색(창이 좁으면 달력 폭을 위해 숨어 있을 뿐, 설정은 살아 있다)
    const bool todoOn = g_app.st.todoPanel;
    if (todoOn) {
        cv.FillCircleC(L.rTodo.cx(), L.rTodo.cy(), Dp(11), ToC(p.accentSoft), p.dark ? 46 : 30);
    }
    DrawTodoIcon(cv, L.rTodo, todoOn ? ToC(p.accent) : ToC(p.muted), todoOn ? 255 : 195);

    // 🔍 일정 검색 (v1.0.32)
    DrawSearchIcon(cv, L.rSearch, ToC(p.muted), 215);

    // 압정 — 켜져 있으면 강조색
    const bool pinned = (g_app.st.mode == MODE_DESKTOP);
    if (pinned) {
        cv.FillCircleC(L.rPin.cx(), L.rPin.cy(), Dp(11), ToC(p.accentSoft), p.dark ? 46 : 30);
    }
    DrawPin(cv, L.rPin, pinned ? ToC(p.accent) : ToC(p.muted), pinned ? 255 : 195);

    // 설정 — 톱니
    DrawGearSized(cv, L.rSettings, ToC(p.muted), 215, Dp(7));

    // 동기화 — ↻ (상태에 따라 색)
    dc::Color sync = ToC(p.muted);
    if (g_app.syncState == 2) sync = dc::Rgb(72, 199, 152);
    else if (g_app.syncState == 1) sync = dc::Rgb(232, 176, 84);
    else if (g_app.syncState == 3) sync = dc::Rgb(232, 110, 110);
    DrawRefresh(cv, L.rSync, sync, g_app.syncState == 0 ? 190 : 245);
}

// ── ＋ 표시 (v1.0.22) ────────────────────────────────
//   분류 칩 줄 끝 단추의 글리프. v1.0.19~21 은 톱니(⚙)였는데, 실기기에서 "이 단추로 무엇을
//   하는지 모르겠다"는 요청으로 **＋** 로 바꾼다(누르면 분류 관리 창 = 분류 추가·이름/색/순서/삭제).
//   모양(팔 길이·굵기)은 canvas_core.h 의 PlusArmFor/PlusThickFor 하나로 정해
//   미리보기·단위 테스트가 같은 값을 본다.
void DrawPlusMark(dc::Canvas& cv, const VRect& r, dc::Color c, int alpha, int size) {
    const int arm = dc::PlusArmFor(size);
    const int thick = dc::PlusThickFor(size);
    const int cx = r.cx(), cy = r.cy();
    const int rad = std::max(1, thick / 2);
    cv.FillRoundRectC(cx - arm, cy - thick / 2, arm * 2 + 1, thick, rad, c, alpha);
    cv.FillRoundRectC(cx - thick / 2, cy - arm, thick, arm * 2 + 1, rad, c, alpha);
}

// ── 분류 단추 (v1.0.19 · 글리프는 v1.0.22 에서 ＋) ───────
//   달력 위 분류 칩 줄 끝과 할 일 패널 분류 칩 줄 끝에 같은 모양으로 둔다.
//   → 두 곳 모두 **분류 관리 창**을 연다(달력 = 일정 분류, 할 일 패널 = 할 일 분류).
void DrawChipManage(dc::Canvas& cv, const VRect& r) {
    if (r.empty()) return;
    const vc::Palette& p = g_pal;
    const int rad = std::max(Dp(5), r.h() / 2);
    cv.FillRoundRectC(r.l, r.t, r.w(), r.h(), rad, ToC(p.line), p.dark ? 22 : 16);
    cv.StrokeRoundRectC(r.l, r.t, r.w(), r.h(), rad, ToC(p.line), p.dark ? 90 : 70,
                        std::max(1, Dp(1)));
    // 단추 안쪽에 꽉 차지 않게 조금 줄여 그린다(칩 글자와 같은 결).
    //   머리말의 `+ 일정`·`+ 할 일`(강조색으로 꽉 찬 알약 + 글자)과는 결이 다르게,
    //   이 단추는 **테두리만 있는 작은 둥근 단추**에 흐린 ＋ 라서 2차 단추로 읽힌다.
    DrawPlusMark(cv, r, ToC(p.muted), 235, std::min(r.w(), r.h()));
}

// ── 분류 칩 줄 ───────────────────────────────────────
void DrawChips(dc::Canvas& cv, const vc::Frame& L) {
    const vc::Palette& p = g_pal;
    for (const auto& c : L.chips) {
        const int rad = c.rc.h() / 2;
        if (c.on) {
            if (c.isAll) {
                cv.FillRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad, ToC(p.accentSoft),
                                  p.dark ? 64 : 38);
            } else {
                cv.FillRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad,
                                  ToC(p.barSoft[c.colorIndex % vc::kPaletteCount]), p.dark ? 150 : 120);
                cv.FillRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad,
                                  ToC(p.bar[c.colorIndex % vc::kPaletteCount]), p.dark ? 46 : 34);
            }
        } else {
            cv.StrokeRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad, ToC(p.line),
                                p.dark ? 90 : 70, std::max(1, Dp(1)));
        }
        const dc::Color nameColor =
            c.on ? (c.isAll ? ToC(p.accent) : ToC(p.barFg[c.colorIndex % vc::kPaletteCount])) : ToC(p.muted);
        int x = c.rc.l + Dp(9);
        if (!c.isAll) {
            cv.FillCircleC(x + Dp(3), c.rc.cy(), Dp(3),
                           c.on ? ToC(p.bar[c.colorIndex % vc::kPaletteCount]) : ToC(p.barFg[c.colorIndex % vc::kPaletteCount]),
                           c.on ? 255 : 190);
            x += Dp(11);
        }
        VRect nameRc{x, c.rc.t, c.rc.r - Dp(9), c.rc.b};
        wchar_t nb[16];
        swprintf(nb, 16, L"%d건", c.count);
        const int countW = MeasureTnum(cv, nb, g_fonts.chipN);
        nameRc.r = c.rc.r - Dp(9) - countW - Dp(6);
        if (nameRc.r <= nameRc.l) nameRc.r = nameRc.l + Dp(4);
        DrawTxt(cv, c.name, nameRc, nameColor, g_fonts.chip,
                DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 245, false);
        VRect nRc{c.rc.r - Dp(9) - countW, c.rc.t, c.rc.r - Dp(9), c.rc.b};
        DrawTxtTnum(cv, nb, nRc, c.on ? nameColor : ToC(p.muted), g_fonts.chipN,
                    DT_LEFT | DT_VCENTER | DT_SINGLELINE, c.on ? 235 : 190, false);
    }
    if (L.chipsHidden > 0) {
        // `…` 는 마지막 칩과 **같은 줄**(v1.0.19 — 두 줄로 접힐 수 있다).
        //   ＋ 단추 자리는 침범하지 않는다(첫 줄이면 단추 왼쪽까지만).
        const int rowRightLim = (L.chips.empty() || L.chips.back().row == 0)
                                    ? (L.catManage.l - Dp(2))
                                    : L.catRow.r;
        VRect last = L.chips.empty()
                         ? VRect{L.catRow.l, L.catRow.t, L.catRow.l + Dp(20),
                                 L.catRow.t + L.chipH}
                         : VRect{L.chips.back().rc.r + Dp(3), L.chips.back().rc.t,
                                 L.chips.back().rc.r + Dp(20), L.chips.back().rc.b};
        if (last.r > rowRightLim) last.r = rowRightLim;
        if (last.r - last.l >= Dp(8)) {
            DrawTxt(cv, L"…", last, ToC(p.muted), g_fonts.chip,
                    DT_CENTER | DT_VCENTER | DT_SINGLELINE, 190, false);
        }
    }
    // v1.0.19 — 칩 줄 끝의 분류 단추(분류 추가·이름/색 수정·순서·삭제)
    //   v1.0.22 — 글리프를 톱니(⚙)에서 ＋ 로 (김진현 님 요청). 자리·동작은 그대로.
    DrawChipManage(cv, L.catManage);
}

// ── 요일 줄 ──────────────────────────────────────────
void DrawWeekRow(dc::Canvas& cv, const vc::Frame& L) {
    for (int i = 0; i < 7; i++) {
        VRect rc{L.week.l + i * (L.week.w() / 7), L.week.t, L.week.l + (i + 1) * (L.week.w() / 7),
                 L.week.b};
        dc::Color c = ToC(g_pal.muted);
        if (i == 0) c = ToC(g_pal.sunday);
        if (i == 6) c = ToC(g_pal.saturday);
        DrawTxt(cv, vc::WeekdayKoShort(i), rc, c, g_fonts.week,
                DT_CENTER | DT_VCENTER | DT_SINGLELINE, 225, true);
    }
}

// ── 격자 ────────────────────────────────────────────
void DrawGrid(dc::Canvas& cv, const vc::Frame& L) {
    const vc::Palette& p = g_pal;

    // ── 1) 배경 — 오늘 칸 파스텔 · 고른 날 · 막대 ──────
    for (const auto& c : L.cells) {
        // 오늘 = 칸 전체 파스텔 반투명 채움(일정수첩 v1.22 · 일정관리 v1.2.4)
        if (c.isToday) {
            cv.FillRoundRectC(c.rc.l + Dp(2), c.rc.t + Dp(2), c.rc.w() - Dp(4), c.rc.h() - Dp(4),
                              Dp(10), ToC(p.todayFill), p.dark ? 30 : 26);
        }
        // 고른 날 = 한 단계 진한 채움 + 1px 테두리
        if (c.isSelected && c.inMonth) {
            cv.FillRoundRectC(c.rc.l + Dp(2), c.rc.t + Dp(2), c.rc.w() - Dp(4), c.rc.h() - Dp(4),
                              Dp(10), ToC(p.selFill), p.dark ? (c.isToday ? 34 : 26)
                                                             : (c.isToday ? 30 : 20));
            cv.StrokeRoundRectC(c.rc.l + Dp(2), c.rc.t + Dp(2), c.rc.w() - Dp(4),
                                c.rc.h() - Dp(4), Dp(10), ToC(p.selRing),
                                p.dark ? 120 : 105, std::max(1, Dp(1)));
        }

        for (const auto& b : c.bars) {
            const int colorIdx = b.colorIndex % vc::kPaletteCount;
            const int bw1 = std::max(1, Dp(1));
            if (b.style == vc::BarPill) {
                // v1.0.19 — **종일 일정 = 둥근 반투명 바탕 + 얇은 테두리 박스**
                //   (v1.0.18 은 종일이 왼쪽 세로 막대였다 — 실기기에서 둘을 서로 바꿔 달라고 했다)
                const int h = b.rc.h();
                const int rad = std::max(bw1, Dp(4));
                const int fillA = b.done ? 22 : (p.dark ? 62 : 46);
                cv.FillRoundRectC(b.rc.l, b.rc.t, b.rc.w(), h, rad, ToC(p.barSoft[colorIdx]), fillA);
                cv.FillRoundRectC(b.rc.l, b.rc.t, b.rc.w(), h, rad, ToC(p.bar[colorIdx]),
                                  p.dark ? 26 : 20);
                cv.StrokeRoundRectC(b.rc.l, b.rc.t, b.rc.w(), h, rad, ToC(p.barFg[colorIdx]),
                                    b.done ? 70 : (p.dark ? 150 : 120), bw1);
            } else if (b.style == vc::BarSoft) {
                // 여러 날 — **같은 박스가 이어지는 모양**. 칸 경계(flatLeft/flatRight)에서는
                //   세로 테두리를 열어 막대가 끊어져 보이지 않게 한다.
                const int h = b.rc.h();
                const int fillA = b.done ? 20 : (p.dark ? 52 : 38);
                const int borderA = b.done ? 60 : (p.dark ? 140 : 110);
                cv.FillRectC(b.rc.l, b.rc.t, b.rc.w(), h, ToC(p.bar[colorIdx]), fillA);
                cv.HLine(b.rc.l, b.rc.t, b.rc.w(), ToC(p.barFg[colorIdx]), borderA);
                cv.HLine(b.rc.l, b.rc.b - bw1, b.rc.w(), ToC(p.barFg[colorIdx]), borderA);
                if (!b.flatLeft) cv.VLine(b.rc.l, b.rc.t, h, ToC(p.barFg[colorIdx]), borderA);
                if (!b.flatRight) {
                    cv.VLine(b.rc.r - bw1, b.rc.t, h, ToC(p.barFg[colorIdx]), borderA);
                }
            } else {
                // v1.0.19 — **시간이 정해진 일정 = 앞 작은 세로 막대** (배경 없이)
                const int bh = std::max(Dp(6), b.rc.h() * 60 / 100);
                const int top = b.rc.t + (b.rc.h() - bh) / 2;
                cv.FillRoundRectC(b.rc.l + Dp(1), top, std::max(bw1, Dp(2)), bh, Dp(1),
                                  ToC(p.barFg[colorIdx]), b.done ? 110 : 245);
            }
        }
    }

    // ── 2) 글자 (모든 배경 위에) ────────────────────
    for (const auto& c : L.cells) {
        const int fadeA = c.inMonth ? 255 : 120;

        const int wd = dc::WeekdayOf(c.date);
        dc::Color numColor = ToC(p.text);
        if (wd == 0) numColor = ToC(p.sunday);
        else if (wd == 6) numColor = ToC(p.saturday);
        if (c.inMonth && dc::IsHoliday(c.date)) numColor = ToC(p.sunday);
        if (!c.inMonth) numColor = ToC(p.muted);
        if (c.isToday) numColor = ToC(p.accent);

        VRect numRc{c.rc.l + L.numLeft, c.rc.t + L.numTop, c.rc.l + L.numLeft + L.numSize,
                    c.rc.t + L.numTop + L.numSize};
        wchar_t num[8];
        swprintf(num, 8, L"%d", c.date.d);
        DrawTxtTnum(cv, num, numRc, numColor, g_fonts.daynum,
                    DT_CENTER | DT_VCENTER | DT_SINGLELINE, fadeA, true);

        // 공휴일·24절기 — 날짜 숫자 오른쪽(막대와 절대 겹치지 않는다)
        if (c.inMonth && !c.mark.empty()) {
            dc::Color mc = c.markIsHoliday ? ToC(p.sunday) : ToC(p.term);
            DrawTxt(cv, c.mark, c.markRc, mc, g_fonts.mark,
                    DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 225, true);
        }

        for (const auto& b : c.bars) {
            if (!b.first) continue;   // 이 주에서 이어지는 구간의 첫 조각에만
            const int colorIdx = b.colorIndex % vc::kPaletteCount;
            if (b.style == vc::BarPill) {
                // 종일(하루) — 박스 안 글자를 **수직 정중앙**에 (v1.0.19)
                VRect tr{b.run.l + Dp(6), b.rc.t, b.run.r - Dp(6), b.rc.b};
                DrawTxtInk(cv, b.label, tr, ToC(p.barFg[colorIdx]), g_fonts.bar,
                           DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS,
                           b.done ? 150 : 250, false);
                if (b.done) {
                    DrawStrike(cv, b.label, g_fonts.bar, tr,
                               DT_CENTER | DT_VCENTER | DT_SINGLELINE, ToC(p.barFg[colorIdx]),
                               220);
                }
            } else if (b.style == vc::BarSoft) {
                // 여러 날 종일 — 이어지는 박스. 글자는 상자의 세로 중앙
                VRect tr{b.run.l + Dp(6), b.rc.t, b.run.r - Dp(6), b.rc.b};
                DrawTxtInk(cv, b.label, tr, ToC(p.barFg[colorIdx]), g_fonts.bar,
                           DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS,
                           b.done ? 130 : 240, true);
                if (b.done) {
                    DrawStrike(cv, b.label, g_fonts.bar, tr,
                               DT_CENTER | DT_VCENTER | DT_SINGLELINE, ToC(p.barFg[colorIdx]),
                               210);
                }
            } else {
                // 시간 일정 — 앞 세로 막대 **뒤에** 글자(왼쪽 정렬)
                VRect tr{b.rc.l + Dp(8), b.rc.t, b.rc.r + Dp(4), b.rc.b};
                DrawTxtInk(cv, b.label, tr, ToC(p.barFg[colorIdx]), g_fonts.bar,
                           DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS,
                           b.done ? 120 : 245, true);
                if (b.done) {
                    DrawStrike(cv, b.label, g_fonts.bar, tr,
                               DT_LEFT | DT_VCENTER | DT_SINGLELINE, ToC(p.barFg[colorIdx]), 205);
                }
            }
        }

        if (c.hiddenCount > 0 && c.moreY >= 0) {
            wchar_t more[16];
            swprintf(more, 16, L"+%d", c.hiddenCount);
            VRect mr{c.rc.l + Dp(4), c.moreY, c.rc.r - Dp(5), c.moreY + Dp(11)};
            DrawTxtTnum(cv, more, mr, ToC(p.muted), g_fonts.mark,
                        DT_RIGHT | DT_VCENTER | DT_SINGLELINE, 190, true);
        }
    }
}

// ── 하단 목록 ────────────────────────────────────────
void DrawFooter(dc::Canvas& cv, const vc::Frame& L) {
    if (!L.listShown) return;   // v1.0.20 — 일정 목록을 숨긴 배치에서는 그리지 않는다
    const vc::Palette& p = g_pal;

    // 아래 줄에 있을 때만 위쪽 가로 구분선 — 기둥(왼쪽/오른쪽)에 있으면 스플리터 선이 대신한다.
    if (L.layoutZone[vc::kPanelList] == vc::ZoneBottom) {
        cv.HLine(L.footer.l, L.footer.t - Dp(5), L.footer.w(), ToC(p.divider), p.dark ? 24 : 20);
    }

    VRect headRc{L.footer.l + Dp(2), L.footerTitle.t, L.addBtn.l - Dp(8), L.footerTitle.b};
    DrawTxtTnum(cv, L.headline, headRc, ToC(p.text), g_fonts.list,
                DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 255, true);

    // ＋ 일정 — 기둥이 좁으면 `+` 만(글자가 뭉개지지 않게)
    cv.FillRoundRectC(L.addBtn.l, L.addBtn.t, L.addBtn.w(), L.addBtn.h(),
                      std::min(Dp(11), L.addBtn.h() / 2), ToC(p.addBtn), 250);
    DrawTxt(cv, L.addBtn.w() < Dp(56) ? L"+" : L"+ 일정", L.addBtn, ToC(p.onAddBtn), g_fonts.btn,
            DT_CENTER | DT_VCENTER | DT_SINGLELINE, 255, false);

    if (g_app.dayEvents.empty()) {
        VRect er{L.list.l + Dp(2), L.list.t + Dp(6), L.list.r, L.list.t + Dp(32)};
        std::wstring msg;
        if (L.anniversaryList) {
            msg = L"앞으로 1년 안에 기념일이 없습니다 — '＋ 일정'에서 분류를 '기념일'로 넣어 보세요.";
        } else if (!L.filterLabel.empty() && L.hiddenByFilter > 0) {
            // v1.0.23 — 분류 때문에 숨은 일정이 있으면 **숨었다고** 적는다(데이터가 없는 것처럼 보이지 않게).
            msg = L"이 날은 '" + L.filterLabel + L"' 일정이 없습니다 · 다른 분류 " +
                  std::to_wstring(L.hiddenByFilter) + L"건은 숨겨져 있습니다(위 칩 '전체')";
        } else if (!L.filterLabel.empty()) {
            msg = L"이 날은 '" + L.filterLabel + L"' 일정이 없습니다 — 위 칩에서 '전체'를 눌러 보세요.";
        } else {
            msg = L"이 날은 일정이 없습니다 — 오른쪽 위 '＋ 일정'으로 넣을 수 있습니다.";
        }
        DrawTxt(cv, msg.c_str(), er, ToC(p.muted), g_fonts.small,
                DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 200, true);
        return;
    }

    for (const auto& r : L.rows) {
        // v1.0.32 — 검색에서 찾은 일정은 그 줄을 **잠깐 감싸 보여** 준다(그 날로 이동한 뒤).
        if (r.highlight) {
            cv.FillRoundRectC(r.rc.l + Dp(1), r.rc.t + Dp(1), r.rc.w() - Dp(2), r.rc.h() - Dp(2),
                              Dp(8), ToC(p.accentSoft), p.dark ? 70 : 46);
            cv.FillRoundRectC(r.rc.l + Dp(1), r.rc.t + Dp(6), Dp(2), r.rc.h() - Dp(12), Dp(1),
                              ToC(p.accent), 235);
        }
        VRect timeRc{r.dot.r + Dp(5), r.rc.t, r.rc.l + L.timeW, r.rc.b};
        // v1.0.43 — 완료 체크 상자: 할 일 체크와 같은 모양(완료=채움+체크, 미완료=테두리).
        if (!r.check.empty()) {
            if (r.done) {
                cv.FillRoundRectC(r.check.l, r.check.t, r.check.w(), r.check.h(), Dp(4),
                                  ToC(p.accent), 235);
                DrawTodoCheck(cv, r.check, ToC(p.onAddBtn), 255);
            } else {
                cv.StrokeRoundRectC(r.check.l, r.check.t, r.check.w(), r.check.h(), Dp(4),
                                    ToC(p.line), 150, std::max(1, Dp(1)));
            }
        }
        DrawTxtTnum(cv, r.time, timeRc, ToC(p.muted), g_fonts.small,
                    DT_LEFT | DT_VCENTER | DT_SINGLELINE, r.done ? 130 : 220, true);

        // 분류 표시(시간 일정은 세로 막대, 종일은 점)
        if (r.timed) {
            cv.FillRoundRectC(r.dot.l, r.dot.t + Dp(3), Dp(3), r.dot.h() - Dp(6), Dp(1),
                              ToC(p.barFg[r.colorIndex % vc::kPaletteCount]), r.done ? 110 : 245);
        } else {
            cv.FillCircleC(r.dot.cx() + Dp(1), r.dot.cy(), Dp(3), ToC(p.barFg[r.colorIndex % vc::kPaletteCount]),
                           r.done ? 110 : 245);
        }

        // 제목 — 완료면 취소선 + 흐림. 기둥이 좁으면 분류 이름 자리(listKindW=0)를 비켜 주지 않는다.
        const int kindRoom = L.listKindW > 0 ? L.listKindW + Dp(8) : Dp(8);
        VRect titleRc{r.rc.l + L.titleX, r.rc.t, r.del.l - kindRoom, r.rc.b};
        DrawTxt(cv, r.title, titleRc, ToC(p.text), g_fonts.list,
                DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, r.done ? 130 : 250, true);
        if (r.done) {
            DrawStrike(cv, r.title, g_fonts.list, titleRc,
                       DT_LEFT | DT_VCENTER | DT_SINGLELINE, ToC(p.muted), 195);
        }

        // 분류 이름 — 자리가 있을 때만(좁은 기둥에서는 제목을 넓게 쓴다)
        if (L.listKindW > 0) {
            VRect kindRc{r.del.l - L.listKindW - Dp(6), r.rc.t, r.del.l - Dp(6), r.rc.b};
            DrawTxt(cv, r.kind, kindRc, ToC(p.muted), g_fonts.small,
                    DT_RIGHT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 185, true);
        }

        // × 삭제
        DrawTxt(cv, L"×", r.del, ToC(p.muted), g_fonts.icon,
                DT_CENTER | DT_VCENTER | DT_SINGLELINE, 165, true);
    }

    // 스크롤 표시 — 목록이 길 때만
    if (L.listTotal > L.listVisible) {
        int trackH = L.list.h();
        int barH = std::max(Dp(16), trackH * L.listVisible / L.listTotal);
        int y = L.list.t + (trackH - barH) * L.listScroll /
                                std::max(1, L.listTotal - L.listVisible);
        cv.FillRoundRectC(L.list.r - Dp(2), y, Dp(3), barH, Dp(2), ToC(p.muted), 80);
    }
}

// ── v1.0.19: 마우스 클릭 통과 안내 줄 ─────────────────
//   클릭 통과 중에는 마우스로 아무것도 누를 수 없다 → 카드 맨 아래에 **실제 단축키**만
//   은은하게 적어 둔다(문구는 vc::HintText — window.cpp 가 등록하는 키와 같다).
void DrawHint(dc::Canvas& cv, const vc::Frame& L) {
    if (!L.hintShown || L.hintText.empty()) return;
    const vc::Palette& p = g_pal;
    cv.HLine(L.hintRc.l, L.hintRc.t, L.hintRc.w(), ToC(p.divider), p.dark ? 24 : 18);
    DrawTxt(cv, L.hintText, L.hintRc, ToC(p.muted), g_fonts.small,
            DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 175, true);
}

// ── v1.0.42: 메모 머리의 수정 시각 — 이 PC 시각 `오늘 14:03` · `어제 14:03` · `12.28 14:03` ──
std::wstring MemoStampLabel(const std::string& isoUtc) {
    const long long ms = dc::IsoStampToMillis(isoUtc);
    if (ms <= 0) return std::wstring();
    ULARGE_INTEGER u;
    u.QuadPart = static_cast<ULONGLONG>(ms + 11644473600000LL) * 10000ULL;
    FILETIME ft;
    ft.dwLowDateTime = u.LowPart;
    ft.dwHighDateTime = u.HighPart;
    FILETIME lft;
    SYSTEMTIME st{};
    if (!FileTimeToLocalFileTime(&ft, &lft) || !FileTimeToSystemTime(&lft, &st)) return std::wstring();
    SYSTEMTIME nows;
    GetLocalTime(&nows);
    const int days = dc::DaysBetween(dc::Date{st.wYear, st.wMonth, st.wDay},
                                     dc::Date{nows.wYear, nows.wMonth, nows.wDay});
    wchar_t hm[16];
    swprintf(hm, 16, L"%02d:%02d", st.wHour, st.wMinute);
    if (days <= 0) return hm;
    wchar_t md[32];
    if (days == 1) swprintf(md, 32, L"어제 %s", hm);
    else swprintf(md, 32, L"%d.%02d", st.wMonth, st.wDay);
    return md;
}

// 메모 머리의 작은 단추들 — ＋ / 🗑 / 🔍
void DrawMemoButtons(dc::Canvas& cv, const vc::Frame& L) {
    const vc::Palette& p = g_pal;
    cv.FillRoundRectC(L.memoAdd.l, L.memoAdd.t, L.memoAdd.w(), L.memoAdd.h(),
                      std::min(Dp(9), L.memoAdd.h() / 2), ToC(p.addBtn), 250);
    DrawTxt(cv, L.memoAdd.w() < Dp(52) ? L"+" : L"+ 메모", L.memoAdd, ToC(p.onAddBtn),
            g_fonts.small, DT_CENTER | DT_VCENTER | DT_SINGLELINE, 255, false);

    // 🗑 보관함
    {
        const VRect& r = L.memoTrash;
        const int cx = r.cx();
        const int top = r.t + Dp(7);
        const int bw = Dp(12), bh = Dp(13);
        const int bx = cx - bw / 2;
        const int th = std::max(1, Dp(1));
        cv.StrokeRoundRectC(bx, top + Dp(3), bw, bh, Dp(2), ToC(p.muted), 190, th);
        cv.FillRectC(bx - Dp(2), top + Dp(1), bw + Dp(4), std::max(1, Dp(2)), ToC(p.muted), 200);
        cv.FillRectC(cx - Dp(3), top - Dp(2), Dp(6), std::max(1, Dp(2)), ToC(p.muted), 200);
        cv.VLine(cx - Dp(2), top + Dp(6), bh - Dp(5), ToC(p.muted), 140);
        cv.VLine(cx + Dp(2), top + Dp(6), bh - Dp(5), ToC(p.muted), 140);
        if (dc::MemoTrashCount(g_app.doc) > 0) {
            cv.FillCircleC(r.r - Dp(3), r.t + Dp(5), Dp(2), ToC(p.accent), 235);
        }
    }
    // 🔍 검색 — 돋보기 도형
    {
        const VRect& r = L.memoSearch;
        const int cx = r.cx() - Dp(1);
        const int cy = r.cy() - Dp(1);
        const int th = std::max(1, Dp(1));
        cv.StrokeCircleC(cx, cy, Dp(5), th, ToC(p.muted), 200);
        cv.VLine(cx + Dp(4), cy + Dp(4), Dp(5), ToC(p.muted), 200);
    }
}

// 메모 목록 내용(제목·머리 단추·줄들) — 탭이면 공유 패널 상자, 별도 칸이면 memoBox 위에 그린다.
void DrawMemoContent(dc::Canvas& cv, const vc::Frame& L) {
    const vc::Palette& p = g_pal;
    // 머리 — 탭이 아니면 "메모", 탭이면 지금 고른 `메모` 탭 표시는 DrawPanelTabs 가 그린다.
    if (!L.sideTabs) {
        DrawTxt(cv, L"메모", L.memoTitleRc, ToC(p.text), g_fonts.list,
                DT_LEFT | DT_VCENTER | DT_SINGLELINE, 255, true);
        const int titleW = cv.MeasureText(L"메모", g_fonts.list);
        VRect cnt{L.memoTitleRc.l + titleW + Dp(6), L.memoTitleRc.t,
                  std::min(L.memoTitleRc.r, L.memoTitleRc.l + titleW + Dp(64)), L.memoTitleRc.b};
        DrawTxtTnum(cv, L.memoCountText, cnt, ToC(p.muted), g_fonts.chipN,
                    DT_LEFT | DT_VCENTER | DT_SINGLELINE, 230, true);
    } else {
        DrawTxtTnum(cv, L.memoCountText, L.memoTitleRc, ToC(p.muted), g_fonts.chipN,
                    DT_LEFT | DT_VCENTER | DT_SINGLELINE, 230, true);
    }
    DrawMemoButtons(cv, L);

    if (L.memoRows.empty()) {
        VRect er{L.memoList.l + Dp(8), L.memoList.t + Dp(10), L.memoList.r - Dp(6),
                 L.memoList.t + Dp(34)};
        DrawTxt(cv, L"메모가 없습니다 — 위 '＋ 메모'로 추가", er, ToC(p.muted), g_fonts.small,
                DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 195, true);
        return;
    }
    for (const auto& r : L.memoRows) {
        cv.HLine(r.rc.l + Dp(2), r.rc.b - 1, r.rc.w() - Dp(4), ToC(p.divider),
                 p.dark ? 20 : 16);
        if (r.pinned) {
            // 압정 — 머리(동그라미) + 바늘
            const int cx = r.pin.l + Dp(7);
            cv.FillCircleC(cx, r.pin.t + Dp(5), Dp(3), ToC(p.accent), 230);
            cv.VLine(cx, r.pin.t + Dp(8), Dp(6), ToC(p.accent), 220);
        }
        DrawTxt(cv, r.titleText, r.title, ToC(p.text), g_fonts.list,
                DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 250, true);
        if (!r.previewText.empty()) {
            DrawTxt(cv, r.previewText, r.preview, ToC(p.muted), g_fonts.chipN,
                    DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 205, true);
        }
        const std::wstring stamp = MemoStampLabel(r.stampIso);
        if (!stamp.empty()) {
            DrawTxtTnum(cv, stamp, r.stamp, ToC(p.muted), g_fonts.chipN,
                        DT_RIGHT | DT_VCENTER | DT_SINGLELINE, 185, true);
        }
    }
    if (L.memoTotal > L.memoVisible) {
        const int trackH = L.memoList.h();
        const int barH = std::max(Dp(16), trackH * L.memoVisible / L.memoTotal);
        const int y = L.memoList.t + (trackH - barH) * L.memoScroll /
                                          std::max(1, L.memoTotal - L.memoVisible);
        cv.FillRoundRectC(L.memoList.r - Dp(3), y, Dp(3), barH, Dp(2), ToC(p.muted), 80);
    }
}

// 패널 머리의 `할 일 | 메모` 탭
void DrawPanelTabs(dc::Canvas& cv, const vc::Frame& L) {
    if (!L.sideTabs) return;
    const vc::Palette& p = g_pal;
    auto tab = [&](const VRect& rc, const wchar_t* text, bool on) {
        const int rad = Dp(9);
        if (on) {
            cv.FillRoundRectC(rc.l, rc.t, rc.w(), rc.h(), rad, ToC(p.accentSoft),
                              p.dark ? 72 : 44);
        }
        DrawTxt(cv, text, rc, on ? ToC(p.accent) : ToC(p.muted), g_fonts.small,
                DT_CENTER | DT_VCENTER | DT_SINGLELINE, on ? 250 : 190, true);
    };
    tab(L.panelTabTodoRc, L"할 일", !L.panelTabMemo);
    tab(L.panelTabMemoRc, L"메모", L.panelTabMemo);
}

void DrawPanelPlate(dc::Canvas& cv, const VRect& box) {
    const vc::Palette& p = g_pal;
    const int a8 = g_app.st.opacity * 255 / 100;
    cv.FillRoundRectC(box.l, box.t, box.w(), box.h(), Dp(14), ToC(p.panel), a8 * 86 / 100);
    if (a8 > 0) {
        cv.StrokeRoundRectC(box.l, box.t, box.w(), box.h(), Dp(14), ToC(p.line),
                            std::max(10, a8 / 6), std::max(1, Dp(1)));
    }
}

// ── 오른쪽 `할 일` / `메모` 패널 (v1.0.16 → v1.0.42) ──────────
//   문서의 todos·todoCategories(또는 memos·memoTrash) 만 읽어 그린다.
void DrawTodoPanel(dc::Canvas& cv, const vc::Frame& L) {
    const vc::Palette& p = g_pal;

    if (L.todoShown) {
        DrawPanelPlate(cv, L.panel);
        DrawPanelTabs(cv, L);
        if (L.panelTabMemo) {
            DrawMemoContent(cv, L);
        } else {
            // 머리 — "할 일" + 남은 수 + [＋ 할 일] (탭이 있으면 제목 대신 탭이 있다)
            if (L.sideTabs) {
                VRect cnt{L.panelTabMemoRc.r + Dp(6), L.panelHead.t,
                          std::max(L.panelTabMemoRc.r + Dp(6), L.panelTitle.r), L.panelHead.b};
                DrawTxtTnum(cv, L.todoCount, cnt, ToC(p.muted), g_fonts.chipN,
                            DT_LEFT | DT_VCENTER | DT_SINGLELINE, 230, true);
            } else {
                DrawTxt(cv, L.todoTitle, L.panelTitle, ToC(p.text), g_fonts.list,
                        DT_LEFT | DT_VCENTER | DT_SINGLELINE, 255, true);
                const int titleW = cv.MeasureText(L.todoTitle, g_fonts.list);
                VRect cnt{L.panelTitle.l + titleW + Dp(6), L.panelTitle.t, L.panelTitle.r,
                          L.panelTitle.b};
                DrawTxtTnum(cv, L.todoCount, cnt, ToC(p.muted), g_fonts.chipN,
                            DT_LEFT | DT_VCENTER | DT_SINGLELINE, 230, true);
            }
            cv.FillRoundRectC(L.panelAdd.l, L.panelAdd.t, L.panelAdd.w(), L.panelAdd.h(),
                              std::min(Dp(9), L.panelAdd.h() / 2), ToC(p.addBtn), 250);
            DrawTxt(cv, L.panelAdd.w() < Dp(52) ? L"+" : L"+ 할 일", L.panelAdd, ToC(p.onAddBtn),
                    g_fonts.small, DT_CENTER | DT_VCENTER | DT_SINGLELINE, 255, false);

            // 🗑 보관함 — 글꼴에 이모지가 없어도 같은 모양이 나오게 도형으로 그린다.
            {
                const VRect& r = L.panelTrash;
                const int cx = r.cx();
                const int top = r.t + Dp(7);
                const int bw = Dp(12), bh = Dp(13);
                const int bx = cx - bw / 2;
                const int th = std::max(1, Dp(1));
                cv.StrokeRoundRectC(bx, top + Dp(3), bw, bh, Dp(2), ToC(p.muted), 190, th);
                cv.FillRectC(bx - Dp(2), top + Dp(1), bw + Dp(4), std::max(1, Dp(2)), ToC(p.muted), 200);
                cv.FillRectC(cx - Dp(3), top - Dp(2), Dp(6), std::max(1, Dp(2)), ToC(p.muted), 200);
                cv.VLine(cx - Dp(2), top + Dp(6), bh - Dp(5), ToC(p.muted), 140);
                cv.VLine(cx + Dp(2), top + Dp(6), bh - Dp(5), ToC(p.muted), 140);
                if (dc::TodoTrashCount(g_app.doc) > 0) {
                    cv.FillCircleC(r.r - Dp(3), r.t + Dp(5), Dp(2), ToC(p.accent), 235);
                }
            }

            // 분류 칩 — 이벤트 칩과 같은 규칙(색은 todoCategories.color)
            for (const auto& c : L.todoChips) {
                const int rad = c.rc.h() / 2;
                if (c.on) {
                    if (c.isAll) {
                        cv.FillRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad, ToC(p.accentSoft),
                                          p.dark ? 64 : 38);
                    } else {
                        cv.FillRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad,
                                          ToC(p.barSoft[c.colorIndex % vc::kPaletteCount]), p.dark ? 150 : 120);
                        cv.FillRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad,
                                          ToC(p.bar[c.colorIndex % vc::kPaletteCount]), p.dark ? 46 : 34);
                    }
                } else {
                    cv.StrokeRoundRectC(c.rc.l, c.rc.t, c.rc.w(), c.rc.h(), rad, ToC(p.line),
                                        p.dark ? 90 : 70, std::max(1, Dp(1)));
                }
                const dc::Color nameColor =
                    c.on ? (c.isAll ? ToC(p.accent) : ToC(p.barFg[c.colorIndex % vc::kPaletteCount])) : ToC(p.muted);
                int x = c.rc.l + Dp(8);
                if (!c.isAll) {
                    cv.FillCircleC(x + Dp(2), c.rc.cy(), Dp(2),
                                   c.on ? ToC(p.bar[c.colorIndex % vc::kPaletteCount]) : ToC(p.barFg[c.colorIndex % vc::kPaletteCount]),
                                   c.on ? 255 : 190);
                    x += Dp(8);
                }
                wchar_t nb[16];
                swprintf(nb, 16, L"%d", c.count);
                const int countW = MeasureTnum(cv, nb, g_fonts.chipN);
                VRect nameRc{x, c.rc.t, c.rc.r - Dp(8) - countW - Dp(4), c.rc.b};
                if (nameRc.r <= nameRc.l) nameRc.r = nameRc.l + Dp(4);
                DrawTxt(cv, c.name, nameRc, nameColor, g_fonts.chipN,
                        DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 240, false);
                VRect nRc{c.rc.r - Dp(8) - countW, c.rc.t, c.rc.r - Dp(8), c.rc.b};
                DrawTxtTnum(cv, nb, nRc, c.on ? nameColor : ToC(p.muted), g_fonts.chipN,
                            DT_LEFT | DT_VCENTER | DT_SINGLELINE, c.on ? 230 : 185, false);
            }
            if (L.todoChipsHidden > 0) {
                const bool firstRow = L.todoChips.empty() || L.todoChips.back().row == 0;
                const int lim = (firstRow && !L.panelChipsManage.empty()) ? (L.panelChipsManage.l - Dp(2))
                                                                         : L.panelChips.r;
                VRect last = L.todoChips.empty()
                                 ? VRect{L.panelChips.l, L.panelChips.t, L.panelChips.l + Dp(18),
                                         L.panelChips.t + Dp(24)}
                                 : VRect{L.todoChips.back().rc.r + Dp(4), L.todoChips.back().rc.t,
                                         std::min(L.panelChips.r, L.todoChips.back().rc.r + Dp(20)),
                                         L.todoChips.back().rc.b};
                if (last.r > lim) last.r = lim;
                if (last.r > last.l) {
                    DrawTxt(cv, L"…", last, ToC(p.muted), g_fonts.chipN,
                            DT_CENTER | DT_VCENTER | DT_SINGLELINE, 185, false);
                }
            }
            DrawChipManage(cv, L.panelChipsManage);

            if (L.todoRows.empty()) {
                VRect er{L.panelList.l + Dp(8), L.panelList.t + Dp(10), L.panelList.r - Dp(6),
                         L.panelList.t + Dp(34)};
                const wchar_t* msg = (L.todoFilter == "all")
                                         ? L"할 일이 없습니다 — 위 '＋ 할 일'로 추가"
                                         : L"이 분류에 남은 할 일이 없습니다";
                DrawTxt(cv, msg, er, ToC(p.muted), g_fonts.small,
                        DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 195, true);
            } else {
                for (const auto& r : L.todoRows) {
                    cv.HLine(r.rc.l + Dp(2), r.rc.b - 1, r.rc.w() - Dp(4), ToC(p.divider),
                             p.dark ? 20 : 16);
                    if (r.done) {
                        cv.FillRoundRectC(r.box.l, r.box.t, r.box.w(), r.box.h(), Dp(4), ToC(p.accent), 235);
                        DrawTodoCheck(cv, r.box, ToC(p.onAddBtn), 255);
                    } else {
                        cv.StrokeRoundRectC(r.box.l, r.box.t, r.box.w(), r.box.h(), Dp(4), ToC(p.line),
                                            r.pinned ? 200 : 150, std::max(1, Dp(1)));
                    }
                    DrawTxt(cv, r.text, r.title, ToC(p.text), g_fonts.list,
                            DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, r.done ? 120 : 250, true);
                    if (r.done) {
                        DrawStrike(cv, r.text, g_fonts.list, r.title,
                                   DT_LEFT | DT_VCENTER | DT_SINGLELINE, ToC(p.muted), 195);
                    }
                    cv.FillCircleC(r.meta.l + Dp(2), r.meta.cy(), Dp(2),
                                   ToC(p.barFg[r.colorIndex % vc::kPaletteCount]), r.done ? 100 : 205);
                    VRect metaRc{r.meta.l + Dp(8), r.meta.t, r.meta.r, r.meta.b};
                    DrawTxt(cv, r.metaText, metaRc, r.overdue ? ToC(p.sunday) : ToC(p.muted), g_fonts.chipN,
                            DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, r.done ? 110 : 200, true);
                    DrawStar(cv, r.star, r.pinned ? ToC(p.accent) : ToC(p.muted), r.pinned ? 245 : 120,
                             r.pinned);
                    DrawTxt(cv, L"×", r.del, ToC(p.muted), g_fonts.icon,
                            DT_CENTER | DT_VCENTER | DT_SINGLELINE, 150, true);
                }
                if (L.todoTotal > L.todoVisible) {
                    const int trackH = L.panelList.h();
                    const int barH = std::max(Dp(16), trackH * L.todoVisible / L.todoTotal);
                    const int y = L.panelList.t + (trackH - barH) * L.todoScroll /
                                                      std::max(1, L.todoTotal - L.todoVisible);
                    cv.FillRoundRectC(L.panelList.r - Dp(3), y, Dp(3), barH, Dp(2), ToC(p.muted), 80);
                }
            }
        }
    }

    // v1.0.42 — 별도 칸의 메모 패널
    if (L.memoShown && L.memoSeparate) {
        DrawPanelPlate(cv, L.memoBox);
        DrawMemoContent(cv, L);
    }
}

// 창 가장자리(테두리) 띠의 알파를 최소 8로 보장한다 (v1.0.16).
//   레이어드 창은 아주 옅은 픽셀의 마우스를 뒤로 통과시키는 경우가 있다 — 특히 사용자가
//   투명도 0% 로 쓰는 바탕화면 고정에서는 창 전체가 알파 1 이다. 그때도 네 변·모서리를
//   잡을 수 있도록 띠만큼은 알파를 올려 둔다(눈에 보이지 않는 수준).
void EnsureEdgeHitAlpha(dc::Canvas& cv, int w, int h, int band) {
    unsigned char* px = cv.data();
    if (!px || w <= 0 || h <= 0 || band <= 0) return;
    if (band * 2 > w) band = w / 2;
    if (band * 2 > h) band = h / 2;
    const int stride = cv.stride();
    for (int y = 0; y < h; y++) {
        const bool nearTop = y < band;
        const bool nearBottom = y >= h - band;
        if (!nearTop && !nearBottom && y >= band && y < h - band) {
            // 세로 변만 손본다
            unsigned char* row = px + static_cast<size_t>(y) * stride;
            for (int x = 0; x < band; x++) {
                unsigned char* p = row + x * 4;
                if (p[3] < 8) {
                    p[3] = 8;
                    if (p[0] > p[3]) p[0] = p[3];
                    if (p[1] > p[3]) p[1] = p[3];
                    if (p[2] > p[3]) p[2] = p[3];
                }
                unsigned char* q = row + (w - 1 - x) * 4;
                if (q[3] < 8) {
                    q[3] = 8;
                    if (q[0] > q[3]) q[0] = q[3];
                    if (q[1] > q[3]) q[1] = q[3];
                    if (q[2] > q[3]) q[2] = q[3];
                }
            }
            continue;
        }
        unsigned char* row = px + static_cast<size_t>(y) * stride;
        for (int x = 0; x < w; x++) {
            unsigned char* p = row + x * 4;
            if (p[3] >= 8) continue;
            p[3] = 8;
            if (p[0] > p[3]) p[0] = p[3];
            if (p[1] > p[3]) p[1] = p[3];
            if (p[2] > p[3]) p[2] = p[3];
        }
    }
}

// ── v1.0.20: 경계(스플리터) ───────────────────────────
//   세 패널 사이의 경계선. 마우스로 끌어 너비를 바꾼다(IDC_SIZEWE / IDC_SIZENS).
//   평소에는 아주 옅게, 잡고 있으면(또는 그 위에 마우스가 있으면) 조금 진하게 + 손잡이 점.
void DrawSplitters(dc::Canvas& cv, const vc::Frame& L) {
    const vc::Palette& p = g_pal;
    if (!L.splitL.empty()) {
        const int x = L.splitL.cx();
        const bool hot = (g_app.splitEdge == 1) || (g_app.splitHover == 1);
        cv.VLine(x, L.splitL.t + Dp(2), L.splitL.h() - Dp(4), ToC(p.divider),
                 hot ? 150 : (p.dark ? 38 : 30));
        if (hot) {
            for (int i = -1; i <= 1; i++) {
                cv.FillCircleC(x, L.splitL.cy() + i * Dp(7), std::max(1, Dp(1)), ToC(p.muted), 210);
            }
        }
    }
    if (!L.splitR.empty()) {
        const int x = L.splitR.cx();
        const bool hot = (g_app.splitEdge == 2) || (g_app.splitHover == 2);
        cv.VLine(x, L.splitR.t + Dp(2), L.splitR.h() - Dp(4), ToC(p.divider),
                 hot ? 150 : (p.dark ? 38 : 30));
        if (hot) {
            for (int i = -1; i <= 1; i++) {
                cv.FillCircleC(x, L.splitR.cy() + i * Dp(7), std::max(1, Dp(1)), ToC(p.muted), 210);
            }
        }
    }
    if (!L.splitB.empty()) {
        const int y = L.splitB.cy();
        const bool hot = (g_app.splitEdge == 3) || (g_app.splitHover == 3);
        cv.HLine(L.splitB.l + Dp(2), y, L.splitB.w() - Dp(4), ToC(p.divider),
                 hot ? 150 : (p.dark ? 38 : 30));
        if (hot) {
            for (int i = -1; i <= 1; i++) {
                cv.FillCircleC(L.splitB.cx() + i * Dp(7), y, std::max(1, Dp(1)), ToC(p.muted), 210);
            }
        }
    }
}

// 경계 띠 위의 점인가 — 1 왼쪽 · 2 오른쪽 · 3 아래, 없으면 0.
int SplitAtPoint(int x, int y) {
    if (!g_frameValid) NativeLayout();
    auto inside = [&](const VRect& r) {
        return !r.empty() && x >= r.l && x < r.r && y >= r.t && y < r.b;
    };
    if (inside(g_frame.splitL)) return 1;
    if (inside(g_frame.splitR)) return 2;
    if (inside(g_frame.splitB)) return 3;
    return 0;
}

// ── 안내 토스트 (v1.0.31 — 자리는 view_core.h `ToastRect` 한 곳이 정한다) ──────
//   실기기(2026-12-11): 목록이 오른쪽 기둥일 때 토스트가 분류 칩 줄을 덮어 칩·＋ 를 가렸다.
//   지금은 **창 아래 끝 가운데**에 붙고, 칩 줄 아래로는 절대 올라가지 않는다.
void DrawToast(dc::Canvas& cv, const vc::Frame& L) {
    if (g_app.toast.empty()) return;
    const int h = Dp(30);
    const VRect rc = vc::ToastRect(L, h);
    if (rc.empty()) return;
    cv.FillRoundRectC(rc.l, rc.t, rc.w(), rc.h(), rc.h() / 2,
                      g_pal.dark ? dc::Rgb(24, 30, 44) : dc::Rgb(34, 42, 64), 232);
    VRect tr{rc.l + Dp(10), rc.t, rc.r - Dp(10), rc.b};
    DrawTxt(cv, g_app.toast, tr, dc::Rgb(255, 255, 255), g_fonts.small,
            DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS, 255, false);
}

// ── v1.0.19: 배치가 쓰는 **실제 글자 폭** 자 ─────────────
//
//   실기기에서 분류 칩 이름이 `전... 20건` 으로 잘렸다. 배치는 어림값(한글 1em·라틴 0.56em)으로
//   칩 폭을 정하는데, 그리는 쪽은 GDI 실측으로 말줄임을 넣기 때문에 1~3px 만 모자라도 잘린다.
//   → 앱에서는 **GDI 로 잰 값**을 배치에 넘긴다(MakeFont 와 같은 규칙의 글꼴을 높이별로 캐시).
//     미리보기 덤프(layout_dump)는 이 함수를 꽂지 않아 어림값을 쓴다 — 어림값은 라틴을 조금
//     넉넉히 보므로(안전한 쪽) 미리보기에서도 말줄임이 생기지 않는다.
int GdiMeasureAtPx(const wchar_t* text, int px) {
    if (!text || !*text || px <= 0) return 0;
    struct Cached {
        int px;
        int face;   // v1.0.26 — 글씨체마다 글자 폭이 다르다
        HFONT font;
    };
    static std::vector<Cached> cache;
    const int face = UiFace();
    HFONT font = nullptr;
    for (const auto& c : cache) {
        if (c.px == px && c.face == face) font = c.font;
    }
    if (!font) {
        LOGFONTW lf = {};
        lf.lfHeight = -std::max(8, px);
        lf.lfWeight = FW_NORMAL;
        lf.lfQuality = ANTIALIASED_QUALITY;
        lf.lfCharSet = DEFAULT_CHARSET;
        lf.lfPitchAndFamily = DEFAULT_PITCH | FF_DONTCARE;
        wcscpy(lf.lfFaceName, UiFaceName(false));   // v1.0.20 — 그리는 글꼴과 같은 자로 잰다
        font = CreateFontIndirectW(&lf);
        if (!font) {
            wcscpy(lf.lfFaceName, L"Malgun Gothic");
            font = CreateFontIndirectW(&lf);
        }
        if (!font) {
            wcscpy(lf.lfFaceName, L"Segoe UI");
            font = CreateFontIndirectW(&lf);
        }
        if (!font) return 0;
        if (cache.size() > 24) {   // 높이가 여러 가지(DPI·글자 크기)여도 이만큼이면 충분하다
            DeleteObject(cache.front().font);
            cache.erase(cache.begin());
        }
        cache.push_back(Cached{px, face, font});
    }
    static HDC memDc = nullptr;
    if (!memDc) {
        HDC screen = GetDC(nullptr);
        if (!screen) return 0;
        memDc = CreateCompatibleDC(screen);
        ReleaseDC(nullptr, screen);
    }
    if (!memDc) return 0;
    HGDIOBJ old = SelectObject(memDc, font);
    SIZE sz = {0, 0};
    GetTextExtentPoint32W(memDc, text, static_cast<int>(wcslen(text)), &sz);
    SelectObject(memDc, old);
    return sz.cx;
}

}  // namespace

bool SystemUsesDarkTheme() {
    HKEY key;
    if (RegOpenKeyExW(HKEY_CURRENT_USER,
                      L"Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", 0,
                      KEY_READ, &key) != ERROR_SUCCESS) {
        return true;
    }
    DWORD value = 1, size = sizeof(value), type = 0;
    bool dark = true;
    if (RegQueryValueExW(key, L"AppsUseLightTheme", nullptr, &type,
                         reinterpret_cast<LPBYTE>(&value), &size) == ERROR_SUCCESS) {
        dark = (value == 0);
    }
    RegCloseKey(key);
    return dark;
}

void NativeRefreshEvents() {
    g_frameValid = false;   // 다음 그리기에서 다시 계산
}

void NativeLayout() {
    RECT rc;
    GetClientRect(g_app.hwnd, &rc);
    EnsureLayout(rc.right - rc.left, rc.bottom - rc.top);
}

void NativeWheel(int delta) {
    RECT rc;
    GetClientRect(g_app.hwnd, &rc);
    EnsureLayout(rc.right - rc.left, rc.bottom - rc.top);
    POINT pt;
    GetCursorPos(&pt);
    ScreenToClient(g_app.hwnd, &pt);
    const int step = delta > 0 ? -1 : 1;
    // v1.0.42 — 메모 목록 위 — 메모를 스크롤한다
    if (g_frame.memoShown && pt.x >= g_frame.memoList.l && pt.x < g_frame.memoList.r &&
        pt.y >= g_frame.memoList.t && pt.y < g_frame.memoList.b) {
        const int maxScroll = std::max(0, g_frame.memoTotal - g_frame.memoVisible);
        const int before = g_app.memoScroll;
        g_app.memoScroll = std::min(std::max(0, g_app.memoScroll + step), maxScroll);
        if (g_app.memoScroll != before) {
            NativeRefreshEvents();
            WindowRepaint();
        }
        return;
    }
    // 할 일 패널 위 — 할 일 목록을 스크롤한다(v1.0.16 · v1.0.20 부터 자리와 무관)
    if (g_frame.todoShown && !g_frame.panelTabMemo &&
        pt.x >= g_frame.panelList.l && pt.x < g_frame.panelList.r &&
        pt.y >= g_frame.panelList.t && pt.y < g_frame.panelList.b) {
        const int maxScroll = std::max(0, g_frame.todoTotal - g_frame.todoVisible);
        const int before = g_app.todoScroll;
        g_app.todoScroll = std::min(std::max(0, g_app.todoScroll + step), maxScroll);
        if (g_app.todoScroll != before) {
            NativeRefreshEvents();
            WindowRepaint();
        }
        return;
    }
    const bool overList = g_frame.listShown && pt.x >= g_frame.list.l && pt.x < g_frame.list.r &&
                          pt.y >= g_frame.list.t && pt.y < g_frame.list.b;
    if (overList) {
        int maxScroll = std::max(0, g_frame.listTotal - g_frame.listVisible);
        int before = g_app.listScroll;
        g_app.listScroll = std::min(std::max(0, g_app.listScroll + step), maxScroll);
        if (g_app.listScroll != before) {
            NativeRefreshEvents();
            WindowRepaint();
        }
    } else if (g_frame.calShown && pt.x >= g_frame.grid.l && pt.x < g_frame.grid.r &&
               pt.y >= g_frame.grid.t && pt.y < g_frame.grid.b) {
        g_app.monthShift += step;
        g_app.listScroll = 0;
        // 달을 옮기면 그 달의 같은 날을 고른다 — 목록이 화면과 같이 움직인다
        dc::Date t = Today();
        int y = t.y, m = t.m + g_app.monthShift;
        while (m > 12) {
            m -= 12;
            y += 1;
        }
        while (m < 1) {
            m += 12;
            y -= 1;
        }
        int day = g_app.selected.valid() ? g_app.selected.d : 1;
        day = std::min(std::max(1, day), dc::DaysInMonth(y, m));
        g_app.selected = dc::Date{y, m, day};
        NativeRefreshEvents();
        WindowRepaint();
    }
}

bool NativeIsHeaderArea(int x, int y) {
    if (g_frame.w <= 0) NativeLayout();
    if (x < 0 || y < 0) return false;
    // 머리말·분류 칩 줄의 **빈 곳**만 창을 끄는 손잡이 — 버튼·칩은 각자 잡는다.
    if (y >= g_frame.header.t && y < g_frame.header.b) {
        for (const auto& h : g_app.hots) {
            if (h.action == NA_NONE) continue;
            if (x >= h.rc.left && x < h.rc.right && y >= h.rc.top && y < h.rc.bottom) return false;
        }
        return true;
    }
    return false;
}

void NativeDraw(dc::Canvas& cv, int width, int height) {
    SyncPalette();
    SyncFonts();
    EnsureLayout(width, height);
    const vc::Frame& L = g_frame;
    if (L.w != width || L.h != height) return;

    // ── 배경 카드: 알파 = 투명도 ──────────────────────
    int alpha = g_app.st.opacity;
    if (alpha < 0) alpha = 0;
    if (alpha > 100) alpha = 100;
    const int a8 = alpha * 255 / 100;

    // 둥근 모서리 밖은 알파 1(눈에 안 보이지만 마우스는 잡히게 — 레이어드 창 규칙)
    dc::EnforceMinAlpha(cv.data(), cv.width(), cv.height(), cv.stride(), 1);

    const int radius = Dp(16);
    for (int y = 0; y < L.h; y += 1) {
        double t = L.h > 1 ? static_cast<double>(y) / (L.h - 1) : 0.0;
        dc::Color c = dc::Mix(ToC(g_pal.bg1), ToC(g_pal.bg2), t);
        cv.FillRectC(radius, y, L.w - 2 * radius, 1, c, a8);
        for (int x = 0; x < radius && x < L.w; x++) {
            double covL = dc::RoundRectCoverage(x, y, 0, 0, L.w, L.h, radius);
            if (covL > 0) cv.FillRectC(x, y, 1, 1, c, static_cast<int>(a8 * covL));
        }
        for (int x = std::max(radius, L.w - radius); x < L.w; x++) {
            double covR = dc::RoundRectCoverage(x, y, 0, 0, L.w, L.h, radius);
            if (covR > 0) cv.FillRectC(x, y, 1, 1, c, static_cast<int>(a8 * covR));
        }
    }

    // 카드 테두리 — 배경이 투명해도 형태가 보이게
    if (a8 > 0) {
        int borderAlpha = g_pal.dark ? std::max(14, a8 / 4) : std::max(10, a8 / 5);
        cv.StrokeRoundRectC(0, 0, L.w, L.h, radius, ToC(g_pal.line), borderAlpha, 1);
    }

    DrawHeader(cv, L);
    DrawChips(cv, L);
    DrawSplitters(cv, L);
    DrawWeekRow(cv, L);
    DrawGrid(cv, L);
    DrawFooter(cv, L);
    DrawHint(cv, L);
    DrawTodoPanel(cv, L);
    DrawToast(cv, L);

    // 아래 테두리 손잡이 표시 — '여기를 끌면 커진다'를 알 수 있게 아주 옅게
    {
        const int cx = L.w / 2;
        const int cy = L.h - Dp(5);
        for (int i = -1; i <= 1; i++) {
            cv.FillCircleC(cx + i * Dp(6), cy, std::max(1, Dp(1)), ToC(g_pal.muted), 70);
        }
    }

    // 아주 옅은 픽셀로도 테두리를 잡을 수 있게 가장자리 알파를 보장한다(v1.0.16)
    EnsureEdgeHitAlpha(cv, L.w, L.h, Dp(8));
}

int NativeSplitAt(int x, int y) { return SplitAtPoint(x, y); }

// 지금 화면에 잡힌 기둥 너비(1 왼쪽 · 2 오른쪽) · 아래 줄 높이(3) — 끌기를 시작할 때의 값.
int NativeSplitWidth(int which) {
    if (!g_frameValid) NativeLayout();
    if (which == 1) return g_frame.leftColW;
    if (which == 2) return g_frame.rightColW;
    return g_frame.bottomRowH;
}

void NativeHitTest(int x, int y, int* action, std::string* id, int* param) {
    // v1.0.31 — 안내 토스트가 떠 있으면 **그 사각형이 먼저** 잡힌다(밑의 칩·막대가 눌리지 않게).
    //   누르면 NA_TOAST_DISMISS — 그 자리에서 닫는다.
    if (!g_app.toast.empty()) {
        if (!g_frameValid) NativeLayout();
        const VRect t = vc::ToastRect(g_frame, Dp(30));
        if (!t.empty() && x >= t.l && x < t.r && y >= t.t && y < t.b) {
            if (action) *action = NA_TOAST_DISMISS;
            if (id) id->clear();
            if (param) *param = 0;
            return;
        }
    }
    POINT pt{x, y};
    for (auto it = g_app.hots.rbegin(); it != g_app.hots.rend(); ++it) {
        if (PtInRect(&it->rc, pt)) {
            if (action) *action = it->action;
            if (id) *id = it->id;
            if (param) *param = it->param;
            return;
        }
    }
    if (action) *action = NA_NONE;
    if (id) id->clear();
    if (param) *param = 0;
}

namespace {

// 지금 보고 있는 달(오늘 + monthShift)
void ViewMonth(int* year, int* month) {
    dc::Date t = Today();
    int y = t.y;
    int m = t.m + g_app.monthShift;
    while (m > 12) {
        m -= 12;
        y += 1;
    }
    while (m < 1) {
        m += 12;
        y -= 1;
    }
    *year = y;
    *month = m;
}

// 달을 옮기면 그 달의 같은 날(없으면 말일)을 고른다 — 목록이 화면과 같이 움직인다.
void SelectInVisibleMonth(int keepDay) {
    int y = 0, m = 0;
    ViewMonth(&y, &m);
    int maxDay = dc::DaysInMonth(y, m);
    int day = keepDay;
    if (day < 1) day = 1;
    if (day > maxDay) day = maxDay;
    g_app.selected = dc::Date{y, m, day};
    g_app.listScroll = 0;
}

}  // namespace

// 동작 이름 — 로그에서 `동작 23` 보다 읽기 쉽다(v1.0.20: 창을 여는 동작 앞뒤로 남긴다).
const wchar_t* ActionName(int action) {
    switch (action) {
        case NA_SETTINGS: return L"설정 창";
        case NA_ADD: return L"일정 추가 창";
        case NA_EVENT: return L"일정 수정 창";
        case NA_SEARCH: return L"일정 검색 창";
        case NA_TODO_ADD: return L"할 일 추가 창";
        case NA_TODO_EDIT: return L"할 일 수정 창";
        case NA_TODO_TRASH: return L"할 일 보관함";
        case NA_MEMO_ADD: return L"메모 추가 창";
        case NA_MEMO_EDIT: return L"메모 보기·수정 창";
        case NA_MEMO_TRASH: return L"메모 보관함";
        case NA_MEMO_SEARCH: return L"메모 검색 창";
        case NA_CAT_MANAGE: return L"분류 관리(일정)";
        case NA_TODO_CAT_MANAGE: return L"분류 관리(할 일)";
        default: return L"";
    }
}

void NativeActivate(int action, const std::string& id, int param) {
    // 창을 여는 동작은 **열기 전에** 로그를 남긴다 — 그 창에서 프로그램이 죽으면
    // 실행 기록의 마지막 줄이 곧 단서가 된다(v1.0.20 · 실기기 강제 종료 조사).
    const wchar_t* actionName = ActionName(action);
    if (actionName[0]) LogLine(L"동작 시작: %s", actionName);
    // 할 일을 바꿨을 때 — 로컬 저장 · 변경 표시 · 바로 동기화(일정과 같은 흐름)
    auto todosChanged = [](const wchar_t* what) {
        StoreSaveDoc();
        g_app.todoDirty = true;
        g_app.docRevision += 1;
        SetStatus(what, 2200);
    };
    // v1.0.42 — 메모를 바꿨을 때(로컬 저장 · 변경 표시 · 바로 동기화)
    auto memosChanged = [](const wchar_t* what) {
        StoreSaveDoc();
        g_app.memoDirty = true;
        g_app.docRevision += 1;
        SetStatus(what, 2200);
    };
    switch (action) {
        case NA_PREV:
            g_app.monthShift -= 1;
            SelectInVisibleMonth(g_app.selected.valid() ? g_app.selected.d : 1);
            break;
        case NA_NEXT:
            g_app.monthShift += 1;
            SelectInVisibleMonth(g_app.selected.valid() ? g_app.selected.d : 1);
            break;
        case NA_TODAY: {
            dc::Date t = Today();
            g_app.monthShift = 0;
            g_app.selected = t;
            g_app.listScroll = 0;
            break;
        }
        case NA_DAY: {
            // v1.0.44 — 이전달/다음달 칸을 누르면 그 달로 넘어가 그 날을 고른다(연도 올림·내림 포함).
            const vc::DayClickResult r =
                vc::DayCellClick(Today(), g_app.monthShift, vc::DayCellParamToDate(param));
            if (r.valid) {
                g_app.monthShift = r.monthShift;
                g_app.selected = r.date;
                g_app.listScroll = 0;
                // 달이 넘어간 클릭이면 그 칸 자리를 기억한다 — 더블클릭 두 번째 누름을 그 날짜로 처리
                g_app.lastMonthSwitchClick = r.switchedMonth;
                if (r.switchedMonth) {
                    g_app.lastMonthSwitchDay = r.date;
                    g_app.lastMonthSwitchTick = GetTickCount();
                    g_app.lastMonthSwitchRc = RECT{0, 0, 0, 0};
                    for (const auto& c : g_frame.cells) {
                        if (c.date == r.date) {
                            g_app.lastMonthSwitchRc = RECT{c.rc.l, c.rc.t, c.rc.r, c.rc.b};
                            break;
                        }
                    }
                }
            }
            break;
        }
        case NA_FILTER: {
            // v1.0.27 — 칩을 **토글**한다: 2개·3개 이상 고르면 그 분류들의 일정을 함께 보여 준다.
            //   '전체' 칩은 모두(조합 비우기), 마지막 하나를 끄면 '전체'로 돌아간다.
            g_app.st.eventFilter = vc::FilterToggle(g_app.st.eventFilter, id);
            SettingsSave();
            LogLine(L"분류 칩: %s", Utf8ToWide(g_app.st.eventFilter).c_str());
            // v1.0.23 — 분류를 고르면 화면이 **그 분류만** 보여 준다는 것을 한 줄로 알린다.
            //   실기기(2026-12-08): '업무' 칩이 켜진 화면에서 개인 일정이 사라진 것을 보고
            //   "동기화가 안 됐다"고 판단했다. v1.0.27 — 여럿을 고르면 이름을 모두 적는다.
            if (!vc::FilterIsAll(g_app.st.eventFilter)) {
                std::vector<std::pair<std::string, std::wstring>> cats;
                for (const auto& c : dc::EventCatsAlive(g_app.doc)) {
                    cats.emplace_back(c.id, Utf8ToWide(c.name));
                }
                const std::string picked = vc::FilterNormalize(g_app.st.eventFilter, cats);
                std::wstring label = vc::FilterLabelOf(picked, cats);
                if (label.empty()) label = Utf8ToWide(g_app.st.eventFilter);
                const int n = static_cast<int>(vc::FilterKinds(picked).size());
                if (n > 1) {
                    SetStatus((L"'" + label + L"' " + std::to_wstring(n) +
                               L"개 분류를 함께 보는 중입니다 — 칩을 다시 누르면 꺼집니다")
                                  .c_str(),
                              3000);
                } else {
                    SetStatus((L"'" + label +
                               L"'만 보는 중입니다 — 다른 칩을 누르면 함께 볼 수 있고, '전체'는 모두 보입니다")
                                  .c_str(),
                              3000);
                }
            } else {
                SetStatus(L"모든 분류를 보는 중입니다", 1800);
            }
            break;
        }
        case NA_EVENT: {
            // v1.0.17 — 달력 막대·목록 줄을 누르면 그 날로 이동한 뒤 **수정 창**을 연다
            //   (일정수첩·일정관리와 같은 동작. v1.0.16 은 날짜만 골랐다).
            dc::Date day = g_app.selected;
            for (const auto& ev : g_frame.monthEvents) {
                if (ev.id != id) continue;
                day = dc::ParseIso(ev.startKey);
                break;
            }
            if (!day.valid()) {
                for (const auto& ev : g_app.dayEvents) {
                    if (ev.id != id) continue;
                    day = dc::ParseIso(ev.startKey);
                    break;
                }
            }
            if (!day.valid()) day = Today();
            g_app.selected = day;
            g_app.listScroll = 0;
            bool deleted = false;
            if (DialogEventEdit(g_app.hwnd, day, id, &deleted)) {
                NativeRefreshEvents();
                SyncStart(false);
            }
            break;
        }
        case NA_OPACITY: {
            static const int kSteps[] = {100, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0};
            const int n = static_cast<int>(sizeof(kSteps) / sizeof(kSteps[0]));
            int next = 100;
            for (int i = 0; i < n; i++) {
                if (kSteps[i] == g_app.st.opacity) {
                    next = kSteps[(i + 1) % n];
                    break;
                }
                if (kSteps[i] < g_app.st.opacity) {
                    next = kSteps[i];
                    break;
                }
            }
            g_app.st.opacity = next;
            SettingsSave();
            wchar_t note[64];
            swprintf(note, 64, L"배경 투명도 %d%%", next);
            SetStatus(note, 1600);
            LogLine(L"배경 투명도 %d%% (머리말 ◐)", next);
            break;
        }
        case NA_PIN: {
            g_app.st.mode = (g_app.st.mode == MODE_DESKTOP) ? MODE_TOP : MODE_DESKTOP;
            LogLine(L"창 배치 %s (머리말 압정)",
                    g_app.st.mode == MODE_DESKTOP ? L"바탕화면 고정" : L"항상 위");
            WindowApplyMode(true);
            TrayUpdateTip();
            break;
        }
        case NA_SETTINGS:
            DialogSettings(g_app.hwnd);
            break;
        case NA_ADD: {
            dc::Date day = g_app.selected.valid() ? g_app.selected : Today();
            if (DialogAddEvent(g_app.hwnd, day)) {
                NativeRefreshEvents();
                SyncStart(false);   // 폰·웹과 바로 맞춘다(＋ 일정 메뉴와 같은 흐름)
            }
            break;
        }
        case NA_DELETE: {
            // v1.0.45 — 반복 일정이면 이 회차만 / 전체 시리즈 / 취소 중 고른다. 단일 일정은 예전처럼 바로 삭제.
            std::string now = dc::NowIso();
            const dc::EventSeriesInfo info = dc::ResolveEventSeries(g_app.doc, id);
            std::string occDate = info.occurrenceDate;
            bool ok = false;
            bool occurrenceOnly = false;
            if (info.recurring) {
                for (const auto& ev : g_app.dayEvents) {
                    if (ev.id == id) {
                        occDate = ev.startKey;   // 지금 보고 있는 날의 그 회차 날짜
                        break;
                    }
                }
                const int scope = DialogDeleteRepeatChoice(g_app.hwnd, info.title, occDate);
                if (scope == 1) {
                    ok = dc::DeleteEventOccurrenceFromDoc(&g_app.doc, id, occDate, now);
                    occurrenceOnly = ok;
                } else if (scope == 2) {
                    ok = dc::DeleteEventSeriesFromDoc(&g_app.doc, id, now);
                }
            } else {
                ok = dc::DeleteEventFromDoc(&g_app.doc, id, now);
            }
            if (ok) {
                StoreSaveDoc();
                g_app.docDirty = true;
                g_app.docRevision += 1;
                g_app.localStamp = dc::EventsStamp(g_app.doc);
                SetStatus(occurrenceOnly ? L"이 회차만 삭제했습니다" : L"일정을 삭제했습니다", 2600);
                LogLine(occurrenceOnly ? L"일정 삭제(이 회차만): %s · %s" : L"일정 삭제: %s · %s",
                        Utf8ToWide(id).c_str(), Utf8ToWide(occDate).c_str());
                NativeRefreshEvents();
                SyncStart(false);
            }
            break;
        }
        case NA_EVENT_CHECK: {
            // v1.0.43 — 목록 체크 상자: 팝업 없이 완료↔미완료.
            //   일정 수정 창의 `완료` 체크와 같은 저장·동기화(로컬 저장 · docDirty · 스탬프 · 바로 올리기).
            const std::string now = dc::NowIso();
            bool done = false;
            if (dc::ToggleEventDoneInDoc(&g_app.doc, id, now, &done)) {
                EventChangeNote(id);   // 팝업 저장과 같이 이 PC 에서 고친 일정으로 남긴다
                StoreSaveDoc();
                g_app.docDirty = true;
                g_app.docRevision += 1;
                g_app.localStamp = dc::EventsStamp(g_app.doc);
                NativeRefreshEvents();
                SetStatus(done ? L"일정을 완료했습니다" : L"일정을 완료 취소했습니다", 2200);
                LogLine(L"일정 완료 토글(목록): %s · %s", Utf8ToWide(id).c_str(),
                        done ? L"완료" : L"미완료");
                SyncStart(false);
            }
            break;
        }
        case NA_SYNC:
            SyncStart(true);
            break;
        case NA_SEARCH: {
            // v1.0.32 — 머리말 🔍 (또는 Ctrl+Alt+F · Ctrl+F · 메뉴) → 일정 검색 창
            std::string foundId;
            dc::Date foundDate;
            if (DialogEventSearch(g_app.hwnd, &foundId, &foundDate) && foundDate.valid()) {
                const dc::Date today = Today();
                g_app.monthShift = vc::MonthShiftFor(today, foundDate);   // 그 달로 이동
                g_app.selected = foundDate;                              // 그 날을 고른다
                g_app.listScroll = 0;
                g_app.highlightId = foundId;                             // 목록에서 잠깐 강조
                g_app.highlightUntil = GetTickCount() + 6000;
                if (g_app.hwnd) {
                    SetTimer(g_app.hwnd, DC_TIMER_HIGHLIGHT, 6000, nullptr);
                }
                std::wstring note = std::to_wstring(foundDate.y) + L"년 " +
                                    std::to_wstring(foundDate.m) + L"월 " +
                                    std::to_wstring(foundDate.d) + L"일 (";
                note += vc::WeekdayKoShort(dc::WeekdayOf(foundDate));
                note += L") 로 이동했습니다";
                SetStatus(note.c_str(), 3000);
                LogLine(L"검색에서 이동: %s (%s)", note.c_str(), Utf8ToWide(foundId).c_str());
            }
            break;
        }
        case NA_TOAST_DISMISS:
            // v1.0.31 — 안내 줄을 누르면 그 자리에서 닫는다(타이머는 그대로 두어도 무해하다).
            g_app.toast.clear();
            g_app.toastUntil = 0;
            WindowRepaint();
            break;
        case NA_TODO_TOGGLE: {
            g_app.st.todoPanel = !g_app.st.todoPanel;
            // v1.0.20 — 저장된 자리가 '숨김'이면 켤 때 오른쪽으로 되돌린다(눌러도 안 보이면 안 된다).
            if (g_app.st.todoPanel && g_app.st.panelZone[vc::kPanelTodo] == vc::ZoneHidden) {
                g_app.st.panelZone[vc::kPanelTodo] = vc::ZoneRight;
                LogLine(L"할 일 패널 자리가 '숨김'이라 오른쪽으로 되돌렸습니다");
            }
            SettingsSave();
            if (g_app.st.todoPanel) {
                // 창이 좁으면 달력이 찌그러지거나 패널이 숨는다 — 보이는 만큼 넓혀 준다.
                WindowEnsureTodoPanelWidth();
            }
            SetStatus(g_app.st.todoPanel ? L"할 일 패널을 켰습니다" : L"할 일 패널을 껐습니다", 1800);
            LogLine(L"할 일 패널: %s", g_app.st.todoPanel ? L"켜짐" : L"꺼짐");
            break;
        }
        case NA_TODO_ADD:
            if (DialogTodoEdit(g_app.hwnd, std::string())) {
                NativeRefreshEvents();
                SyncStart(false);
            }
            break;
        case NA_TODO_EDIT:
            if (DialogTodoEdit(g_app.hwnd, id)) {
                NativeRefreshEvents();
                SyncStart(false);
            }
            break;
        case NA_TODO_CHECK:
            /* v1.0.35: 오늘은 PC 의 오늘 날짜(로컬) — 반복 할 일의 다음 회차를 이 날 기준으로 잡는다 */
            if (dc::ToggleTodoDone(&g_app.doc, id, dc::NowIso(), dc::FormatIso(Today()))) {
                todosChanged(L"할 일 완료 상태를 바꿈");
                LogLine(L"할 일 완료 토글: %s", Utf8ToWide(id).c_str());
                SyncStart(false);
            }
            break;
        case NA_TODO_STAR:
            if (dc::ToggleTodoPinned(&g_app.doc, id, dc::NowIso())) {
                todosChanged(L"중요 표시를 바꿈");
                SyncStart(false);
            }
            break;
        case NA_TODO_DELETE:
            if (dc::DeleteTodoFromDoc(&g_app.doc, id, dc::NowIso())) {
                todosChanged(L"할 일을 보관함으로 옮겼습니다");
                LogLine(L"할 일 삭제(보관함으로): %s", Utf8ToWide(id).c_str());
                SyncStart(false);
            }
            break;
        case NA_TODO_TRASH: {
            // v1.0.38 — 보관함(todoTrash): 복구 · 영구 삭제 · 전체 비우기
            const bool dirtyBefore = g_app.todoDirty;
            DialogTodoTrash(g_app.hwnd);
            NativeRefreshEvents();
            if (!dirtyBefore && g_app.todoDirty) {
                SetStatus(L"보관함을 정리했습니다", 2200);
                SyncStart(false);
            }
            LogLine(L"할 일 보관함 열고 닫음");
            break;
        }
        case NA_TODO_FILTER:
            g_app.todoFilter = (id.empty() ? "all" : id);
            g_app.todoScroll = 0;
            LogLine(L"할 일 분류: %s", Utf8ToWide(g_app.todoFilter).c_str());
            break;
        case NA_PANEL_TAB: {
            // v1.0.42 — 패널 머리 탭 전환 (할 일 ↔ 메모)
            g_app.panelTab = (param == 1) ? 1 : 0;
            if (g_app.panelTab == 1 && !g_app.st.showMemo) g_app.panelTab = 0;
            LogLine(L"패널 탭: %s", g_app.panelTab == 1 ? L"메모" : L"할 일");
            break;
        }
        case NA_MEMO_ADD:
            if (DialogMemoEdit(g_app.hwnd, std::string())) {
                NativeRefreshEvents();
                SyncStart(false);
            }
            break;
        case NA_MEMO_EDIT:
            if (DialogMemoEdit(g_app.hwnd, id)) {
                NativeRefreshEvents();
                SyncStart(false);
            }
            break;
        case NA_MEMO_TRASH: {
            // v1.0.42 — 메모 보관함(memoTrash): 복구 · 영구 삭제 · 전체 비우기
            const bool dirtyBefore = g_app.memoDirty;
            DialogMemoTrash(g_app.hwnd);
            NativeRefreshEvents();
            if (!dirtyBefore && g_app.memoDirty) {
                SetStatus(L"메모 보관함을 정리했습니다", 2200);
                SyncStart(false);
            }
            LogLine(L"메모 보관함 열고 닫음");
            break;
        }
        case NA_MEMO_SEARCH: {
            // v1.0.42 — 메모 검색(실시간) → 고른 메모를 보기·수정 창으로
            std::string found;
            if (DialogMemoSearch(g_app.hwnd, &found) && !found.empty()) {
                if (DialogMemoEdit(g_app.hwnd, found)) {
                    NativeRefreshEvents();
                    SyncStart(false);
                }
            }
            break;
        }
        case NA_CAT_MANAGE: {
            // v1.0.19 — 달력 분류 칩 줄 끝 ⚙ : 일정 분류(eventCategories) 관리
            const bool dirtyBefore = g_app.docDirty;
            DialogManageCategories(g_app.hwnd);
            NativeRefreshEvents();
            if (!dirtyBefore && g_app.docDirty) SyncStart(false);
            LogLine(L"분류 관리(일정) 열고 닫음");
            break;
        }
        case NA_TODO_CAT_MANAGE: {
            // v1.0.19 — 할 일 분류 칩 줄 끝 ⚙ : 할 일 분류(todoCategories) 관리
            const bool dirtyBefore = g_app.todoDirty;
            DialogManageTodoCategories(g_app.hwnd);
            NativeRefreshEvents();
            if (!dirtyBefore && g_app.todoDirty) SyncStart(false);
            LogLine(L"분류 관리(할 일) 열고 닫음");
            break;
        }
        default:
            return;
    }
    NativeRefreshEvents();   // 달·선택·일정이 바뀌었으면 배치를 다시 계산한다
    WindowRepaint();
}
