// 창 — 만들기·배치·입력·그리기 요청
//
//   그리기: 네이티브 캔버스(퍼픽셀 ARGB) → UpdateLayeredWindow(ULW_ALPHA)
//     · 창은 언제나 WS_EX_LAYERED 다. 여기에 SetLayeredWindowAttributes 를 절대 쓰지 않는다
//       (같은 창에서 두 방법을 섞으면 알파가 무시된다 — v1.0.10 의 24H2 고정 경로가 그랬다).
//     · WM_PAINT 에서는 아무것도 칠하지 않는다. 화면은 오직 UpdateLayeredWindow 로만 나간다.
//   입력: WM_NCHITTEST 로 머리말=끌기, 테두리=크기, 나머지=클릭.
//     · 알파가 0 인 픽셀은 Windows 가 클릭을 뒤로 통과시키므로, 캔버스 전체에 알파 1을 깔아 둔다.
#include "app.h"

#include <windowsx.h>
#include <dwmapi.h>

#include <algorithm>
#include <cstdio>
#include <string>

#include "view_core.h"
#include "startup_core.h"

AppState g_app;

namespace {

const wchar_t* kClassName = L"DesktopCalendarV133Wnd";
//   v1.0.25 — 자동 실행 등록은 startup.cpp 가 맡는다(판정 규칙은 startup_core.h).

const int kBorder = 8;
const int kHotkeyClickThrough = 1;
const int kHotkeyRescue = 2;
const int kHotkeyAdd = 3;   // v1.0.15 — 클릭 통과/바탕화면 고정에서도 일정 추가
const int kHotkeyTodo = 4;  // v1.0.16 — 어디서든 할 일 추가
const int kHotkeySearch = 5;  // v1.0.32 — 어디서든 일정 검색

enum MenuId {
    IDM_MODE_DESKTOP = 1001,
    IDM_MODE_TOP,
    IDM_MODE_NORMAL,
    IDM_OPACITY_BASE = 1100,   // 1100 + i (kOpacitySteps)
    IDM_CLICK_THROUGH = 1200,
    IDM_ADD_EVENT = 1300,
    IDM_SYNC_NOW,
    IDM_LOGIN,
    IDM_LOGOUT,
    IDM_SETTINGS,
    IDM_OPEN_EDGE,
    IDM_OPEN_LOG,
    IDM_OPEN_DATA,
    IDM_STARTUP,
    IDM_RESCUE,
    IDM_ABOUT,
    IDM_QUIT,
    IDM_ADD_TODO,       // v1.0.16
    IDM_TODO_PANEL,     // v1.0.16 — 할 일 패널 켜기/끄기
    IDM_LAYOUT_BASE = 1500,   // v1.0.20 — 배치 프리셋 (1500 + PresetLayout 번호)
    IDM_LAYOUT_SETTINGS,      // v1.0.20 — 설정 창의 '화면 배치'로
    IDM_SPLIT_RESET,          // v1.0.20 — 경계 너비를 기본값으로
    IDM_SEARCH,               // v1.0.32 — 일정 검색
};

const int kOpacitySteps[] = {100, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0};
const int kOpacityStepCount = static_cast<int>(sizeof(kOpacitySteps) / sizeof(kOpacitySteps[0]));

HMENU g_menu = nullptr;
bool g_repainting = false;
bool g_presentFailedLogged = false;
bool g_desktopHintShown = false;
// v1.0.25 — 부팅 자동 실행에서 바탕화면 붙이기를 다시 시도하는 횟수
const int kStartupPinRetries = 12;   // v1.0.26 — 부팅 직후 바탕화면 준비가 늦는 PC(3초 → 18초까지 재시도)

const wchar_t* ModeName(int mode) { return ModeLabel(mode); }

const wchar_t* EdgeName(vc::EdgeCode e) {
    switch (e) {
        case vc::EdgeLeft: return L"왼쪽";
        case vc::EdgeRight: return L"오른쪽";
        case vc::EdgeTop: return L"위";
        case vc::EdgeBottom: return L"아래";
        case vc::EdgeTopLeft: return L"왼쪽 위 모서리";
        case vc::EdgeTopRight: return L"오른쪽 위 모서리";
        case vc::EdgeBottomLeft: return L"왼쪽 아래 모서리";
        case vc::EdgeBottomRight: return L"오른쪽 아래 모서리";
        default: return L"없음";
    }
}

// ── 테두리 크기 조절·창 끌기를 **우리가 직접** 한다 ───────────────
//   v1.0.15 까지: WM_NCHITTEST 가 HTBOTTOM 을 돌려주고 시스템 크기 조절 루프를 기다렸다
//     → 아래 테두리만 안 됐다.
//   v1.0.16: 직접 SetWindowPos 로 옮겼지만 ① 테두리 판정을 **클라이언트 좌표 + 창 크기**로
//     섞어 썼고(오른쪽·아래 테두리는 클릭 좌표로 닿지 않았다) ② 머리말 끌기는 여전히
//     WM_NCLBUTTONDOWN(HTCAPTION) 시스템 루프에 맡겼다.
//   v1.0.18: ① 화면 좌표 + 창 사각형으로만 판정 ② 머리말 끌기도 직접 처리
//     ③ 새 사각형은 **시작 사각형 + 커서 이동량**으로만 계산(누적 오차 없음).
vc::WinRect VirtualScreenRect() {
    return vc::WinRectOf(GetSystemMetrics(SM_XVIRTUALSCREEN), GetSystemMetrics(SM_YVIRTUALSCREEN),
                         GetSystemMetrics(SM_XVIRTUALSCREEN) + GetSystemMetrics(SM_CXVIRTUALSCREEN),
                         GetSystemMetrics(SM_YVIRTUALSCREEN) + GetSystemMetrics(SM_CYVIRTUALSCREEN));
}

vc::WinRect WindowRectOf(HWND hwnd) {
    RECT rc{0, 0, 0, 0};
    GetWindowRect(hwnd, &rc);
    return vc::WinRectOf(rc.left, rc.top, rc.right, rc.bottom);
}

int MinWindowWidth() { return Dp(380); }
int MinWindowHeight() { return Dp(520); }

// ── v1.0.20: 패널 경계(스플리터) 끌기 ───────────────────
//   창 테두리 크기 조절과 같은 방식 — **시작 값 + 커서 이동량**으로만 계산한다.
//   (현재 값을 기준으로 더하면 그리는 도중 1px 오차가 쌓인다)
void BeginSplit(HWND hwnd, int which) {
    if (!hwnd || which < 1 || which > 3) return;
    NativeLayout();   // 지금 너비를 알아야 한다
    g_app.splitEdge = which;
    // 지금 화면에 잡혀 있는 너비 — 사용자가 아직 안 끌었으면(split=0) 자동값이 들어 있다.
    g_app.splitStartL = g_app.st.splitL > 0 ? Dp(g_app.st.splitL) : 0;
    g_app.splitStartR = g_app.st.splitR > 0 ? Dp(g_app.st.splitR) : 0;
    g_app.splitStartB = g_app.st.splitB > 0 ? Dp(g_app.st.splitB) : 0;
    if (which == 1 && g_app.splitStartL <= 0) g_app.splitStartL = NativeSplitWidth(1);
    if (which == 2 && g_app.splitStartR <= 0) g_app.splitStartR = NativeSplitWidth(2);
    if (which == 3 && g_app.splitStartB <= 0) g_app.splitStartB = NativeSplitWidth(3);
    GetCursorPos(&g_app.splitStartCursor);
    LogLine(L"경계 끌기 시작: %d (지금 %d px)", which,
            which == 1 ? g_app.splitStartL : (which == 2 ? g_app.splitStartR : g_app.splitStartB));
}

void ApplySplit(HWND hwnd) {
    if (!g_app.splitEdge) return;
    POINT pt;
    GetCursorPos(&pt);
    const int dpi = static_cast<int>(CurrentDpi());
    const int dx = static_cast<int>(pt.x - g_app.splitStartCursor.x);
    const int dy = static_cast<int>(pt.y - g_app.splitStartCursor.y);
    RECT rc;
    GetClientRect(hwnd, &rc);
    const int cw = static_cast<int>(rc.right - rc.left);
    const int chh = static_cast<int>(rc.bottom - rc.top);
    const int minW = vc::DockMinWidth(dpi);
    const int maxW = std::max(minW, cw * 55 / 100);
    const int minH = vc::DockMinHeight(dpi);
    const int maxH = std::max(minH, chh * 60 / 100);
    auto toIni = [dpi](int px) { return dpi > 0 ? px * 96 / dpi : px; };
    if (g_app.splitEdge == 1) {
        int w = g_app.splitStartL + dx;
        if (w < minW) w = minW;
        if (w > maxW) w = maxW;
        g_app.st.splitL = toIni(w);
    } else if (g_app.splitEdge == 2) {
        int w = g_app.splitStartR - dx;
        if (w < minW) w = minW;
        if (w > maxW) w = maxW;
        g_app.st.splitR = toIni(w);
    } else {
        int h = g_app.splitStartB - dy;
        if (h < minH) h = minH;
        if (h > maxH) h = maxH;
        g_app.st.splitB = toIni(h);
    }
    NativeRefreshEvents();
    WindowRepaint();
}

void EndSplit(HWND hwnd) {
    if (!g_app.splitEdge) return;
    const int which = g_app.splitEdge;
    g_app.splitEdge = 0;
    SettingsAdoptLiveGeometry();   // v1.0.33 — 사용자가 직접 잡은 변경입니다
    SettingsSave();
    LogLine(L"경계 너비 저장: %d → 왼쪽 %d · 오른쪽 %d · 아래 %d (96dpi 기준)", which, g_app.st.splitL,
            g_app.st.splitR, g_app.st.splitB);
    NativeRefreshEvents();
    WindowRepaint();
    (void)hwnd;
}

void BeginResize(HWND hwnd, vc::EdgeCode edge) {
    g_app.resizeEdge = static_cast<int>(edge);
    GetWindowRect(hwnd, &g_app.resizeStartRect);
    POINT pt;
    GetCursorPos(&pt);
    g_app.resizeStartCursor = pt;
    g_app.dragging = false;
    SetCapture(hwnd);
    LogLine(L"테두리 크기 조절 시작(직접): %s · 창 %dx%d", EdgeName(edge),
            static_cast<int>(g_app.resizeStartRect.right - g_app.resizeStartRect.left),
            static_cast<int>(g_app.resizeStartRect.bottom - g_app.resizeStartRect.top));
}

void ApplyResize(HWND hwnd) {
    if (!g_app.resizeEdge) return;
    POINT pt;
    GetCursorPos(&pt);
    const vc::WinRect start = vc::WinRectOf(g_app.resizeStartRect.left, g_app.resizeStartRect.top,
                                            g_app.resizeStartRect.right, g_app.resizeStartRect.bottom);
    const vc::WinRect next = vc::ResizeWindowRect(start,
                                                  static_cast<vc::EdgeCode>(g_app.resizeEdge),
                                                  pt.x - g_app.resizeStartCursor.x,
                                                  pt.y - g_app.resizeStartCursor.y,
                                                  MinWindowWidth(), MinWindowHeight(),
                                                  VirtualScreenRect());
    // 바뀐 것이 없으면 SetWindowPos 를 부르지 않는다(쓸데없는 WM_SIZE·다시 그리기 방지).
    if (next.l == start.l && next.t == start.t && next.r == start.r && next.b == start.b) {
        g_app.st.x = next.l;
        g_app.st.y = next.t;
        g_app.st.w = next.w();
        g_app.st.h = next.h();
        return;
    }
    SetWindowPos(hwnd, nullptr, next.l, next.t, next.w(), next.h(), SWP_NOZORDER | SWP_NOACTIVATE);
    g_app.st.x = next.l;
    g_app.st.y = next.t;
    g_app.st.w = next.w();
    g_app.st.h = next.h();
}

void EndResize(HWND hwnd) {
    if (!g_app.resizeEdge) return;
    g_app.resizeEdge = 0;
    if (GetCapture() == hwnd) ReleaseCapture();
    SettingsAdoptLiveGeometry();   // v1.0.33 — 사용자가 직접 크기를 바꾼 값은 지킨다
    SettingsSave();
    LogLine(L"창 크기: %dx%d @%d,%d", g_app.st.w, g_app.st.h, g_app.st.x, g_app.st.y);
}

// 머리말 빈 곳을 끌어 창을 옮긴다 — **시스템 이동 루프를 쓰지 않는다**.
//   v1.0.17 은 WM_NCLBUTTONDOWN(HTCAPTION) 으로 시스템에 맡겼는데, 테두리 있는 팝업에서
//   그 루프가 창 크기를 건드리는 경우가 있었다(클릭·끌기에서 창이 작아지던 것과 맞물린다).
void BeginDrag(HWND hwnd) {
    GetWindowRect(hwnd, &g_app.resizeStartRect);
    POINT pt;
    GetCursorPos(&pt);
    g_app.resizeStartCursor = pt;
    g_app.resizeEdge = 0;
    g_app.dragging = true;
    SetCapture(hwnd);
}

void ApplyDrag(HWND hwnd) {
    if (!g_app.dragging) return;
    POINT pt;
    GetCursorPos(&pt);
    const vc::WinRect start = vc::WinRectOf(g_app.resizeStartRect.left, g_app.resizeStartRect.top,
                                            g_app.resizeStartRect.right, g_app.resizeStartRect.bottom);
    const int x = start.l + (pt.x - g_app.resizeStartCursor.x);
    const int y = start.t + (pt.y - g_app.resizeStartCursor.y);
    SetWindowPos(hwnd, nullptr, x, y, 0, 0, SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE);
    g_app.st.x = x;
    g_app.st.y = y;
}

void EndDrag(HWND hwnd) {
    if (!g_app.dragging) return;
    g_app.dragging = false;
    if (GetCapture() == hwnd) ReleaseCapture();
    SettingsAdoptLiveGeometry();   // v1.0.33 — 사용자가 직접 옮긴 자리는 지킨다
    SettingsSave();
    // 움직였을 때만 남긴다(누르고 그냥 뗀 클릭까지 적으면 로그가 지저분해진다).
    if (g_app.st.x != g_app.resizeStartRect.left || g_app.st.y != g_app.resizeStartRect.top) {
        LogLine(L"창 위치: @%d,%d", g_app.st.x, g_app.st.y);
    }
}

void AppendItem(HMENU menu, UINT id, const wchar_t* text, bool checked, bool enabled = true) {
    UINT flags = MF_STRING;
    if (checked) flags |= MF_CHECKED;
    if (!enabled) flags |= MF_GRAYED;
    AppendMenuW(menu, flags, id, text);
}

bool CreateWindowInternal();
void ApplyTopmost();

// 지금 화면에 잡힌 기둥 너비·아래 줄 높이 — 끌기 시작값(자동값일 때).


}  // namespace

// v1.0.25 — startup.cpp 도 같은 알림을 쓴다(자동 실행 등록 실패를 조용히 넘기지 않는다).
void BalloonNotify(const wchar_t* title, const wchar_t* text) {
    if (!g_app.trayAdded) return;
    NOTIFYICONDATAW nid = {};
    nid.cbSize = sizeof(nid);
    nid.hWnd = g_app.hwnd;
    nid.uID = 1;
    nid.uFlags = NIF_INFO;
    wcsncpy(nid.szInfoTitle, title, 63);
    wcsncpy(nid.szInfo, text, 255);
    nid.dwInfoFlags = NIIF_INFO;
    Shell_NotifyIconW(NIM_MODIFY, &nid);
}

// ════════════════════════════════════════════════════════════
// 그리기
// ════════════════════════════════════════════════════════════
void WindowRepaint() {
    if (!g_app.hwnd || g_app.exiting) return;
    if (g_repainting) return;   // 그리는 도중 다시 부르면 한 번만
    g_repainting = true;

    RECT rc;
    GetClientRect(g_app.hwnd, &rc);
    int w = rc.right - rc.left;
    int h = rc.bottom - rc.top;
    if (w > 0 && h > 0) {
        g_app.canvas.Resize(w, h);
        g_app.canvas.Clear();
        NativeDraw(g_app.canvas, w, h);
        if (dc::PresentLayered(g_app.hwnd, g_app.canvas, w, h)) {
            g_app.painted = true;
            g_presentFailedLogged = false;
        } else if (!g_presentFailedLogged) {
            g_presentFailedLogged = true;
            LogLine(L"화면을 창에 올리지 못했습니다 — 레이어드 창 설정을 확인합니다");
            LONG_PTR ex = GetWindowLongPtrW(g_app.hwnd, GWL_EXSTYLE);
            if (!(ex & WS_EX_LAYERED)) {
                SetWindowLongPtrW(g_app.hwnd, GWL_EXSTYLE, ex | WS_EX_LAYERED);
                SetWindowPos(g_app.hwnd, nullptr, 0, 0, 0, 0,
                             SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
                LogLine(L"WS_EX_LAYERED 가 없어 다시 붙였습니다");
            }
            if (ex & WS_EX_NOREDIRECTIONBITMAP) {
                SetWindowLongPtrW(g_app.hwnd, GWL_EXSTYLE, ex & ~static_cast<LONG_PTR>(WS_EX_NOREDIRECTIONBITMAP));
                LogLine(L"WS_EX_NOREDIRECTIONBITMAP 을 뺐습니다(UpdateLayeredWindow 와 함께 쓸 수 없음)");
            }
            if (GetParent(g_app.hwnd)) {
                // 바탕화면에 붙은 자식 창에 그림을 올리지 못하는 PC 라면, 고정을 풀어
                // 최소한 보이게라도 한다(보이지 않는 달력보다 낫다).
                LogLine(L"바탕화면에 붙은 창에 그림을 올리지 못했습니다 — 고정을 풀고 '항상 위'로 되돌립니다");
                g_app.st.mode = MODE_TOP;
                SettingsSave();
                DesktopLayerUnpin(g_app.hwnd);
                g_app.pinnedDesktop = false;
                ApplyTopmost();
                BalloonNotify(L"바탕화면 고정을 풀었습니다",
                              L"이 PC 에서는 바탕화면에 붙인 창에 그림이 그려지지 않습니다.\n"
                              L"'항상 위' 창으로 되돌렸습니다 — 실행 기록에 원인이 남아 있습니다.");
                SetTimer(g_app.hwnd, DC_TIMER_FLASH, 60, nullptr);
            }
        }
        if (g_app.painted) {
            dc::AlphaStats a = dc::AnalyzeAlpha(g_app.canvas.data(), w, h, g_app.canvas.stride());
            static int loggedAlpha = -1;
            if (loggedAlpha != g_app.st.opacity) {
                loggedAlpha = g_app.st.opacity;
                LogLine(L"화면 그리기: 투명도 %d%% · 알파 최소 %d 최대 %d · 거의 투명한 픽셀 %d‰", 
                        g_app.st.opacity, a.minA, a.maxA, a.transparentPermille);
            }
        }
    }
    g_repainting = false;
}

void SetStatus(const wchar_t* text, int ms) {
    g_app.toast = text ? text : L"";
    g_app.toastUntil = GetTickCount() + static_cast<DWORD>(ms > 0 ? ms : 3000);
    if (g_app.hwnd) {
        KillTimer(g_app.hwnd, DC_TIMER_TOAST);
        SetTimer(g_app.hwnd, DC_TIMER_TOAST, static_cast<UINT>(ms > 0 ? ms : 3000), nullptr);
    }
    WindowRepaint();
}

void WindowApplyOpacity() {
    SettingsSave();
    WindowRepaint();
}

// 바탕화면 밝기 재기 (v1.0.14 — 실제 바탕화면만 잰다)
//   배경 투명도가 낮으면 카드가 사라져 **바탕화면 위에 글자만** 남는다.
//   그때 시스템 테마(라이트/다크)만 보고 색을 고르면, 라이트 테마 + 어두운 바탕화면에서
//   짙은 글씨가 바탕에 묻힌다.
//
//   v1.0.13 실기기(2026-12-05) 로그: `바탕화면 밝기: 평균 253/255 → 밝은 바탕` — 바탕은 검정이었다.
//   원인: `GetDC(nullptr)` 로 화면을 통째로 찍으면 **그 자리에 떠 있던 흰 탐색기·카톡 창**을 찍는다.
//   → 이제 `PaintDesktop()` 으로 **바탕화면 무늬만** DC 에 그려서 잰다(열린 창은 들어가지 않는다).
//     실패하면 Progman DC, 그것도 실패하면 **어두운 바탕으로 본다**(밝은 글씨가 기본).
void SampleDesktopLuminance() {
    if (!g_app.hwnd) return;
    RECT rc;
    GetWindowRect(g_app.hwnd, &rc);
    int w = rc.right - rc.left;
    int h = rc.bottom - rc.top;
    if (w <= 0 || h <= 0) return;
    HDC screen = GetDC(nullptr);
    if (!screen) return;
    HDC mem = CreateCompatibleDC(screen);
    if (!mem) {
        ReleaseDC(nullptr, screen);
        return;
    }
    BITMAPINFO bi = {};
    bi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bi.bmiHeader.biWidth = w;
    bi.bmiHeader.biHeight = -h;
    bi.bmiHeader.biPlanes = 1;
    bi.bmiHeader.biBitCount = 32;
    bi.bmiHeader.biCompression = BI_RGB;
    void* bits = nullptr;
    HBITMAP bmp = CreateDIBSection(mem, &bi, DIB_RGB_COLORS, &bits, nullptr, 0);
    if (!bmp || !bits) {
        DeleteDC(mem);
        ReleaseDC(nullptr, screen);
        return;
    }
    HGDIOBJ oldBmp = SelectObject(mem, bmp);

    const wchar_t* source = L"PaintDesktop";
    BOOL ok = FALSE;
    {
        // 바탕화면 무늬를 화면 좌표에 맞춰 그린다(창 위치만큼 원점을 옮긴다).
        POINT old = {0, 0};
        SetViewportOrgEx(mem, -rc.left, -rc.top, &old);
        ok = PaintDesktop(mem);
        SetViewportOrgEx(mem, old.x, old.y, nullptr);
    }
    if (!ok) {
        source = L"Progman DC";
        HWND progman = FindWindowW(L"Progman", nullptr);
        HDC pdc = progman ? GetDC(progman) : nullptr;
        if (pdc) {
            ok = BitBlt(mem, 0, 0, w, h, pdc, rc.left, rc.top, SRCCOPY);
            ReleaseDC(progman, pdc);
        }
    }
    long long sum = 0;
    long long count = 0;
    if (ok) {
        const unsigned char* px = static_cast<const unsigned char*>(bits);
        const int step = 6;
        for (int y = 0; y < h; y += step) {
            const unsigned char* row = px + static_cast<size_t>(y) * static_cast<size_t>(w) * 4;
            for (int x = 0; x < w; x += step) {
                const unsigned char* p = row + static_cast<size_t>(x) * 4;
                // 사람 눈에 맞춘 밝기(0.299R + 0.587G + 0.114B)
                sum += (p[2] * 299 + p[1] * 587 + p[0] * 114) / 1000;
                count++;
            }
        }
    }
    SelectObject(mem, oldBmp);
    DeleteObject(bmp);
    DeleteDC(mem);
    ReleaseDC(nullptr, screen);
    if (!ok || count == 0) {
        static bool logged = false;
        if (!logged) {
            logged = true;
            LogLine(L"바탕화면 무늬를 그리지 못했습니다(오류 %lu) — 어두운 바탕으로 보고 밝은 글씨를 씁니다",
                    static_cast<unsigned long>(GetLastError()));
        }
        return;
    }
    const int luma = static_cast<int>(sum / count);
    const bool dark = luma < 128;
    if (g_app.desktopLuma != luma || g_app.desktopDark != dark) {
        LogLine(L"바탕화면 밝기: 평균 %d/255 (%s 기준 · 열린 창 제외) → %s 바탕 · 투명도 낮을 때 %s 글씨",
                luma, source, dark ? L"어두운" : L"밝은", dark ? L"밝은" : L"짙은");
    }
    g_app.desktopLuma = luma;
    g_app.desktopDark = dark;
}

// v1.0.14 — 바탕화면에 붙인 창이 **정말 보이는지** 확인한다.
//   v1.0.13 실기기: "바탕화면 고정 완료(부모=Progman, 삽입=DefView)" 로그 뒤 달력이 사라졌다.
//   붙였다는 사실만으로는 화면에 보인다는 것을 알 수 없으므로, 창 안의 세 점에서
//   `WindowFromPoint` 로 그 자리의 맨 위 창을 찾아 우리 창(또는 그 자식)인지 본다.
//   · 클릭 통과가 켜져 있으면 WindowFromPoint 가 우리를 건너뛰므로 판단하지 않는다(보인다고 본다).
bool WindowPinLooksVisible() {
    if (!g_app.hwnd || !g_app.pinParent) return false;
    if (g_app.st.clickThrough) return true;
    RECT rc;
    GetWindowRect(g_app.hwnd, &rc);
    if (rc.right - rc.left < Dp(20) || rc.bottom - rc.top < Dp(20)) return true;
    POINT pts[3] = {{(rc.left + rc.right) / 2, (rc.top + rc.bottom) / 2},
                    {rc.left + Dp(24), rc.top + Dp(22)},
                    {(rc.left + rc.right) / 2, rc.bottom - Dp(30)}};
    for (const POINT& pt : pts) {
        HWND top = WindowFromPoint(pt);
        for (HWND w = top; w; w = GetAncestor(w, GA_PARENT)) {
            if (w == g_app.hwnd) {
                static bool loggedOk = false;
                if (!loggedOk) {
                    loggedOk = true;
                    LogLine(L"바탕화면 고정 확인: 달력이 맨 위에 보입니다(그 자리의 창=%p)", top);
                }
                return true;
            }
        }
    }
    HWND top = WindowFromPoint(pts[0]);
    wchar_t cls[64] = {0};
    if (top) GetClassNameW(top, cls, 64);
    LogLine(L"바탕화면 고정 확인: 그 자리의 맨 위 창=%p [%s] — 달력이 보이지 않습니다", top, cls);
    return false;
}

// ════════════════════════════════════════════════════════════
// 배치
// ════════════════════════════════════════════════════════════
namespace {

void ApplyTopmost() {    if (GetParent(g_app.hwnd)) return;   // 바탕화면에 붙은 자식 창에는 적용하지 않는다
    if (g_app.st.mode == MODE_TOP) {
        SetWindowPos(g_app.hwnd, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
    } else {
        SetWindowPos(g_app.hwnd, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
    }
}

}  // namespace

void WindowApplyMode(bool announce) {
    // 클릭 통과는 '바탕화면 고정'에서만 뜻이 있다 — 다른 배치로 바꾸면 무조건 끈다(v1.0.13).
    //   v1.0.12 실기기: 설정에 mode=1(항상 위)·click=1 이 남아 창을 눌러도 전부 뒤로 통과했다.
    if (!vc::ClickThroughAllowed(g_app.st.mode) && g_app.st.clickThrough) {
        LogLine(L"클릭 통과를 껐습니다 — %s 에서는 쓸 수 없습니다", ModeName(g_app.st.mode));
        g_app.st.clickThrough = false;
    }
    if (g_app.st.mode == MODE_DESKTOP) {
        if (!DesktopLayerPin(g_app.hwnd)) {
            if (GetParent(g_app.hwnd)) DesktopLayerUnpin(g_app.hwnd);   // 반쯤 붙은 상태를 남기지 않는다
            g_app.st.mode = MODE_TOP;
            g_app.pinnedDesktop = false;
            LogLine(L"바탕화면 고정에 실패해 '항상 위'로 대신 표시합니다");
            // v1.0.25 — 부팅 직후에는 바탕화면(Progman/WorkerW)이 아직 준비되지 않았을 수 있다.
            //   그때 '항상 위'로 굳어 버리면 사용자는 "자동 실행이 안 된다"고 느낀다(창은 뜨지만
            //   늘 하던 자리에 없다). 설정은 그대로 두고, 잠시 뒤 **다시 붙여 본다**.
            //   성공하면 원래 배치(바탕화면 고정)로 돌아간다 — 설정 파일은 건드리지 않는다.
            if (g_app.launchedAtBoot && g_app.startupRetries < kStartupPinRetries) {
                g_app.startupRetries++;
                g_app.bootPinRetry = true;
                SetTimer(g_app.hwnd, DC_TIMER_STARTUP_RETRY, 1500, nullptr);
                LogLine(L"부팅 자동 실행: 바탕화면이 아직 준비되지 않았습니다 — 1.5초 뒤 다시 붙입니다 (%d/%d)",
                        g_app.startupRetries, kStartupPinRetries);
            }
            if (announce) {
                BalloonNotify(L"바탕화면에 붙이지 못했습니다",
                              L"이 PC 의 바탕화면 구조에서 달력을 넣을 자리를 찾지 못했습니다.\n"
                              L"대신 '항상 위'로 띄웠습니다. 실행 기록에 자세한 내용이 남아 있습니다.");
            }
        } else {
            g_app.pinnedDesktop = true;
            g_app.bootPinRetry = false;
            g_app.startupRetries = 0;
            // v1.0.14 — 붙인 뒤 **정말 화면에 보이는지** 확인한다.
            //   v1.0.13 은 붙였다는 로그만 남기고 사라져도 알 수 없었다(실기기: 달력이 사라짐).
            g_app.pinVerified = WindowPinLooksVisible();
            g_app.pinCovered = !g_app.pinVerified;
            if (!g_app.pinVerified) {
                LogLine(L"바탕화면에 붙였지만 화면에서 보이지 않습니다 — '항상 위'로 되돌립니다");
                DesktopLayerUnpin(g_app.hwnd);
                g_app.st.mode = MODE_TOP;
                g_app.pinnedDesktop = false;
                g_app.pinCovered = false;
                ApplyTopmost();
                SettingsSave();
                if (announce) {
                    BalloonNotify(L"바탕화면 고정을 되돌렸습니다",
                                  L"이 PC 에서는 바탕화면에 깔린 달력이 다른 창에 가려 보이지 않습니다.\n"
                                  L"'항상 위' 창으로 띄웠습니다 — 실행 기록에 원인이 남아 있습니다.");
                }
            } else if (announce) {
                BalloonNotify(L"바탕화면에 고정했습니다",
                              L"달력이 바탕화면 아이콘 '아래'에 깔렸습니다.\n"
                              L"· 아이콘은 달력 위에서 그대로 클릭·드래그됩니다.\n"
                              L"· 달력의 +·머리말 버튼은 그대로 눌립니다(v1.0.15).\n"
                              L"· 달력이 안 눌리면 설정에서 '마우스 클릭 통과'를 끄세요.");
            }
        }
    } else {
        if (GetParent(g_app.hwnd)) DesktopLayerUnpin(g_app.hwnd);
        g_app.pinnedDesktop = false;
        if (announce) {
            if (g_app.st.mode == MODE_TOP) {
                BalloonNotify(L"항상 위로 바꿨습니다", L"다른 창보다 위에 떠서 바로 조작할 수 있습니다.");
            } else {
                BalloonNotify(L"일반 창으로 바꿨습니다", L"다른 창을 누르면 달력이 그 뒤로 가립니다.");
            }
        }
    }
    ApplyTopmost();
    WindowApplyClickThrough();
    if (g_app.pinnedDesktop) g_app.bootIntentMode = -1;   // 바탕화면에 붙었으니 설정도 그대로
    // v1.0.25 — 부팅 때 잠시 '항상 위'로 대신 띄운 경우, 설정 파일에는 **사용자가 고른 배치**를 남긴다.
    //   (자동 실행이 안 된다고 느끼지 않게, 다음 부팅에서 다시 바탕화면에 붙여 본다.)
    if (g_app.bootIntentMode >= 0 && g_app.st.mode != g_app.bootIntentMode) {
        const int live = g_app.st.mode;
        g_app.st.mode = g_app.bootIntentMode;
        SettingsSave();
        g_app.st.mode = live;
    } else {
        SettingsSave();
    }
    WindowRepaint();
    TrayUpdateTip();
}

namespace {

BOOL CALLBACK MarkChildTransparent(HWND child, LPARAM lparam) {
    bool on = lparam != 0;
    LONG_PTR ex = GetWindowLongPtrW(child, GWL_EXSTYLE);
    SetWindowLongPtrW(child, GWL_EXSTYLE, on ? (ex | WS_EX_TRANSPARENT) : (ex & ~WS_EX_TRANSPARENT));
    return TRUE;
}

}  // namespace

void WindowApplyClickThrough() {
    if (!g_app.hwnd) return;
    if (!vc::ClickThroughAllowed(g_app.st.mode)) g_app.st.clickThrough = false;
    bool on = g_app.st.clickThrough;
    LONG_PTR ex = GetWindowLongPtrW(g_app.hwnd, GWL_EXSTYLE);
    bool already = (ex & WS_EX_TRANSPARENT) != 0;
    if (already != on) {
        SetWindowLongPtrW(g_app.hwnd, GWL_EXSTYLE,
                          on ? (ex | WS_EX_TRANSPARENT) : (ex & ~static_cast<LONG_PTR>(WS_EX_TRANSPARENT)));
        SetWindowPos(g_app.hwnd, nullptr, 0, 0, 0, 0,
                     SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED);
    }
    EnumChildWindows(g_app.hwnd, MarkChildTransparent, on ? 1 : 0);
    InvalidateRect(g_app.hwnd, nullptr, FALSE);
}

void WindowToggleClickThrough(bool announce) {
    if (!vc::ClickThroughAllowed(g_app.st.mode)) {
        g_app.st.clickThrough = false;
        WindowApplyClickThrough();
        LogLine(L"클릭 통과 켜기 거부 — %s 에서는 쓸 수 없습니다", ModeName(g_app.st.mode));
        if (announce) {
            BalloonNotify(L"클릭 통과는 '바탕화면 고정'에서만 켤 수 있습니다",
                          L"트레이 아이콘 메뉴 → 창 배치 → 바탕화면에 고정 으로 바꾸면 켜집니다.");
        }
        return;
    }
    g_app.st.clickThrough = !g_app.st.clickThrough;
    WindowApplyClickThrough();
    SettingsSave();
    LogLine(L"마우스 클릭 통과: %s", g_app.st.clickThrough ? L"켜짐" : L"꺼짐");
    if (announce) {
        if (g_app.st.clickThrough) {
            BalloonNotify(L"마우스 클릭 통과를 켰습니다",
                          L"달력이 보이기만 하고, 누르면 뒤(바탕화면 아이콘·다른 창)가 눌립니다.\n"
                          L"되돌리려면 Ctrl+Alt+D 또는 트레이 아이콘 메뉴를 쓰세요.");
        } else {
            BalloonNotify(L"마우스 클릭 통과를 껐습니다", L"다시 달력을 눌러 조작할 수 있습니다.");
        }
    }
    TrayUpdateTip();
}

void WindowRegisterHotkey() {
    if (!g_app.hwnd) return;
    if (g_app.hotkeyRegistered) {
        UnregisterHotKey(g_app.hwnd, kHotkeyClickThrough);
        UnregisterHotKey(g_app.hwnd, kHotkeyRescue);
        UnregisterHotKey(g_app.hwnd, kHotkeyAdd);
        UnregisterHotKey(g_app.hwnd, kHotkeyTodo);
        UnregisterHotKey(g_app.hwnd, kHotkeySearch);
        g_app.hotkeyRegistered = false;
    }
    if (RegisterHotKey(g_app.hwnd, kHotkeyClickThrough, MOD_CONTROL | MOD_ALT, 'D')) {
        g_app.hotkeyRegistered = true;
    } else {
        LogLine(L"단축키 Ctrl+Alt+D 를 등록하지 못했습니다 (다른 프로그램이 쓰고 있을 수 있음)");
    }
    if (RegisterHotKey(g_app.hwnd, kHotkeyTodo, MOD_CONTROL | MOD_ALT, 'T')) {
        g_app.hotkeyRegistered = true;
        LogLine(L"단축키 Ctrl+Alt+T(할 일 추가) 등록");
    } else {
        LogLine(L"단축키 Ctrl+Alt+T 를 등록하지 못했습니다(다른 프로그램이 쓰고 있을 수 있음)");
    }
    if (RegisterHotKey(g_app.hwnd, kHotkeyRescue, MOD_CONTROL | MOD_ALT, 'R')) {
        g_app.hotkeyRegistered = true;
    } else {
        LogLine(L"단축키 Ctrl+Alt+R 을 등록하지 못했습니다(다른 프로그램이 쓰고 있을 수 있음)");
    }
    // v1.0.15 — `+` 를 누를 수 없는 상태(클릭 통과·다른 창에 가림)에서도 일정을 추가한다.
    if (RegisterHotKey(g_app.hwnd, kHotkeyAdd, MOD_CONTROL | MOD_ALT, 'N')) {
        g_app.hotkeyRegistered = true;
        LogLine(L"단축키 Ctrl+Alt+N(일정 추가) 등록");
    } else {
        LogLine(L"단축키 Ctrl+Alt+N 을 등록하지 못했습니다(다른 프로그램이 쓰고 있을 수 있음)");
    }
    // v1.0.32 — 바탕화면에 고정해 두어도 어디서든 일정을 찾는다.
    if (RegisterHotKey(g_app.hwnd, kHotkeySearch, MOD_CONTROL | MOD_ALT, 'F')) {
        g_app.hotkeyRegistered = true;
        LogLine(L"단축키 Ctrl+Alt+F(일정 검색) 등록");
    } else {
        LogLine(L"단축키 Ctrl+Alt+F 를 등록하지 못했습니다(다른 프로그램이 쓰고 있을 수 있음)");
    }
}

void WindowShow() {
    if (!g_app.hwnd) return;
    if (g_app.st.mode != MODE_DESKTOP) {
        ShowWindow(g_app.hwnd, SW_SHOWNORMAL);
        SetWindowPos(g_app.hwnd, HWND_TOP, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_SHOWWINDOW);
        if (!g_app.st.clickThrough) SetForegroundWindow(g_app.hwnd);
    } else {
        ShowWindow(g_app.hwnd, SW_SHOW);
    }
    WindowRepaint();
}

void WindowEnsureTodoPanelWidth() {    if (!g_app.hwnd) return;
    RECT rc;
    GetWindowRect(g_app.hwnd, &rc);
    const int need = vc::TodoPanelMinWindowWidth(static_cast<int>(CurrentDpi()));
    int w = rc.right - rc.left;
    int h = rc.bottom - rc.top;
    if (w >= need) return;

    RECT work;
    SystemParametersInfoW(SPI_GETWORKAREA, 0, &work, 0);
    const int workL = static_cast<int>(work.left);
    const int workT = static_cast<int>(work.top);
    const int workR = static_cast<int>(work.right);
    const int workB = static_cast<int>(work.bottom);
    w = need;
    if (w > workR - workL) w = workR - workL;
    int x = static_cast<int>(rc.left);
    int y = static_cast<int>(rc.top);
    if (x + w > workR) x = workR - w;
    if (x < workL) x = workL;
    if (y + h > workB) y = workB - h;
    if (y < workT) y = workT;
    SetWindowPos(g_app.hwnd, nullptr, x, y, w, h, SWP_NOZORDER | SWP_NOACTIVATE);
    g_app.st.x = x;
    g_app.st.y = y;
    g_app.st.w = w;
    g_app.st.h = h;
    SettingsAdoptLiveGeometry();   // v1.0.33 — 패널이 보이도록 넓힌 것은 **지킬** 사각형이다
    SettingsSave();
    LogLine(L"할 일 패널이 보이도록 창을 넓혔습니다: %dx%d (필요 %d)", w, h, need);
    NativeRefreshEvents();
    WindowRepaint();
}

// 커서가 창의 어느 테두리에 있는가 — **화면 좌표 + 창 사각형**만 쓴다(클라이언트 오프셋 무관).
int WindowEdgeAtPoint(POINT screenPt) {
    if (!g_app.hwnd) return 0;
    const vc::WinRect win = WindowRectOf(g_app.hwnd);
    return static_cast<int>(vc::EdgeAtScreen(screenPt.x, screenPt.y, win, Dp(kBorder)));
}

int WindowEdgeAtCursor() {
    if (!g_app.hwnd) return 0;
    POINT pt;
    GetCursorPos(&pt);
    return WindowEdgeAtPoint(pt);
}

void WindowRescue(const wchar_t* why) {
    if (!g_app.hwnd) return;
    // v1.0.33 — **사용자가 고른 투명도·배치·창 크기를 기본값으로 덮지 않는다.**
    //   2026-12-14 실기기 로그(부팅 두 번 실행):
    //     `보이게 복구 시작` → `보이게 복구 완료 (mode=2 opacity=100)`
    //     → settings.ini 의 opacity=0 · 1592x1033 @2072,2 가 100% · 620x820 으로 저장되었다.
    //   이제는 `stc::PlanRescue` 가 정한 **최소 동작**만 한다:
    //     숨겨졌으면 보여 주고, 화면 밖으로 나갔으면 화면 안으로 밀고(크기는 그대로),
    //     그 외에는 아무 것도 바꾸지 않는다.
    const vc::WinRect live =
        vc::WinRectOf(g_app.st.x, g_app.st.y, g_app.st.x + g_app.st.w, g_app.st.y + g_app.st.h);
    const vc::WinRect bounds = VirtualScreenRect();
    const stc::RescuePlan plan = stc::PlanRescue(live, bounds, Dp(380), Dp(520),
                                                 IsWindowVisible(g_app.hwnd) != FALSE, g_app.st.mode);
    LogLine(L"보이게 복구 시작 (%s) — 투명도 %d%% · 배치 %s · 창 %dx%d @%d,%d 는 그대로 두고 "
            L"숨김·화면 밖 변만 고칩니다",
            why ? why : L"사용자 요청", g_app.st.opacity, ModeLabel(g_app.st.mode), g_app.st.w,
            g_app.st.h, g_app.st.x, g_app.st.y);

    if (plan.bringIntoView) {
        g_app.st.x = plan.apply.l;
        g_app.st.y = plan.apply.t;
        g_app.st.w = plan.apply.w();
        g_app.st.h = plan.apply.h();
        SetWindowPos(g_app.hwnd, HWND_TOP, g_app.st.x, g_app.st.y, g_app.st.w, g_app.st.h,
                     SWP_NOACTIVATE | SWP_SHOWWINDOW);
        LogLine(L"화면 밖에 있던 창을 안으로 밀었습니다: %dx%d @%d,%d (크기 유지)",
                g_app.st.w, g_app.st.h, g_app.st.x, g_app.st.y);
    }
    if (plan.showWindow) ShowWindow(g_app.hwnd, SW_SHOW);
    if (plan.raiseTop) {
        ShowWindow(g_app.hwnd, SW_SHOWNORMAL);
        SetForegroundWindow(g_app.hwnd);
        SetWindowPos(g_app.hwnd, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        SetWindowPos(g_app.hwnd, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
    }
    WindowApplyClickThrough();
    if (plan.rememberRect) {
        SettingsAdoptLiveGeometry();   // 암자 옮긴 것이 아니라 사용자가 보이게 복구를 요청해 옮간 것
        SettingsSave();
    }
    WindowRepaint();
    TrayUpdateTip();
    BalloonNotify(L"달력을 화면에 다시 띄웠습니다",
                  L"투명도·배치·창 크기는 그대로 두었습니다.\n"
                  L"창이 보이지 않으면 설정(⚙)에서 투명도·배치를 확인해 주세요.");
    LogLine(L"보이게 복구 완료 — 투명도 %d%% · 배치 %s · 창 %dx%d @%d,%d",
            g_app.st.opacity, ModeLabel(g_app.st.mode), g_app.st.w, g_app.st.h, g_app.st.x, g_app.st.y);
}

// ════════════════════════════════════════════════════════════
// 메뉴
// ════════════════════════════════════════════════════════════
namespace {

HMENU BuildMenu() {
    if (g_menu) {
        DestroyMenu(g_menu);
        g_menu = nullptr;
    }
    HMENU menu = CreatePopupMenu();
    g_menu = menu;
    const Settings& s = g_app.st;
    const bool pinned = s.mode == MODE_DESKTOP;

    HMENU place = CreatePopupMenu();
    AppendMenuW(place, MF_STRING, IDM_MODE_DESKTOP, L"바탕화면에 고정 — 아이콘 아래 · 보기 전용");
    AppendMenuW(place, MF_STRING, IDM_MODE_TOP, L"항상 위 — 다른 창보다 위 · 조작 가능");
    AppendMenuW(place, MF_STRING, IDM_MODE_NORMAL, L"일반 창 — 다른 창에 가려짐");
    CheckMenuRadioItem(place, IDM_MODE_DESKTOP, IDM_MODE_NORMAL,
                       IDM_MODE_DESKTOP + (s.mode == MODE_TOP ? 1 : (s.mode == MODE_NORMAL ? 2 : 0)),
                       MF_BYCOMMAND);
    AppendMenuW(place, MF_SEPARATOR, 0, nullptr);
    AppendItem(place, IDM_CLICK_THROUGH, L"마우스 클릭 통과 (Ctrl+Alt+D)", s.clickThrough, !pinned);
    AppendMenuW(menu, MF_POPUP, reinterpret_cast<UINT_PTR>(place), L"창 배치");

    HMENU opacity = CreatePopupMenu();
    for (int i = 0; i < kOpacityStepCount; i++) {
        wchar_t label[64];
        int step = kOpacitySteps[i];
        if (step == 100) swprintf(label, 64, L"100%%  불투명");
        else if (step == 0) swprintf(label, 64, L"0%%  배경 완전 투명 (글씨만)");
        else swprintf(label, 64, L"%d%%", step);
        AppendItem(opacity, IDM_OPACITY_BASE + static_cast<UINT>(i), label, s.opacity == step);
    }
    AppendMenuW(menu, MF_POPUP, reinterpret_cast<UINT_PTR>(opacity), L"배경 투명도");

    // v1.0.20 — 세 패널의 자리(달력·할 일·일정 목록)를 바로 바꾼다.
    HMENU layout = CreatePopupMenu();
    {
        const vc::PanelLayout cur = CurrentPanelLayout();
        const int curPreset = vc::PresetOfLayout(cur);
        for (int i = 0; i < vc::PresetCount; i++) {
            AppendItem(layout, IDM_LAYOUT_BASE + static_cast<UINT>(i), vc::PresetName(i),
                       curPreset == i);
        }
        AppendMenuW(layout, MF_SEPARATOR, 0, nullptr);
        AppendItem(layout, IDM_LAYOUT_SETTINGS, L"화면 배치 자세히… (설정)", false);
        AppendItem(layout, IDM_SPLIT_RESET, L"경계 너비를 기본값으로", false);
    }
    AppendMenuW(menu, MF_POPUP, reinterpret_cast<UINT_PTR>(layout), L"화면 배치");

    AppendMenuW(menu, MF_SEPARATOR, 0, nullptr);
    AppendItem(menu, IDM_SEARCH, L"일정 검색… (Ctrl+Alt+F)", false);
    AppendItem(menu, IDM_ADD_EVENT, L"일정 추가…", false);
    AppendItem(menu, IDM_ADD_TODO, L"할 일 추가…", false);
    AppendItem(menu, IDM_TODO_PANEL, L"할 일 패널 표시 (☑)", s.todoPanel);
    AppendItem(menu, IDM_SYNC_NOW, L"지금 동기화", false, g_app.session.valid());
    if (g_app.session.valid()) {
        std::wstring label = L"로그아웃 (" + Utf8ToWide(g_app.session.email) + L")";
        AppendItem(menu, IDM_LOGOUT, label.c_str(), false);
    } else {
        AppendItem(menu, IDM_LOGIN, L"로그인… (일정 동기화)", false);
    }
    AppendItem(menu, IDM_SETTINGS, L"설정…", false);
    AppendMenuW(menu, MF_SEPARATOR, 0, nullptr);
    AppendItem(menu, IDM_OPEN_EDGE, L"웹 일정수첩 열기 (Edge)", false);
    AppendItem(menu, IDM_OPEN_LOG, L"실행 기록 열기", false);
    AppendItem(menu, IDM_OPEN_DATA, L"데이터 폴더 열기", false);
    // v1.0.25 — 체크 표시는 '등록 값이 있는가'가 아니라 **부팅 때 실제로 켜지는가**로 판단한다
    //   (다른 경로로 등록되어 있거나 Windows 시작 앱에서 꺼져 있으면 체크하지 않는다).
    {
        std::wstring command;
        const sc::StartupState st = StartupQuery(&command);
        std::wstring label = L"시작프로그램에 등록";
        if (st != sc::StartupMissing) {
            label += L" (";
            label += sc::StartupStateLabel(st);
            label += L")";
        }
        //   체크는 **정상 등록**일 때만. 다른 상태(옛 경로·인자 없음·시작 앱 꺼짐)는 체크하지 않고,
        //   누르면 이 파일로 다시 등록한다 — '체크는 켜져 있는데 누를 수 없는' 상태를 만들지 않는다.
        AppendItem(menu, IDM_STARTUP, label.c_str(), st == sc::StartupOk);
    }
    AppendMenuW(menu, MF_SEPARATOR, 0, nullptr);
    AppendItem(menu, IDM_RESCUE, L"화면이 안 보일 때 복구 (Ctrl+Alt+R)", false);
    AppendItem(menu, IDM_ABOUT, L"정보", false);
    AppendMenuW(menu, MF_STRING, IDM_QUIT, L"종료");
    return menu;
}

void ShowMenuAt(int screenX, int screenY) {
    HMENU menu = BuildMenu();
    SetForegroundWindow(g_app.hwnd);
    TrackPopupMenuEx(menu, TPM_LEFTALIGN | TPM_TOPALIGN | TPM_RIGHTBUTTON, screenX, screenY,
                     g_app.hwnd, nullptr);
    PostMessageW(g_app.hwnd, WM_NULL, 0, 0);
}

void OpenFolder(const std::wstring& path) {
    ShellExecuteW(g_app.hwnd, L"open", path.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
}

}  // namespace

// ── 웹 일정수첩 열기 (v1.0.21) ─────────────────────────
//   v1.0.20 까지는 실행 파일에 박아 둔 **12월 3일자 index.html 사본**(assets/index.html)을
//   `file:///…/data/web/index.html` 로 Edge 에 넘겼다. 그 사본은 그 뒤로 바뀐 웹앱과 달라
//   실기기에서 **빈 화면**만 떴다(김진현 님 보고, 2026-12-08).
//   → 이제는 살아 있는 웹 주소를 연다. 사본 리소스는 실행 파일에서 뺐다(약 0.48MB 감소).
static const wchar_t* WebAppUrl() { return L"https://engleshope-glitch.github.io/secretray/"; }

void OpenInEdge() {
    const std::wstring url = WebAppUrl();
    // Edge 앱 모드(주소창 없는 창)로 연다. Edge 가 없으면 기본 브라우저로 같은 주소를 연다.
    std::wstring args = L"--app=" + url + L" --window-size=760,900";
    HINSTANCE r = ShellExecuteW(g_app.hwnd, L"open", L"msedge.exe", args.c_str(), nullptr, SW_SHOWNORMAL);
    if (reinterpret_cast<INT_PTR>(r) > 32) {
        LogLine(L"웹 일정수첩을 Edge 로 열었습니다: %s", url.c_str());
        return;
    }
    HINSTANCE r2 = ShellExecuteW(g_app.hwnd, L"open", url.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
    if (reinterpret_cast<INT_PTR>(r2) > 32) {
        LogLine(L"웹 일정수첩을 기본 브라우저로 열었습니다: %s", url.c_str());
        return;
    }
    MessageBoxW(g_app.hwnd,
                L"브라우저를 열지 못했습니다.\n주소를 직접 열어 주세요.\n"
                L"https://engleshope-glitch.github.io/secretray/",
                L"바탕화면 달력", MB_OK | MB_ICONINFORMATION);
}

void ShowAboutBox() {
    std::wstring text = L"바탕화면 달력 v";
    text += DC_APP_VERSION;
    text += L"\n\n일정수첩(웹)·일정관리(폰)와 같은 계정으로 일정을 함께 봅니다.\n";
    text += L"이 버전은 브라우저 화면(WebView2) 없이 네이티브로 직접 그립니다.\n\n";
    text += L"· 머리말을 끌면 창이 움직이고, 가장자리·모서리(8px)로 크기를 바꿉니다.\n";
    text += L"· 머리말 ◐ 로 배경 투명도, 📌 로 바탕화면 고정, ⚙ 로 설정, ↻ 로 지금 동기화.\n";
    text += L"· 상단 분류 칩을 누르면 그 분류만 보입니다.\n";
    text += L"· ＋ 일정 으로 일정을 넣고, 선택일 목록의 × 로 지웁니다.\n";
    text += L"· 오른쪽 '할 일' 패널: 머리말 ☑ 로 켜고 끕니다. 체크·추가·수정·삭제·★ 로 관리합니다.\n";
    text += L"· 마우스 클릭 통과: Ctrl+Alt+D  ·  일정 추가: Ctrl+Alt+N  ·  할 일 추가: Ctrl+Alt+T\n";
    text += L"· 일정 검색: Ctrl+Alt+F (또는 머리말 🔍 · Ctrl+F)\n";
    text += L"· 화면이 안 보일 때 복구: Ctrl+Alt+R\n\n";
    text += L"실행 기록: ";
    text += LogFilePath();
    MessageBoxW(g_app.hwnd, text.c_str(), L"바탕화면 달력 정보", MB_OK | MB_ICONINFORMATION);
}

void ShowLogInExplorer() {
    std::wstring path = LogFilePath();
    if (!path.empty() && FileExists(path)) {
        std::wstring args = L"/select,\"" + path + L"\"";
        ShellExecuteW(g_app.hwnd, L"open", L"explorer.exe", args.c_str(), nullptr, SW_SHOWNORMAL);
    } else {
        OpenFolder(g_app.dataDir);
    }
}

void ShowContextMenu(int screenX, int screenY) { ShowMenuAt(screenX, screenY); }

// ════════════════════════════════════════════════════════════
// 트레이
// ════════════════════════════════════════════════════════════
void TrayAdd() {
    if (g_app.trayAdded) return;
    NOTIFYICONDATAW nid = {};
    nid.cbSize = sizeof(nid);
    nid.hWnd = g_app.hwnd;
    nid.uID = 1;
    nid.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    nid.uCallbackMessage = WM_DC_TRAY;
    nid.hIcon = g_app.icon;
    wcscpy(nid.szTip, L"바탕화면 달력 v" DC_APP_VERSION);
    if (Shell_NotifyIconW(NIM_ADD, &nid)) {
        g_app.trayAdded = true;
        LogLine(L"트레이 아이콘 등록");
        if (!g_app.st.trayHintShown) {
            NOTIFYICONDATAW tip = nid;
            tip.uFlags = NIF_INFO;
            wcscpy(tip.szInfoTitle, L"바탕화면 달력이 떴습니다");
            wcscpy(tip.szInfo,
                   L"머리말을 끌어 옮기고, 오른쪽 아래 모서리로 크기를 바꿉니다.\n"
                   L"이 트레이 아이콘을 오른쪽 클릭하면 모든 설정이 있습니다.\n"
                   L"화면이 안 보이면 Ctrl+Alt+R 을 누르세요.");
            tip.dwInfoFlags = NIIF_INFO;
            Shell_NotifyIconW(NIM_MODIFY, &tip);
            g_app.st.trayHintShown = true;
            SettingsSave();
        }
    } else {
        LogLine(L"트레이 아이콘 등록 실패 (계속 실행)");
    }
}

void TrayRemove() {
    if (!g_app.trayAdded) return;
    NOTIFYICONDATAW nid = {};
    nid.cbSize = sizeof(nid);
    nid.hWnd = g_app.hwnd;
    nid.uID = 1;
    Shell_NotifyIconW(NIM_DELETE, &nid);
    g_app.trayAdded = false;
}

void TrayUpdateTip() {
    if (!g_app.trayAdded) return;
    NOTIFYICONDATAW nid = {};
    nid.cbSize = sizeof(nid);
    nid.hWnd = g_app.hwnd;
    nid.uID = 1;
    nid.uFlags = NIF_TIP;
    std::wstring tip = L"바탕화면 달력 v" DC_APP_VERSION;
    tip += L" · ";
    tip += ModeName(g_app.st.mode);
    if (g_app.st.clickThrough) tip += L" · 클릭 통과";
    if (g_app.session.valid()) {
        tip += (g_app.syncState == 2) ? L" · 동기화됨" : L" · 동기화";
    } else {
        tip += L" · 로그인 안 함";
    }
    wcsncpy(nid.szTip, tip.c_str(), 127);
    Shell_NotifyIconW(NIM_MODIFY, &nid);
}

// ════════════════════════════════════════════════════════════
// 명령 처리
// ════════════════════════════════════════════════════════════
namespace {

dc::Date TodayOf();

void HandleMenuCommand(int id) {
    Settings& s = g_app.st;
    if (id == IDM_MODE_DESKTOP || id == IDM_MODE_TOP || id == IDM_MODE_NORMAL) {
        s.mode = (id == IDM_MODE_DESKTOP) ? MODE_DESKTOP : (id == IDM_MODE_TOP ? MODE_TOP : MODE_NORMAL);
        g_app.bootIntentMode = -1;   // v1.0.25 — 사용자가 직접 골랐다(부팅 때의 임시 배치를 따르지 않는다)
        g_app.bootPinRetry = false;   // 예약된 '부팅 재시도'도 취소
        WindowApplyMode(true);
        TrayUpdateTip();
        return;
    }
    if (id >= IDM_OPACITY_BASE && id < IDM_OPACITY_BASE + 16) {
        int index = id - IDM_OPACITY_BASE;
        int steps = kOpacityStepCount;
        if (index >= 0 && index < steps) {
            s.opacity = kOpacitySteps[index];
            SettingsSave();
            wchar_t note[64];
            swprintf(note, 64, L"배경 투명도 %d%%", s.opacity);
            SetStatus(note, 1600);
            LogLine(L"배경 투명도 %d%% (메뉴)", s.opacity);
        }
        return;
    }
    if (id >= IDM_LAYOUT_BASE && id < IDM_LAYOUT_BASE + vc::PresetCount) {
        const int preset = id - IDM_LAYOUT_BASE;
        vc::PanelLayout L = CurrentPanelLayout();
        const vc::PanelLayout want = vc::PresetLayout(preset);
        L.zone[0] = want.zone[0];
        L.zone[1] = want.zone[1];
        L.zone[2] = want.zone[2];
        const vc::PanelLayout got = ApplyPanelLayout(L);
        LogLine(L"화면 배치: %s → 달력=%s · 할 일=%s · 일정 목록=%s", vc::PresetName(preset),
                vc::ZoneLabel(got.zone[0]), vc::ZoneLabel(got.zone[1]), vc::ZoneLabel(got.zone[2]));
        SetStatus(L"화면 배치를 바꿨습니다", 1800);
        if (got.zone[vc::kPanelTodo] != vc::ZoneHidden) WindowEnsureTodoPanelWidth();
        return;
    }
    switch (id) {
        case IDM_LAYOUT_SETTINGS:
            DialogSettings(g_app.hwnd);
            NativeRefreshEvents();
            WindowRepaint();
            break;
        case IDM_SPLIT_RESET:
            s.splitL = 0;
            s.splitR = 0;
            s.splitB = 0;
            SettingsSave();
            NativeRefreshEvents();
            WindowRepaint();
            LogLine(L"경계 너비를 기본값으로 되돌렸습니다");
            SetStatus(L"경계 너비를 기본값으로 되돌렸습니다", 1800);
            break;
        case IDM_CLICK_THROUGH:
            WindowToggleClickThrough(true);
            break;
        case IDM_SEARCH:
            // v1.0.32 — 검색 창(머리말 🔍 과 같은 흐름)
            NativeActivate(NA_SEARCH, std::string(), 0);
            break;
        case IDM_ADD_EVENT: {
            dc::Date day = g_app.selected.valid() ? g_app.selected : TodayOf();
            if (DialogAddEvent(g_app.hwnd, day)) {
                NativeRefreshEvents();
                WindowRepaint();
                SyncStart(false);
            }
            break;
        }
        case IDM_ADD_TODO:
            if (DialogTodoEdit(g_app.hwnd, std::string())) {
                NativeRefreshEvents();
                WindowRepaint();
                SyncStart(false);
            }
            break;
        case IDM_TODO_PANEL:
            s.todoPanel = !s.todoPanel;
            // v1.0.20 — 자리가 '숨김'이면 켤 때 오른쪽으로(눌러도 안 보이면 안 된다)
            if (s.todoPanel && s.panelZone[vc::kPanelTodo] == vc::ZoneHidden) {
                s.panelZone[vc::kPanelTodo] = vc::ZoneRight;
            }
            SettingsSave();
            if (s.todoPanel) WindowEnsureTodoPanelWidth();
            SetStatus(s.todoPanel ? L"할 일 패널을 켰습니다" : L"할 일 패널을 껐습니다", 1800);
            NativeRefreshEvents();
            WindowRepaint();
            break;
        case IDM_SYNC_NOW:
            SyncStart(true);
            break;
        case IDM_LOGIN:
            if (DialogLogin(g_app.hwnd)) {
                SyncStart(true);
                TrayUpdateTip();
            }
            WindowRepaint();
            break;
        case IDM_LOGOUT:
            if (MessageBoxW(g_app.hwnd, L"이 PC 에서 로그아웃할까요?\n일정은 서버에 그대로 남습니다.",
                            L"로그아웃", MB_YESNO | MB_ICONQUESTION) == IDYES) {
                dc::SessionClear(g_app.sessionPath);
                g_app.session = dc::Session();
                dc::RtPublishSession();   // v1.0.37 — 실시간 연결도 끊는다
                g_app.st.syncEmail.clear();
                SettingsSave();
                g_app.syncState = 0;
                g_app.syncMessage.clear();
                TrayUpdateTip();
                SetStatus(L"로그아웃했습니다 — 일정은 이 PC 에만 저장됩니다", 3000);
            }
            break;
        case IDM_SETTINGS:
            DialogSettings(g_app.hwnd);
            WindowRepaint();
            break;
        case IDM_OPEN_EDGE:
            OpenInEdge();
            break;
        case IDM_OPEN_LOG:
            ShowLogInExplorer();
            break;
        case IDM_OPEN_DATA:
            OpenFolder(g_app.dataDir);
            break;
        case IDM_STARTUP: {
            // 켜져 있으면 끄고, 꺼져 있거나 **고쳐야 하는 상태**면 이 파일로 다시 등록한다.
            std::wstring command;
            const sc::StartupState st = StartupQuery(&command);
            ToggleStartup(st == sc::StartupOk);
            SetStatus(g_app.st.startup ? L"부팅 시 자동 실행 — 켬" : L"부팅 시 자동 실행 — 끔", 2500);
            break;
        }
        case IDM_RESCUE:
            WindowRescue(L"트레이 메뉴에서 선택");
            break;
        case IDM_ABOUT:
            ShowAboutBox();
            break;
        case IDM_QUIT:
            PostMessageW(g_app.hwnd, WM_CLOSE, 0, 0);
            break;
        default:
            break;
    }
}

dc::Date TodayOf() {
    SYSTEMTIME st;
    GetLocalTime(&st);
    return dc::Date{st.wYear, st.wMonth, st.wDay};
}

LRESULT CALLBACK WndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    AppState& app = g_app;
    switch (msg) {
        case WM_CREATE:
            app.hwnd = hwnd;
            app.dpi = DpiOfWindow(hwnd);
            return 0;

        case WM_NCCALCSIZE:
            if (wParam == TRUE) return 0;   // 테두리 없는 창(우리가 모서리를 그린다)
            break;

        case WM_WINDOWPOSCHANGING: {
            // v1.0.14 — 바탕화면 고정 중에는 **어떤 경로로 올라오려 해도** 다시 맨 아래로 되돌린다.
            //   v1.0.13 은 SetParent 자식 창이라 클릭·Win+D 때마다 z 순서가 흔들렸고,
            //   24H2 에서는 아예 그려지지 않았다. 최상위 창을 소유자만 두고 맨 아래에 묶으면
            //   UpdateLayeredWindow 가 그대로 동작하고, 바탕화면 보기에서도 살아남는다.
            auto* wp = reinterpret_cast<WINDOWPOS*>(lParam);
            if (g_app.pinParent && g_app.st.mode == MODE_DESKTOP) {
                wp->hwndInsertAfter = g_app.pinInsertAfter ? g_app.pinInsertAfter : HWND_BOTTOM;
                wp->flags &= ~static_cast<UINT>(SWP_NOZORDER);
                wp->flags |= SWP_NOACTIVATE;
            }
            break;
        }

        case WM_SYSCOMMAND:
            // Win+D(바탕화면 보기)는 각 창에 SC_MINIMIZE 를 보낸다 — 고정 중에는 무시한다.
            if ((wParam & 0xFFF0) == SC_MINIMIZE && g_app.st.mode == MODE_DESKTOP) {
                LogLine(L"바탕화면 고정 — 최소화 요청을 무시했습니다(Win+D 에서 살아남기)");
                return 0;
            }
            break;

        case WM_SETTINGCHANGE:
            if (wParam == SPI_SETDESKWALLPAPER || wParam == SPI_SETWORKAREA) {
                SampleDesktopLuminance();   // 바탕화면을 바꿨으면 글자색 기준도 다시 잰다
                NativeRefreshEvents();
                WindowRepaint();
            }
            break;

        case WM_THEMECHANGED:
            NativeRefreshEvents();
            WindowRepaint();
            break;

        case WM_NCHITTEST: {
            if (app.st.clickThrough && vc::ClickThroughAllowed(app.st.mode)) return HTTRANSPARENT;
            // v1.0.18 — 모든 곳을 HTCLIENT 로 돌려 주고 테두리·머리말은 우리가 직접 다룬다.
            //   v1.0.16 은 머리말에 HTCAPTION 을, 테두리에 HTBOTTOM 등을 돌려 시스템 루프를 썄는데,
            //   그 루프가 테두리 있는 팝업에서 창 크기를 건드리는 경우가 있었다
            //   (클릭할 때마다 작아지던 증상). 커서 모양은 WM_SETCURSOR 가 화면 좌표로 정한다.
            return HTCLIENT;
        }

        case WM_SETCURSOR: {
            // v1.0.16 — 테두리 위에서는 크기 조절 커서를 보여 준다(직접 조절이라 필요하다).
            if (LOWORD(lParam) == HTCLIENT &&
                !(g_app.st.clickThrough && vc::ClickThroughAllowed(g_app.st.mode))) {
                // v1.0.20 — 패널 경계(스플리터) 위에서는 좌우·상하 커서
                int split = g_app.splitEdge;
                if (!split) {
                    POINT cp;
                    GetCursorPos(&cp);
                    ScreenToClient(hwnd, &cp);
                    split = NativeSplitAt(cp.x, cp.y);
                }
                if (split) {
                    SetCursor(LoadCursorW(nullptr, split == 3 ? IDC_SIZENS : IDC_SIZEWE));
                    return TRUE;
                }
                const int edge = g_app.resizeEdge ? g_app.resizeEdge : WindowEdgeAtCursor();
                if (edge >= 1 && edge <= 8) {
                    static LPCWSTR kCursors[9] = {nullptr,          IDC_SIZEWE,  IDC_SIZEWE,
                                                  IDC_SIZENS,       IDC_SIZENS,  IDC_SIZENWSE,
                                                  IDC_SIZENESW,     IDC_SIZENESW, IDC_SIZENWSE};
                    SetCursor(LoadCursorW(nullptr, kCursors[edge]));
                    return TRUE;
                }
            }
            break;
        }

        case WM_GETMINMAXINFO: {
            auto* mmi = reinterpret_cast<MINMAXINFO*>(lParam);
            mmi->ptMinTrackSize.x = Dp(380);
            mmi->ptMinTrackSize.y = Dp(520);
            // v1.0.15 — 최대 크기를 **지금 모니터의 작업 영역**으로 명시한다.
            //   기본값(가상 화면 + 테두리)에 맡기면 다중 모니터·배율에 따라 세로 최대치가
            //   현재 높이와 같아져 “아래를 끌어도 높이가 그대로”가 된다.
            HMONITOR mon = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST);
            MONITORINFO mi;
            mi.cbSize = sizeof(mi);
            if (mon && GetMonitorInfoW(mon, &mi)) {
                const int workW = mi.rcWork.right - mi.rcWork.left;
                const int workH = mi.rcWork.bottom - mi.rcWork.top;
                mmi->ptMaxTrackSize.x = std::max<int>(mmi->ptMinTrackSize.x, workW + Dp(16));
                mmi->ptMaxTrackSize.y = std::max<int>(mmi->ptMinTrackSize.y, workH + Dp(16));
            }
            return 0;
        }

        case WM_DPICHANGED: {
            app.dpi = HIWORD(wParam);
            if (GetParent(hwnd)) {
                WindowRepaint();
                return 0;
            }
            RECT* r = reinterpret_cast<RECT*>(lParam);
            SetWindowPos(hwnd, nullptr, r->left, r->top, r->right - r->left, r->bottom - r->top,
                         SWP_NOZORDER | SWP_NOACTIVATE);
            NativeRefreshEvents();
            WindowRepaint();
            return 0;
        }

        case WM_SIZE: {
            if (wParam != SIZE_MINIMIZED) {
                // v1.0.18 — 설정에는 **창 사각형**을 적는다(예전엔 클라이언트 크기를 적어,
                //   테두리가 있으면 켤 때마다 14px 씩 작아졌다).
                const vc::WinRect win = WindowRectOf(hwnd);
                RECT rc;
                GetClientRect(hwnd, &rc);
                const int cw = static_cast<int>(rc.right - rc.left);
                const int ch = static_cast<int>(rc.bottom - rc.top);
                if (!app.resizeEdge && !app.dragging &&
                    (win.w() != app.st.w || win.h() != app.st.h)) {
                    LogLine(L"창 크기 변경: %dx%d → %dx%d (클라이언트 %dx%d)", app.st.w, app.st.h,
                            win.w(), win.h(), cw, ch);
                }
                app.st.w = win.w();
                app.st.h = win.h();
                if (cw != win.w() || ch != win.h()) {
                    // 창과 클라이언트가 다르면 그리는 쪽(UpdateLayeredWindow)이 창을 줄일 수 있다.
                    //   v1.0.18 은 테두리 없는 창만 만들므로 이 줄은 "있으면 안 되는" 진단이다.
                    static bool logged = false;
                    if (!logged) {
                        logged = true;
                        LogLine(L"창과 클라이언트 크기가 다릅니다: 창 %dx%d · 클라이언트 %dx%d",
                                win.w(), win.h(), cw, ch);
                    }
                }
                NativeRefreshEvents();
                WindowRepaint();
            }
            return 0;
        }

        case WM_PAINT: {
            // 화면은 UpdateLayeredWindow 로만 나간다. 여기서는 무효 영역만 정리한다.
            PAINTSTRUCT ps;
            HDC hdc = BeginPaint(hwnd, &ps);
            (void)hdc;
            EndPaint(hwnd, &ps);
            if (!app.painted) WindowRepaint();
            return 0;
        }

        case WM_ERASEBKGND:
            return 1;

        case WM_LBUTTONDOWN: {
            int x = GET_X_LPARAM(lParam);
            int y = GET_Y_LPARAM(lParam);
            // v1.0.18 — 테두리 판정은 **화면 좌표 기준**(WindowEdgeAtPoint).
            //   v1.0.16 은 클라이언트 좌표에 창 크기를 넣어 계산해, 창에 테두리가 남아 있으면
            //   오른쪽·아래 테두리를 영원히 잡지 못했다(=크기 조절이 안 되던 원인).
            if (!(app.st.mode == MODE_DESKTOP && app.st.clickThrough)) {
                POINT ptScreen = {x, y};
                ClientToScreen(hwnd, &ptScreen);
                const vc::EdgeCode edge = static_cast<vc::EdgeCode>(WindowEdgeAtPoint(ptScreen));
                if (edge != vc::EdgeNone && vc::ResizeAllowedInMode(app.st.mode)) {
                    BeginResize(hwnd, edge);
                    return 0;
                }
            }
            if (app.hots.empty()) NativeLayout();
            // v1.0.31 — 안내 토스트가 떠 있으면 경계 끌기·아래 칸보다 먼저 토스트를 본다(누르면 닫힌다).
            if (!app.toast.empty()) {
                int toastAction = NA_NONE, toastParam = 0;
                std::string toastId;
                NativeHitTest(x, y, &toastAction, &toastId, &toastParam);
                if (toastAction == NA_TOAST_DISMISS) {
                    NativeActivate(toastAction, toastId, toastParam);
                    return 0;
                }
            }
            // v1.0.20 — 세 패널 사이의 경계(스플리터)를 잡았으면 너비 조절을 시작한다.
            {
                const int split = NativeSplitAt(x, y);
                if (split > 0) {
                    BeginSplit(hwnd, split);
                    return 0;
                }
            }
            int action = NA_NONE;
            std::string id;
            int param = 0;
            NativeHitTest(x, y, &action, &id, &param);
            if (action != NA_NONE) {
                NativeActivate(action, id, param);
                return 0;
            }
            // 머리말 빈 곳 = 창 끌기 (시스템 루프를 쓰지 않는다 — v1.0.18)
            if (NativeIsHeaderArea(x, y)) {
                BeginDrag(hwnd);
                return 0;
            }
            SetFocus(hwnd);
            return 0;
        }

        case WM_LBUTTONDBLCLK: {
            int x = GET_X_LPARAM(lParam);
            int y = GET_Y_LPARAM(lParam);
            int action = NA_NONE, param = 0;
            std::string id;
            NativeHitTest(x, y, &action, &id, &param);
            // v1.0.44 — 이전달/다음달 칸을 눌러 달이 막 넘어간 자리에서의 더블클릭은
            //   새 달에서 같은 자리에 놓인 다른 날이 아니라 처음 누른 날로 일정 추가 창을 연다.
            const bool sameSpot = app.lastMonthSwitchRc.right > app.lastMonthSwitchRc.left &&
                                  x >= app.lastMonthSwitchRc.left && x < app.lastMonthSwitchRc.right &&
                                  y >= app.lastMonthSwitchRc.top && y < app.lastMonthSwitchRc.bottom;
            const bool justSwitched =
                app.lastMonthSwitchClick &&
                GetTickCount() - app.lastMonthSwitchTick <= static_cast<DWORD>(GetDoubleClickTime());
            const dc::Date hitNow = (action == NA_DAY) ? vc::DayCellParamToDate(param) : dc::Date{};
            const dc::Date day =
                vc::DblClickDayTarget(justSwitched, sameSpot, app.lastMonthSwitchDay, hitNow);
            app.lastMonthSwitchClick = false;
            if (day.valid()) {
                app.selected = day;
                if (DialogAddEvent(hwnd, day)) {
                    NativeRefreshEvents();
                    WindowRepaint();
                    SyncStart(false);
                }
            }
            return 0;
        }

        case WM_MOUSEMOVE: {
            // v1.0.20 — 경계(스플리터) 끌기
            if (app.splitEdge) {
                ApplySplit(hwnd);
                return 0;
            }
            // v1.0.18 — 크기 조절·창 끌기 모두 커서 위치만 보고 계산한다(시작값 기준).
            if (app.resizeEdge) {
                ApplyResize(hwnd);
                return 0;
            }
            if (app.dragging) {
                ApplyDrag(hwnd);
                return 0;
            }
            int x = GET_X_LPARAM(lParam);
            int y = GET_Y_LPARAM(lParam);
            TRACKMOUSEEVENT tme = {sizeof(tme), TME_LEAVE, hwnd, 0};
            TrackMouseEvent(&tme);
            app.hoverRect = RECT{x, y, x + 1, y + 1};
            // 경계 위에 있으면 손잡이를 조금 진하게 보여 준다
            const int hover = NativeSplitAt(x, y);
            if (hover != app.splitHover) {
                app.splitHover = hover;
                WindowRepaint();
            }
            return 0;
        }

        case WM_LBUTTONUP:
            if (app.splitEdge) {
                EndSplit(hwnd);
                return 0;
            }
            if (app.resizeEdge) {
                EndResize(hwnd);
                return 0;
            }
            if (app.dragging) {
                EndDrag(hwnd);
                return 0;
            }
            break;

        case WM_CAPTURECHANGED:
            if (app.splitEdge) {
                EndSplit(hwnd);
            }
            if (app.resizeEdge) {
                app.resizeEdge = 0;
                SettingsAdoptLiveGeometry();   // v1.0.33 — 사용자가 직접 크기를 바꾼 값은 지킨다
                SettingsSave();
                LogLine(L"크기 조절 캡처 종료");
            }
            if (app.dragging) {
                app.dragging = false;
                SettingsAdoptLiveGeometry();   // v1.0.33 — 사용자가 직접 옮긴 자리도 지킨다
                SettingsSave();
            }
            return 0;

        case WM_MOUSELEAVE:
            SetRectEmpty(&app.hoverRect);
            return 0;

        case WM_MOUSEWHEEL: {
            NativeWheel(GET_WHEEL_DELTA_WPARAM(wParam));
            return 0;
        }

        case WM_CONTEXTMENU: {
            int x = GET_X_LPARAM(lParam);
            int y = GET_Y_LPARAM(lParam);
            if (x == -1 && y == -1) {
                POINT pt;
                GetCursorPos(&pt);
                x = pt.x;
                y = pt.y;
            }
            ShowMenuAt(x, y);
            return 0;
        }

        case WM_HOTKEY:
            if (wParam == kHotkeyClickThrough) {
                WindowToggleClickThrough(true);
            } else if (wParam == kHotkeyRescue) {
                WindowRescue(L"단축키 Ctrl+Alt+R");
            } else if (wParam == kHotkeyTodo) {
                // v1.0.16 — 어디서든 할 일 추가(패널이 꺼져 있어도 저장된다)
                if (DialogTodoEdit(hwnd, std::string())) {
                    NativeRefreshEvents();
                    WindowRepaint();
                    SyncStart(false);
                }
            } else if (wParam == kHotkeyAdd) {
                // 클릭 통과·다른 창에 가린 상태에서도 일정을 넣을 수 있게(v1.0.15)
                dc::Date day = g_app.selected.valid() ? g_app.selected : TodayOf();
                if (DialogAddEvent(hwnd, day)) {
                    NativeRefreshEvents();
                    WindowRepaint();
                    SyncStart(false);
                }
            } else if (wParam == kHotkeySearch) {
                // v1.0.32 — 어디서든 일정 검색(바탕화면 고정·클릭 통과 중에도)
                NativeActivate(NA_SEARCH, std::string(), 0);
            }
            return 0;

        case WM_KEYDOWN: {
            // v1.0.32 — 창에 초점이 있을 때 Ctrl+F 로도 검색을 연다
            //   (Ctrl+Alt+F 는 다른 창이 앞에 있어도 듣는 전역 단축키)
            if (wParam == 'F' && (GetKeyState(VK_CONTROL) & 0x8000) != 0) {
                NativeActivate(NA_SEARCH, std::string(), 0);
                return 0;
            }
            break;
        }

        case WM_TIMER:
            if (wParam == DC_TIMER_CLOCK) {
                static dc::Date lastToday = TodayOf();
                dc::Date now = TodayOf();
                if (!(now == lastToday)) {
                    lastToday = now;
                    NativeRefreshEvents();
                    LogLine(L"날짜가 바뀌었습니다 — 달력을 다시 그립니다");
                }
                WindowRepaint();
            } else if (wParam == DC_TIMER_SYNC) {
                if (app.session.valid() && !app.syncBusy && !app.exiting) SyncStart(false);
            } else if (wParam == DC_TIMER_NOTIFY) {
                // v1.0.38 — 일정·할 일 알림 시각이 됐는지 본다(20초마다).
                NotifyCheckNow();
            } else if (wParam == DC_TIMER_FIRSTLOGIN) {
                KillTimer(hwnd, DC_TIMER_FIRSTLOGIN);
                if (g_app.session.valid() || g_app.exiting) return 0;
                if (DialogLogin(hwnd)) {
                    SyncStart(true);
                    TrayUpdateTip();
                } else {
                    LogLine(L"첫 로그인 창을 닫았습니다 — 설정(⚙)에서 다시 로그인할 수 있습니다");
                }
                WindowRepaint();
            } else if (wParam == DC_TIMER_FLASH) {
                KillTimer(hwnd, DC_TIMER_FLASH);
                WindowRepaint();
            } else if (wParam == DC_TIMER_TOAST) {
                KillTimer(hwnd, DC_TIMER_TOAST);
                app.toast.clear();
                WindowRepaint();
            } else if (wParam == DC_TIMER_HIGHLIGHT) {
                // v1.0.32 — 검색에서 찾은 일정의 강조를 걷는다(6초)
                KillTimer(hwnd, DC_TIMER_HIGHLIGHT);
                app.highlightId.clear();
                app.highlightUntil = 0;
                WindowRepaint();
            } else if (wParam == DC_TIMER_STARTUP_RETRY) {
                // v1.0.25 — 부팅 직후 바탕화면이 준비되기를 기다렸다가 다시 붙인다.
                KillTimer(hwnd, DC_TIMER_STARTUP_RETRY);
                if (!app.bootPinRetry) return 0;
                const int want = app.st.mode;
                app.st.mode = MODE_DESKTOP;   // 고정 모드로 다시 시도(설정 값은 처음부터 고정이었다)
                WindowApplyMode(false);
                if (app.pinnedDesktop) {
                    app.bootPinRetry = false;
                    app.startupRetries = 0;
                    LogLine(L"부팅 자동 실행: 바탕화면에 붙였습니다(재시도 성공)");
                    StartupLog(L"부팅 재시도 성공");
                } else {
                    app.bootPinRetry = false;
                    LogLine(L"부팅 자동 실행: 바탕화면에 붙이지 못했습니다(재시도 %d회) — '%s'로 둡니다",
                            app.startupRetries, ModeLabel(want));
                    StartupLog(L"부팅 재시도 실패");
                }
            }
            return 0;

        case WM_DC_TRAY: {
            UINT ev = LOWORD(lParam);
            if (ev == WM_LBUTTONUP || ev == WM_LBUTTONDBLCLK) {
                RECT rc;
                GetWindowRect(hwnd, &rc);
                RECT work;
                SystemParametersInfoW(SPI_GETWORKAREA, 0, &work, 0);
                bool onScreen = rc.right > work.left + 40 && rc.left < work.right - 40 &&
                                rc.bottom > work.top + 20 && rc.top < work.bottom - 20;
                if (!IsWindowVisible(hwnd) || !onScreen) {
                    WindowRescue(L"트레이 아이콘 누름 — 창이 보이지 않는 상태");
                } else {
                    ShowWindow(hwnd, SW_SHOWNORMAL);
                    SetForegroundWindow(hwnd);
                }
            } else if (ev == WM_RBUTTONUP || ev == WM_CONTEXTMENU) {
                POINT pt;
                GetCursorPos(&pt);
                ShowMenuAt(pt.x, pt.y);
            }
            return 0;
        }

        case WM_DC_SYNC_DONE: {
            SyncHandleOutcome(reinterpret_cast<SyncOutcome*>(lParam));
            return 0;
        }

        case WM_DC_RT_SYNC: {
            // v1.0.37 — 실시간(WebSocket)으로 서버 행이 바뀌었다 → 곧바로 pull & 화면 갱신.
            //   동기화 중이면 끝나는 대로 한 번 더 받도록 표시만 해 둔다.
            if (app.session.valid() && !app.exiting) {
                if (app.syncBusy) {
                    app.rtSyncPending = true;
                } else {
                    SyncStart(false);
                }
            }
            return 0;
        }

        case WM_DC_RESCUE:
            WindowRescue(L"사용자가 보이게 복구를 요청함");
            return 0;

        case WM_DC_SHOW: {
            // v1.0.33 — 두 번 실행(부팅 때 Run 키 + 시작프로그램 바로가기)에서 두 번째 프로세스가
            //   보내는 알림은 **창만 앞으로** 보낸다. 설정(위치·크기·투명도·배치)은 건드리지 않는다.
            //   v1.0.32 까지는 여기서 WM_DC_RESCUE(보이게 복구)를 보낸는데,
            //   그 함수가 투명도 100% · 일반 창 · 기본 자리로 되돌리고 **그대로 저장**해서
            //   부팅할 때마다 사용자 설정이 초기값이 되었다(제보 증상의 주원인).
            LogLine(L"이미 실행 중 — 창을 비롛하게 앞으로 보여 줍니다(설정은 그대로)");
            if (app.st.mode != MODE_DESKTOP) {
                ShowWindow(hwnd, SW_SHOWNORMAL);
                SetForegroundWindow(hwnd);
            } else {
                WindowApplyClickThrough();
                WindowRepaint();
            }
            SetStatus(L"바탕화면 달력이 이미 실행 중입니다 — 설정은 그대로 두었습니다", 2600);
            TrayUpdateTip();
            return 0;
        }

        case WM_DISPLAYCHANGE: {
            // v1.0.33 — 두 가지를 고쳤다.
            //   v1.0.32: 창이 화면 밖으로 보이면 SettingsResetWindow() — 크기·자리를 **기본값**으로
            //     되돌리고 저장했다. 부팅 직후 작업 영역이 아직 이상할 때 이 길로 들어가면서
            //     사용자의 위치·크기가 초기값이 됐다.
            //   이제: (①) 작업 영역을 민을 수 없으면 아무 것도 안 한다.
            //        (②) 저장 사각형을 지키는 중이면(부팅 직후 화면이 작았다) 화면에 들어오는
            //            순간 **저장값으로 되돌린다**.
            //        (③) 그 외에는 지금 창을 화면 안으로만 밀다(기본값으로 되돌리지 않는다).
            const vc::WinRect bounds = VirtualScreenRect();
            const vc::WinRect live =
                vc::WinRectOf(app.st.x, app.st.y, app.st.x + app.st.w, app.st.y + app.st.h);
            const stc::DisplayPlan plan = stc::PlanDisplayChange(
                g_app.savedGeometry, live, bounds, Dp(380), Dp(520), g_app.geomGuarded);
            if (!plan.usable) {
                LogLine(L"모니터 구성 변경 — 화면 영역이 아직 정상이 아닙니다(%dx%d @%d,%d) · "
                        L"창 사각형은 그대로 둔니다",
                        bounds.w(), bounds.h(), bounds.l, bounds.t);
                return 0;
            }
            if (plan.clearGuard) {
                g_app.geomGuarded = false;
                g_app.geomRefitPending = false;
                app.st.x = plan.apply.l;
                app.st.y = plan.apply.t;
                app.st.w = plan.apply.w();
                app.st.h = plan.apply.h();
                SetWindowPos(hwnd, HWND_TOP, app.st.x, app.st.y, app.st.w, app.st.h,
                             SWP_NOACTIVATE | SWP_SHOWWINDOW);
                SettingsSave();
                LogLine(L"모니터 구성 변경 — 저장해 둔 창 사각형 %dx%d @%d,%d 로 되돌렸습니다",
                        app.st.w, app.st.h, app.st.x, app.st.y);
                return 0;
            }
            if (!(plan.apply.l == live.l && plan.apply.t == live.t && plan.apply.w() == live.w() &&
                  plan.apply.h() == live.h())) {
                app.st.x = plan.apply.l;
                app.st.y = plan.apply.t;
                app.st.w = plan.apply.w();
                app.st.h = plan.apply.h();
                SetWindowPos(hwnd, HWND_TOP, app.st.x, app.st.y, app.st.w, app.st.h,
                             SWP_NOACTIVATE | SWP_SHOWWINDOW);
                if (g_app.geomGuarded) {
                    LogLine(L"모니터 구성 변경 — 지금 화면에만 맞쳤습니다: %dx%d @%d,%d (저장값 유지)",
                            app.st.w, app.st.h, app.st.x, app.st.y);
                } else {
                    SettingsSave();
                    LogLine(L"모니터 구성 변경 — 창을 화면 안으로 되돌렸습니다: %dx%d @%d,%d",
                            app.st.w, app.st.h, app.st.x, app.st.y);
                }
            }
            return 0;
        }

        case WM_MOVE:
            if (!IsIconic(hwnd)) {
                RECT rc;
                GetWindowRect(hwnd, &rc);
                app.st.x = rc.left;
                app.st.y = rc.top;
            }
            return 0;

        case WM_EXITSIZEMOVE:
            SettingsSave();
            return 0;

        case WM_COMMAND:
            HandleMenuCommand(static_cast<int>(LOWORD(wParam)));
            return 0;

        case WM_QUERYENDSESSION:
            // v1.0.33 — Windows 종료·재부팅 직전에 마지막 설정을 한 번 더 남긴다.
            //   (설정은 바꿀 때마다 저장하지만, 종료 경로에서 한 번 더 확실히 둔다.)
            LogLine(L"Windows 종료·재부팅 요청 — 설정을 저장합니다 (%s)",
                    (lParam & ENDSESSION_LOGOFF) ? L"로그오프" : L"종료·재시작");
            SettingsSave();
            if (app.docLoaded && (app.docDirty || app.todoDirty)) StoreSaveDoc();
            return TRUE;

        case WM_ENDSESSION:
            if (wParam) {
                app.exiting = true;
                LogLine(L"Windows 세션이 끝납니다 — 설정을 마지막으로 저장합니다");
                SettingsSave();
                if (app.docLoaded && (app.docDirty || app.todoDirty)) StoreSaveDoc();
            }
            return 0;

        case WM_CLOSE:
            app.exiting = true;
            SettingsSave();
            DestroyWindow(hwnd);
            return 0;

        case WM_DESTROY:
            if (app.recreating) return 0;
            app.exiting = true;
            if (app.hotkeyRegistered) {
                UnregisterHotKey(hwnd, kHotkeyClickThrough);
                UnregisterHotKey(hwnd, kHotkeyRescue);
                UnregisterHotKey(hwnd, kHotkeyAdd);
                UnregisterHotKey(hwnd, kHotkeyTodo);
                UnregisterHotKey(hwnd, kHotkeySearch);
                app.hotkeyRegistered = false;
            }
            TrayRemove();
            PostQuitMessage(0);
            return 0;

        default:
            if (app.taskbarCreatedMsg && msg == app.taskbarCreatedMsg) {
                LogLine(L"탐색기 다시 시작 알림 받음");
                app.trayAdded = false;
                TrayAdd();
                if (app.st.mode == MODE_DESKTOP && IsWindow(hwnd)) {
                    if (!DesktopLayerPin(hwnd)) {
                        app.st.mode = MODE_TOP;
                        WindowApplyMode();
                    }
                    TrayUpdateTip();
                }
                WindowRepaint();
                return 0;
            }
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

bool CreateWindowInternal() {
    WNDCLASSEXW wc = {};
    wc.cbSize = sizeof(wc);
    wc.lpfnWndProc = WndProc;
    wc.hInstance = g_app.inst;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hIcon = g_app.icon;
    wc.hIconSm = g_app.iconSmall;
    wc.lpszClassName = kClassName;
    wc.style = CS_DBLCLKS;
    if (!RegisterClassExW(&wc)) {
        DWORD err = GetLastError();
        if (err != ERROR_CLASS_ALREADY_EXISTS) {
            LogLine(L"창 클래스 등록 실패: %lu", err);
            return false;
        }
    }

    // WS_EX_LAYERED 는 처음부터 — UpdateLayeredWindow 단일 경로.
    //   WS_EX_NOREDIRECTIONBITMAP 은 쓰지 않는다(둘은 함께 쓸 수 없다).
    // v1.0.18 — **WS_THICKFRAME 을 쓰지 않는다.**
    //   v1.0.17 은 WS_POPUP|WS_THICKFRAME 으로 만들고 WM_NCCALCSIZE 로 테두리를 지우려 했지만
    //   실기기 로그는 창 620x820 · 클라이언트 606x806(양옆 7px 테두리)이었다. 테두리가 남으면
    //   ① 그리는 UpdateLayeredWindow 가 클라이언트 크기로 **창을 줄이고**
    //   ② 오른쪽·아래 테두리 판정이 어긋난다. → 크기 조절은 우리가 하므로 테두리를 아예 만들지 않는다.
    DWORD exStyle = WS_EX_TOOLWINDOW | WS_EX_LAYERED;
    DWORD style = WS_POPUP | WS_MINIMIZEBOX;
    const int reqW = g_app.st.w;
    const int reqH = g_app.st.h;
    HWND hwnd = CreateWindowExW(exStyle, kClassName, L"바탕화면 달력", style, g_app.st.x, g_app.st.y,
                                reqW, reqH, nullptr, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        LogLine(L"창 생성 실패: %lu", GetLastError());
        return false;
    }
    g_app.hwnd = hwnd;

    // 둥근 모서리는 우리가 그린다 — DWM 이 한 번 더 깎지 않게.
    enum { DWMWA_WINDOW_CORNER_PREFERENCE_ = 33 };
    int pref = 1;   // DWMWCP_DONOTROUND
    DwmSetWindowAttribute(hwnd, DWMWA_WINDOW_CORNER_PREFERENCE_, &pref, sizeof(pref));

    LogLine(L"창 생성: 요청 %dx%d → 창 %dx%d @%d,%d exStyle=0x%08lX style=0x%08lX (레이어드 · UpdateLayeredWindow)",
            reqW, reqH, g_app.st.w, g_app.st.h, g_app.st.x, g_app.st.y, exStyle, style);
    {
        // v1.0.18 진단 — 창 사각형과 클라이언트가 같은지(테두리가 없는지) 한 번 찍어 둔다.
        RECT wr, cr;
        GetWindowRect(hwnd, &wr);
        GetClientRect(hwnd, &cr);
        POINT org = {0, 0};
        ClientToScreen(hwnd, &org);
        LogLine(L"창 사각형: 창 %dx%d · 클라이언트 %dx%d (클라이언트 원점 %d,%d)",
                static_cast<int>(wr.right - wr.left), static_cast<int>(wr.bottom - wr.top),
                static_cast<int>(cr.right - cr.left), static_cast<int>(cr.bottom - cr.top),
                static_cast<int>(org.x - wr.left), static_cast<int>(org.y - wr.top));
    }
    return true;
}

}  // namespace

bool WindowCreate() {
    if (!CreateWindowInternal()) return false;
    g_app.taskbarCreatedMsg = RegisterWindowMessageW(L"TaskbarCreated");
    WindowRegisterHotkey();
    return true;
}
