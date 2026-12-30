// 네이티브 대화상자 — 일정 추가 · 설정 · 로그인 (v1.0.15)
//
//   v1.0.14 실기기에서 드러난 세 가지를 먼저 고쳤다.
//     ① **버튼이 하나도 듣지 않던 것**
//        세 대화상자가 창 클래스 이름(`DesktopCalendarUiWnd`) 하나를 같이 썼는데,
//        RegisterClassExW 는 **처음 등록한 프로시저만** 기억한다. 첫 로그인 창의 LoginProc 이
//        등록된 뒤에 뜬 일정 추가·설정 창도 LoginProc 으로 메시지를 받아, WM_COMMAND 의
//        추가(2012)·취소(2013)를 아무도 처리하지 않았다(× 는 DefWindowProc 이 닫아 줘서 됐다).
//        → 이제 **대화상자마다 자기 창 클래스**를 쓴다(등록 결과의 프로시저까지 확인한다).
//     ② **제목 표시줄 요일 깨짐**(`12월 11일 (◎)`)
//        `swprintf(L"...(%s)", vc::WeekdayKoShort(...))` — MSVC 계열의 wide printf 에서
//        `%s` 는 **좁은(char) 문자열**이라 wchar_t* 를 바이트로 읽어 깨졌다.
//        → 문자열을 이어 붙여 만든다(`%ls` 도 쓰지 않는다).
//     ③ **라벨 잘림**(`종료 날`, `시작 시`)
//        라벨 폭을 Dp(62) 로 고정해 두어 "시작 날짜"가 잘렸다. → 글자를 실제로 재서 폭을 정한다.
//
//   그리고 디자인을 본체(일정수첩 v1.28 / 일정관리 v1.2.11)에 맞춰 다듬었다.
//     · 라이트/다크 테마 연동(배경·글자·테두리·강조색) · 라벨 뒤 회색 띠 제거(투명 배경)
//     · 둥근 입력칸(라운드 판 위에 테두리 없는 EDIT) · 둥근 버튼(직접 그린다)
//     · 분류는 **둥근 칩**(콤보 상자 대신, eventCategories 그대로)
//     · ESC / Enter / × / 취소 모두 확실히 닫힌다
#include "app.h"

#include <commctrl.h>
#include <commdlg.h>   // v1.0.29 — `+ 폰트 추가` 의 파일 열기 대화상자(GetOpenFileNameW)
#include <windowsx.h>
#include <dwmapi.h>
#include <uxtheme.h>

#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include "view_core.h"
#include "search_core.h"   // v1.0.32 — 일정 검색(순수 코드)
#include "notify_core.h"   // v1.0.38 — 알림 이름(ReminderLabelKo)

namespace {

// 대화상자마다 **다른** 창 클래스 — 하나를 같이 쓰면 첫 프로시저가 모든 창을 받는다(①).
const wchar_t* kUiClassAdd = L"DesktopCalendarUiAddW116";
const wchar_t* kUiClassSet = L"DesktopCalendarUiSetW116";
const wchar_t* kUiClassLogin = L"DesktopCalendarUiLoginW116";
const wchar_t* kUiClassTodo = L"DesktopCalendarUiTodoW116";
const wchar_t* kUiClassCat = L"DesktopCalendarUiCatW116";
const wchar_t* kUiClassSearch = L"DesktopCalendarUiSearchW132";   // v1.0.32 — 일정 검색

HFONT g_uiFont = nullptr;
HFONT g_uiFontBold = nullptr;
int g_uiDpi = 0;
int g_uiFace = -1;   // v1.0.26 — 글씨체가 바뀌면 대화상자 글꼴도 다시 만든다

HFONT UiFont(bool bold) {
    if (g_uiDpi == static_cast<int>(CurrentDpi()) && g_uiFace == UiFace() && g_uiFont) {
        return bold ? g_uiFontBold : g_uiFont;
    }
    if (g_uiFont) DeleteObject(g_uiFont);
    if (g_uiFontBold) DeleteObject(g_uiFontBold);
    g_uiFont = nullptr;
    g_uiFontBold = nullptr;
    LOGFONTW lf = {};
    lf.lfHeight = -Dp(13);
    // v1.0.20 — 대화상자도 앱과 같은 글씨체. v1.0.26 — 설정에서 고른 글씨체를 따른다.
    lf.lfWeight = UiFaceWeight(false);
    lf.lfQuality = CLEARTYPE_QUALITY;
    lf.lfCharSet = DEFAULT_CHARSET;
    wcscpy(lf.lfFaceName, UiFaceName(false));
    g_uiFont = CreateFontIndirectW(&lf);
    lf.lfWeight = UiFaceWeight(true);
    wcscpy(lf.lfFaceName, UiFaceName(true));
    g_uiFontBold = CreateFontIndirectW(&lf);
    if (!g_uiFont || !g_uiFontBold) {
        wcscpy(lf.lfFaceName, L"Malgun Gothic");
        lf.lfWeight = FW_NORMAL;
        if (!g_uiFont) g_uiFont = CreateFontIndirectW(&lf);
        lf.lfWeight = FW_BOLD;
        if (!g_uiFontBold) g_uiFontBold = CreateFontIndirectW(&lf);
    }
    g_uiDpi = static_cast<int>(CurrentDpi());
    g_uiFace = UiFace();
    return bold ? g_uiFontBold : g_uiFont;
}

// v1.0.26 — **이미 열려 있는** 대화상자의 글씨체를 바꾼다(설정 창에서 글씨체를 고른 즉시).
//   대화상자 안의 글꼴은 만들 때 한 번 정해지므로, 글꼴 캐시를 비우고 새 글꼴을 모든 자식
//   창에 다시 걸어 준다 — 설정 창 자체도 고른 글씨체로 바로 바뀐다.
void ReapplyDialogFont(HWND hwnd) {
    if (!hwnd) return;
    HFONT oldBold = g_uiFontBold;   // 어느 칸이 굵은 글씨였는지(지우기 전 핸들로 비교한다)
    g_uiDpi = 0;                    // 다음 UiFont() 가 새 글씨체로 다시 만들게 한다
    HFONT regular = UiFont(false);
    HFONT bold = UiFont(true);
    struct Ctx {
        HFONT oldBold, regular, bold;
    } ctx{oldBold, regular, bold};
    EnumChildWindows(
        hwnd,
        [](HWND child, LPARAM param) -> BOOL {
            Ctx* c = reinterpret_cast<Ctx*>(param);
            HFONT cur = reinterpret_cast<HFONT>(SendMessageW(child, WM_GETFONT, 0, 0));
            HFONT want = (c->oldBold && cur == c->oldBold) ? c->bold : c->regular;
            SendMessageW(child, WM_SETFONT, reinterpret_cast<WPARAM>(want), TRUE);
            return TRUE;
        },
        reinterpret_cast<LPARAM>(&ctx));
    InvalidateRect(hwnd, nullptr, TRUE);
}

// ── 테마 ─────────────────────────────────────────────
//   대화상자는 **불투명 카드**다 — 달력의 투명도와 상관없이 테마(라이트/다크)와
//   사용자가 고른 글자색을 따른다.
struct UiTheme {
    bool dark = true;
    vc::VColor bg, field, text, muted, line, accent, onAccent, soft, chipText;
};

UiTheme g_theme;
HBRUSH g_brushBg = nullptr;
HBRUSH g_brushField = nullptr;
HWND g_selectedChip = nullptr;   // 지금 고른 분류 칩(OWNERDRAW 는 BM_GETCHECK 가 없다)

struct FieldRect {
    RECT rc;
    bool filled;
};

std::vector<FieldRect> g_fields;

void InitTheme() {
    const bool systemDark = SystemUsesDarkTheme();
    const bool dark = (g_app.st.theme == 2) || (g_app.st.theme == 0 && systemDark);
    vc::Palette p = vc::PaletteForViewEx(dark, 100, g_app.desktopDark, g_app.st.textColor);
    g_theme.dark = p.dark;
    g_theme.bg = p.bg1;
    // 입력칸은 배경보다 한 단계 다른 판 — 다크는 조금 밝게, 라이트는 아주 옅은 회색.
    g_theme.field = p.dark ? vc::VColor(p.bg1.r + 10, p.bg1.g + 11, p.bg1.b + 15)
                           : vc::VColor(246, 247, 251);
    g_theme.text = p.text;
    g_theme.muted = p.muted;
    g_theme.line = p.line;
    g_theme.accent = p.addBtn;
    g_theme.onAccent = vc::VColor(255, 255, 255);
    g_theme.soft = p.dark ? vc::VColor(p.bg1.r + 22, p.bg1.g + 23, p.bg1.b + 28)
                          : vc::VColor(236, 238, 246);
    g_theme.chipText = p.text;
}

void MakeBrushes() {
    if (g_brushBg) DeleteObject(g_brushBg);
    if (g_brushField) DeleteObject(g_brushField);
    g_brushBg = CreateSolidBrush(RGB(g_theme.bg.r, g_theme.bg.g, g_theme.bg.b));
    g_brushField = CreateSolidBrush(RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
}

// 대화상자가 겹칠 때(설정 → 로그인) 바깥 대화상자의 붓·필드·테마를 잃지 않도록 저장/복구한다.
//   v1.0.15: 처음엔 전역 하나만 써서, 로그인 창이 닫힐 때 설정 창의 붓까지 지워졌다.
struct UiState {
    HBRUSH bg = nullptr;
    HBRUSH field = nullptr;
    std::vector<FieldRect> fields;
    HWND chip = nullptr;
    UiTheme theme;
};

UiState TakeUi() {
    UiState s;
    s.bg = g_brushBg;
    s.field = g_brushField;
    s.fields = g_fields;
    s.chip = g_selectedChip;
    s.theme = g_theme;
    g_brushBg = nullptr;
    g_brushField = nullptr;
    g_fields.clear();
    g_selectedChip = nullptr;
    return s;
}

void PutUi(UiState& s) {
    if (g_brushBg) DeleteObject(g_brushBg);
    if (g_brushField) DeleteObject(g_brushField);
    g_brushBg = s.bg;
    g_brushField = s.field;
    g_fields = s.fields;
    g_selectedChip = s.chip;
    g_theme = s.theme;
    s.bg = nullptr;
    s.field = nullptr;
}


// 제목 표시줄·모서리 — 어두운 테마면 캡션도 어둡게(Windows 10 1809+ / 11).
void StyleDialogChrome(HWND hwnd) {
    typedef HRESULT(WINAPI * PFN_DwmSetWindowAttribute)(HWND, DWORD, LPCVOID, DWORD);
    static PFN_DwmSetWindowAttribute fn = nullptr;
    static bool tried = false;
    if (!tried) {
        tried = true;
        HMODULE dll = LoadLibraryW(L"dwmapi.dll");
        if (dll) {
            fn = reinterpret_cast<PFN_DwmSetWindowAttribute>(
                reinterpret_cast<void*>(GetProcAddress(dll, "DwmSetWindowAttribute")));
        }
    }
    if (!fn) return;
    enum { DWMWA_USE_IMMERSIVE_DARK_MODE_ = 20, DWMWA_WINDOW_CORNER_PREFERENCE_ = 33 };
    BOOL dark = g_theme.dark ? TRUE : FALSE;
    fn(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE_, &dark, sizeof(dark));
    int corner = 2;   // DWMWCP_ROUND
    fn(hwnd, DWMWA_WINDOW_CORNER_PREFERENCE_, &corner, sizeof(corner));
}

// 공용 컨트롤(콤보·날짜칸)은 OS 가 그린다 —되는 데까지 어둡게 맞춰 본다.
void ThemeCommonControl(HWND hwnd, const wchar_t* darkTheme) {
    if (!g_theme.dark) return;
    typedef HRESULT(WINAPI * PFN_SetWindowTheme)(HWND, LPCWSTR, LPCWSTR);
    static PFN_SetWindowTheme fn = nullptr;
    static bool tried = false;
    if (!tried) {
        tried = true;
        HMODULE dll = LoadLibraryW(L"uxtheme.dll");
        if (dll) {
            fn = reinterpret_cast<PFN_SetWindowTheme>(
                reinterpret_cast<void*>(GetProcAddress(dll, "SetWindowTheme")));
        }
    }
    if (fn) fn(hwnd, darkTheme, nullptr);
}

void ApplyUiFont(HWND h, bool bold = false) {
    SendMessageW(h, WM_SETFONT, reinterpret_cast<WPARAM>(UiFont(bold)), TRUE);
}

int TextPx(const wchar_t* text, HFONT font) {
    HDC dc = GetDC(nullptr);
    if (!dc) return Dp(40);
    HGDIOBJ old = SelectObject(dc, font);
    SIZE sz = {0, 0};
    GetTextExtentPoint32W(dc, text, static_cast<int>(wcslen(text)), &sz);
    SelectObject(dc, old);
    ReleaseDC(nullptr, dc);
    return sz.cx;
}

bool RegisterDialogClass(const wchar_t* name, WNDPROC proc) {
    WNDCLASSEXW wc = {};
    wc.cbSize = sizeof(wc);
    wc.lpfnWndProc = proc;
    wc.hInstance = g_app.inst;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hIcon = g_app.icon;
    wc.lpszClassName = name;
    wc.hbrBackground = nullptr;   // 배경은 우리가 WM_ERASEBKGND 에서 칠한다
    wc.style = CS_DBLCLKS;
    if (!RegisterClassExW(&wc)) {
        if (GetLastError() != ERROR_CLASS_ALREADY_EXISTS) return false;
        // 이미 있으면 **그 프로시저가 같은지** 확인한다(①의 재발 방지).
        WNDCLASSEXW got = {};
        got.cbSize = sizeof(got);
        if (!GetClassInfoExW(g_app.inst, name, &got)) return false;
        if (got.lpfnWndProc != proc) {
            LogLine(L"대화상자 창 클래스 충돌: %s (등록된 프로시저가 다릅니다)", name);
            return false;
        }
    }
    return true;
}

// ── 컨트롤 만들기 ────────────────────────────────────
HWND Label(HWND parent, const wchar_t* text, int x, int y, int w, int h, bool bold = false) {
    HWND hwnd = CreateWindowExW(0, L"STATIC", text, WS_CHILD | WS_VISIBLE | SS_LEFT, x, y, w, h,
                                parent, nullptr, g_app.inst, nullptr);
    ApplyUiFont(hwnd, bold);
    return hwnd;
}

// 둥근 판 위에 얹는 **테두리 없는** 입력칸. 판은 부모가 WM_PAINT 에서 그린다.
HWND Edit(HWND parent, int id, const wchar_t* text, const RECT& field, DWORD extra = 0,
          bool multiline = false) {
    const int insetX = Dp(11);
    const int insetY = multiline ? Dp(8) : Dp(5);
    DWORD style = WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_LEFT;
    if (multiline) {
        style |= ES_MULTILINE | ES_AUTOVSCROLL | ES_WANTRETURN | WS_VSCROLL;
    } else {
        style |= ES_AUTOHSCROLL;
    }
    HWND hwnd = CreateWindowExW(0, L"EDIT", text, style | extra, field.left + insetX,
                                field.top + insetY,
                                std::max<int>(Dp(20), static_cast<int>(field.right - field.left) - insetX * 2),
                                std::max<int>(Dp(16), static_cast<int>(field.bottom - field.top) - insetY * 2), parent,
                                reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)), g_app.inst,
                                nullptr);
    ApplyUiFont(hwnd);
    return hwnd;
}

enum BtnStyle { BtnPrimary = 1, BtnSecondary = 2, BtnChip = 3, BtnCheck = 4, BtnDay = 5, BtnToggle = 6 };

// 버튼 — 직접 그린다(둥근 모서리). BS_OWNERDRAW 는 부모의 WM_DRAWITEM 이 그린다.
HWND Button(HWND parent, int id, const wchar_t* text, const RECT& rc, BtnStyle style) {
    HWND hwnd = CreateWindowExW(0, L"BUTTON", text,
                                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_OWNERDRAW, rc.left,
                                rc.top, rc.right - rc.left, rc.bottom - rc.top, parent,
                                reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)), g_app.inst,
                                nullptr);
    ApplyUiFont(hwnd);
    SetWindowLongPtrW(hwnd, GWLP_USERDATA, style);
    return hwnd;
}

// ── 체크 상태를 스스로 보관하는 오너드로우 단추 (v1.0.17) ───────────
//   **Win32 `BS_OWNERDRAW` 단추는 BM_GETCHECK/BM_SETCHECK 상태를 스스로 토글·보관하지 않는다.**
//   v1.0.16 은 `BS_AUTOCHECKBOX | BS_OWNERDRAW` 로 만들었는데, 단추 스타일의 아래 4비트에서
//   OWNERDRAW(0x0B)가 AUTOCHECKBOX(0x03)를 덮어 써서 **자동 체크 기능이 사라졌다**.
//   그래서 실기기에서 모든 체크박스가 빈 네모로만 보이고, 눌러도 체크가 되지 않았으며,
//   설정 창이 읽는 BM_GETCHECK 도 늘 '안 됨'이었다(24절기·할 일 패널이 켜져 있어도 빈 네모).
//   → 단추마다 작은 상태를 붙이고(SetWindowSubclass),
//      ① BM_SETCHECK / BM_GETCHECK 를 우리가 처리한다(초기값·코드에서 켜기 모두 동작)
//      ② 누르면(마우스·스페이스) 우리가 상태를 토글한 뒤 단추에 넘겨 BN_CLICKED 를 그대로 보낸다
struct OwnCheckState {
    int kind = 0;    // BtnStyle (BtnCheck · BtnDay)
    int check = BST_UNCHECKED;
};

LRESULT CALLBACK OwnCheckProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam,
                              UINT_PTR idSubclass, DWORD_PTR ref) {
    OwnCheckState* st = reinterpret_cast<OwnCheckState*>(ref);
    switch (msg) {
        case BM_SETCHECK:
            if (st) {
                st->check = static_cast<int>(wParam);
                InvalidateRect(hwnd, nullptr, TRUE);
            }
            return 0;
        case BM_GETCHECK:
            return st ? st->check : BST_UNCHECKED;
        case WM_LBUTTONUP: {
            if (st && st->kind == BtnCheck && IsWindowEnabled(hwnd)) {
                POINT pt{GET_X_LPARAM(lParam), GET_Y_LPARAM(lParam)};
                RECT rc;
                GetClientRect(hwnd, &rc);
                if (PtInRect(&rc, pt)) {   // 단추 안에서 떼었을 때만 (밖으로 끌어 나가 취소한 경우 제외)
                    st->check = (st->check == BST_CHECKED) ? BST_UNCHECKED : BST_CHECKED;
                    InvalidateRect(hwnd, nullptr, TRUE);
                }
            }
            break;   // 단추가 부모에게 BN_CLICKED 를 보내도록 그대로 넘긴다
        }
        case WM_KEYUP:
            if (st && st->kind == BtnCheck && wParam == VK_SPACE && IsWindowEnabled(hwnd)) {
                st->check = (st->check == BST_CHECKED) ? BST_UNCHECKED : BST_CHECKED;
                InvalidateRect(hwnd, nullptr, TRUE);
            }
            break;
        case WM_NCDESTROY:
            RemoveWindowSubclass(hwnd, OwnCheckProc, idSubclass);
            delete st;
            break;
        default:
            break;
    }
    return DefSubclassProc(hwnd, msg, wParam, lParam);
}

void AttachOwnCheck(HWND hwnd, int kind, int check) {
    if (!hwnd) return;
    OwnCheckState* st = new OwnCheckState();
    st->kind = kind;
    st->check = check;
    SetWindowSubclass(hwnd, OwnCheckProc, 1, reinterpret_cast<DWORD_PTR>(st));
    InvalidateRect(hwnd, nullptr, TRUE);   // 붙이기 전에 한 번 그렸어도 상태대로 다시 그린다
}

// 체크박스 (v1.0.16 개요 · v1.0.17 상태 보관) — 다크 테마에서도 읽히도록 직접 그린다.
HWND Check(HWND parent, int id, const wchar_t* text, int x, int y, int w, int h, bool on) {
    HWND hwnd = CreateWindowExW(0, L"BUTTON", text,
                                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_OWNERDRAW, x, y, w, h,
                                parent,
                                reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)), g_app.inst,
                                nullptr);
    ApplyUiFont(hwnd);
    SetWindowLongPtrW(hwnd, GWLP_USERDATA, BtnCheck);
    AttachOwnCheck(hwnd, BtnCheck, on ? BST_CHECKED : BST_UNCHECKED);
    return hwnd;
}

// 체크박스의 폭 — 상자(16) + 간격(8) + 실제 글자 폭. 라벨이 잘리거나 겹치지 않게 한다.
int CheckWidth(const wchar_t* text) {
    HFONT font = UiFont(false);
    return Dp(16) + Dp(8) + TextPx(text, font) + Dp(4);
}

// v1.0.35 — 알약 모양 **고르기 단추**(반복 칩·요일 칸). 체크 상태는 단추가 스스로 들고 있고
//   (BM_SETCHECK/BM_GETCHECK), 누를 때 상태를 바꾸는 것은 창이 한다.
HWND ToggleChip(HWND parent, int id, const wchar_t* text, const RECT& rc, bool on) {
    HWND hwnd = CreateWindowExW(0, L"BUTTON", text,
                                WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_OWNERDRAW, rc.left,
                                rc.top, rc.right - rc.left, rc.bottom - rc.top, parent,
                                reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)), g_app.inst,
                                nullptr);
    ApplyUiFont(hwnd);
    SetWindowLongPtrW(hwnd, GWLP_USERDATA, BtnToggle);
    AttachOwnCheck(hwnd, BtnToggle, on ? BST_CHECKED : BST_UNCHECKED);
    return hwnd;
}

HWND Combo(HWND parent, int id, int x, int y, int w, int h) {
    HWND hwnd = CreateWindowExW(0, L"COMBOBOX", nullptr,
                                WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
                                x, y, w, h, parent,
                                reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)), g_app.inst,
                                nullptr);
    ApplyUiFont(hwnd);
    ThemeCommonControl(hwnd, L"DarkMode_CFD");
    return hwnd;
}

void ComboAdd(HWND combo, const std::wstring& text, intptr_t data) {
    LRESULT i = SendMessageW(combo, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(text.c_str()));
    if (i >= 0) SendMessageW(combo, CB_SETITEMDATA, static_cast<WPARAM>(i), static_cast<LPARAM>(data));
}

int ComboIndexById(HWND combo, intptr_t want) {
    int n = static_cast<int>(SendMessageW(combo, CB_GETCOUNT, 0, 0));
    for (int i = 0; i < n; i++) {
        if (SendMessageW(combo, CB_GETITEMDATA, static_cast<WPARAM>(i), 0) == static_cast<LPARAM>(want))
            return i;
    }
    return 0;
}

intptr_t ComboData(HWND combo) {
    int i = static_cast<int>(SendMessageW(combo, CB_GETCURSEL, 0, 0));
    if (i < 0) return 0;
    return static_cast<intptr_t>(SendMessageW(combo, CB_GETITEMDATA, static_cast<WPARAM>(i), 0));
}

std::wstring TextOf(HWND hwnd) {
    int n = GetWindowTextLengthW(hwnd);
    std::wstring s(static_cast<size_t>(n) + 1, L'\0');
    int got = GetWindowTextW(hwnd, &s[0], n + 1);
    s.resize(static_cast<size_t>(got));
    return s;
}

bool Checked(HWND box) { return SendMessageW(box, BM_GETCHECK, 0, 0) == BST_CHECKED; }

// 한 대화상자가 떠 있는 동안 WM_PAINT·WM_CTLCOLOR 를 처리한다.
void PaintDialogBackground(HWND hwnd) {
    PAINTSTRUCT ps;
    HDC dc = BeginPaint(hwnd, &ps);
    RECT rc;
    GetClientRect(hwnd, &rc);
    HBRUSH bg = CreateSolidBrush(RGB(g_theme.bg.r, g_theme.bg.g, g_theme.bg.b));
    FillRect(dc, &rc, bg);
    DeleteObject(bg);

    // 둥근 입력칸 판 — EDIT 은 테두리 없이 그 안에 앉아 이음매가 보이지 않는다.
    for (const auto& f : g_fields) {
        HBRUSH fill = CreateSolidBrush(RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
        HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                             RGB(g_theme.line.r, g_theme.line.g, g_theme.line.b));
        HGDIOBJ oldB = SelectObject(dc, fill);
        HGDIOBJ oldP = SelectObject(dc, pen);
        RoundRect(dc, f.rc.left, f.rc.top, f.rc.right, f.rc.bottom, Dp(11), Dp(11));
        SelectObject(dc, oldB);
        SelectObject(dc, oldP);
        DeleteObject(fill);
        DeleteObject(pen);
    }
    EndPaint(hwnd, &ps);
}

// OWNERDRAW 버튼 — 둥근 모서리·테마색. 포커스는 안쪽 1px 선으로만 보여 준다.
void DrawOwnButton(const DRAWITEMSTRUCT* dis) {
    if (!dis) return;
    const BtnStyle style =
        static_cast<BtnStyle>(GetWindowLongPtrW(dis->hwndItem, GWLP_USERDATA));
    const bool pressed = (dis->itemState & ODS_SELECTED) != 0;
    const bool disabled = (dis->itemState & ODS_DISABLED) != 0;
    const bool focused = (dis->itemState & ODS_FOCUS) != 0;
    RECT rc = dis->rcItem;
    HDC dc = dis->hDC;

    // ── 체크박스·달력 날짜 단추 (v1.0.16) ───────────────
    if (style == BtnCheck || style == BtnDay) {
        if (g_brushBg) FillRect(dc, &rc, g_brushBg);
        const int check = static_cast<int>(SendMessageW(dis->hwndItem, BM_GETCHECK, 0, 0));
        wchar_t text[128] = {0};
        GetWindowTextW(dis->hwndItem, text, 128);
        SetBkMode(dc, TRANSPARENT);
        HGDIOBJ oldFont = SelectObject(dc, UiFont(style == BtnDay && check == BST_CHECKED));
        if (style == BtnCheck) {
            const int box = Dp(16);
            const int top = rc.top + (rc.bottom - rc.top - box) / 2;
            RECT b{rc.left, top, rc.left + box, top + box};
            const vc::VColor fillC =
                (check == BST_CHECKED) ? g_theme.accent : g_theme.field;
            const vc::VColor lineC = (check == BST_CHECKED) ? g_theme.accent
                                                          : (disabled ? g_theme.soft : g_theme.line);
            HBRUSH brush = CreateSolidBrush(RGB(fillC.r, fillC.g, fillC.b));
            HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)), RGB(lineC.r, lineC.g, lineC.b));
            HGDIOBJ oldB = SelectObject(dc, brush);
            HGDIOBJ oldP = SelectObject(dc, pen);
            RoundRect(dc, b.left, b.top, b.right, b.bottom, Dp(4), Dp(4));
            SelectObject(dc, oldB);
            SelectObject(dc, oldP);
            DeleteObject(brush);
            DeleteObject(pen);
            if (check == BST_CHECKED) {
                HPEN cp = CreatePen(PS_SOLID, std::max(2, Dp(2)), RGB(255, 255, 255));
                HGDIOBJ oldCp = SelectObject(dc, cp);
                MoveToEx(dc, b.left + box * 24 / 100, b.top + box * 52 / 100, nullptr);
                LineTo(dc, b.left + box * 43 / 100, b.top + box * 71 / 100);
                LineTo(dc, b.left + box * 77 / 100, b.top + box * 31 / 100);
                SelectObject(dc, oldCp);
                DeleteObject(cp);
            }
            SetTextColor(dc, RGB((disabled ? g_theme.muted : g_theme.text).r,
                                 (disabled ? g_theme.muted : g_theme.text).g,
                                 (disabled ? g_theme.muted : g_theme.text).b));
            RECT tr = rc;
            tr.left = b.right + Dp(8);
            DrawTextW(dc, text, -1, &tr,
                      DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS);
            if (focused) {
                HPEN fp = CreatePen(PS_DOT, 1, RGB(g_theme.accent.r, g_theme.accent.g, g_theme.accent.b));
                HGDIOBJ oldFp = SelectObject(dc, fp);
                HGDIOBJ oldFb = SelectObject(dc, GetStockObject(NULL_BRUSH));
                Rectangle(dc, rc.left + 1, rc.top + 1, rc.right - 1, rc.bottom - 1);
                SelectObject(dc, oldFp);
                SelectObject(dc, oldFb);
                DeleteObject(fp);
            }
            SelectObject(dc, oldFont);
            return;
        }
        // BtnDay — 달력의 날짜 하나
        const bool selected = check == BST_CHECKED;
        const bool today = check == BST_INDETERMINATE;
        const vc::VColor fillC = selected ? g_theme.accent : g_theme.bg;
        const vc::VColor lineC = selected ? g_theme.accent : g_theme.line;
        HBRUSH brush = CreateSolidBrush(RGB(fillC.r, fillC.g, fillC.b));
        HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)), RGB(lineC.r, lineC.g, lineC.b));
        HGDIOBJ oldB = SelectObject(dc, brush);
        HGDIOBJ oldP = SelectObject(dc, pen);
        RoundRect(dc, rc.left + 1, rc.top + 1, rc.right - 1, rc.bottom - 1, Dp(6), Dp(6));
        SelectObject(dc, oldB);
        SelectObject(dc, oldP);
        DeleteObject(brush);
        DeleteObject(pen);
        if (today && !selected) {
            HPEN tp = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                                RGB(g_theme.accent.r, g_theme.accent.g, g_theme.accent.b));
            HGDIOBJ oldTp = SelectObject(dc, tp);
            HGDIOBJ oldTb = SelectObject(dc, GetStockObject(NULL_BRUSH));
            RoundRect(dc, rc.left + 1, rc.top + 1, rc.right - 1, rc.bottom - 1, Dp(6), Dp(6));
            SelectObject(dc, oldTp);
            SelectObject(dc, oldTb);
            DeleteObject(tp);
        }
        const vc::VColor txtC = selected ? g_theme.onAccent : (disabled ? g_theme.muted : g_theme.text);
        SetTextColor(dc, RGB(txtC.r, txtC.g, txtC.b));
        RECT tr = rc;
        DrawTextW(dc, text, -1, &tr, DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
        SelectObject(dc, oldFont);
        return;
    }

    const bool chip = (style == BtnChip || style == BtnToggle);
    vc::VColor fill = g_theme.bg;
    vc::VColor textColor = g_theme.text;
    vc::VColor border = g_theme.line;
    bool drawBorder = true;
    if (style == BtnPrimary) {
        fill = g_theme.accent;
        textColor = g_theme.onAccent;
        drawBorder = false;
    } else if (style == BtnSecondary) {
        fill = g_theme.soft;
        textColor = g_theme.text;
    } else if (style == BtnToggle) {
        /* v1.0.35 — 알약 모양 **고르기 단추**(반복·요일). `BtnChip` 과 달리 상태를 단추가 들고 있다
           (BM_GETCHECK) — 같은 창에서 여러 고르기(분류 칩 + 반복 칩)가 서로를 지우지 않는다. */
        const bool on = SendMessageW(dis->hwndItem, BM_GETCHECK, 0, 0) == BST_CHECKED;
        fill = on ? g_theme.soft : g_theme.bg;
        textColor = on ? g_theme.accent : g_theme.muted;
        border = on ? g_theme.accent : g_theme.line;
        drawBorder = true;
    }
    if (chip && style == BtnChip) {
        // 칩은 "지금 고른 분류"만 채운다 — OWNERDRAW 푸시버튼은 BM_GETCHECK 상태가 없다.
        const bool on = (dis->hwndItem == g_selectedChip);
        fill = on ? g_theme.accent : g_theme.bg;
        textColor = on ? g_theme.onAccent : g_theme.muted;
        border = on ? g_theme.accent : g_theme.line;
        drawBorder = !on;
    }
    if (pressed) {
        fill = vc::VColor((fill.r * 85) / 100, (fill.g * 85) / 100, (fill.b * 85) / 100);
    }
    if (disabled) {
        fill = g_theme.soft;
        textColor = g_theme.muted;
    }

    // 둥근 모서리 **밖**에 남은 이전 그림을 지운다(호버·누름 때 잔상 방지)
    if (g_brushBg) FillRect(dc, &rc, g_brushBg);

    HBRUSH brush = CreateSolidBrush(RGB(fill.r, fill.g, fill.b));
    HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                         RGB(border.r, border.g, border.b));
    HGDIOBJ oldB = SelectObject(dc, brush);
    HGDIOBJ oldP = SelectObject(dc, drawBorder ? pen : GetStockObject(NULL_PEN));
    const int radius = chip ? (rc.bottom - rc.top) : Dp(9);
    RoundRect(dc, rc.left, rc.top, rc.right, rc.bottom, radius, radius);
    SelectObject(dc, oldB);
    SelectObject(dc, oldP);
    DeleteObject(brush);
    DeleteObject(pen);

    if (focused && !chip) {
        HPEN fp = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                            RGB(g_theme.accent.r, g_theme.accent.g, g_theme.accent.b));
        HGDIOBJ oldFp = SelectObject(dc, fp);
        HGDIOBJ oldFb = SelectObject(dc, GetStockObject(NULL_BRUSH));
        RoundRect(dc, rc.left + Dp(2), rc.top + Dp(2), rc.right - Dp(2), rc.bottom - Dp(2),
                  Dp(8), Dp(8));
        SelectObject(dc, oldFp);
        SelectObject(dc, oldFb);
        DeleteObject(fp);
    }

    wchar_t text[128] = {0};
    GetWindowTextW(dis->hwndItem, text, 128);
    SetBkMode(dc, TRANSPARENT);
    SetTextColor(dc, RGB(textColor.r, textColor.g, textColor.b));
    HGDIOBJ oldFont = SelectObject(dc, UiFont(style == BtnPrimary));
    RECT tr = rc;
    if (chip) tr.left += Dp(4);
    DrawTextW(dc, text, -1, &tr, DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
    SelectObject(dc, oldFont);
}

// 모달처럼 한 창이 닫힐 때까지 메시지를 돌린다(다른 창의 메시지도 함께 처리된다).
void RunModal(HWND hwnd, HWND owner) {
    if (owner) EnableWindow(owner, FALSE);
    ShowWindow(hwnd, SW_SHOW);
    UpdateWindow(hwnd);
    MSG msg;
    while (IsWindow(hwnd) && GetMessageW(&msg, nullptr, 0, 0)) {
        if (!IsDialogMessageW(hwnd, &msg)) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
    }
    if (owner && IsWindow(owner)) {
        EnableWindow(owner, TRUE);
        InvalidateRect(owner, nullptr, TRUE);   // 겹쳤던 동안 가려진 부분을 다시 그린다
        SetForegroundWindow(owner);
    }
}

void CenterOn(HWND hwnd, HWND owner, int w, int h) {
    RECT rc;
    if (owner) {
        GetWindowRect(owner, &rc);
    } else {
        SystemParametersInfoW(SPI_GETWORKAREA, 0, &rc, 0);
    }
    int x = rc.left + ((rc.right - rc.left) - w) / 2;
    int y = rc.top + ((rc.bottom - rc.top) - h) / 2;
    SetWindowPos(hwnd, HWND_TOP, x, y, w, h, SWP_SHOWWINDOW);
}

// 제목 표시줄·테두리가 있는 팝업은 **바깥 크기 ≠ 클라이언트 크기**다.
void ClientToOuterSize(int* w, int* h) {
    RECT rc = {0, 0, *w, *h};
    DWORD style = WS_POPUP | WS_CAPTION | WS_SYSMENU;
    DWORD exStyle = WS_EX_DLGMODALFRAME;
    BOOL ok = FALSE;
    typedef BOOL(WINAPI * PFN_AdjustWindowRectExForDpi)(LPRECT, DWORD, BOOL, DWORD, UINT);
    static PFN_AdjustWindowRectExForDpi fn = nullptr;
    static bool tried = false;
    if (!tried) {
        tried = true;
        HMODULE user32 = GetModuleHandleW(L"user32.dll");
        if (user32) {
            fn = reinterpret_cast<PFN_AdjustWindowRectExForDpi>(
                reinterpret_cast<void*>(GetProcAddress(user32, "AdjustWindowRectExForDpi")));
        }
    }
    if (fn) {
        ok = fn(&rc, style, FALSE, exStyle, CurrentDpi());
    }
    if (!ok) ok = AdjustWindowRectEx(&rc, style, FALSE, exStyle);
    *w = rc.right - rc.left;
    *h = rc.bottom - rc.top;
}

// 대화상자 공통 메시지 — WM_CTLCOLOR* 는 DefWindowProc 이 아니라 **반환값(브러시)** 이 중요하다.
LRESULT HandleCtlColor(UINT msg, WPARAM wParam) {
    HDC dc = reinterpret_cast<HDC>(wParam);
    switch (msg) {
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN: {
            SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
            SetBkMode(dc, TRANSPARENT);
            return reinterpret_cast<LRESULT>(g_brushBg);
        }
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX: {
            SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
            SetBkColor(dc, RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
            return reinterpret_cast<LRESULT>(g_brushField);
        }
        default:
            return 0;
    }
}

// ══════════════════════════════════════════════════════════
// 일정 추가 — 일정수첩(웹)·일정관리(폰)와 같은 항목·순서
//   v1.0.16: Win32 기본 컨트롤(흰 DateTimePicker·검정 라벨 체크박스)을 버리고
//   테마 색을 100% 따르는 칸으로 바꿨다. `종일` 이 기본으로 켜져 있다.
// ══════════════════════════════════════════════════════════
enum AddId {
    ID_ADD_TITLE = 2001,
    ID_ADD_START_DATE,
    ID_ADD_END_DATE,
    ID_ADD_START_CAL,
    ID_ADD_END_CAL,
    ID_ADD_ALLDAY,
    ID_ADD_START_TIME,
    ID_ADD_ENDTIME_ON,
    ID_ADD_END_TIME,
    ID_ADD_START_MINUS,
    ID_ADD_START_PLUS,
    ID_ADD_END_MINUS,
    ID_ADD_END_PLUS,
    ID_ADD_REPEAT,
    ID_ADD_MEMO,
    ID_ADD_IMPORTANT,
    ID_ADD_DONE,        // v1.0.17 — 완료 여부 (수정 창)
    ID_ADD_DELETE,      // v1.0.17 — 삭제 (수정 창)
    ID_ADD_MANAGE,
    ID_ADD_OK,
    ID_ADD_CANCEL,
    ID_ADD_REMINDER,    // v1.0.38 — 일정 알림(시작 몇 분 전)
    ID_ADD_REPEAT_END,        // v1.0.45 — 반복 끝(계속 반복/종료 날짜/횟수)
    ID_ADD_REPEAT_UNTIL,      // v1.0.45 — 반복 종료 날짜(YYYY-MM-DD)
    ID_ADD_REPEAT_UNTIL_CAL,  // v1.0.45 — 반복 종료 날짜 [달력]
    ID_ADD_REPEAT_COUNT,      // v1.0.45 — 반복 횟수(2~100)
    ID_ADD_PREVIEW,           // v1.0.45 — 반복 미리보기 1줄(static)
    ID_ADD_CHIP_BASE = 2200,   // 2200 + i — 분류 칩
    ID_ADD_DAY_BASE = 2300,    // v1.0.45 — 2300 + i (0=일 … 6=토) 반복 요일
};

dc::Date TodayDate() {
    SYSTEMTIME st;
    GetLocalTime(&st);
    return dc::Date{st.wYear, st.wMonth, st.wDay};
}

// 화면에 쓸 분류 목록 — 기본 세 분류가 앞, 그다음 맞춤 분류(배열 순서). 웹과 같은 규칙.
std::vector<std::pair<std::string, std::wstring>> CollectEventCategories() {
    std::vector<std::pair<std::string, std::wstring>> out;
    for (const auto& c : dc::EventCatsAlive(g_app.doc)) {
        out.emplace_back(c.id, Utf8ToWide(c.name));
    }
    return out;
}

// ── 날짜·시각 입력 (v1.0.16) ─────────────────────────
//   Win32 DateTimePicker 는 OS 가 **흰 바탕**으로 그려서 다크 테마에서 혼자 튀었다
//   (실기기 일정 추가 스크린샷). 테마 색을 100% 따르는 EDIT + 옆 버튼(달력/−·＋)으로 바꾼다.
//   값은 `YYYY-MM-DD`·`HH:MM` 글로 다룬다(잘못 적으면 저장할 때 알려 준다).
std::wstring FormatDateText(const dc::Date& d) {
    if (!d.valid()) return std::wstring();
    wchar_t buf[16];
    swprintf(buf, 16, L"%04d-%02d-%02d", d.y, d.m, d.d);
    return buf;
}

bool ParseDateText(const std::wstring& s, dc::Date* out) {
    const std::string u = WideToUtf8(s);
    if (!dc::IsIsoDate(u)) return false;
    bool ok = false;
    const dc::Date d = dc::ParseIso(u, &ok);
    if (!ok || !d.valid()) return false;
    if (out) *out = d;
    return true;
}

std::wstring FormatTimeText(int hour, int minute) {
    wchar_t buf[16];
    swprintf(buf, 16, L"%02d:%02d", hour, minute);
    return buf;
}

bool ParseTimeText(const std::wstring& s, int* hour, int* minute) {
    const std::string u = WideToUtf8(s);
    if (!dc::IsTimeText(u)) return false;
    if (hour) *hour = std::atoi(u.substr(0, 2).c_str());
    if (minute) *minute = std::atoi(u.substr(3, 2).c_str());
    return true;
}

std::string ClockText(int hour, int minute) {
    char buf[8];
    snprintf(buf, sizeof(buf), "%02d:%02d", hour, minute);
    return std::string(buf);
}

// 시각 칸의 −·＋ — 30분씩. 잘못 적혀 있으면 09:00 에서 시작한다.
void BumpTime(HWND edit, int deltaMinutes) {
    if (!edit) return;
    int h = 9, m = 0;
    if (!ParseTimeText(TextOf(edit), &h, &m)) {
        h = 9;
        m = 0;
    }
    int total = (h * 60 + m + deltaMinutes) % (24 * 60);
    if (total < 0) total += 24 * 60;
    SetWindowTextW(edit, FormatTimeText(total / 60, total % 60).c_str());
}

// ── 작은 달력 고르기 (날짜 칸 옆 [달력]) ──────────────────
const wchar_t* kUiClassPick = L"DesktopCalendarUiPickW116";

enum PickId {
    ID_PICK_PREV = 5001,
    ID_PICK_NEXT,
    ID_PICK_TODAY,
    ID_PICK_CANCEL,
    ID_PICK_DAY_BASE = 5300,   // 5300 + i (0~41)
};

struct PickState {
    HWND hwnd = nullptr;
    HWND title = nullptr;
    int year = 2026, month = 12;
    dc::Date selected;
    std::vector<HWND> days;
    bool done = false;
    bool ok = false;
};

PickState* g_pick = nullptr;

void PickBuild();

void PickMonthStep(int delta) {
    if (!g_pick) return;
    int y = g_pick->year;
    int m = g_pick->month + delta;
    while (m > 12) {
        m -= 12;
        y += 1;
    }
    while (m < 1) {
        m += 12;
        y -= 1;
    }
    g_pick->year = y;
    g_pick->month = m;
    PickBuild();
}

void PickBuild() {
    if (!g_pick || !g_pick->hwnd) return;
    for (HWND d : g_pick->days) {
        if (d) DestroyWindow(d);
    }
    g_pick->days.clear();

    std::wstring label =
        std::to_wstring(g_pick->year) + L"년 " + std::to_wstring(g_pick->month) + L"월";
    SetWindowTextW(g_pick->title, label.c_str());

    RECT client;
    GetClientRect(g_pick->hwnd, &client);
    const int pad = Dp(14);
    const int headH = Dp(30);
    const int weekH = Dp(20);
    const int gap = Dp(4);
    const int gridW = client.right - pad * 2;
    const int cellW = gridW / 7;
    const int cellH = Dp(30);
    const int gridTop = pad + headH + weekH + Dp(4);

    const dc::Date first{g_pick->year, g_pick->month, 1};
    const int offset = dc::WeekdayOf(first);
    const dc::Date start = dc::AddDays(first, -offset);
    const dc::Date today = TodayDate();
    for (int i = 0; i < 42; i++) {
        const dc::Date d = dc::AddDays(start, i);
        const int col = i % 7;
        const int row = i / 7;
        RECT rc{pad + col * cellW, gridTop + row * (cellH + gap), pad + (col + 1) * cellW,
                gridTop + row * (cellH + gap) + cellH};
        wchar_t text[8];
        swprintf(text, 8, L"%d", d.d);
        HWND btn = CreateWindowExW(0, L"BUTTON", text,
                                   WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_OWNERDRAW,
                                   rc.left, rc.top, rc.right - rc.left, rc.bottom - rc.top,
                                   g_pick->hwnd,
                                   reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_PICK_DAY_BASE + i)),
                                   g_app.inst, nullptr);
        ApplyUiFont(btn);
        SetWindowLongPtrW(btn, GWLP_USERDATA, BtnDay);
        AttachOwnCheck(btn, BtnDay, BST_UNCHECKED);
        if (d.m != g_pick->month) EnableWindow(btn, FALSE);
        if (d == g_pick->selected) {
            SendMessageW(btn, BM_SETCHECK, BST_CHECKED, 0);
        } else if (d == today) {
            SendMessageW(btn, BM_SETCHECK, BST_INDETERMINATE, 0);
        }
        g_pick->days.push_back(btn);
    }
    InvalidateRect(g_pick->hwnd, nullptr, TRUE);
}

LRESULT CALLBACK PickProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            if (id == ID_PICK_PREV) {
                PickMonthStep(-1);
            } else if (id == ID_PICK_NEXT) {
                PickMonthStep(1);
            } else if (id == ID_PICK_TODAY) {
                if (g_pick) {
                    g_pick->selected = TodayDate();
                    g_pick->ok = true;
                    g_pick->done = true;
                    DestroyWindow(hwnd);
                }
            } else if (id == ID_PICK_CANCEL || id == IDCANCEL) {
                if (g_pick) g_pick->done = true;
                DestroyWindow(hwnd);
            } else if (id >= ID_PICK_DAY_BASE && g_pick) {
                const size_t idx = static_cast<size_t>(id - ID_PICK_DAY_BASE);
                if (idx < g_pick->days.size()) {
                    HWND btn = g_pick->days[idx];
                    if (IsWindowEnabled(btn)) {
                        const dc::Date first{g_pick->year, g_pick->month, 1};
                        const int offset = dc::WeekdayOf(first);
                        g_pick->selected = dc::AddDays(first, -offset + static_cast<int>(idx));
                        g_pick->ok = true;
                        g_pick->done = true;
                        DestroyWindow(hwnd);
                    }
                }
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_pick) g_pick->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_pick) g_pick->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

// 달력에서 날짜 하나 고르기 — 고르면 true(io 를 바꾼다).
bool DialogPickDate(HWND owner, dc::Date* io) {
    if (!io) return false;
    if (!RegisterDialogClass(kUiClassPick, PickProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(300);
    const int pad = Dp(14);
    const int headH = Dp(30);
    const int weekH = Dp(20);
    const int cellH = Dp(30);
    const int gap = Dp(4);
    const int gridH = 6 * (cellH + gap);
    const int btnH = Dp(32);
    const int clientH = pad + headH + weekH + Dp(4) + gridH + Dp(8) + btnH + pad;

    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassPick,
                                L"날짜 고르기 — 바탕화면 달력", WS_POPUP | WS_CAPTION | WS_SYSMENU,
                                CW_USEDEFAULT, CW_USEDEFAULT, ow, oh, owner, nullptr, g_app.inst,
                                nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    PickState st;
    g_pick = &st;
    st.hwnd = hwnd;
    st.selected = io->valid() ? *io : TodayDate();
    st.year = st.selected.y;
    st.month = st.selected.m;

    const int navW = Dp(28);
    Button(hwnd, ID_PICK_PREV, L"‹", RECT{pad, pad, pad + navW, pad + headH}, BtnSecondary);
    Button(hwnd, ID_PICK_NEXT, L"›", RECT{W - pad - navW, pad, W - pad, pad + headH},
           BtnSecondary);
    st.title = Label(hwnd, L"", pad + navW + Dp(6), pad + Dp(6), W - pad * 2 - navW * 2 - Dp(12),
                     Dp(20), true);

    static const wchar_t* kWeek[7] = {L"일", L"월", L"화", L"수", L"목", L"금", L"토"};
    {
        const int gridW = W - pad * 2;
        const int cellW = gridW / 7;
        for (int i = 0; i < 7; i++) {
            RECT rc{pad + i * cellW, pad + headH, pad + (i + 1) * cellW, pad + headH + weekH};
            HWND lb = CreateWindowExW(0, L"STATIC", kWeek[i], WS_CHILD | WS_VISIBLE | SS_CENTER,
                                      rc.left, rc.top, rc.right - rc.left, rc.bottom - rc.top, hwnd,
                                      nullptr, g_app.inst, nullptr);
            ApplyUiFont(lb);
        }
    }

    const int yBtn = clientH - pad - btnH;
    Button(hwnd, ID_PICK_TODAY, L"오늘", RECT{pad, yBtn, pad + Dp(76), yBtn + btnH}, BtnSecondary);
    Button(hwnd, ID_PICK_CANCEL, L"닫기", RECT{W - pad - Dp(76), yBtn, W - pad, yBtn + btnH},
           BtnPrimary);

    PickBuild();
    CenterOn(hwnd, owner, ow, oh);
    RunModal(hwnd, owner);

    const bool ok = st.ok;
    if (ok && st.selected.valid()) *io = st.selected;
    g_pick = nullptr;
    PutUi(outer);
    return ok;
}

// ══════════════════════════════════════════════════════════
// v1.0.45 — 반복 일정 삭제 범위 고르기
//   "이 회차만 삭제" / "전체 반복 삭제" / "취소" — 돌려주는 값: 0 취소 · 1 이 회차만 · 2 전체
// ══════════════════════════════════════════════════════════
const wchar_t* kUiClassDeleteScope = L"DesktopCalendarUiDelScopeW145";

enum DelScopeId {
    ID_DS_THIS = 7001,
    ID_DS_ALL,
    ID_DS_CANCEL,
};

int g_delScopeResult = 0;

LRESULT CALLBACK DelScopeProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            if (id == ID_DS_THIS) g_delScopeResult = 1;
            else if (id == ID_DS_ALL) g_delScopeResult = 2;
            else if (id == ID_DS_CANCEL || id == IDCANCEL) g_delScopeResult = 0;
            else return 0;
            DestroyWindow(hwnd);
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                g_delScopeResult = 0;
                DestroyWindow(hwnd);
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            g_delScopeResult = 0;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

int DeleteScopeDialogImpl(HWND owner, const std::string& titleUtf8, const std::string& dateIso) {
    if (!RegisterDialogClass(kUiClassDeleteScope, DelScopeProc)) return 0;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(430);
    const int pad = Dp(18);
    const int btnH = Dp(36);
    const int gap = Dp(8);
    int y = pad;
    const int yTitle = y;
    y += Dp(26);
    const int ySub = y;
    y += Dp(46);
    const int yThis = y;
    y += btnH + gap;
    const int yAll = y;
    y += btnH + gap;
    const int yCancel = y;
    y += btnH + pad;
    const int clientH = y;

    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    std::wstring caption = L"반복 일정 삭제";
    if (!titleUtf8.empty()) caption += L" — " + Utf8ToWide(titleUtf8);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassDeleteScope, caption.c_str(),
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return 0;
    }
    StyleDialogChrome(hwnd);
    g_delScopeResult = 0;

    Label(hwnd, L"반복 일정을 삭제할까요?", pad, yTitle, W - pad * 2, Dp(22), true);
    std::wstring line1 = L"이 회차만 지우면 그 날만 빠지고, 전체 반복 삭제는 이 시리즈를 모두 지워요.";
    Label(hwnd, line1.c_str(), pad, ySub, W - pad * 2, Dp(20));
    std::wstring line2;
    if (dc::IsIsoDate(dateIso)) {
        const dc::Date d = dc::ParseIso(dateIso);
        line2 = L"고른 회차: " + std::to_wstring(d.y) + L"년 " + std::to_wstring(d.m) + L"월 " +
                std::to_wstring(d.d) + L"일 (" + vc::WeekdayKoShort(dc::WeekdayOf(d)) + L")";
    }
    Label(hwnd, line2.c_str(), pad, ySub + Dp(22), W - pad * 2, Dp(20));

    Button(hwnd, ID_DS_THIS, L"이 회차만 삭제", RECT{pad, yThis, W - pad, yThis + btnH}, BtnPrimary);
    Button(hwnd, ID_DS_ALL, L"전체 반복 삭제", RECT{pad, yAll, W - pad, yAll + btnH}, BtnSecondary);
    HWND cancelBtn = Button(hwnd, ID_DS_CANCEL, L"취소", RECT{pad, yCancel, W - pad, yCancel + btnH},
                            BtnSecondary);
    CenterOn(hwnd, owner, ow, oh);
    SetFocus(cancelBtn);   // Enter 한 번에 지워지지 않게 취소에 둔다
    RunModal(hwnd, owner);

    const int result = g_delScopeResult;
    PutUi(outer);
    return result;
}

struct AddState {
    HWND hwnd = nullptr;
    HWND title = nullptr;
    HWND startDate = nullptr, endDate = nullptr;
    HWND startCal = nullptr, endCal = nullptr;
    HWND allday = nullptr;
    HWND startTime = nullptr, endTime = nullptr;
    HWND endTimeOn = nullptr;
    HWND repeat = nullptr, memo = nullptr, important = nullptr, doneBox = nullptr;
    HWND reminder = nullptr;   // v1.0.38 — 일정 알림(시작 몇 분 전)
    // v1.0.45 — 반복 확장: 요일 토글 · 반복 끝(계속/종료 날짜/횟수) · 미리보기
    HWND repeatEnd = nullptr, repeatUntil = nullptr, repeatUntilCal = nullptr, repeatCount = nullptr;
    HWND repeatDayHint = nullptr, preview = nullptr;
    HWND days[7] = {nullptr, nullptr, nullptr, nullptr, nullptr, nullptr, nullptr};
    std::string initialOccurrenceDate;   // 클릭한 회차 날짜 — "이 회차만 삭제" 에 쓴다
    bool repeatTouched = false;          // 반복 칸을 사용자가 손댔는가(특수 RRULE 보존 판단)
    bool editing = false;
    bool ready = false;                  // 창 초기화가 끝났는가(EN_CHANGE 무시)
    std::vector<HWND> chips;
    std::vector<std::string> chipIds;
    std::wstring chipKind;      // 지금 고른 분류 id
    int chipFieldX = 0;
    RECT chipArea{0, 0, 0, 0};
    bool done = false;
    bool saved = false;
    std::string initialDate;
    // v1.0.17 — 기존 일정 수정
    std::string editId;
    bool deleted = false;
    std::string originalRrule;      // 알아보지 못한 복잡한 RRULE(구글 등)은 그대로 둔다
    std::string originalRepeatMode;
    std::string originalDate;       // 시작 날짜가 바뀌면 반복 요일도 다시 계산한다
};

AddState* g_add = nullptr;

void AddSelectChip(const std::wstring& kind);

// 고칠 일정의 JSON — 화면에 보이는 회차(localSeries)의 id 로 왔으면 머리를 돌려준다.
dc::Json* FindEventForEdit(const std::string& id) {
    if (id.empty()) return nullptr;
    dc::Json* events = g_app.doc.find("events");
    if (!events || !events->isArray()) return nullptr;
    dc::Json* head = nullptr;
    for (auto& e : events->itemsMutable()) {
        if (e.isObject() && e["id"].asString() == id) {
            head = &e;
            break;
        }
    }
    if (!head) return nullptr;
    if ((*head)["localSeries"].asBool()) {
        const std::string series = (*head)["recurring"].asString();
        if (!series.empty()) {
            for (auto& e : events->itemsMutable()) {
                if (e.isObject() && e["id"].asString() == series) return &e;
            }
        }
    }
    return head;
}

// 저장된 RRULE → 반복 고르기 항목(0~5). 알아보지 못하면 none(원문은 보존한다).
int RepeatModeIndexOf(const std::string& rrule) {
    if (rrule.empty()) return 0;
    const dc::Rrule r = dc::ParseRrule(rrule);
    if (!r.active) return 0;
    if (r.freq == "DAILY") return 1;
    if (r.freq == "WEEKLY") return r.interval >= 2 ? 3 : 2;
    if (r.freq == "MONTHLY") return 4;
    if (r.freq == "YEARLY") return 5;
    return 0;
}

// v1.0.45 — 반복 칸의 지금 값을 dc::RepeatSettings 로 읽는다.
dc::RepeatSettings AddReadRepeat(const std::string* startIso, bool ensureStartDay) {
    dc::RepeatSettings rs;
    if (!g_add) return rs;
    int modeIdx = g_add->repeat ? static_cast<int>(ComboData(g_add->repeat)) : 0;
    if (modeIdx < 0 || modeIdx >= 6) modeIdx = 0;
    rs.mode = dc::kRepeatModes[modeIdx];
    for (int i = 0; i < 7; i++) {
        if (g_add->days[i] && Checked(g_add->days[i])) rs.byday.push_back(i);
    }
    int endIdx = g_add->repeatEnd ? static_cast<int>(ComboData(g_add->repeatEnd)) : 0;
    if (endIdx < 0 || endIdx > 2) endIdx = 0;
    rs.endMode = dc::kRepeatEndModes[endIdx];
    rs.until = WideToUtf8(TextOf(g_add->repeatUntil));
    rs.count = atoi(WideToUtf8(TextOf(g_add->repeatCount)).c_str());
    if (ensureStartDay && startIso && dc::IsIsoDate(*startIso)) {
        bool ok = false;
        const dc::Date d = dc::ParseIso(*startIso, &ok);
        if (ok) {
            const int wd = dc::WeekdayOf(d);
            if (std::find(rs.byday.begin(), rs.byday.end(), wd) == rs.byday.end()) rs.byday.push_back(wd);
        }
    }
    return rs;
}

// v1.0.45 — 반복 칸(요일 토글 · 반복 끝 · 미리보기)을 지금 값에 맞춰 고친다.
void AddRefreshRepeat() {
    if (!g_add) return;
    dc::Date start;
    const bool startOk = ParseDateText(TextOf(g_add->startDate), &start);
    const std::string startIso = startOk ? dc::FormatIso(start) : std::string();
    const int modeIdx = static_cast<int>(ComboData(g_add->repeat));
    const std::string mode = (modeIdx >= 0 && modeIdx < 6) ? dc::kRepeatModes[modeIdx] : "none";
    const bool weekly = (mode == "weekly" || mode == "biweekly");
    const bool repeats = (mode != "none");

    // 요일 단추 — 매주/격주일 때만 보이고, 시작 날짜 요일은 첫 회차라 늘 켜둔다.
    const int startWd = startOk ? dc::WeekdayOf(start) : -1;
    for (int i = 0; i < 7; i++) {
        HWND b = g_add->days[i];
        if (!b) continue;
        ShowWindow(b, weekly ? SW_SHOW : SW_HIDE);
        bool on = Checked(b);
        if (i == startWd) on = true;
        SendMessageW(b, BM_SETCHECK, on ? BST_CHECKED : BST_UNCHECKED, 0);
        InvalidateRect(b, nullptr, TRUE);
    }
    if (g_add->repeatDayHint) ShowWindow(g_add->repeatDayHint, weekly ? SW_SHOW : SW_HIDE);

    // 반복 끝 — 반복이 있을 때만 쓴다.
    EnableWindow(g_add->repeatEnd, repeats ? TRUE : FALSE);
    int endIdx = g_add->repeatEnd ? static_cast<int>(ComboData(g_add->repeatEnd)) : 0;
    if (endIdx < 0 || endIdx > 2) endIdx = 0;
    const bool useUntil = repeats && endIdx == 1;
    const bool useCount = repeats && endIdx == 2;
    EnableWindow(g_add->repeatUntil, useUntil ? TRUE : FALSE);
    EnableWindow(g_add->repeatUntilCal, useUntil ? TRUE : FALSE);
    EnableWindow(g_add->repeatCount, useCount ? TRUE : FALSE);

    // 미리보기 1줄
    std::string line;
    if (!repeats) {
        line = "반복 안 함";
    } else if (!startOk) {
        line = "시작 날짜를 확인해 주세요";
    } else if (g_add->editing && !g_add->repeatTouched && !g_add->originalRrule.empty() &&
               !dc::RruleIsSimpleEditable(g_add->originalRrule, start)) {
        line = "원래 반복 규칙(FREQ=…)을 그대로 둡니다 — 손대면 규칙을 새로 만들어요";
    } else {
        dc::RepeatSettings rs = AddReadRepeat(&startIso, true);
        bool timed = false;
        if (g_add->allday && !Checked(g_add->allday)) {
            int hh = 0, mm = 0;
            timed = ParseTimeText(TextOf(g_add->startTime), &hh, &mm);
        }
        line = dc::RepeatPreview(rs, start, timed);
    }
    if (g_add->preview) SetWindowTextW(g_add->preview, Utf8ToWide(line).c_str());
}

void AddBuildChips() {
    if (!g_add) return;
    for (HWND h : g_add->chips) {
        if (h) DestroyWindow(h);
    }
    g_add->chips.clear();
    g_add->chipIds.clear();
    g_selectedChip = nullptr;

    HFONT font = UiFont(false);
    const int chipH = Dp(30);
    const int chipGap = Dp(6);
    const auto specs = CollectEventCategories();
    int x = g_add->chipFieldX;
    int cy = g_add->chipArea.top;
    for (size_t i = 0; i < specs.size(); i++) {
        const int w = TextPx(specs[i].second.c_str(), font) + Dp(28);
        if (x > g_add->chipFieldX && x + w > g_add->chipArea.right) {
            x = g_add->chipFieldX;
            cy += chipH + chipGap;
        }
        if (cy + chipH > g_add->chipArea.bottom) break;
        HWND chip = Button(g_add->hwnd, ID_ADD_CHIP_BASE + static_cast<int>(i),
                           specs[i].second.c_str(), RECT{x, cy, x + w, cy + chipH}, BtnChip);
        g_add->chips.push_back(chip);
        g_add->chipIds.push_back(specs[i].first);
        x += w + chipGap;
    }
    // '＋ 분류' 단추 — 분류 관리 창을 연다
    {
        const int w = TextPx(L"＋ 분류", font) + Dp(24);
        if (x > g_add->chipFieldX && x + w > g_add->chipArea.right) {
            x = g_add->chipFieldX;
            cy += chipH + chipGap;
        }
        if (cy + chipH <= g_add->chipArea.bottom) {
            Button(g_add->hwnd, ID_ADD_MANAGE, L"＋ 분류", RECT{x, cy, x + w, cy + chipH},
                   BtnSecondary);
        }
    }
    // 고른 분류가 목록에서 사라졌으면 첫 분류로
    std::wstring pick = g_add->chipKind;
    bool found = false;
    for (const auto& id : g_add->chipIds) {
        if (id == WideToUtf8(pick)) found = true;
    }
    if (!found) pick = g_add->chipIds.empty() ? L"work" : Utf8ToWide(g_add->chipIds.front());
    AddSelectChip(pick);
}

void AddSelectChip(const std::wstring& kind) {
    if (!g_add) return;
    g_add->chipKind = kind;
    g_selectedChip = nullptr;
    for (size_t i = 0; i < g_add->chips.size(); i++) {
        if (g_add->chipIds[i] == WideToUtf8(kind)) g_selectedChip = g_add->chips[i];
        InvalidateRect(g_add->chips[i], nullptr, TRUE);
    }
}

void AddToggleAllday() {
    if (!g_add) return;
    const bool allDay = Checked(g_add->allday);
    EnableWindow(g_add->startTime, allDay ? FALSE : TRUE);
    EnableWindow(g_add->endTimeOn, allDay ? FALSE : TRUE);
    EnableWindow(g_add->endTime, (!allDay && Checked(g_add->endTimeOn)) ? TRUE : FALSE);
    InvalidateRect(g_add->startTime, nullptr, TRUE);
    InvalidateRect(g_add->endTime, nullptr, TRUE);
    AddRefreshRepeat();
}

void AddCommit() {
    if (!g_add) return;
    const bool editing = !g_add->editId.empty();
    std::string title = WideToUtf8(TextOf(g_add->title));
    dc::Date start;
    if (!ParseDateText(TextOf(g_add->startDate), &start)) {
        MessageBoxW(g_add->hwnd, L"시작 날짜를 2026-12-11 처럼 적어 주세요.", L"일정",
                    MB_OK | MB_ICONINFORMATION);
        SetFocus(g_add->startDate);
        return;
    }
    dc::Date end = start;
    if (!ParseDateText(TextOf(g_add->endDate), &end)) {
        MessageBoxW(g_add->hwnd, L"종료 날짜를 2026-12-11 처럼 적어 주세요.", L"일정",
                    MB_OK | MB_ICONINFORMATION);
        SetFocus(g_add->endDate);
        return;
    }
    const bool allDay = Checked(g_add->allday);
    const bool withEndTime = !allDay && Checked(g_add->endTimeOn);

    if (title.empty()) {
        MessageBoxW(g_add->hwnd, L"제목을 적어 주세요.", L"일정", MB_OK | MB_ICONINFORMATION);
        SetFocus(g_add->title);
        return;
    }
    if (end < start) {
        MessageBoxW(g_add->hwnd, L"종료 날짜는 시작 날짜와 같거나 뒤로 골라 주세요.", L"일정",
                    MB_OK | MB_ICONINFORMATION);
        SetFocus(g_add->endDate);
        return;
    }

    std::string time;
    std::string endTime;
    if (!allDay) {
        int hh = 9, mm = 0;
        if (!ParseTimeText(TextOf(g_add->startTime), &hh, &mm)) {
            MessageBoxW(g_add->hwnd, L"시작 시각을 11:22 처럼 적어 주세요.", L"일정",
                        MB_OK | MB_ICONINFORMATION);
            SetFocus(g_add->startTime);
            return;
        }
        time = ClockText(hh, mm);
        if (withEndTime) {
            int eh = 10, em = 0;
            if (!ParseTimeText(TextOf(g_add->endTime), &eh, &em)) {
                MessageBoxW(g_add->hwnd, L"종료 시각을 12:00 처럼 적어 주세요.", L"일정",
                            MB_OK | MB_ICONINFORMATION);
                SetFocus(g_add->endTime);
                return;
            }
            endTime = ClockText(eh, em);
            if (endTime <= time) {
                MessageBoxW(g_add->hwnd, L"종료 시각은 시작 시각보다 늦게 골라 주세요.", L"일정",
                            MB_OK | MB_ICONINFORMATION);
                SetFocus(g_add->endTime);
                return;
            }
        }
    }

    std::string kind = g_add->chipKind.empty() ? "work" : WideToUtf8(g_add->chipKind);
    int repeatIndex = static_cast<int>(ComboData(g_add->repeat));
    if (repeatIndex < 0 || repeatIndex >= 6) repeatIndex = 0;
    const std::string repeatMode = dc::kRepeatModes[repeatIndex];
    std::string rrule;
    // v1.0.45 — 반복 설정(없음/매일/매주/격주/매월/매년 + 요일·반복 끝)으로 RRULE 을 만든다.
    //   · 알아보지 못하는 특수 RRULE(구글 등)은 반복 칸을 손대지 않았으면 원문을 그대로 둔다.
    //   · 알아본 규칙은 시작 날짜를 바꾸지 않았으면 저장된 원문을 그대로 둔다.
    if (repeatMode == "none" && (editing && !g_add->originalRrule.empty() && !g_add->repeatTouched &&
                                  dc::RruleIsSimpleEditable(g_add->originalRrule, start))) {
        // 손대지 않은 단순 반복을 그대로 둔 경우(날짜 바뀜 포함)는 아래 ResolveEditedRrule 이 원문을 돌려준다.
    }
    {
        dc::RepeatSettings rs = AddReadRepeat(nullptr, false);
        const std::string startIso = dc::FormatIso(start);
        if (repeatMode == "weekly" || repeatMode == "biweekly") {
            // 시작 날짜 요일은 첫 회차 — 늘 포함한다
            const int wd = dc::WeekdayOf(start);
            if (std::find(rs.byday.begin(), rs.byday.end(), wd) == rs.byday.end()) rs.byday.push_back(wd);
        }
        const bool simpleOriginal = g_add->originalRrule.empty() ||
                                    dc::RruleIsSimpleEditable(g_add->originalRrule, start);
        const bool keepUntouched = editing && !g_add->originalRrule.empty() && !g_add->repeatTouched &&
                                   (!simpleOriginal || startIso == g_add->originalDate);
        if (!keepUntouched) {
            if (rs.endMode == "until") {
                if (!dc::IsIsoDate(rs.until)) {
                    MessageBoxW(g_add->hwnd, L"반복 종료 날짜를 2027-03-31 처럼 적어 주세요.", L"일정",
                                MB_OK | MB_ICONINFORMATION);
                    SetFocus(g_add->repeatUntil);
                    return;
                }
                if (rs.until < startIso) {
                    MessageBoxW(g_add->hwnd, L"반복 종료 날짜는 시작 날짜와 같거나 뒤여야 해요.", L"일정",
                                MB_OK | MB_ICONINFORMATION);
                    SetFocus(g_add->repeatUntil);
                    return;
                }
            } else if (rs.endMode == "count") {
                if (rs.count < 2 || rs.count > 100) {
                    MessageBoxW(g_add->hwnd, L"반복 횟수는 2~100 사이로 적어 주세요.", L"일정",
                                MB_OK | MB_ICONINFORMATION);
                    SetFocus(g_add->repeatCount);
                    return;
                }
            }
        }
        rrule = dc::ResolveEditedRrule(g_add->originalRrule, editing, g_add->repeatTouched, start,
                                       g_add->originalDate, rs, !allDay && !time.empty());
    }

    dc::EventInput in;
    in.title = title;
    in.date = dc::FormatIso(start);
    in.endDate = (end > start) ? dc::FormatIso(end) : std::string();
    in.time = time;
    in.endTime = endTime;
    in.kind = kind;
    in.memo = WideToUtf8(TextOf(g_add->memo));
    in.rrule = rrule;
    in.important = Checked(g_add->important);
    in.reminder = g_add->reminder ? static_cast<int>(ComboData(g_add->reminder)) : dc::kReminderNone;

    std::string error;
    const std::string now = dc::NowIso();
    bool ok = false;
    if (editing) {
        const bool done = g_add->doneBox != nullptr && Checked(g_add->doneBox);
        ok = dc::UpdateEventInDoc(&g_app.doc, g_add->editId, in, now, done, &error);
        // v1.0.23 — 이 PC 에서 고친 일정 id 를 남긴다. 올릴 때 id 가 겹처도 이 일정은 이 PC 것이 이긴다.
        if (ok) EventChangeNote(g_add->editId);
    } else {
        ok = dc::AddEventToDoc(&g_app.doc, in, now, &error);
    }
    if (!ok) {
        MessageBoxW(g_add->hwnd, Utf8ToWide(error.empty() ? "일정을 저장하지 못했습니다" : error).c_str(),
                    L"일정", MB_OK | MB_ICONWARNING);
        return;
    }
    StoreSaveDoc();
    g_app.docDirty = true;
    g_app.docRevision += 1;
    g_app.localStamp = dc::EventsStamp(g_app.doc);
    g_app.selected = start;
    const dc::Date t = TodayDate();
    g_app.monthShift = (g_app.selected.y - t.y) * 12 + (g_app.selected.m - t.m);
    g_app.listScroll = 0;
    LogLine(editing ? L"일정 수정: %s · %s · %s" : L"일정 추가: %s · %s · %s",
            Utf8ToWide(title).c_str(), Utf8ToWide(in.date).c_str(), Utf8ToWide(kind).c_str());
    g_add->saved = true;
    g_add->done = true;
    DestroyWindow(g_add->hwnd);
}

LRESULT CALLBACK AddProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            int id = LOWORD(wParam);
            if (id == ID_ADD_OK || id == IDOK) {
                AddCommit();
            } else if (id == ID_ADD_CANCEL || id == IDCANCEL) {
                if (g_add) g_add->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_ADD_ALLDAY && HIWORD(wParam) == BN_CLICKED) {
                AddToggleAllday();
            } else if (id == ID_ADD_ENDTIME_ON && HIWORD(wParam) == BN_CLICKED) {
                AddToggleAllday();
            } else if (id == ID_ADD_START_MINUS || id == ID_ADD_START_PLUS) {
                if (g_add) BumpTime(g_add->startTime, id == ID_ADD_START_MINUS ? -30 : 30);
            } else if (id == ID_ADD_END_MINUS || id == ID_ADD_END_PLUS) {
                if (g_add) BumpTime(g_add->endTime, id == ID_ADD_END_MINUS ? -30 : 30);
            } else if (id == ID_ADD_START_CAL || id == ID_ADD_END_CAL) {
                if (g_add) {
                    HWND target = (id == ID_ADD_START_CAL) ? g_add->startDate : g_add->endDate;
                    dc::Date d;
                    if (!ParseDateText(TextOf(target), &d)) d = TodayDate();
                    if (DialogPickDate(hwnd, &d)) {
                        SetWindowTextW(target, FormatDateText(d).c_str());
                        if (id == ID_ADD_START_CAL) AddRefreshRepeat();
                    }
                }
            } else if (id == ID_ADD_REPEAT_UNTIL_CAL && g_add) {
                // v1.0.45 — 반복 종료 날짜 [달력]
                dc::Date d;
                dc::Date s;
                if (ParseDateText(TextOf(g_add->startDate), &s)) d = dc::AddDays(s, 30);
                else d = TodayDate();
                if (ParseDateText(TextOf(g_add->repeatUntil), &d)) {
                    // 지금 적힌 날짜에서 시작
                }
                if (DialogPickDate(hwnd, &d)) {
                    SetWindowTextW(g_add->repeatUntil, FormatDateText(d).c_str());
                    g_add->repeatTouched = true;
                    AddRefreshRepeat();
                }
            } else if ((id == ID_ADD_REPEAT || id == ID_ADD_REPEAT_END) && HIWORD(wParam) == CBN_SELCHANGE && g_add) {
                g_add->repeatTouched = true;
                AddRefreshRepeat();
            } else if (id >= ID_ADD_DAY_BASE && id < ID_ADD_DAY_BASE + 7 && g_add) {
                // v1.0.45 — 반복 요일 토글(일~토). 시작 날짜 요일은 첫 회차라 끌 수 없다.
                const int idx = id - ID_ADD_DAY_BASE;
                bool on = !Checked(g_add->days[idx]);
                dc::Date d;
                if (ParseDateText(TextOf(g_add->startDate), &d) && dc::WeekdayOf(d) == idx) on = true;
                SendMessageW(g_add->days[idx], BM_SETCHECK, on ? BST_CHECKED : BST_UNCHECKED, 0);
                InvalidateRect(g_add->days[idx], nullptr, TRUE);
                g_add->repeatTouched = true;
                AddRefreshRepeat();
            } else if (HIWORD(wParam) == EN_CHANGE && g_add && g_add->ready &&
                       (id == ID_ADD_START_DATE || id == ID_ADD_REPEAT_UNTIL || id == ID_ADD_REPEAT_COUNT)) {
                if (id != ID_ADD_START_DATE) g_add->repeatTouched = true;
                AddRefreshRepeat();
            } else if (id == ID_ADD_DELETE) {
                // v1.0.17 — 수정 창에서 삭제(일정수첩·일정관리와 같은 흐름)
                // v1.0.45 — 반복 일정이면 이 회차만 / 전체 시리즈 / 취소 중 고른다(단일 일정은 예/아니오 그대로).
                if (g_add && !g_add->editId.empty()) {
                    const dc::EventSeriesInfo info = dc::ResolveEventSeries(g_app.doc, g_add->editId);
                    bool doDelete = false;
                    bool occurrenceOnly = false;
                    if (info.recurring) {
                        const std::string occ = g_add->initialOccurrenceDate.empty()
                                                    ? info.occurrenceDate
                                                    : g_add->initialOccurrenceDate;
                        const int scope = DeleteScopeDialogImpl(hwnd, info.title, occ);
                        if (scope == 1) {
                            doDelete = true;
                            occurrenceOnly = true;
                        } else if (scope == 2) {
                            doDelete = true;
                        }
                    } else if (MessageBoxW(hwnd, L"이 일정을 삭제할까요?", L"일정 삭제",
                                           MB_YESNO | MB_ICONQUESTION) == IDYES) {
                        doDelete = true;
                    }
                    if (doDelete) {
                        const std::string now = dc::NowIso();
                        bool ok = false;
                        if (occurrenceOnly) {
                            ok = dc::DeleteEventOccurrenceFromDoc(&g_app.doc, g_add->editId,
                                                                  g_add->initialOccurrenceDate, now);
                        } else if (info.recurring) {
                            ok = dc::DeleteEventSeriesFromDoc(&g_app.doc, g_add->editId, now);
                        } else {
                            ok = dc::DeleteEventFromDoc(&g_app.doc, g_add->editId, now);
                        }
                        if (ok) {
                            StoreSaveDoc();
                            g_app.docDirty = true;
                            g_app.docRevision += 1;
                            g_app.localStamp = dc::EventsStamp(g_app.doc);
                            LogLine(occurrenceOnly ? L"일정 삭제(이 회차만): %s · %s" : L"일정 삭제(수정 창): %s · %s",
                                    Utf8ToWide(g_add->editId).c_str(),
                                    Utf8ToWide(g_add->initialOccurrenceDate).c_str());
                            g_add->deleted = true;
                            g_add->saved = true;
                            g_add->done = true;
                            DestroyWindow(hwnd);
                        } else if (occurrenceOnly) {
                            MessageBoxW(hwnd, L"이 회차를 삭제하지 못했습니다.", L"일정",
                                        MB_OK | MB_ICONWARNING);
                        }
                    }
                }
            } else if (id == ID_ADD_MANAGE) {
                if (g_add) {
                    DialogManageCategories(hwnd);
                    AddBuildChips();
                    InvalidateRect(g_add->hwnd, nullptr, TRUE);
                }
            } else if (id >= ID_ADD_CHIP_BASE && g_add) {
                const size_t idx = static_cast<size_t>(id - ID_ADD_CHIP_BASE);
                if (idx < g_add->chips.size()) AddSelectChip(Utf8ToWide(g_add->chipIds[idx]));
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_add) g_add->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            // Enter = 추가 (메모 칸에서는 줄바꿈 그대로)
            if (wParam == VK_RETURN && g_add && GetFocus() != g_add->memo) {
                AddCommit();
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_add) g_add->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

// v1.0.45 — 반복 일정 삭제 범위 고르기(대화상자 밖에서도 부를 수 있는 이름)
int DialogDeleteRepeatChoice(HWND owner, const std::string& titleUtf8, const std::string& dateIso) {
    return DeleteScopeDialogImpl(owner, titleUtf8, dateIso);
}

// 일정 추가·수정 — 한 창에서 둘을 다룬다(v1.0.17).
//   eventId 가 비었으면 추가, 있으면 **기존 일정을 채워서** 연다.
//   항목·순서·동작은 일정수첩 v1.29 의 일정 시트·일정관리와 같다:
//   제목 · 분류 · 시작/종료 날짜 · 종일 · 시작/종료 시각 · 반복 · 메모 · 중요(★) · 완료 · 저장/삭제/취소.
bool DialogEventEdit(HWND owner, const dc::Date& date, const std::string& eventId, bool* deleted) {
    if (deleted) *deleted = false;
    if (!RegisterDialogClass(kUiClassAdd, AddProc)) {
        LogLine(L"일정 창 클래스를 등록하지 못했습니다");
        return false;
    }
    const dc::Json* src = FindEventForEdit(eventId);
    if (!eventId.empty() && !src) {
        MessageBoxW(owner, L"그 일정을 찾지 못했습니다.\n다른 기기에서 지웠을 수 있으니 동기화를 한 번 해 주세요.",
                    L"일정", MB_OK | MB_ICONINFORMATION);
        return false;
    }
    const bool editing = (src != nullptr);

    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    // ── 값 (수정이면 일정에서, 추가면 기본값) ─────────
    std::wstring caption;
    dc::Date start = date.valid() ? date : TodayDate();
    dc::Date end = start;
    std::wstring titleText, memoText, timeText, endTimeText;
    std::string kindId = "work";
    std::string rruleText;
    bool allDay = true;
    bool important = false;
    bool doneState = false;
    int reminderMinutes = dc::kReminderNone;   // v1.0.38
    if (editing) {
        titleText = Utf8ToWide((*src)["title"].asString());
        memoText = Utf8ToWide((*src)["memo"].asString());
        const std::string kind = (*src)["kind"].asString();
        if (!kind.empty()) kindId = kind;
        bool ok = false;
        const dc::Date d = dc::ParseIso((*src)["date"].asString(), &ok);
        if (ok && d.valid()) start = d;
        end = start;
        ok = false;
        const std::string endDate = (*src)["endDate"].asString();
        if (dc::IsIsoDate(endDate)) {
            const dc::Date e = dc::ParseIso(endDate, &ok);
            if (ok && e.valid() && !(e < start)) end = e;
        }
        const std::string time = (*src)["time"].asString();
        if (dc::IsTimeText(time)) {
            allDay = false;
            timeText = Utf8ToWide(time);
        }
        const std::string endTime = (*src)["endTime"].asString();
        if (!allDay && dc::IsTimeText(endTime) && endTime > time) endTimeText = Utf8ToWide(endTime);
        important = (*src)["important"].asBool();
        doneState = (*src)["done"].asBool();
        rruleText = (*src)["rrule"].asString();
        reminderMinutes = dc::NormalizeReminderMinutes((*src)["reminder"]);
    }

    const int W = Dp(600);
    const int pad = Dp(18);
    HFONT font = UiFont(false);
    int labelW = TextPx(L"시작 날짜", font) + Dp(14);
    if (labelW < Dp(56)) labelW = Dp(56);
    const int fieldX = pad + labelW;
    const int rowGap = Dp(10);
    const int fieldH = Dp(34);
    const int rowH = fieldH + rowGap;
    const int chipH = Dp(30);
    const int chipGap = Dp(6);

    // 분류 칩 줄 — **두 줄**을 늘 확보한다(관리 창에서 분류를 더해도 다시 그릴 자리가 있다)
    const int chipsBlockH = chipH * 2 + chipGap;

    int y = pad;
    const int yTitle = y;
    y += rowH;
    const int yKind = y;
    y += chipsBlockH + rowGap;
    const int yDates = y;
    y += rowH;
    const int yTimes = y;
    y += rowH;
    const int yRepeat = y;
    y += rowH;
    // v1.0.45 — 매주/격주 요일 토글 줄 · 반복 끝 줄 · 미리보기 1줄
    const int yRepeatDays = y;
    const int dayBtnH = Dp(30);
    y += dayBtnH + Dp(8);
    const int yRepeatEnd = y;
    y += rowH;
    const int yPreview = y;
    y += Dp(22) + Dp(2);
    const int yReminder = y;   // v1.0.38 — 일정 알림
    y += rowH;
    const int yMemo = y;
    const int memoH = Dp(76);
    y += memoH + rowGap;
    const int yImp = y;
    y += Dp(28);
    const int btnH = Dp(34);
    y += Dp(6);
    const int yBtn = y;
    y += btnH + pad;
    const int clientH = y;

    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    const bool repeating = !dc::ParseRrule(rruleText).freq.empty();
    if (editing) {
        caption = repeating ? L"반복 일정 수정" : L"일정 수정";
    } else {
        caption = L"일정 추가";
    }
    if (start.valid()) {
        caption += L" — ";
        caption += std::to_wstring(start.m);
        caption += L"월 ";
        caption += std::to_wstring(start.d);
        caption += L"일 (";
        caption += vc::WeekdayKoShort(dc::WeekdayOf(start));
        caption += L")";
    }
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassAdd, caption.c_str(),
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    AddState st;
    g_add = &st;
    st.hwnd = hwnd;
    st.initialDate = dc::FormatIso(start);
    st.chipFieldX = fieldX;
    st.chipArea = RECT{fieldX, yKind, W - pad, yKind + chipsBlockH};
    st.editId = editing ? (*src)["id"].asString() : std::string();
    st.originalRrule = rruleText;
    st.originalRepeatMode = dc::kRepeatModes[RepeatModeIndexOf(rruleText)];
    st.originalDate = editing ? (*src)["date"].asString() : std::string();
    st.editing = editing;
    st.initialOccurrenceDate = date.valid() ? dc::FormatIso(date)
                                            : (editing ? (*src)["date"].asString() : std::string());

    // ── 제목 ────────────────────────────────────────
    Label(hwnd, L"제목", pad, yTitle + Dp(8), labelW, Dp(20));
    {
        RECT f{fieldX, yTitle, W - pad, yTitle + fieldH};
        g_fields.push_back(FieldRect{f, true});
        st.title = Edit(hwnd, ID_ADD_TITLE, titleText.c_str(), f);
    }

    // ── 분류 칩 ─────────────────────────────────────
    Label(hwnd, L"분류", pad, yKind + Dp(6), labelW, Dp(20));
    {
        // v1.0.27 — 분류를 여럿 고를 수 있게 되었으므로(쉼표 조합) 새 일정의 기본 분류는
        //   **조합의 첫 분류**로 둔다(예전 '한 개' 의미 그대로). '전체'면 업무.
        std::string defaultKind = "work";
        if (!vc::FilterIsAll(g_app.st.eventFilter)) {
            const std::vector<std::string> picked = vc::FilterKinds(g_app.st.eventFilter);
            if (!picked.empty()) defaultKind = picked.front();
        }
        st.chipKind = Utf8ToWide(editing ? kindId : defaultKind);
        AddBuildChips();
    }

    // ── 시작·종료 날짜 (테마 색 칸 + [달력]) ─────────
    {
        Label(hwnd, L"시작 날짜", pad, yDates + Dp(8), labelW, Dp(20));
        const int calW = Dp(44);
        const int dateW = Dp(142);
        st.startDate = Edit(hwnd, ID_ADD_START_DATE, FormatDateText(start).c_str(),
                            RECT{fieldX, yDates, fieldX + dateW, yDates + fieldH});
        g_fields.push_back(FieldRect{RECT{fieldX, yDates, fieldX + dateW, yDates + fieldH}, true});
        st.startCal = Button(hwnd, ID_ADD_START_CAL, L"달력",
                             RECT{fieldX + dateW + Dp(4), yDates + Dp(2),
                                  fieldX + dateW + Dp(4) + calW, yDates + Dp(2) + Dp(30)},
                             BtnSecondary);

        const int endLabelW = TextPx(L"종료 날짜", font) + Dp(12);
        const int endX = fieldX + dateW + calW + Dp(16);
        Label(hwnd, L"종료 날짜", endX, yDates + Dp(8), endLabelW, Dp(20));
        const int endFieldX = endX + endLabelW;
        const int endW = std::max(Dp(110), W - pad - calW - Dp(4) - endFieldX);
        st.endDate = Edit(hwnd, ID_ADD_END_DATE, FormatDateText(end).c_str(),
                          RECT{endFieldX, yDates, endFieldX + endW, yDates + fieldH});
        g_fields.push_back(FieldRect{RECT{endFieldX, yDates, endFieldX + endW, yDates + fieldH}, true});
        st.endCal = Button(hwnd, ID_ADD_END_CAL, L"달력",
                           RECT{endFieldX + endW + Dp(4), yDates + Dp(2),
                                endFieldX + endW + Dp(4) + calW, yDates + Dp(2) + Dp(30)},
                           BtnSecondary);
    }

    // ── 종일 · 시작/종료 시각 ───────────────────────
    {
        int x = fieldX;
        // `종일` 은 기본으로 켜져 있다(시간이 필요할 때만 끈다). 수정이면 일정 값을 따른다.
        st.allday = Check(hwnd, ID_ADD_ALLDAY, L"종일", x, yTimes + Dp(5),
                          CheckWidth(L"종일"), Dp(26), allDay);
        x += CheckWidth(L"종일") + Dp(10);

        const int tLabelW = TextPx(L"시작 시각", font) + Dp(8);
        Label(hwnd, L"시작 시각", x, yTimes + Dp(9), tLabelW, Dp(20));
        x += tLabelW;
        const int timeW = Dp(64);
        g_fields.push_back(FieldRect{RECT{x, yTimes, x + timeW, yTimes + fieldH}, true});
        st.startTime = Edit(hwnd, ID_ADD_START_TIME,
                            timeText.empty() ? L"09:00" : timeText.c_str(),
                            RECT{x, yTimes, x + timeW, yTimes + fieldH});
        x += timeW + Dp(2);
        Button(hwnd, ID_ADD_START_MINUS, L"−", RECT{x, yTimes + Dp(2), x + Dp(24), yTimes + Dp(32)},
               BtnSecondary);
        x += Dp(26);
        Button(hwnd, ID_ADD_START_PLUS, L"＋", RECT{x, yTimes + Dp(2), x + Dp(24), yTimes + Dp(32)},
               BtnSecondary);
        x += Dp(24) + Dp(14);

        const bool endOn = !allDay && !endTimeText.empty();
        const int eLabelW = CheckWidth(L"종료 시각");
        st.endTimeOn = Check(hwnd, ID_ADD_ENDTIME_ON, L"종료 시각", x, yTimes + Dp(5), eLabelW,
                             Dp(26), endOn);
        x += eLabelW + Dp(6);
        g_fields.push_back(FieldRect{RECT{x, yTimes, x + timeW, yTimes + fieldH}, true});
        st.endTime = Edit(hwnd, ID_ADD_END_TIME,
                          endTimeText.empty() ? L"10:00" : endTimeText.c_str(),
                          RECT{x, yTimes, x + timeW, yTimes + fieldH});
        x += timeW + Dp(2);
        Button(hwnd, ID_ADD_END_MINUS, L"−", RECT{x, yTimes + Dp(2), x + Dp(24), yTimes + Dp(32)},
               BtnSecondary);
        x += Dp(26);
        Button(hwnd, ID_ADD_END_PLUS, L"＋", RECT{x, yTimes + Dp(2), x + Dp(24), yTimes + Dp(32)},
               BtnSecondary);
    }

    // ── 반복 ────────────────────────────────────────
    {
        Label(hwnd, L"반복", pad, yRepeat + Dp(8), labelW, Dp(20));
        st.repeat = Combo(hwnd, ID_ADD_REPEAT, fieldX, yRepeat + Dp(2), Dp(150), Dp(240));
        for (int i = 0; i < 6; i++) ComboAdd(st.repeat, dc::RepeatLabelKo(dc::kRepeatModes[i]), i);
        SendMessageW(st.repeat, CB_SETCURSEL,
                     static_cast<WPARAM>(RepeatModeIndexOf(rruleText)), 0);
        Label(hwnd, L"시작 날짜 기준", fieldX + Dp(160), yRepeat + Dp(8), Dp(140), Dp(20));

        // v1.0.45 — 매주/격주 요일 토글(일~토). 시작 날짜 요일은 첫 회차라 늘 포함한다.
        {
            static const wchar_t* kDayText[7] = {L"일", L"월", L"화", L"수", L"목", L"금", L"토"};
            const int dayGap = Dp(4);
            const int dayW = Dp(38);
            for (int i = 0; i < 7; i++) {
                const int x = fieldX + i * (dayW + dayGap);
                st.days[i] = ToggleChip(hwnd, ID_ADD_DAY_BASE + i, kDayText[i],
                                        RECT{x, yRepeatDays, x + dayW, yRepeatDays + dayBtnH}, false);
            }
            const int hintX = fieldX + 7 * (dayW + dayGap) + Dp(6);
            st.repeatDayHint = Label(hwnd, L"시작 요일은 자동 포함", hintX, yRepeatDays + Dp(6),
                                     std::max(0, W - pad - hintX), Dp(20));
        }

        // v1.0.45 — 반복 끝: 계속 반복 / 종료 날짜(YYYY-MM-DD) / 횟수(2~100)
        {
            const dc::RepeatSettings parsed = dc::RepeatSettingsFromRrule(rruleText, start);
            Label(hwnd, L"반복 끝", pad, yRepeatEnd + Dp(8), labelW, Dp(20));
            st.repeatEnd = Combo(hwnd, ID_ADD_REPEAT_END, fieldX, yRepeatEnd + Dp(2), Dp(120), Dp(200));
            ComboAdd(st.repeatEnd, L"계속 반복", 0);
            ComboAdd(st.repeatEnd, L"종료 날짜", 1);
            ComboAdd(st.repeatEnd, L"횟수", 2);
            int endIdx = 0;
            if (parsed.endMode == "until") endIdx = 1;
            else if (parsed.endMode == "count") endIdx = 2;
            SendMessageW(st.repeatEnd, CB_SETCURSEL, static_cast<WPARAM>(endIdx), 0);

            const int untilX = fieldX + Dp(128);
            const int untilW = Dp(120);
            g_fields.push_back(FieldRect{RECT{untilX, yRepeatEnd, untilX + untilW, yRepeatEnd + fieldH}, true});
            st.repeatUntil = Edit(hwnd, ID_ADD_REPEAT_UNTIL,
                                  parsed.until.empty() ? L"" : Utf8ToWide(parsed.until).c_str(),
                                  RECT{untilX, yRepeatEnd, untilX + untilW, yRepeatEnd + fieldH});
            st.repeatUntilCal = Button(hwnd, ID_ADD_REPEAT_UNTIL_CAL, L"달력",
                                       RECT{untilX + untilW + Dp(4), yRepeatEnd + Dp(2),
                                            untilX + untilW + Dp(4) + Dp(44), yRepeatEnd + Dp(2) + Dp(30)},
                                       BtnSecondary);
            const int cntLabelX = untilX + untilW + Dp(4) + Dp(44) + Dp(16);
            Label(hwnd, L"횟수", cntLabelX, yRepeatEnd + Dp(8), Dp(34), Dp(20));
            const int cntX = cntLabelX + Dp(34);
            g_fields.push_back(FieldRect{RECT{cntX, yRepeatEnd, cntX + Dp(54), yRepeatEnd + fieldH}, true});
            const std::wstring countText = parsed.count > 0 ? std::to_wstring(parsed.count) : L"10";
            st.repeatCount = Edit(hwnd, ID_ADD_REPEAT_COUNT, countText.c_str(),
                                  RECT{cntX, yRepeatEnd, cntX + Dp(54), yRepeatEnd + fieldH});
            Label(hwnd, L"회 (2~100)", cntX + Dp(58), yRepeatEnd + Dp(8), Dp(90), Dp(20));
        }

        // v1.0.45 — 현재 설정으로 만들어지는 일정 미리보기 1줄
        st.preview = Label(hwnd, L"", fieldX, yPreview, W - pad - fieldX, Dp(22));
    }

    // ── 알림 (v1.0.38) — 일정수첩 웹 v1.18 · 일정관리 v1.2.1 과 같은 선택지 ──
    {
        Label(hwnd, L"알림", pad, yReminder + Dp(8), labelW, Dp(20));
        st.reminder = Combo(hwnd, ID_ADD_REMINDER, fieldX, yReminder + Dp(2), Dp(170), Dp(240));
        ComboAdd(st.reminder, L"없음", dc::kReminderNone);
        ComboAdd(st.reminder, L"정각 (0분)", 0);
        ComboAdd(st.reminder, L"10분 전", 10);
        ComboAdd(st.reminder, L"30분 전", 30);
        ComboAdd(st.reminder, L"1시간 전", 60);
        ComboAdd(st.reminder, L"1일 전", 1440);
        bool knownChoice = reminderMinutes < 0 || reminderMinutes == 0 || reminderMinutes == 10 ||
                           reminderMinutes == 30 || reminderMinutes == 60 || reminderMinutes == 1440;
        if (!knownChoice) {
            ComboAdd(st.reminder, Utf8ToWide(notify::ReminderLabelKo(reminderMinutes)), reminderMinutes);
        }
        SendMessageW(st.reminder, CB_SETCURSEL,
                     static_cast<WPARAM>(ComboIndexById(st.reminder, reminderMinutes)), 0);
        Label(hwnd, L"시작 몇 분 전에 알릴지 (종일은 오전 9시 기준)", fieldX + Dp(180), yReminder + Dp(8),
              W - pad - (fieldX + Dp(180)), Dp(20));
    }

    // ── 메모 ────────────────────────────────────────
    {
        Label(hwnd, L"메모", pad, yMemo + Dp(8), labelW, Dp(20));
        RECT f{fieldX, yMemo, W - pad, yMemo + memoH};
        g_fields.push_back(FieldRect{f, true});
        st.memo = Edit(hwnd, ID_ADD_MEMO, memoText.c_str(), f, 0, true);
    }

    // ── 중요 · 완료 ────────────────────────────────
    st.important = Check(hwnd, ID_ADD_IMPORTANT, L"중요 표시 (★)", fieldX, yImp,
                         CheckWidth(L"중요 표시 (★)"), Dp(26), important);
    if (editing) {
        st.doneBox = Check(hwnd, ID_ADD_DONE, L"완료",
                        fieldX + CheckWidth(L"중요 표시 (★)") + Dp(18), yImp,
                        CheckWidth(L"완료"), Dp(26), doneState);
    }

    // ── 버튼 ────────────────────────────────────────
    {
        const int bw = Dp(86);
        RECT cancel{W - pad - bw, yBtn, W - pad, yBtn + btnH};
        RECT ok{cancel.left - Dp(8) - bw, yBtn, cancel.left - Dp(8), yBtn + btnH};
        Button(hwnd, ID_ADD_CANCEL, L"취소", cancel, BtnSecondary);
        Button(hwnd, ID_ADD_OK, editing ? L"저장" : L"추가", ok, BtnPrimary);
        if (editing) {
            Button(hwnd, ID_ADD_DELETE, L"삭제", RECT{pad, yBtn, pad + Dp(78), yBtn + btnH},
                   BtnSecondary);
        }
    }

    // v1.0.45 — 반복 요일 단추 초기 상태(저장된 BYDAY, 없으면 시작 요일) + 반복 칸 첫 그림
    {
        const dc::RepeatSettings rs = dc::RepeatSettingsFromRrule(rruleText, start);
        for (int i = 0; i < 7; i++) {
            bool on = std::find(rs.byday.begin(), rs.byday.end(), i) != rs.byday.end();
            if (start.valid() && dc::WeekdayOf(start) == i) on = true;
            SendMessageW(st.days[i], BM_SETCHECK, on ? BST_CHECKED : BST_UNCHECKED, 0);
        }
    }
    AddToggleAllday();      // 안에서 AddRefreshRepeat() 도 부른다
    st.repeatTouched = false;
    st.ready = true;
    CenterOn(hwnd, owner, ow, oh);
    SetFocus(st.title);
    RunModal(hwnd, owner);

    const bool saved = st.saved;
    if (deleted) *deleted = st.deleted;
    g_add = nullptr;
    PutUi(outer);
    return saved;
}

bool DialogAddEvent(HWND owner, const dc::Date& date) {
    return DialogEventEdit(owner, date, std::string(), nullptr);
}

// ══════════════════════════════════════════════════════════
// 할 일 추가·수정 (v1.0.16) — 일정수첩·할일관리와 같은 `todos` 모양
// ══════════════════════════════════════════════════════════
namespace {

enum TodoId {
    ID_TODO_TEXT = 6001,
    ID_TODO_DUE,
    ID_TODO_DUE_CAL,
    ID_TODO_DUE_ON,
    /* v1.0.34: 시작일 — 체크박스 + 날짜 + 달력 */
    ID_TODO_START,
    ID_TODO_START_CAL,
    ID_TODO_START_ON,
    ID_TODO_IMPORTANT,
    ID_TODO_MEMO,
    ID_TODO_OK,
    ID_TODO_CANCEL,
    ID_TODO_DELETE,
    /* v1.0.35: 종료일 아래 `⏰ 반복 · 알림` */
    ID_TODO_EXTRA,
    ID_TODO_CHIP_BASE = 6200,
};

struct TodoState {
    HWND hwnd = nullptr;
    HWND text = nullptr, due = nullptr, dueCal = nullptr, dueOn = nullptr, important = nullptr;
    HWND start = nullptr, startCal = nullptr, startOn = nullptr;
    HWND memo = nullptr;
    /* v1.0.35: 반복·알림 — 종료일 옆 칩과 창에서 고른 값 */
    HWND extra = nullptr;
    dc::TodoExtraDraft extraDraft;
    bool extrasTouched = false;   // 창을 열어 확인을 눌렀는가(아니면 저장된 값을 그대로 둔다)
    std::vector<HWND> chips;
    std::vector<std::string> chipIds;
    std::wstring chipKind;
    std::string editId;      // 비었으면 새로 추가
    bool saved = false;
    bool deleted = false;
    bool done = false;
};

TodoState* g_todo = nullptr;

// ══════════════════════════════════════════════════════════
// 반복 · 알림 창 (v1.0.35) — 할일관리 v1.0.17 의 `⏰` 창과 같은 규칙
//   · 반복: 없음 · 요일별(월~일 여러 칸) · 매월 — 매일은 일곱 칸 모두, 매주는 한 칸
//   · 알림: 켜기/끄기 + 시:분(1분 단위). 시간(하루 종일·09:00…) 줄은 없다.
// ══════════════════════════════════════════════════════════
const wchar_t* kUiClassTodoExtra = L"DesktopCalendarUiTodoExtraW135";

enum ExtraId {
    ID_EX_REPEAT_BASE = 6600,   // 없음 · 요일별 · 매월
    ID_EX_DAY_BASE = 6610,      // 월~일
    ID_EX_ALERT = 6620,
    ID_EX_TIME,
    ID_EX_MINUS,
    ID_EX_PLUS,
    ID_EX_OK,
    ID_EX_CANCEL,
};

struct ExtraState {
    HWND hwnd = nullptr;
    HWND summary = nullptr;
    HWND chips[3] = {nullptr, nullptr, nullptr};
    HWND days[7] = {nullptr, nullptr, nullptr, nullptr, nullptr, nullptr, nullptr};
    HWND alertBox = nullptr;
    HWND time = nullptr;
    HWND minus = nullptr;
    HWND plus = nullptr;
    std::string dateIso;
    dc::TodoExtraDraft draft;
    bool saved = false;
};

ExtraState* g_extra = nullptr;

const char* const kExtraRepeatWires[3] = {"none", "weekdays", "monthly"};

// 창의 단추 상태를 지금 초안에 맞춘다(고를 때마다 부른다).
void ExtraRefresh() {
    ExtraState* st = g_extra;
    if (!st) return;
    for (int i = 0; i < 3; i++) {
        if (!st->chips[i]) continue;
        SendMessageW(st->chips[i], BM_SETCHECK,
                     st->draft.repeat == kExtraRepeatWires[i] ? BST_CHECKED : BST_UNCHECKED, 0);
    }
    const bool weekdays = (st->draft.repeat == "weekdays");
    for (int i = 0; i < 7; i++) {
        if (!st->days[i]) continue;
        const int day = i + 1;
        bool on = false;
        for (size_t k = 0; k < st->draft.days.size(); k++) {
            if (st->draft.days[k] == day) on = true;
        }
        SendMessageW(st->days[i], BM_SETCHECK, on ? BST_CHECKED : BST_UNCHECKED, 0);
        EnableWindow(st->days[i], weekdays ? TRUE : FALSE);
    }
    if (st->alertBox) {
        SendMessageW(st->alertBox, BM_SETCHECK, st->draft.alertOn ? BST_CHECKED : BST_UNCHECKED, 0);
    }
    EnableWindow(st->time, st->draft.alertOn ? TRUE : FALSE);
    EnableWindow(st->minus, st->draft.alertOn ? TRUE : FALSE);
    EnableWindow(st->plus, st->draft.alertOn ? TRUE : FALSE);
    if (st->time) SetWindowTextW(st->time, Utf8ToWide(st->draft.alertClock).c_str());
    const std::string label = dc::TodoExtraLabelOf(
        st->draft.repeat, st->draft.days, st->dateIso,
        st->draft.alertOn ? st->draft.alertClock : std::string());
    if (st->summary) SetWindowTextW(st->summary, Utf8ToWide(label).c_str());
}

void ExtraToggleDay(int day) {
    ExtraState* st = g_extra;
    if (!st) return;
    bool on = false;
    for (size_t k = 0; k < st->draft.days.size(); k++) {
        if (st->draft.days[k] == day) on = true;
    }
    if (on) {
        /* 하나는 남겨 둔다 — 전부 끄면 무엇을 반복하는지 알 수 없다 */
        if (st->draft.days.size() <= 1) return;
        std::vector<int> next;
        for (size_t k = 0; k < st->draft.days.size(); k++) {
            if (st->draft.days[k] != day) next.push_back(st->draft.days[k]);
        }
        st->draft.days = next;
    } else {
        st->draft.days.push_back(day);
        std::sort(st->draft.days.begin(), st->draft.days.end());
    }
    ExtraRefresh();
}

void ExtraCommit() {
    ExtraState* st = g_extra;
    if (!st) return;
    if (st->draft.alertOn) {
        const std::string t = dc::TrimTodo(WideToUtf8(TextOf(st->time)));
        if (!dc::IsTodoClock(t)) {
            MessageBoxW(st->hwnd, L"알림 시각을 08:30 처럼 적어 주세요.", L"반복 · 알림",
                        MB_OK | MB_ICONINFORMATION);
            SetFocus(st->time);
            return;
        }
        st->draft.alertClock = t;
    }
    if (st->draft.repeat == "weekdays" && st->draft.days.empty()) {
        const int own = dc::IsoWeekdayOf(st->dateIso);
        if (own) st->draft.days.push_back(own);
    }
    if (st->draft.repeat != "weekdays") st->draft.days.clear();
    st->saved = true;
    DestroyWindow(st->hwnd);
}

LRESULT CALLBACK ExtraProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            if (id == ID_EX_OK || id == IDOK) {
                ExtraCommit();
            } else if (id == ID_EX_CANCEL || id == IDCANCEL) {
                if (g_extra) g_extra->saved = false;
                DestroyWindow(hwnd);
            } else if (id >= ID_EX_REPEAT_BASE && id < ID_EX_REPEAT_BASE + 3 && g_extra) {
                g_extra->draft.repeat =
                    dc::NormalizeTodoRepeat(kExtraRepeatWires[id - ID_EX_REPEAT_BASE]);
                /* `요일별` 로 처음 넘어오면 종료일의 요일을 켜 둔다(무엇이 반복되는지 바로 보이게) */
                if (g_extra->draft.repeat == "weekdays" && g_extra->draft.days.empty()) {
                    const int own = dc::IsoWeekdayOf(g_extra->dateIso);
                    if (own) g_extra->draft.days.push_back(own);
                }
                ExtraRefresh();
            } else if (id >= ID_EX_DAY_BASE && id < ID_EX_DAY_BASE + 7) {
                ExtraToggleDay(id - ID_EX_DAY_BASE + 1);
            } else if (id == ID_EX_ALERT && g_extra) {
                g_extra->draft.alertOn = Checked(g_extra->alertBox);
                if (g_extra->draft.alertOn && !dc::IsTodoClock(g_extra->draft.alertClock)) {
                    g_extra->draft.alertClock = "09:00";
                }
                ExtraRefresh();
            } else if ((id == ID_EX_MINUS || id == ID_EX_PLUS) && g_extra) {
                const std::string typed = dc::TrimTodo(WideToUtf8(TextOf(g_extra->time)));
                const std::string base = dc::IsTodoClock(typed) ? typed : g_extra->draft.alertClock;
                g_extra->draft.alertClock = dc::TodoClockShift(base, id == ID_EX_PLUS ? 1 : -1);
                ExtraRefresh();
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_extra) g_extra->saved = false;
                DestroyWindow(hwnd);
                return 0;
            }
            if (wParam == VK_RETURN && g_extra && GetFocus() != g_extra->time) {
                ExtraCommit();
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_extra) g_extra->saved = false;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

// [io] 의 반복·알림을 고치는 창. 종료일([dueIso])은 이미 정해져 있다.
bool DialogTodoExtra(HWND owner, const std::string& dueIso, dc::TodoExtraDraft* io) {
    if (!io || dueIso.empty()) return false;
    if (!RegisterDialogClass(kUiClassTodoExtra, ExtraProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(392);
    const int pad = Dp(16);
    HFONT font = UiFont(false);
    const int headH = Dp(26);
    const int sumH = Dp(22);
    const int labelH = Dp(18);
    const int chipsH = Dp(34);
    const int dayH = Dp(34);
    const int hintH = Dp(16);
    const int timeH = Dp(38);
    const int btnH = Dp(34);
    const int gap = Dp(8);

    int y = pad;
    const int yTitle = y;
    y += headH;
    const int ySum = y;
    y += sumH + Dp(2);
    const int yRepLabel = y;
    y += labelH;
    const int yChips = y;
    y += chipsH + Dp(6);
    const int yDays = y;
    y += dayH + Dp(4);
    const int yHint = y;
    y += hintH + gap;
    const int yAlert = y;
    y += Dp(26) + Dp(4);
    const int yTime = y;
    y += timeH + Dp(4);
    const int yTimeHint = y;
    y += hintH + gap;
    const int yBtn = y;
    y += btnH + pad;
    const int clientH = y;

    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassTodoExtra, L"반복 · 알림",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    ExtraState st;
    g_extra = &st;
    st.hwnd = hwnd;
    st.dateIso = dueIso;
    st.draft = *io;

    Label(hwnd, L"반복 · 알림", pad, yTitle, W - pad * 2, Dp(22), true);
    {
        const std::string sub = "종료일 " + dc::TodoShortDay(dueIso);
        Label(hwnd, Utf8ToWide(sub).c_str(), pad, ySum, W - pad * 2, Dp(18));
    }
    st.summary = Label(hwnd, L"", pad, ySum + Dp(18), W - pad * 2, Dp(18), true);

    Label(hwnd, L"반복", pad, yRepLabel, Dp(60), labelH);
    {
        const wchar_t* kChipText[3] = {L"없음", L"요일별", L"매월"};
        const int chipGap = Dp(6);
        const int chipW = (W - pad * 2 - chipGap * 2) / 3;
        for (int i = 0; i < 3; i++) {
            RECT rc{pad + i * (chipW + chipGap), yChips, pad + i * (chipW + chipGap) + chipW,
                    yChips + chipsH};
            st.chips[i] = ToggleChip(hwnd, ID_EX_REPEAT_BASE + i, kChipText[i], rc, false);
        }
    }
    {
        static const wchar_t* kDayText[7] = {L"월", L"화", L"수", L"목", L"금", L"토", L"일"};
        const int dayGap = Dp(4);
        const int dayW = (W - pad * 2 - dayGap * 6) / 7;
        for (int i = 0; i < 7; i++) {
            RECT rc{pad + i * (dayW + dayGap), yDays, pad + i * (dayW + dayGap) + dayW, yDays + dayH};
            st.days[i] = ToggleChip(hwnd, ID_EX_DAY_BASE + i, kDayText[i], rc, false);
        }
    }
    Label(hwnd, L"요일을 여러 개 고를 수 있어요 — 고른 요일마다 반복합니다.", pad, yHint,
          W - pad * 2, hintH);

    Label(hwnd, L"알림", pad, yAlert + Dp(3), Dp(60), Dp(20));
    st.alertBox = Check(hwnd, ID_EX_ALERT, L"켜짐", W - pad - CheckWidth(L"켜짐"), yAlert,
                        CheckWidth(L"켜짐"), Dp(26), false);
    {
        const int wTime = Dp(104);
        g_fields.push_back(FieldRect{RECT{pad, yTime, pad + wTime, yTime + timeH}, true});
        st.time = Edit(hwnd, ID_EX_TIME, L"09:00", RECT{pad, yTime, pad + wTime, yTime + timeH});
        int x = pad + wTime + Dp(6);
        st.minus = Button(hwnd, ID_EX_MINUS, L"−", RECT{x, yTime + Dp(3), x + Dp(30), yTime + Dp(33)},
                          BtnSecondary);
        x += Dp(34);
        st.plus = Button(hwnd, ID_EX_PLUS, L"＋", RECT{x, yTime + Dp(3), x + Dp(30), yTime + Dp(33)},
                         BtnSecondary);
        x += Dp(38);
        Label(hwnd, L"시:분 1분 단위", x, yTime + Dp(10), W - pad - x, Dp(20));
    }
    Label(hwnd, L"마감일 그날 이 시각에 울립니다.", pad, yTimeHint, W - pad * 2, hintH);

    {
        const int bw = Dp(86);
        RECT cancel{W - pad - bw, yBtn, W - pad, yBtn + btnH};
        RECT ok{cancel.left - Dp(8) - bw, yBtn, cancel.left - Dp(8), yBtn + btnH};
        Button(hwnd, ID_EX_CANCEL, L"취소", cancel, BtnSecondary);
        Button(hwnd, ID_EX_OK, L"확인", ok, BtnPrimary);
    }

    ExtraRefresh();
    CenterOn(hwnd, owner, ow, oh);
    RunModal(hwnd, owner);

    const bool saved = st.saved;
    if (saved) *io = st.draft;
    g_extra = nullptr;
    PutUi(outer);
    return saved;
}

void TodoSelectChip(const std::wstring& kind) {
    if (!g_todo) return;
    g_todo->chipKind = kind;
    g_selectedChip = nullptr;
    for (size_t i = 0; i < g_todo->chips.size(); i++) {
        if (g_todo->chipIds[i] == WideToUtf8(kind)) g_selectedChip = g_todo->chips[i];
        InvalidateRect(g_todo->chips[i], nullptr, TRUE);
    }
}

void UpdateTodoExtraButton() {
    if (!g_todo || !g_todo->extra) return;
    const bool dueOn = Checked(g_todo->dueOn);
    EnableWindow(g_todo->extra, dueOn ? TRUE : FALSE);
    dc::Date d;
    const std::string dateIso = ParseDateText(TextOf(g_todo->due), &d) ? dc::FormatIso(d) : std::string();
    const std::string label = dc::TodoExtraLabelOf(
        g_todo->extraDraft.repeat, g_todo->extraDraft.days, dateIso,
        g_todo->extraDraft.alertOn ? g_todo->extraDraft.alertClock : std::string());
    SetWindowTextW(g_todo->extra, (L"⏰ " + Utf8ToWide(label)).c_str());
    const bool on = dc::TodoRepeatRepeats(g_todo->extraDraft.repeat) || g_todo->extraDraft.alertOn;
    SendMessageW(g_todo->extra, BM_SETCHECK, on ? BST_CHECKED : BST_UNCHECKED, 0);
    InvalidateRect(g_todo->extra, nullptr, TRUE);
}

void TodoCommit() {
    if (!g_todo) return;
    dc::TodoInput in;
    in.text = WideToUtf8(TextOf(g_todo->text));
    in.kind = g_todo->chipKind.empty() ? "work" : WideToUtf8(g_todo->chipKind);
    in.pinned = Checked(g_todo->important);
    in.memo = WideToUtf8(TextOf(g_todo->memo));
    if (Checked(g_todo->startOn)) {
        dc::Date d;
        if (!ParseDateText(TextOf(g_todo->start), &d)) {
            MessageBoxW(g_todo->hwnd, L"시작일을 2026-12-11 처럼 적어 주세요.", L"할 일",
                        MB_OK | MB_ICONINFORMATION);
            SetFocus(g_todo->start);
            return;
        }
        in.startDate = dc::FormatIso(d);
    }
    if (Checked(g_todo->dueOn)) {
        dc::Date d;
        if (!ParseDateText(TextOf(g_todo->due), &d)) {
            MessageBoxW(g_todo->hwnd, L"종료일을 2026-12-11 처럼 적어 주세요.", L"할 일",
                        MB_OK | MB_ICONINFORMATION);
            SetFocus(g_todo->due);
            return;
        }
        in.dueDate = dc::FormatIso(d);
    }
    /* v1.0.35: 종료일이 시작일보다 앞서면 저장하지 않는다(어느 쪽을 고칠지 함부로 정하지 않는다) */
    if (!in.startDate.empty() && !in.dueDate.empty() && in.dueDate < in.startDate) {
        MessageBoxW(g_todo->hwnd, L"종료일이 시작일보다 앞서요 — 날짜를 다시 골라 주세요.", L"할 일",
                    MB_OK | MB_ICONINFORMATION);
        SetFocus(g_todo->due);
        return;
    }
    /* v1.0.35: 반복·알림 — ⏰ 창에서 고른 값.
       · 종료일을 끄면 함께 걷힌다(날짜 없는 반복은 뜻이 없다).
       · 창을 열지 않았으면 저장된 값을 그대로 둔다 — 다른 앱이 적은 daily·weekly 도 그대로. */
    in.repeat = g_todo->extraDraft.repeat;
    in.repeatDays = g_todo->extraDraft.days;
    in.alertClock = g_todo->extraDraft.alertOn ? g_todo->extraDraft.alertClock : std::string();
    in.extrasSet = g_todo->extrasTouched || !Checked(g_todo->dueOn) || g_todo->editId.empty();
    std::string error;
    const std::string now = dc::NowIso();
    bool ok = false;
    if (g_todo->editId.empty()) {
        ok = dc::AddTodoToDoc(&g_app.doc, in, now, &error);
    } else {
        ok = dc::UpdateTodoInDoc(&g_app.doc, g_todo->editId, in, now, &error);
    }
    if (!ok) {
        MessageBoxW(g_todo->hwnd, Utf8ToWide(error.empty() ? "저장하지 못했습니다" : error).c_str(),
                    L"할 일", MB_OK | MB_ICONWARNING);
        return;
    }
    StoreSaveDoc();
    g_app.todoDirty = true;
    g_app.docRevision += 1;
    LogLine(L"할 일 %s: %s", g_todo->editId.empty() ? L"추가" : L"수정",
            Utf8ToWide(in.text).c_str());
    g_todo->saved = true;
    g_todo->done = true;
    DestroyWindow(g_todo->hwnd);
}

LRESULT CALLBACK TodoProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            if (id == ID_TODO_OK || id == IDOK) {
                TodoCommit();
            } else if (id == ID_TODO_CANCEL || id == IDCANCEL) {
                if (g_todo) g_todo->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_TODO_DELETE) {
                if (g_todo && !g_todo->editId.empty() &&
                    MessageBoxW(hwnd, L"이 할 일을 보관함으로 옮길까요?\n보관함에서 다시 복구할 수 있습니다.", L"할 일 삭제",
                                MB_YESNO | MB_ICONQUESTION) == IDYES) {
                    if (dc::DeleteTodoFromDoc(&g_app.doc, g_todo->editId, dc::NowIso())) {
                        StoreSaveDoc();
                        g_app.todoDirty = true;
                        g_app.docRevision += 1;
                        g_todo->deleted = true;
                        g_todo->saved = true;
                        g_todo->done = true;
                        DestroyWindow(hwnd);
                    }
                }
            } else if (id == ID_TODO_START_ON && HIWORD(wParam) == BN_CLICKED) {
                if (g_todo) {
                    const bool on = Checked(g_todo->startOn);
                    EnableWindow(g_todo->start, on ? TRUE : FALSE);
                    EnableWindow(g_todo->startCal, on ? TRUE : FALSE);
                }
            } else if (id == ID_TODO_START_CAL) {
                if (g_todo) {
                    dc::Date d;
                    if (!ParseDateText(TextOf(g_todo->start), &d)) d = TodayDate();
                    if (DialogPickDate(hwnd, &d)) {
                        SetWindowTextW(g_todo->start, FormatDateText(d).c_str());
                    }
                }
            } else if (id == ID_TODO_DUE_ON && HIWORD(wParam) == BN_CLICKED) {
                if (g_todo) {
                    const bool on = Checked(g_todo->dueOn);
                    EnableWindow(g_todo->due, on ? TRUE : FALSE);
                    EnableWindow(g_todo->dueCal, on ? TRUE : FALSE);
                    /* v1.0.35: 반복·알림은 종료일이 있을 때만 뜻이 있다 */
                    EnableWindow(g_todo->extra, on ? TRUE : FALSE);
                    UpdateTodoExtraButton();
                }
            } else if (id == ID_TODO_EXTRA) {
                if (g_todo && Checked(g_todo->dueOn)) {
                    dc::Date d;
                    if (!ParseDateText(TextOf(g_todo->due), &d)) {
                        MessageBoxW(g_todo->hwnd, L"종료일을 2026-12-11 처럼 적어 주세요.", L"할 일",
                                    MB_OK | MB_ICONINFORMATION);
                        SetFocus(g_todo->due);
                        return 0;
                    }
                    if (DialogTodoExtra(g_todo->hwnd, dc::FormatIso(d), &g_todo->extraDraft)) {
                        g_todo->extrasTouched = true;
                        UpdateTodoExtraButton();
                    }
                    /* 반복·알림 창이 덮었던 부분을 다시 그린다(입력칸 판도 PutUi 가 되돌렸다) */
                    InvalidateRect(g_todo->hwnd, nullptr, TRUE);
                }
            } else if (id == ID_TODO_DUE_CAL) {
                if (g_todo) {
                    dc::Date d;
                    if (!ParseDateText(TextOf(g_todo->due), &d)) d = TodayDate();
                    if (DialogPickDate(hwnd, &d)) {
                        SetWindowTextW(g_todo->due, FormatDateText(d).c_str());
                    }
                }
            } else if (id >= ID_TODO_CHIP_BASE && g_todo) {
                const size_t idx = static_cast<size_t>(id - ID_TODO_CHIP_BASE);
                if (idx < g_todo->chips.size()) TodoSelectChip(Utf8ToWide(g_todo->chipIds[idx]));
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_todo) g_todo->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            if (wParam == VK_RETURN && g_todo && GetFocus() != g_todo->memo) {
                TodoCommit();
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_todo) g_todo->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogTodoEdit(HWND owner, const std::string& todoId) {
    if (!g_app.st.todoPanel) {
        // 패널이 꺼져 있어도 저장은 된다 — 나중에 켜면 보인다.
        LogLine(L"할 일 창 — 오른쪽 패널은 꺼져 있습니다(저장은 그대로)");
    }
    if (!RegisterDialogClass(kUiClassTodo, TodoProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(480);
    const int pad = Dp(18);
    HFONT font = UiFont(false);
    int labelW = TextPx(L"시작일", font) + Dp(14);   /* v1.0.34: `시작일`·`종료일` 이 가장 긴 이름 */
    if (labelW < Dp(52)) labelW = Dp(52);
    const int fieldX = pad + labelW;
    const int fieldH = Dp(34);
    const int rowGap = Dp(10);
    const int rowH = fieldH + rowGap;
    const int chipH = Dp(30);
    const int memoH = Dp(72);

    // 편집할 항목 찾기
    dc::TodoItem editing;
    bool hasEditing = false;
    if (!todoId.empty()) {
        for (const auto& t : dc::TodoItemsOf(g_app.doc)) {
            if (t.id == todoId) {
                editing = t;
                hasEditing = true;
            }
        }
    }

    int y = pad;
    const int yText = y;
    y += rowH;
    const int yKind = y;
    y += chipH + rowGap;
    /* v1.0.34: 기간 — 시작일 · 종료일 두 줄 */
    const int yStart = y;
    y += rowH;
    const int yDue = y;
    y += rowH;
    /* v1.0.35: `⏰ 반복 · 알림` — 종료일 바로 아래, 체크박스와 같은 왼쪽 자리에서 같은 높이(34dp)로 */
    const int yExtra = y;
    y += rowH;
    const int yImp = y;
    y += Dp(26);
    const int yMemo = y;
    y += memoH + rowGap;
    const int btnH = Dp(34);
    const int yBtn = y;
    y += btnH + pad;
    const int clientH = y;

    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassTodo,
                                hasEditing ? L"할 일 수정" : L"할 일 추가",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    TodoState st;
    g_todo = &st;
    st.hwnd = hwnd;
    st.editId = hasEditing ? editing.id : std::string();

    // ── 내용 ────────────────────────────────────────
    Label(hwnd, L"할 일", pad, yText + Dp(8), labelW, Dp(20));
    {
        RECT f{fieldX, yText, W - pad, yText + fieldH};
        g_fields.push_back(FieldRect{f, true});
        st.text = Edit(hwnd, ID_TODO_TEXT, hasEditing ? Utf8ToWide(editing.text).c_str() : L"", f);
    }

    // ── 분류 칩 ─────────────────────────────────────
    Label(hwnd, L"분류", pad, yKind + Dp(6), labelW, Dp(20));
    {
        std::vector<std::pair<std::string, std::wstring>> specs;
        for (const auto& c : dc::TodoCategoriesWithUsed(g_app.doc)) {
            specs.emplace_back(c.id, Utf8ToWide(c.name));
        }
        int x = fieldX;
        for (size_t i = 0; i < specs.size(); i++) {
            const int w = TextPx(specs[i].second.c_str(), font) + Dp(28);
            if (x > fieldX && x + w > W - pad) break;
            HWND chip = Button(hwnd, ID_TODO_CHIP_BASE + static_cast<int>(i),
                               specs[i].second.c_str(), RECT{x, yKind, x + w, yKind + chipH},
                               BtnChip);
            st.chips.push_back(chip);
            st.chipIds.push_back(specs[i].first);
            x += w + Dp(6);
        }
        std::wstring pick = hasEditing ? Utf8ToWide(editing.kind) : L"work";
        bool found = false;
        for (const auto& id : st.chipIds) {
            if (id == WideToUtf8(pick)) found = true;
        }
        if (!found) pick = st.chipIds.empty() ? L"work" : Utf8ToWide(st.chipIds.front());
        TodoSelectChip(pick);
    }

    // ── 시작일 (v1.0.34) ────────────────────────────
    {
        const bool startOn = hasEditing && !editing.startDate.empty();
        st.startOn = Check(hwnd, ID_TODO_START_ON, L"시작일", fieldX, yStart + Dp(5),
                           CheckWidth(L"시작일"), Dp(26), startOn);
        const int x = fieldX + CheckWidth(L"시작일") + Dp(8);
        const int dateW = Dp(142);
        dc::Date start;
        if (hasEditing) {
            bool ok = false;
            start = dc::ParseIso(editing.startDate, &ok);
            if (!ok) start = TodayDate();
        } else {
            start = TodayDate();
        }
        g_fields.push_back(FieldRect{RECT{x, yStart, x + dateW, yStart + fieldH}, true});
        st.start = Edit(hwnd, ID_TODO_START, FormatDateText(start).c_str(),
                        RECT{x, yStart, x + dateW, yStart + fieldH});
        st.startCal = Button(hwnd, ID_TODO_START_CAL, L"달력",
                             RECT{x + dateW + Dp(4), yStart + Dp(2), x + dateW + Dp(4) + Dp(44),
                                  yStart + Dp(2) + Dp(30)},
                             BtnSecondary);
        EnableWindow(st.start, startOn ? TRUE : FALSE);
        EnableWindow(st.startCal, startOn ? TRUE : FALSE);
    }

    // ── 종료일(마감) ────────────────────────────────
    {
        const bool dueOn = hasEditing && !editing.dueDate.empty();
        st.dueOn = Check(hwnd, ID_TODO_DUE_ON, L"종료일", fieldX, yDue + Dp(5),
                         CheckWidth(L"종료일"), Dp(26), dueOn);
        const int x = fieldX + CheckWidth(L"종료일") + Dp(8);
        const int dateW = Dp(142);
        dc::Date due;
        if (hasEditing) {
            bool ok = false;
            due = dc::ParseIso(editing.dueDate, &ok);
            if (!ok) due = TodayDate();
        } else {
            due = TodayDate();
        }
        g_fields.push_back(FieldRect{RECT{x, yDue, x + dateW, yDue + fieldH}, true});
        st.due = Edit(hwnd, ID_TODO_DUE, FormatDateText(due).c_str(),
                      RECT{x, yDue, x + dateW, yDue + fieldH});
        st.dueCal = Button(hwnd, ID_TODO_DUE_CAL, L"달력",
                           RECT{x + dateW + Dp(4), yDue + Dp(2), x + dateW + Dp(4) + Dp(44),
                                yDue + Dp(2) + Dp(30)},
                           BtnSecondary);
        EnableWindow(st.due, dueOn ? TRUE : FALSE);
        EnableWindow(st.dueCal, dueOn ? TRUE : FALSE);
    }

    // ── 반복 · 알림 (v1.0.35) ────────────────────────
    {
        dc::TodoExtraDraft draft;
        if (hasEditing) {
            draft = dc::TodoExtraDraftFrom(editing.repeat, editing.repeatDays, editing.dueDate,
                                           editing.alertClock);
        }
        st.extraDraft = draft;
        const std::string label = dc::TodoExtraLabelOf(draft.repeat, draft.days, editing.dueDate,
                                                       draft.alertOn ? draft.alertClock : std::string());
        const std::wstring text = L"⏰ " + Utf8ToWide(label);
        const int w = std::min(W - pad - fieldX - Dp(24), TextPx(text.c_str(), font) + Dp(30));
        st.extra = ToggleChip(hwnd, ID_TODO_EXTRA, text.c_str(),
                              RECT{fieldX, yExtra, fieldX + std::max(Dp(96), w), yExtra + fieldH}, false);
        EnableWindow(st.extra, (hasEditing && !editing.dueDate.empty()) ? TRUE : FALSE);
        UpdateTodoExtraButton();
    }

    // ── 중요 ────────────────────────────────────────
    st.important = Check(hwnd, ID_TODO_IMPORTANT, L"중요 (★)", fieldX, yImp,
                         CheckWidth(L"중요 (★)"), Dp(26), hasEditing && editing.pinned);

    // ── 메모 ────────────────────────────────────────
    {
        Label(hwnd, L"메모", pad, yMemo + Dp(8), labelW, Dp(20));
        RECT f{fieldX, yMemo, W - pad, yMemo + memoH};
        g_fields.push_back(FieldRect{f, true});
        st.memo = Edit(hwnd, ID_TODO_MEMO,
                       hasEditing ? Utf8ToWide(editing.memo).c_str() : L"", f, 0, true);
    }

    // ── 버튼 ────────────────────────────────────────
    {
        const int bw = Dp(86);
        RECT cancel{W - pad - bw, yBtn, W - pad, yBtn + btnH};
        RECT ok{cancel.left - Dp(8) - bw, yBtn, cancel.left - Dp(8), yBtn + btnH};
        Button(hwnd, ID_TODO_CANCEL, L"취소", cancel, BtnSecondary);
        Button(hwnd, ID_TODO_OK, hasEditing ? L"저장" : L"추가", ok, BtnPrimary);
        if (hasEditing) {
            Button(hwnd, ID_TODO_DELETE, L"삭제",
                   RECT{pad, yBtn, pad + Dp(78), yBtn + btnH}, BtnSecondary);
        }
    }

    CenterOn(hwnd, owner, ow, oh);
    SetFocus(st.text);
    RunModal(hwnd, owner);

    const bool saved = st.saved;
    g_todo = nullptr;
    PutUi(outer);
    return saved;
}

// ══════════════════════════════════════════════════════════
// v1.0.38 — 할 일 보관함(todoTrash) — 복구 · 영구 삭제 · 전체 비우기
//   일정수첩 웹 v1.35 · 할일관리 v1.0.11 APK 와 같은 문서 키(todoTrash)를 본다.
// ══════════════════════════════════════════════════════════
namespace {

const wchar_t* kUiClassTrash = L"DesktopCalendarUiTrashW138";

enum TrashId {
    ID_TRASH_LIST = 8001,
    ID_TRASH_RESTORE,
    ID_TRASH_PURGE,
    ID_TRASH_PURGE_ALL,
    ID_TRASH_CLOSE,
};

struct TrashState {
    HWND hwnd = nullptr;
    HWND list = nullptr;
    HWND restore = nullptr, purge = nullptr, purgeAll = nullptr;
    HWND emptyNote = nullptr;
    std::vector<dc::Json> entries;   // 지금 보관함(최근에 지운 것이 먼저)
    bool changed = false;
    bool done = false;
};

TrashState* g_trash = nullptr;

// UTC ISO(deletedAt) → 이 PC 시각으로 `오늘 14:03 지움` 처럼.
std::wstring TrashDeletedLabel(const std::string& iso) {
    const long long ms = dc::IsoStampToMillis(iso);
    if (ms <= 0) return L"지운 시각 모름";
    ULARGE_INTEGER u;
    u.QuadPart = static_cast<ULONGLONG>(ms + 11644473600000LL) * 10000ULL;
    FILETIME ft;
    ft.dwLowDateTime = u.LowPart;
    ft.dwHighDateTime = u.HighPart;
    FILETIME lft;
    SYSTEMTIME st{};
    if (!FileTimeToLocalFileTime(&ft, &lft) || !FileTimeToSystemTime(&lft, &st)) return L"지운 시각 모름";
    SYSTEMTIME nows;
    GetLocalTime(&nows);
    const dc::Date dDel{st.wYear, st.wMonth, st.wDay};
    const dc::Date dNow{nows.wYear, nows.wMonth, nows.wDay};
    const int days = dc::DaysBetween(dDel, dNow);
    wchar_t hm[16];
    swprintf(hm, 16, L"%02d:%02d", st.wHour, st.wMinute);
    if (days <= 0) return std::wstring(L"오늘 ") + hm + L" 지움";
    if (days == 1) return std::wstring(L"어제 ") + hm + L" 지움";
    if (days < 7) return std::to_wstring(days) + L"일 전 지움";
    wchar_t md[32];
    swprintf(md, 32, L"%d.%02d %02d:%02d 지움", st.wMonth, st.wDay, st.wHour, st.wMinute);
    return md;
}

void TrashUpdateButtons() {
    if (!g_trash) return;
    const int sel = static_cast<int>(SendMessageW(g_trash->list, LB_GETCURSEL, 0, 0));
    const bool hasSel = sel >= 0 && sel < static_cast<int>(g_trash->entries.size());
    EnableWindow(g_trash->restore, hasSel ? TRUE : FALSE);
    EnableWindow(g_trash->purge, hasSel ? TRUE : FALSE);
    EnableWindow(g_trash->purgeAll, !g_trash->entries.empty() ? TRUE : FALSE);
}

void TrashRefreshList() {
    if (!g_trash || !g_trash->list) return;
    g_trash->entries = dc::TodoTrashEntriesOf(g_app.doc);
    SendMessageW(g_trash->list, LB_RESETCONTENT, 0, 0);
    for (const auto& e : g_trash->entries) {
        const std::wstring title = Utf8ToWide(dc::CleanTodoText(e["text"].asString()));
        const std::wstring line = title + L"  ·  " + TrashDeletedLabel(e["deletedAt"].asString());
        SendMessageW(g_trash->list, LB_ADDSTRING, 0, reinterpret_cast<LPARAM>(line.c_str()));
    }
    if (g_trash->emptyNote) {
        ShowWindow(g_trash->emptyNote, g_trash->entries.empty() ? SW_SHOW : SW_HIDE);
    }
    TrashUpdateButtons();
    InvalidateRect(g_trash->hwnd, nullptr, TRUE);
}

void TrashMarkChanged(const wchar_t* what) {
    StoreSaveDoc();
    g_app.todoDirty = true;
    g_app.docRevision += 1;
    if (g_trash) g_trash->changed = true;
    NativeRefreshEvents();
    WindowRepaint();
    LogLine(L"할 일 보관함: %s", what);
}

LRESULT CALLBACK TrashProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            const int code = HIWORD(wParam);
            if (id == ID_TRASH_CLOSE || id == IDCANCEL) {
                if (g_trash) g_trash->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_TRASH_LIST && code == LBN_SELCHANGE) {
                TrashUpdateButtons();
            } else if (id == ID_TRASH_RESTORE) {
                if (g_trash) {
                    const int sel = static_cast<int>(SendMessageW(g_trash->list, LB_GETCURSEL, 0, 0));
                    if (sel < 0 || sel >= static_cast<int>(g_trash->entries.size())) return 0;
                    const std::string todoId = g_trash->entries[static_cast<size_t>(sel)]["id"].asString();
                    if (dc::RestoreTodoFromTrash(&g_app.doc, todoId, dc::NowIso())) {
                        TrashMarkChanged(L"할 일을 복구했습니다");
                        TrashRefreshList();
                    } else {
                        MessageBoxW(hwnd, L"목록이 가득 차 복구하지 못했어요. 하나 지운 뒤 다시 해 보세요.",
                                    L"할 일 보관함", MB_OK | MB_ICONINFORMATION);
                    }
                }
            } else if (id == ID_TRASH_PURGE) {
                if (g_trash) {
                    const int sel = static_cast<int>(SendMessageW(g_trash->list, LB_GETCURSEL, 0, 0));
                    if (sel < 0 || sel >= static_cast<int>(g_trash->entries.size())) return 0;
                    if (MessageBoxW(hwnd,
                                    L"이 할 일을 영구 삭제할까요?\n보관함에서도 완전히 지워지고 되돌릴 수 없어요.\n"
                                    L"다른 기기와 폰 앱에서도 함께 사라집니다.",
                                    L"영구 삭제", MB_YESNO | MB_ICONQUESTION) != IDYES) {
                        return 0;
                    }
                    const std::string todoId = g_trash->entries[static_cast<size_t>(sel)]["id"].asString();
                    if (dc::PurgeTodoFromTrash(&g_app.doc, todoId, dc::NowIso())) {
                        TrashMarkChanged(L"할 일을 영구 삭제했습니다");
                        TrashRefreshList();
                    }
                }
            } else if (id == ID_TRASH_PURGE_ALL) {
                if (g_trash) {
                    const int n = static_cast<int>(g_trash->entries.size());
                    if (n <= 0) return 0;
                    wchar_t ask[128];
                    swprintf(ask, 128, L"보관함을 모두 비울까요? (%d개)\n비운 항목은 되돌릴 수 없습니다.", n);
                    if (MessageBoxW(hwnd, ask, L"전체 비우기", MB_YESNO | MB_ICONQUESTION) != IDYES) return 0;
                    if (dc::PurgeAllTodoTrash(&g_app.doc, dc::NowIso()) > 0) {
                        TrashMarkChanged(L"보관함을 비웠습니다");
                        TrashRefreshList();
                    }
                }
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_trash) g_trash->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_trash) g_trash->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogTodoTrash(HWND owner) {
    if (!RegisterDialogClass(kUiClassTrash, TrashProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(470);
    const int pad = Dp(18);
    const int listH = Dp(260);
    const int btnH = Dp(34);
    int y = pad;
    const int yNote = y;
    y += Dp(44);
    const int yList = y;
    y += listH + Dp(12);
    const int yBtn = y;
    y += btnH + pad;
    int ow = W, oh = y;
    ClientToOuterSize(&ow, &oh);

    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassTrash, L"할 일 보관함",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    TrashState st;
    g_trash = &st;
    st.hwnd = hwnd;
    st.done = false;

    Label(hwnd, L"지운 할 일은 여기 보관됩니다. 복구하면 원래 목록으로 돌아가고, 영구 삭제하면 되돌릴 수 없어요.\n"
                L"폰·웹 앱(할일관리·일정수첩)과 같은 보관함(todoTrash)을 씁니다.",
          pad, yNote, W - pad * 2, Dp(40));

    st.list = CreateWindowExW(0, L"LISTBOX", nullptr,
                              WS_CHILD | WS_VISIBLE | WS_TABSTOP | WS_VSCROLL | WS_BORDER | LBS_NOTIFY |
                                  LBS_NOINTEGRALHEIGHT,
                              pad, yList, W - pad * 2, listH, hwnd,
                              reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_TRASH_LIST)), g_app.inst,
                              nullptr);
    ApplyUiFont(st.list);
    ThemeCommonControl(st.list, L"DarkMode_Explorer");

    st.emptyNote = Label(hwnd, L"보관함이 비어 있어요", pad + Dp(14), yList + Dp(12), Dp(200), Dp(22));

    const int bw1 = Dp(76), bw2 = Dp(92), bw3 = Dp(104);
    st.restore = Button(hwnd, ID_TRASH_RESTORE, L"복구",
                        RECT{pad, yBtn, pad + bw1, yBtn + btnH}, BtnPrimary);
    st.purge = Button(hwnd, ID_TRASH_PURGE, L"영구 삭제",
                      RECT{pad + bw1 + Dp(6), yBtn, pad + bw1 + Dp(6) + bw2, yBtn + btnH},
                      BtnSecondary);
    st.purgeAll = Button(hwnd, ID_TRASH_PURGE_ALL, L"전체 비우기",
                         RECT{pad + bw1 + bw2 + Dp(12), yBtn,
                              pad + bw1 + bw2 + Dp(12) + bw3, yBtn + btnH},
                         BtnSecondary);
    Button(hwnd, ID_TRASH_CLOSE, L"닫기", RECT{W - pad - Dp(86), yBtn, W - pad, yBtn + btnH},
           BtnSecondary);

    TrashRefreshList();
    CenterOn(hwnd, owner, ow, oh);
    RunModal(hwnd, owner);

    const bool changed = st.changed;
    g_trash = nullptr;
    PutUi(outer);
    return changed;
}

// ══════════════════════════════════════════════════════════
// 분류 관리 (v1.0.16) — 이름·색·순서·추가·삭제, eventCategories 로 동기화
//   일정수첩 v1.21 · 일정관리 v1.2.4 와 같은 규칙(기본 세 분류는 지울 수 없고,
//   지운 맞춤 분류는 tombstone 으로 남기며 그 일정은 `개인` 으로 옮긴다).
//
//   v1.0.28 — **표시 순서**(달력 표시 우선순위) 세 칸을 더했다.
//     `제일 위` · `기본` · `제일 아래` 중 하나를 고르면 `eventCategories[].priority` 에
//     top/normal/bottom 으로 저장되고, 날짜 칸에서 겹칠 때 그 순서대로 위아래에 놓인다.
//     (할 일 분류에는 이 칸이 없다 — 할 일은 달력 칸에 그리지 않는다.)
//   v1.0.30 — 네 번째 칸 **`하단고정`** 을 더했다. 그 분류의 일정은 날짜 칸의 **맨 아래(바닥)** 에
//     붙는다 — 그날 다른 일정이 몇 개든 자리가 움직이지 않는다(값 bottomFixed).
// ══════════════════════════════════════════════════════════
namespace {

enum CatId {
    ID_CAT_NAME = 7001,
    ID_CAT_ADD,
    ID_CAT_UP,
    ID_CAT_DOWN,
    ID_CAT_DEL,
    ID_CAT_CUSTOM,   // v1.0.40 — 직접 고른 색(ChooseColorW)
    ID_CAT_CLOSE,
};

struct CatState {
    HWND hwnd = nullptr;
    HWND name = nullptr;
    std::string selId;
    RECT rowsArea{0, 0, 0, 0};
    int rowH = 0;
    RECT colorsArea{0, 0, 0, 0};
    int swatchW = 0;
    int swatchGap = 0;      // v1.0.21 — 색 동그라미 사이
    int swatchRows = 1;     // v1.0.21 — 24색을 8×3 으로 높인다
    RECT nameLabel{0, 0, 0, 0};
    RECT colorLabel{0, 0, 0, 0};
    RECT customSwatch{0, 0, 0, 0};   // v1.0.40 — 직접 고른 색 고르기(컬러 선택 창)
    // v1.0.28 — 표시 순서 칸(제일 위 · 기본 · 제일 아래). 일정 분류에만 있다. v1.0.30 — 하단고정 추가
    bool prioShown = false;
    RECT prioArea{0, 0, 0, 0};
    RECT prioLabel{0, 0, 0, 0};
    int prioSegW = 0;
    bool applying = false;
    bool done = false;
};

// v1.0.21 — 색 고르기 그리드
//   24색을 **8개씩 3줄**로 높인다(2~3줄 규칙). 한 줄에 6개뿐이던 v1.0.20 은 창 폭을 그대로 쓰므로
//   한 칸(28px)·사이(8px)를 유지해도 8×3 = 280px 로 좁은 자리(Dp(370))에 들어간다.
constexpr int kSwatchPerRow = 8;

CatState* g_cat = nullptr;

const vc::Palette& CatPalette() {
    static vc::Palette p = vc::PaletteFor(false);
    return p;
}

// 색 토큰(프리셋 이름 또는 #RRGGBB) → 분류 점 색. 모르는 이름은 v1.0.20 과 같이 `violet`(3).
vc::VColor CatDotColor(const std::string& color) {
    dc::ColorDef def;
    if (dc::IsHexColor(color) && dc::ColorDefFromHex(color, &def)) {
        return vc::VColor(def.bar[0], def.bar[1], def.bar[2]);
    }
    const int idx = dc::ColorIndexByName(color);
    return CatPalette().bar[idx >= 0 ? idx : 3];
}

// ── v1.0.19: 분류 관리 창을 **일정·할 일 두 영역**이 함께 쓴다 ─────────
//   화면·단추·동작은 같고, 다루는 목록과 저장 영역만 다르다:
//     일정 → eventCategories  (기본 업무·개인·기념일, 지운 일정은 '개인'으로)
//     할 일 → todoCategories  (기본 업무·개인, 지운 할 일은 '업무'로)
enum CatDomain { CatDomainEvents = 0, CatDomainTodos = 1 };

CatDomain g_catDomain = CatDomainEvents;

const wchar_t* CatDomainTitle() {
    return g_catDomain == CatDomainTodos ? L"할 일 분류" : L"분류 관리";
}

struct CatRowView {
    std::string id;
    std::string name;
    std::string color;
    bool builtIn = false;
    int priority = dc::EventPriorityNormal;   // v1.0.28 — 표시 순서(할 일 분류는 기본 고정)
};

std::vector<CatRowView> CatListOf(CatDomain domain) {
    std::vector<CatRowView> out;
    if (domain == CatDomainTodos) {
        for (const auto& c : dc::TodoCategoriesOf(g_app.doc)) {
            out.push_back(CatRowView{c.id, c.name, c.color, c.builtIn, dc::EventPriorityNormal});
        }
        return out;
    }
    // ── v1.0.20: **강제 종료의 원인** ──────────────────────────────
    //   v1.0.19 는 여기서 `CatListOf(g_catDomain)` 을 다시 불렀다. g_catDomain 은 이 화면이
    //   다루는 영역(일정/할 일)인데, 일정 쪽이면 늘 `CatDomainEvents` 라 **자기 자신을 끝없이**
    //   불렀다 → 스택이 넘쳐 프로세스가 그대로 죽었다(실기기 로그: 예외 기록 없이 10:06:31
    //   마지막 줄 → 33초 뒤 재시작). 일정 분류는 eventCategories 에서 읽는다.
    for (const auto& c : dc::EventCatsAlive(g_app.doc)) {
        out.push_back(CatRowView{c.id, c.name, c.color, c.builtIn, c.priority});
    }
    return out;
}

bool CatIsBuiltInOf(CatDomain domain, const std::string& id) {
    return domain == CatDomainTodos ? dc::IsBuiltInTodoKind(id) : dc::IsBuiltInEventKind(id);
}

bool CatAddOf(CatDomain domain, const std::string& name, const std::string& color,
              const std::string& nowIso, std::string* error) {
    return domain == CatDomainTodos
               ? dc::AddTodoCategory(&g_app.doc, name, color, nowIso, error)
               : dc::AddEventCategory(&g_app.doc, name, color, nowIso, error);
}

bool CatUpdateOf(CatDomain domain, const std::string& id, const std::string& name,
                 const std::string& color, const std::string& nowIso, std::string* error) {
    return domain == CatDomainTodos
               ? dc::UpdateTodoCategory(&g_app.doc, id, name, color, nowIso, error)
               : dc::UpdateEventCategory(&g_app.doc, id, name, color, nowIso, error);
}

bool CatMoveOf(CatDomain domain, const std::string& id, int delta, const std::string& nowIso) {
    return domain == CatDomainTodos ? dc::MoveTodoCategory(&g_app.doc, id, delta, nowIso)
                                    : dc::MoveEventCategory(&g_app.doc, id, delta, nowIso);
}

bool CatDeleteOf(CatDomain domain, const std::string& id, const std::string& nowIso,
                 std::string* error) {
    return domain == CatDomainTodos ? dc::DeleteTodoCategory(&g_app.doc, id, nowIso, error)
                                    : dc::DeleteEventCategory(&g_app.doc, id, nowIso, error);
}

// 바꾼 것을 저장하고 화면을 다시 그린다 — 영역별로 따로 표시한다(일정 / 할 일).
void CatMarkChanged() {
    StoreSaveDoc();
    if (g_catDomain == CatDomainTodos) {
        g_app.todoDirty = true;
    } else {
        g_app.docDirty = true;
    }
    g_app.docRevision += 1;
    NativeRefreshEvents();
}

void CatPaint(HWND hwnd) {
    PAINTSTRUCT ps;
    HDC dc = BeginPaint(hwnd, &ps);
    RECT rc;
    GetClientRect(hwnd, &rc);
    HBRUSH bg = CreateSolidBrush(RGB(g_theme.bg.r, g_theme.bg.g, g_theme.bg.b));
    FillRect(dc, &rc, bg);
    DeleteObject(bg);

    // 입력칸 판
    for (const auto& f : g_fields) {
        HBRUSH fill = CreateSolidBrush(RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
        HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                             RGB(g_theme.line.r, g_theme.line.g, g_theme.line.b));
        HGDIOBJ oldB = SelectObject(dc, fill);
        HGDIOBJ oldP = SelectObject(dc, pen);
        RoundRect(dc, f.rc.left, f.rc.top, f.rc.right, f.rc.bottom, Dp(11), Dp(11));
        SelectObject(dc, oldB);
        SelectObject(dc, oldP);
        DeleteObject(fill);
        DeleteObject(pen);
    }

    SetBkMode(dc, TRANSPARENT);
    const std::vector<CatRowView> cats = CatListOf(g_catDomain);

    // 라벨
    HGDIOBJ oldFont = SelectObject(dc, UiFont(false));
    if (g_cat) {
        SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
        RECT nl = g_cat->nameLabel;
        DrawTextW(dc, L"이름", -1, &nl, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
        RECT cl = g_cat->colorLabel;
        DrawTextW(dc, L"색", -1, &cl, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
    }
    // ── v1.0.28: 표시 순서 칸 ────────────────────────
    //   고른 분류의 priority 를 `제일 위`·`기본`·`제일 아래`·`하단고정` 중 하나로 채운다(v1.0.30).
    //   누르면 그 자리에서 저장되고 달력 막대 순서가 바로 바뀐다(WM_LBUTTONDOWN).
    if (g_cat && g_cat->prioShown) {
        int selPrio = dc::EventPriorityNormal;
        for (const auto& c : cats) {
            if (c.id == g_cat->selId) selPrio = c.priority;
        }
        SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
        RECT pl = g_cat->prioLabel;
        DrawTextW(dc, L"표시 순서", -1, &pl, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
        const int gap = Dp(4);
        const int segTop = g_cat->prioArea.top;
        const int segH = g_cat->prioArea.bottom - g_cat->prioArea.top;
        for (int i = 0; i < dc::EventPriorityCount; i++) {
            const int left = g_cat->prioArea.left + i * (g_cat->prioSegW + gap);
            RECT r{left, segTop, left + g_cat->prioSegW, segTop + segH};
            const bool on = (i == selPrio);
            const vc::VColor fillC = on ? g_theme.accent : g_theme.field;
            HBRUSH fill = CreateSolidBrush(RGB(fillC.r, fillC.g, fillC.b));
            HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                                 RGB(g_theme.line.r, g_theme.line.g, g_theme.line.b));
            HGDIOBJ oldB = SelectObject(dc, fill);
            HGDIOBJ oldP = SelectObject(dc, pen);
            RoundRect(dc, r.left, r.top, r.right, r.bottom, Dp(9), Dp(9));
            SelectObject(dc, oldB);
            SelectObject(dc, oldP);
            DeleteObject(fill);
            DeleteObject(pen);
            SetTextColor(dc, on ? RGB(255, 255, 255)
                                : RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
            DrawTextW(dc, dc::EventPriorityLabel(i), -1, &r,
                      DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
        }
        SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
    }
    for (size_t i = 0; i < cats.size() && g_cat; i++) {
        RECT r{g_cat->rowsArea.left, g_cat->rowsArea.top + static_cast<int>(i) * g_cat->rowH,
               g_cat->rowsArea.right, g_cat->rowsArea.top + static_cast<int>(i + 1) * g_cat->rowH};
        r.bottom -= Dp(3);
        const bool sel = (cats[i].id == g_cat->selId);
        if (sel) {
            HBRUSH fill = CreateSolidBrush(RGB(g_theme.soft.r, g_theme.soft.g, g_theme.soft.b));
            HGDIOBJ oldB = SelectObject(dc, fill);
            HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
            RoundRect(dc, r.left, r.top, r.right, r.bottom, Dp(8), Dp(8));
            SelectObject(dc, oldB);
            SelectObject(dc, oldP);
            DeleteObject(fill);
        }
        // 색 점 — v1.0.40: 직접 고른 #RRGGBB 도 그 색으로 찍는다.
        const vc::VColor dot = CatDotColor(cats[i].color);
        HBRUSH dotBrush = CreateSolidBrush(RGB(dot.r, dot.g, dot.b));
        HGDIOBJ oldB = SelectObject(dc, dotBrush);
        HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
        const int cy = (r.top + r.bottom) / 2;
        Ellipse(dc, r.left + Dp(10), cy - Dp(5), r.left + Dp(20), cy + Dp(5));
        SelectObject(dc, oldB);
        SelectObject(dc, oldP);
        DeleteObject(dotBrush);

        SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
        // v1.0.28 — 기본이 아닌 분류는 줄 오른쪽에 표시 순서를 작게 적는다(`▲ 제일 위`).
        //   v1.0.30 — 하단고정은 `↓ 하단고정`.
        const bool showBadge = g_cat->prioShown && cats[i].priority != dc::EventPriorityNormal;
        RECT tr{r.left + Dp(30), r.top, r.right - Dp(70) - (showBadge ? Dp(84) : 0), r.bottom};
        DrawTextW(dc, Utf8ToWide(cats[i].name).c_str(), -1, &tr,
                  DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS);
        if (showBadge) {
            SetTextColor(dc, RGB(g_theme.muted.r, g_theme.muted.g, g_theme.muted.b));
            RECT pr{r.right - Dp(70) - Dp(84), r.top, r.right - Dp(70), r.bottom};
            const std::wstring badge =
                (cats[i].priority == dc::EventPriorityTop
                     ? L"▲ "
                     : (cats[i].priority == dc::EventPriorityBottomFixed ? L"↓ " : L"▼ ")) +
                std::wstring(dc::EventPriorityLabel(cats[i].priority));
            DrawTextW(dc, badge.c_str(), -1, &pr,
                      DT_RIGHT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
            SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
        }
        if (cats[i].builtIn) {
            SetTextColor(dc, RGB(g_theme.muted.r, g_theme.muted.g, g_theme.muted.b));
            RECT br{r.right - Dp(66), r.top, r.right - Dp(10), r.bottom};
            DrawTextW(dc, L"기본", -1, &br, DT_RIGHT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
        }
    }

    // 색 고르기 — v1.0.40: 프리셋 48색을 8개씩 6줄로 + 오른쪽에 직접 고른 색 동그라미
    if (g_cat) {
        std::string selColor = "violet";
        for (const auto& c : cats) {
            if (c.id == g_cat->selId) selColor = c.color;
        }
        const bool selCustom = dc::IsHexColor(selColor);
        const int selIdx = selCustom ? -1 : dc::ColorIndexByName(selColor);
        for (int i = 0; i < vc::kPresetCount; i++) {
            const int col = i % kSwatchPerRow;
            const int row = i / kSwatchPerRow;
            const int l = g_cat->colorsArea.left + col * (g_cat->swatchW + g_cat->swatchGap);
            const int t = g_cat->colorsArea.top + row * (g_cat->swatchW + g_cat->swatchGap);
            RECT r{l, t, l + g_cat->swatchW, t + g_cat->swatchW};
            const vc::VColor c = CatPalette().bar[i];
            HBRUSH b = CreateSolidBrush(RGB(c.r, c.g, c.b));
            HGDIOBJ oldB = SelectObject(dc, b);
            HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
            Ellipse(dc, r.left, r.top, r.right, r.bottom);
            SelectObject(dc, oldB);
            SelectObject(dc, oldP);
            DeleteObject(b);
            if (i == selIdx) {
                HPEN pen = CreatePen(PS_SOLID, std::max(2, Dp(2)),
                                     RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
                HGDIOBJ oldP2 = SelectObject(dc, pen);
                HGDIOBJ oldB2 = SelectObject(dc, GetStockObject(NULL_BRUSH));
                Ellipse(dc, r.left - Dp(3), r.top - Dp(3), r.right + Dp(3), r.bottom + Dp(3));
                SelectObject(dc, oldP2);
                SelectObject(dc, oldB2);
                DeleteObject(pen);
            }
        }
        // 직접 고른 색 동그라미 — 프리셋이면 빈 테두리 원(＋), 직접 고른 색이면 그 색으로 채우고 테두리.
        const RECT cr = g_cat->customSwatch;
        if (cr.right > cr.left) {
            if (selCustom) {
                dc::ColorDef def;
                dc::ColorDefFromHex(selColor, &def);
                HBRUSH b = CreateSolidBrush(RGB(def.bar[0], def.bar[1], def.bar[2]));
                HGDIOBJ oldB = SelectObject(dc, b);
                HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
                Ellipse(dc, cr.left, cr.top, cr.right, cr.bottom);
                SelectObject(dc, oldB);
                SelectObject(dc, oldP);
                DeleteObject(b);
            }
            HPEN pen = CreatePen(PS_SOLID, std::max(selCustom ? 2 : 1, Dp(selCustom ? 2 : 1)),
                                 RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
            HGDIOBJ oldP2 = SelectObject(dc, pen);
            HGDIOBJ oldB2 = SelectObject(dc, GetStockObject(NULL_BRUSH));
            Ellipse(dc, cr.left, cr.top, cr.right, cr.bottom);
            SelectObject(dc, oldP2);
            SelectObject(dc, oldB2);
            DeleteObject(pen);
            if (!selCustom) {
                SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
                DrawTextW(dc, L"＋", -1, const_cast<RECT*>(&cr),
                          DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
            }
        }
    }
    SelectObject(dc, oldFont);
    EndPaint(hwnd, &ps);
}

// 창 크기·자리를 분류 수에 맞춰 다시 잡는다(추가·삭제 때 개수가 바뀐다).
void CatRelayout() {
    if (!g_cat || !g_cat->hwnd) return;
    const int W = Dp(470);
    const int pad = Dp(18);
    const int titleH = Dp(22);
    const int rowH = Dp(34);
    const int btnH = Dp(34);
    const int count = std::max(3, static_cast<int>(CatListOf(g_catDomain).size()));
    const int rowsTop = pad + titleH + Dp(6);
    const int gridH = count * rowH;
    const int yName = rowsTop + gridH + Dp(14);
    const int nameRowH = Dp(34);
    // v1.0.28 — 표시 순서 칸(일정 분류에만). v1.0.30 — 네 칸(제일 위 · 기본 · 제일 아래 · 하단고정).
    const bool showPrio = (g_catDomain == CatDomainEvents);
    const int prioH = Dp(30);
    const int yPrio = yName + nameRowH + Dp(10);
    const int yColors = showPrio ? yPrio + prioH + Dp(12) : yName + nameRowH + Dp(12);
    // v1.0.40 — 색 동그라미 프리셋 48개(8개씩 6줄)
    const int swatch = Dp(28);
    const int swatchGap = Dp(8);
    const int swatchRows = (vc::kPresetCount + kSwatchPerRow - 1) / kSwatchPerRow;
    const int colorsH = swatchRows * swatch + (swatchRows - 1) * swatchGap;
    const int yBtn = yColors + colorsH + Dp(16);
    const int clientH = yBtn + btnH + pad;

    g_cat->rowH = rowH;
    g_cat->rowsArea = RECT{pad, rowsTop, W - pad, rowsTop + gridH};

    RECT wr;
    GetWindowRect(g_cat->hwnd, &wr);
    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    SetWindowPos(g_cat->hwnd, nullptr, wr.left, wr.top, ow, oh,
                 SWP_NOZORDER | SWP_NOACTIVATE);

    // 이름 입력칸 판 — g_fields 를 이 대화상자 것만 다시 만든다
    RECT nameField{pad + Dp(64), yName, W - pad, yName + nameRowH};
    g_fields.clear();
    g_fields.push_back(FieldRect{nameField, true});
    SetWindowPos(g_cat->name, nullptr, nameField.left + Dp(11), nameField.top + Dp(5),
                 std::max<int>(Dp(30), nameField.right - nameField.left - Dp(22)),
                 std::max<int>(Dp(18), nameField.bottom - nameField.top - Dp(10)),
                 SWP_NOZORDER | SWP_NOACTIVATE);

    g_cat->swatchW = swatch;
    g_cat->swatchGap = swatchGap;
    g_cat->swatchRows = swatchRows;
    g_cat->colorsArea = RECT{pad + Dp(64), yColors, W - pad, yColors + colorsH};
    // 직접 고른 색 동그라미 — 그리드 오른쪽 빈 자리(8칸 끝 + 4dp)
    {
        const int cx0 = g_cat->colorsArea.left + kSwatchPerRow * (swatch + swatchGap) + Dp(4);
        g_cat->customSwatch = RECT{cx0, yColors, cx0 + swatch, yColors + swatch};
    }
    g_cat->nameLabel = RECT{pad, yName + Dp(6), pad + Dp(60), yName + Dp(26)};
    g_cat->colorLabel = RECT{pad, yColors, pad + Dp(60), yColors + Dp(28)};
    // v1.0.28 — 표시 순서 칸의 자리(폭 88 · 사이 4). v1.0.30 — 네 칸 = 4×88 + 3×4 = 364 (창 안쪽 370)
    g_cat->prioShown = showPrio;
    g_cat->prioSegW = Dp(88);
    g_cat->prioArea = RECT{pad + Dp(64), yPrio,
                           pad + Dp(64) + dc::EventPriorityCount * g_cat->prioSegW +
                               (dc::EventPriorityCount - 1) * Dp(4),
                           yPrio + prioH};
    g_cat->prioLabel = RECT{pad, yPrio + (prioH - Dp(20)) / 2, pad + Dp(60),
                            yPrio + (prioH - Dp(20)) / 2 + Dp(20)};

    // 아래 단추 — v1.0.40: `직접 색` 이 더해져 다섯 단추 × 64 + 닫기
    const int bw = Dp(64);
    int x = pad;
    auto place = [&](int id, const wchar_t* text, int w, BtnStyle style) {
        HWND h = GetDlgItem(g_cat->hwnd, id);
        if (!h) {
            h = Button(g_cat->hwnd, id, text, RECT{x, yBtn, x + w, yBtn + btnH}, style);
        } else {
            SetWindowPos(h, nullptr, x, yBtn, w, btnH, SWP_NOZORDER | SWP_NOACTIVATE);
        }
        x += w + Dp(6);
    };
    place(ID_CAT_ADD, L"＋ 추가", bw, BtnSecondary);
    place(ID_CAT_UP, L"↑ 위로", bw, BtnSecondary);
    place(ID_CAT_DOWN, L"↓ 아래로", bw, BtnSecondary);
    place(ID_CAT_DEL, L"삭제", bw, BtnSecondary);
    place(ID_CAT_CUSTOM, L"직접 색", bw, BtnSecondary);
    {
        HWND h = GetDlgItem(g_cat->hwnd, ID_CAT_CLOSE);
        RECT rc{W - pad - Dp(84), yBtn, W - pad, yBtn + btnH};
        if (!h) {
            Button(g_cat->hwnd, ID_CAT_CLOSE, L"닫기", rc, BtnPrimary);
        } else {
            SetWindowPos(h, nullptr, rc.left, rc.top, rc.right - rc.left, rc.bottom - rc.top,
                         SWP_NOZORDER | SWP_NOACTIVATE);
        }
    }
    InvalidateRect(g_cat->hwnd, nullptr, TRUE);
}

void CatRefresh() {
    if (!g_cat) return;
    // 고른 분류가 없으면 첫 분류
    const std::vector<CatRowView> cats = CatListOf(g_catDomain);
    bool found = false;
    for (const auto& c : cats) {
        if (c.id == g_cat->selId) found = true;
    }
    if (!found && !cats.empty()) g_cat->selId = cats.front().id;
    CatRelayout();
    // 이름 칸에 지금 분류 이름
    g_cat->applying = true;
    for (const auto& c : cats) {
        if (c.id == g_cat->selId) SetWindowTextW(g_cat->name, Utf8ToWide(c.name).c_str());
    }
    g_cat->applying = false;
}

void CatApplyName() {
    if (!g_cat || g_cat->applying) return;
    const std::string name = WideToUtf8(TextOf(g_cat->name));
    if (dc::CleanCatName(name).empty()) return;
    std::string color;
    for (const auto& c : CatListOf(g_catDomain)) {
        if (c.id == g_cat->selId) color = c.color;
    }
    std::string error;
    if (CatUpdateOf(g_catDomain, g_cat->selId, name, color, dc::NowIso(), &error)) {
        CatMarkChanged();
        g_cat->applying = true;
        CatRelayout();
        g_cat->applying = false;
    }
}

// v1.0.40 — 직접 고른 색: Windows 색 선택 창(ChooseColorW)에서 고른 색을 대문자 #RRGGBB 로 저장한다.
void CatPickCustomColor(HWND hwnd) {
    if (!g_cat) return;
    const std::vector<CatRowView> cats = CatListOf(g_catDomain);
    std::string selColor = "violet";
    std::string selName;
    for (const auto& c : cats) {
        if (c.id == g_cat->selId) {
            selColor = c.color;
            selName = c.name;
        }
    }
    int rgb[3] = {108, 90, 152};
    dc::ColorDef def;
    if (dc::IsHexColor(selColor) && dc::ColorDefFromHex(selColor, &def)) {
        rgb[0] = def.bar[0];
        rgb[1] = def.bar[1];
        rgb[2] = def.bar[2];
    } else {
        const int idx = dc::ColorIndexByName(selColor);
        if (idx >= 0) {
            const vc::VColor pc = CatPalette().bar[idx];
            rgb[0] = pc.r;
            rgb[1] = pc.g;
            rgb[2] = pc.b;
        }
    }
    static COLORREF cust[16] = {};
    CHOOSECOLORW cc;
    ZeroMemory(&cc, sizeof(cc));
    cc.lStructSize = sizeof(cc);
    cc.hwndOwner = hwnd;
    cc.rgbResult = RGB(rgb[0], rgb[1], rgb[2]);
    cc.lpCustColors = cust;
    cc.Flags = CC_FULLOPEN | CC_RGBINIT;
    if (!ChooseColorW(&cc)) return;
    const std::string hex = dc::RgbToHex(GetRValue(cc.rgbResult), GetGValue(cc.rgbResult), GetBValue(cc.rgbResult));
    std::string error;
    if (CatUpdateOf(g_catDomain, g_cat->selId, selName, hex, dc::NowIso(), &error)) {
        CatMarkChanged();
        CatRefresh();
    } else {
        MessageBoxW(hwnd, Utf8ToWide(error).c_str(), CatDomainTitle(), MB_OK | MB_ICONWARNING);
    }
}

LRESULT CALLBACK CatProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            const int code = HIWORD(wParam);
            if (id == ID_CAT_CLOSE || id == IDCANCEL || id == IDOK) {
                CatApplyName();
                if (g_cat) g_cat->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_CAT_NAME && code == EN_KILLFOCUS) {
                CatApplyName();
            } else if (id == ID_CAT_ADD) {
                std::string error;
                const std::string nextColor = "violet";
                if (CatAddOf(g_catDomain, "새 분류", nextColor, dc::NowIso(), &error)) {
                    CatMarkChanged();
                    for (const auto& c : CatListOf(g_catDomain)) {
                        if (c.name == "새 분류") g_cat->selId = c.id;
                    }
                    CatRefresh();
                    SetFocus(g_cat->name);
                    SendMessageW(g_cat->name, EM_SETSEL, 0, -1);
                } else {
                    MessageBoxW(hwnd, Utf8ToWide(error).c_str(), L"분류 관리", MB_OK | MB_ICONWARNING);
                }
            } else if (id == ID_CAT_UP || id == ID_CAT_DOWN) {
                if (g_cat) {
                    if (CatMoveOf(g_catDomain, g_cat->selId, id == ID_CAT_UP ? -1 : 1,
                                  dc::NowIso())) {
                        CatMarkChanged();
                        CatRefresh();
                    }
                }
            } else if (id == ID_CAT_CUSTOM) {
                CatPickCustomColor(hwnd);
            } else if (id == ID_CAT_DEL) {
                if (g_cat) {
                    std::string error;
                    const bool todoDomain = (g_catDomain == CatDomainTodos);
                    if (CatIsBuiltInOf(g_catDomain, g_cat->selId)) {
                        MessageBoxW(hwnd,
                                    todoDomain
                                        ? L"기본 분류(업무·개인)는 지울 수 없습니다.\n이름과 색은 바꿀 수 있습니다."
                                        : L"기본 분류(업무·개인·기념일)는 지울 수 없습니다.\n이름과 색은 바꿀 수 있습니다.",
                                    L"분류 관리", MB_OK | MB_ICONINFORMATION);
                    } else if (MessageBoxW(hwnd,
                                           todoDomain
                                               ? L"이 분류를 지울까요?\n이 분류의 할 일은 기본 분류('업무')로 옮겨집니다."
                                               : L"이 분류를 지울까요?\n이 분류의 일정은 '개인'으로 옮겨집니다.",
                                           L"분류 삭제", MB_YESNO | MB_ICONQUESTION) == IDYES) {
                        if (CatDeleteOf(g_catDomain, g_cat->selId, dc::NowIso(), &error)) {
                            CatMarkChanged();
                            CatRefresh();
                        } else {
                            MessageBoxW(hwnd, Utf8ToWide(error).c_str(), L"분류 관리",
                                        MB_OK | MB_ICONWARNING);
                        }
                    }
                }
            }
            return 0;
        }
        case WM_LBUTTONDOWN: {
            if (!g_cat) break;
            const int x = GET_X_LPARAM(lParam);
            const int y = GET_Y_LPARAM(lParam);
            const std::vector<CatRowView> cats = CatListOf(g_catDomain);
            // 분류 줄
            if (x >= g_cat->rowsArea.left && x < g_cat->rowsArea.right && y >= g_cat->rowsArea.top) {
                const int idx = (y - g_cat->rowsArea.top) / g_cat->rowH;
                if (idx >= 0 && idx < static_cast<int>(cats.size())) {
                    CatApplyName();
                    g_cat->selId = cats[static_cast<size_t>(idx)].id;
                    CatRefresh();
                    return 0;
                }
            }
            // ── v1.0.28: 표시 순서 칸(제일 위 · 기본 · 제일 아래 · 하단고정 — v1.0.30) ────────────
            //   누르면 그 자리에서 저장하고 달력 막대·그 날 목록의 순서가 바로 바뀐다.
            if (g_cat->prioShown && y >= g_cat->prioArea.top - Dp(4) &&
                y <= g_cat->prioArea.bottom + Dp(4) && x >= g_cat->prioArea.left) {
                const int step = g_cat->prioSegW + Dp(4);
                const int idx = (x - g_cat->prioArea.left) / std::max(1, step);
                const int inSeg = (x - g_cat->prioArea.left) % std::max(1, step);
                if (idx >= 0 && idx < dc::EventPriorityCount && inSeg <= g_cat->prioSegW) {
                    int before = dc::EventPriorityNormal;
                    std::wstring catName;
                    for (const auto& c : cats) {
                        if (c.id != g_cat->selId) continue;
                        before = c.priority;
                        catName = Utf8ToWide(c.name);
                    }
                    if (before != idx) {
                        std::string error;
                        if (dc::SetEventCategoryPriority(&g_app.doc, g_cat->selId, idx,
                                                         dc::NowIso(), &error)) {
                            LogLine(L"분류 표시 순서: '%s' %s → %s (날짜 칸에서 겹칠 때 이 순서)",
                                    catName.c_str(), dc::EventPriorityLabel(before),
                                    dc::EventPriorityLabel(idx));
                            CatMarkChanged();
                            CatRefresh();
                        } else {
                            MessageBoxW(hwnd, Utf8ToWide(error).c_str(), L"분류 관리",
                                        MB_OK | MB_ICONWARNING);
                        }
                    }
                    return 0;
                }
            }
            // 직접 고른 색 동그라미 (v1.0.40)
            if (x >= g_cat->customSwatch.left - Dp(4) && x <= g_cat->customSwatch.right + Dp(4) &&
                y >= g_cat->customSwatch.top - Dp(4) && y <= g_cat->customSwatch.bottom + Dp(4)) {
                CatPickCustomColor(hwnd);
                return 0;
            }
            // 색 동그라미 (v1.0.40 — 프리셋 48색 · 8×6 그리드)
            if (y >= g_cat->colorsArea.top - Dp(4) && y <= g_cat->colorsArea.bottom + Dp(4) &&
                x >= g_cat->colorsArea.left) {
                const int step = g_cat->swatchW + g_cat->swatchGap;
                const int col = (x - g_cat->colorsArea.left) / std::max(1, step);
                const int row = (y - g_cat->colorsArea.top + Dp(4)) / std::max(1, step);
                const int idx = row * kSwatchPerRow + col;
                const int inCol = (x - g_cat->colorsArea.left) % std::max(1, step);
                if (idx >= 0 && idx < vc::kPresetCount && col < kSwatchPerRow &&
                    inCol <= g_cat->swatchW + Dp(3)) {
                    std::string name;
                    for (const auto& c : cats) {
                        if (c.id == g_cat->selId) name = c.name;
                    }
                    std::string error;
                    if (CatUpdateOf(g_catDomain, g_cat->selId, name,
                                    dc::ColorNameAt(idx), dc::NowIso(), &error)) {
                        CatMarkChanged();
                        CatRefresh();
                    }
                    return 0;
                }
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_cat) g_cat->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
            return HandleCtlColor(msg, wParam);
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX: {
            // 다른 칸과 같은 색
            HDC dc = reinterpret_cast<HDC>(wParam);
            SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
            SetBkColor(dc, RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
            return reinterpret_cast<LRESULT>(g_brushField);
        }
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND:
            return 1;
        case WM_PAINT:
            CatPaint(hwnd);
            return 0;
        case WM_CLOSE:
            CatApplyName();
            if (g_cat) g_cat->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

namespace {

// v1.0.19 — 일정(eventCategories)과 할 일(todoCategories)이 같은 화면을 쓴다.
bool ShowCategoryDialog(HWND owner, CatDomain domain) {
    if (!RegisterDialogClass(kUiClassCat, CatProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    g_catDomain = domain;
    const std::wstring title = std::wstring(CatDomainTitle()) + L" — 바탕화면 달력";

    CatState st;
    g_cat = &st;
    const std::vector<CatRowView> cats = CatListOf(g_catDomain);
    if (!cats.empty()) st.selId = cats.front().id;

    const int W = Dp(470);
    int ow = W, oh = Dp(400);
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassCat, title.c_str(),
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        g_cat = nullptr;
        PutUi(outer);
        return false;
    }
    st.hwnd = hwnd;
    StyleDialogChrome(hwnd);

    const int pad = Dp(18);
    st.rowH = Dp(34);
    Label(hwnd, CatDomainTitle(), pad, pad, Dp(240), Dp(22), true);
    st.name = Edit(hwnd, ID_CAT_NAME, L"", RECT{pad + Dp(64), 0, W - pad, Dp(30)});
    st.applying = false;
    CatRefresh();
    {
        RECT client;
        GetClientRect(hwnd, &client);
        int ow2 = client.right, oh2 = client.bottom;
        ClientToOuterSize(&ow2, &oh2);
        CenterOn(hwnd, owner, ow2, oh2);
    }
    RunModal(hwnd, owner);

    g_cat = nullptr;
    PutUi(outer);
    return true;
}

}  // namespace

bool DialogManageCategories(HWND owner) {
    LogLine(L"분류 관리 창 열기(일정) — 분류 %d개",
            static_cast<int>(CatListOf(CatDomainEvents).size()));
    const bool ok = ShowCategoryDialog(owner, CatDomainEvents);
    LogLine(L"분류 관리 창 닫힘(일정) — ok=%d", ok ? 1 : 0);
    return ok;
}

bool DialogManageTodoCategories(HWND owner) {
    LogLine(L"분류 관리 창 열기(할 일) — 분류 %d개",
            static_cast<int>(CatListOf(CatDomainTodos).size()));
    const bool ok = ShowCategoryDialog(owner, CatDomainTodos);
    LogLine(L"분류 관리 창 닫힘(할 일) — ok=%d", ok ? 1 : 0);
    return ok;
}
// ══════════════════════════════════════════════════════════
// 설정
// ══════════════════════════════════════════════════════════
namespace {

enum SetId {
    ID_SET_OPACITY = 3001,
    ID_SET_FONT,
    ID_SET_FACE,          // v1.0.26 — 글씨체(나눔스퀘어라운드·Pretendard·주아·맑은 고딕)
    ID_SET_THEME,
    ID_SET_TEXTCOLOR,
    ID_SET_MODE,
    ID_SET_HOLIDAY,
    ID_SET_TERMS,
    ID_SET_WEEK,
    ID_SET_STARTUP,
    ID_SET_CLICK,
    ID_SET_CLOSE,
    ID_SET_LOGIN,
    ID_SET_LOGOUT,
    ID_SET_SYNC,
    ID_SET_EDGE,
    ID_SET_TODO,
    ID_SET_CATEGORIES,
    ID_SET_TODO_CATEGORIES,   // v1.0.19 — 할 일 분류(todoCategories) 관리
    // v1.0.20 — 화면 배치(달력 · 할 일 · 일정 목록 세 패널의 자리)
    ID_SET_LAYOUT_PRESET,
    ID_SET_ZONE_CAL,
    ID_SET_ZONE_TODO,
    ID_SET_ZONE_LIST,
    ID_SET_SPLIT_RESET,
    // v1.0.29 — 글씨체: `+ 폰트 추가`(파일 열기) · 선택한 추가 폰트 `삭제`
    ID_SET_FACE_ADD,
    ID_SET_FACE_DEL,
    // v1.0.42 — 메모 표시 ON/OFF · 메모 위치
    ID_SET_MEMO_SHOW,
    ID_SET_MEMO_POS,
};

struct SetState {
    HWND hwnd = nullptr;
    HWND opacity = nullptr, font = nullptr, theme = nullptr, textColor = nullptr, mode = nullptr;
    HWND face = nullptr;   // v1.0.26 — 글씨체
    HWND faceAdd = nullptr, faceDel = nullptr, faceNote = nullptr;   // v1.0.29
    HWND holiday = nullptr, terms = nullptr, week = nullptr, startup = nullptr, click = nullptr;
    HWND todo = nullptr;
    HWND layoutPreset = nullptr, zoneCal = nullptr, zoneTodo = nullptr, zoneList = nullptr;
    HWND layoutNote = nullptr;
    HWND memoShow = nullptr, memoPos = nullptr;   // v1.0.42
    HWND account = nullptr, syncNote = nullptr;
    HWND realtimeNote = nullptr;   // v1.0.38 — 실시간 연결 상태 한 줄
    HWND login = nullptr, logout = nullptr, sync = nullptr;
    HWND startupNote = nullptr;   // v1.0.25 — 자동 실행 등록 상태(부팅 때 켜지는가)
    bool done = false;
};

SetState* g_set = nullptr;

// v1.0.17 — 저장된 시각(UTC ISO)이 아니라 **이 PC 의 시각**으로 보여 준다.
//   v1.0.16 은 서버 시각을 그대로 잘라 `마지막 06:42` 로 보여 주어(15:42 KST),
//   9시간 전에 멈춘 것처럼 보였다.
std::wstring LocalHmText(const std::string& localIso) {
    if (localIso.size() < 16 || localIso[10] != 'T') return std::wstring();
    const dc::Date today = TodayDate();
    wchar_t buf[32];
    const int hh = std::atoi(localIso.substr(11, 2).c_str());
    const int mm = std::atoi(localIso.substr(14, 2).c_str());
    const int yy = std::atoi(localIso.substr(0, 4).c_str());
    const int mo = std::atoi(localIso.substr(5, 2).c_str());
    const int dd = std::atoi(localIso.substr(8, 2).c_str());
    if (yy == today.y && mo == today.m && dd == today.d) {
        swprintf(buf, 32, L"%02d:%02d", hh, mm);
    } else {
        swprintf(buf, 32, L"%d/%d %02d:%02d", mo, dd, hh, mm);
    }
    return std::wstring(buf);
}

void SetRefreshAccount() {
    if (!g_set) return;
    std::wstring text;
    if (g_app.session.valid()) {
        text = L"로그인: " + Utf8ToWide(g_app.session.email) + L"  (일정을 서버와 맞춥니다)";
    } else {
        text = L"로그인하지 않았어요 — 이 PC 에만 저장됩니다. [로그인]을 눌러 주세요.";
    }
    SetWindowTextW(g_set->account, text.c_str());
    std::wstring note;
    switch (g_app.syncState) {
        case 1: note = L"동기화 중…"; break;
        case 2: note = L"동기화됨"; break;
        case 3: note = L"동기화 오류: "; note += g_app.syncMessage; break;
        default: note = g_app.session.valid() ? L"동기화 대기 중" : L"이 PC 에만 저장 중"; break;
    }
    const std::wstring at = LocalHmText(g_app.st.lastSyncLocal);
    if (!at.empty()) {
        note += L"  · 마지막 ";
        note += at;
    }
    if (g_app.syncState == 2 && !g_app.syncMessage.empty()) {
        note += L"  · ";
        note += g_app.syncMessage;      // "서버에 올렸습니다" / "이미 최신입니다" …
    }
    SetWindowTextW(g_set->syncNote, note.c_str());

    // v1.0.38 — 설정 화면에 실시간(WebSocket) 연결 상태를 한 줄로 보인다(1초마다 갱신).
    if (g_set->realtimeNote) {
        std::wstring rtLine = Utf8ToWide(dc::RtStatusText());
        SetWindowTextW(g_set->realtimeNote, rtLine.c_str());
    }

    // v1.0.25 — 자동 실행 등록 상태를 한 줄로 보여 준다.
    //   v1.0.24 까지는 체크 상자만 있어서 "켜 두었는데 부팅 때 안 켜진다"를 화면에서 알 수 없었다.
    if (g_set->startupNote) {
        std::wstring text = L"시작프로그램: ";
        text += StartupStatusLine();
        if (g_app.launchedAtBoot) text += L"  · 지금 부팅에서 이 방식으로 켜졌습니다";
        SetWindowTextW(g_set->startupNote, text.c_str());
    }
    // 지금 상태에 맞춰 단추를 살린다(로그인됨 → 로그아웃·지금 동기화)
    //   `로그인` 은 늘 눌러 둔다 — 계정을 바꿀 때 바로 쓸 수 있게.
    const bool logged = g_app.session.valid();
    EnableWindow(g_set->login, TRUE);
    EnableWindow(g_set->logout, logged ? TRUE : FALSE);
    EnableWindow(g_set->sync, (logged && !g_app.syncBusy) ? TRUE : FALSE);
}

// ── v1.0.20: 화면 배치 ────────────────────────────────
//   세 패널(달력 · 할 일 · 일정 목록)의 자리를 각각 고른다.
//   · 규칙(가운데는 하나, 같은 자리를 둘이 쓸 수 없다)은 vc::NormalizeLayout 이 바로잡고,
//     바로잡힌 결과를 **콤보에 다시 보여 준다**(고른 값과 실제가 어긋나 보이지 않게).
// v1.0.42 — 메모 위치를 배치에 반영한다. 메모가 차지한 자리에 다른 패널이 있으면
//   빈 기둥/아래 칸으로 옮겨 준다(세 패널 + 메모가 함께 보이도록 — 자리가 없으면 정리 규칙에 따라 숨는다).
void SetApplyMemoLayout(vc::PanelLayout* L) {
    if (!L) return;
    const int pos = vc::MemoPositionFromKey(g_app.st.memoPosition, vc::MemoPosTab);
    const int mz = (g_app.st.showMemo && pos != vc::MemoPosTab) ? vc::MemoPositionZone(pos)
                                                                 : vc::ZoneHidden;
    if (mz != vc::ZoneHidden) {
        for (int i : {vc::kPanelTodo, vc::kPanelList}) {
            if (L->zone[i] != mz) continue;
            const std::vector<int> prefs = (i == vc::kPanelTodo)
                                               ? std::vector<int>{vc::ZoneLeft, vc::ZoneRight, vc::ZoneBottom}
                                               : std::vector<int>{vc::ZoneBottom, vc::ZoneRight, vc::ZoneLeft};
            int pick = vc::ZoneHidden;
            for (int z : prefs) {
                if (z == mz || z == vc::ZoneCenter) continue;
                bool used = false;
                for (int k = 0; k < vc::kPanelCount; k++) {
                    if (k == i || k == vc::kPanelMemo) continue;
                    if (L->zone[k] == z) used = true;
                }
                if (!used) {
                    pick = z;
                    break;
                }
            }
            L->zone[i] = pick;
        }
    }
    L->zone[vc::kPanelMemo] = mz;
    *L = vc::NormalizeLayout(*L);
}

void SetFillLayoutCombos() {
    if (!g_set) return;
    const vc::PanelLayout L = CurrentPanelLayout();
    auto sel = [](HWND combo, intptr_t value) {
        SendMessageW(combo, CB_SETCURSEL, static_cast<WPARAM>(ComboIndexById(combo, value)), 0);
    };
    sel(g_set->zoneCal, L.zone[vc::kPanelCalendar]);
    sel(g_set->zoneTodo, L.zone[vc::kPanelTodo]);
    sel(g_set->zoneList, L.zone[vc::kPanelList]);
    const int preset = vc::PresetOfLayout(L);
    // 프리셋 콤보 — 0번은 "직접 고름", 그다음이 실제 프리셋
    SendMessageW(g_set->layoutPreset, CB_SETCURSEL,
                 static_cast<WPARAM>(preset < 0 ? 0 : preset + 1), 0);
    if (g_set->memoShow) {
        SendMessageW(g_set->memoShow, BM_SETCHECK, g_app.st.showMemo ? BST_CHECKED : BST_UNCHECKED, 0);
    }
    if (g_set->memoPos) {
        const int mpos = vc::MemoPositionFromKey(g_app.st.memoPosition, vc::MemoPosTab);
        SendMessageW(g_set->memoPos, CB_SETCURSEL,
                     static_cast<WPARAM>(ComboIndexById(g_set->memoPos, mpos)), 0);
        EnableWindow(g_set->memoPos, g_app.st.showMemo ? TRUE : FALSE);
    }
    if (g_set->layoutNote) {
        wchar_t note[200];
        swprintf(note, 200, L"지금: 달력 %s · 할 일 %s · 일정 목록 %s · 메모 %s",
                 vc::ZoneLabel(L.zone[vc::kPanelCalendar]), vc::ZoneLabel(L.zone[vc::kPanelTodo]),
                 vc::ZoneLabel(L.zone[vc::kPanelList]), vc::MemoPositionLabel(
                     vc::MemoPositionFromKey(g_app.st.memoPosition, vc::MemoPosTab)));
        SetWindowTextW(g_set->layoutNote, note);
    }
}

// 콤보에서 고른 자리를 설정에 넣는다.
void SetApplyZones(bool fromPreset) {
    if (!g_set) return;
    vc::PanelLayout L = CurrentPanelLayout();
    if (fromPreset) {
        const int sel = static_cast<int>(SendMessageW(g_set->layoutPreset, CB_GETCURSEL, 0, 0));
        if (sel > 0) {
            const vc::PanelLayout p = vc::PresetLayout(sel - 1);
            L.zone[0] = p.zone[0];
            L.zone[1] = p.zone[1];
            L.zone[2] = p.zone[2];
        }
    } else {
        L.zone[vc::kPanelCalendar] = static_cast<int>(ComboData(g_set->zoneCal));
        L.zone[vc::kPanelTodo] = static_cast<int>(ComboData(g_set->zoneTodo));
        L.zone[vc::kPanelList] = static_cast<int>(ComboData(g_set->zoneList));
    }
    SetApplyMemoLayout(&L);
    ApplyPanelLayout(L);
    SetFillLayoutCombos();
    if (g_app.st.todoPanel) WindowEnsureTodoPanelWidth();
}

// ── v1.0.29: 글씨체 목록 ─────────────────────────────
//   내장 3종 → 사용자가 추가한 폰트 → PC 에 설치된 한글 폰트 순서로 한 콤보에 담는다.
//   설치 폰트가 수십 개라도 드롭다운이 스크롤되어 창이 길어지지 않는다.
void SetFillFaceCombo(int wantFace) {
    if (!g_set || !g_set->face) return;
    HWND combo = g_set->face;
    SendMessageW(combo, CB_RESETCONTENT, 0, 0);
    int sel = 0, custom = 0, system = 0;
    const int n = UiFaceCount();
    for (int i = 0; i < n; i++) {
        const int id = UiFaceIdAt(i);
        if (id < 0) continue;
        const int kind = UiFaceKindOf(id);
        if (kind == fc::kKindCustom) custom++;
        if (kind == fc::kKindSystem) system++;
        // 같은 이름이 두 번 들어가지 않게(방어) — 콤보는 id 로 가린다.
        ComboAdd(combo, UiFaceLabelOf(id), id);
        if (id == wantFace) sel = i;
    }
    SendMessageW(combo, CB_SETCURSEL, static_cast<WPARAM>(sel), 0);
    if (g_set->faceDel) {
        EnableWindow(g_set->faceDel,
                     UiFaceCanRemove(static_cast<int>(ComboData(combo))) ? TRUE : FALSE);
    }
    if (g_set->faceNote) {
        wchar_t note[128];
        swprintf(note, 128, L"설치 %d개 · 추가 %d개", system, custom);
        SetWindowTextW(g_set->faceNote, note);
    }
}

// 파일 열기 대화상자 — `.ttf` / `.otf` 만 고르게 한다.
bool PickFontFile(HWND owner, std::wstring* out) {
    if (!out) return false;
    std::vector<wchar_t> file(32768, 0);
    OPENFILENAMEW ofn = {};
    ofn.lStructSize = sizeof(ofn);
    ofn.hwndOwner = owner;
    ofn.lpstrFilter = L"글꼴 파일 (*.ttf;*.otf)\0*.ttf;*.otf\0모든 파일 (*.*)\0*.*\0\0";
    ofn.nFilterIndex = 1;
    ofn.lpstrFile = file.data();
    ofn.nMaxFile = static_cast<DWORD>(file.size());
    ofn.lpstrTitle = L"글꼴 파일 고르기";
    ofn.lpstrDefExt = L"ttf";
    ofn.Flags = OFN_FILEMUSTEXIST | OFN_PATHMUSTEXIST | OFN_NOCHANGEDIR | OFN_EXPLORER;
    if (!GetOpenFileNameW(&ofn)) {
        LogLine(L"폰트 추가: 파일을 고르지 않았습니다(오류 %lu)", static_cast<unsigned long>(CommDlgExtendedError()));
        return false;
    }
    *out = file.data();
    return true;
}

void SetApply() {
    if (!g_set) return;
    const bool wasTodo = g_app.st.todoPanel;
    g_app.st.opacity = static_cast<int>(ComboData(g_set->opacity));
    g_app.st.fontScale = static_cast<int>(ComboData(g_set->font));
    // v1.0.26 — 글씨체: 고른 즉시 달력·목록·할 일·창이 그 글씨체로 다시 그려진다.
    //   쓸 수 없는 글씨체(드문 경우)를 고르면 기본으로 되돌아가고 그 값이 설정에 남는다.
    bool faceChanged = false;
    if (g_set->face) {
        const int wantFace = static_cast<int>(ComboData(g_set->face));
        const int gotFace = UiFaceSet(wantFace);
        if (gotFace != g_app.st.fontFace) faceChanged = true;
        g_app.st.fontFace = gotFace;
        // v1.0.29 — 사용자 추가·PC 설치 폰트는 번호로 가릴 수 없다 → 키(문자열)를 함께 적는다.
        g_app.st.faceKey = UiFaceKeyOf(gotFace);
    }
    g_app.st.theme = static_cast<int>(ComboData(g_set->theme));
    g_app.st.textColor = static_cast<int>(ComboData(g_set->textColor));
    g_app.st.showHoliday = SendMessageW(g_set->holiday, BM_GETCHECK, 0, 0) == BST_CHECKED;
    g_app.st.showTerms = SendMessageW(g_set->terms, BM_GETCHECK, 0, 0) == BST_CHECKED;
    g_app.st.showWeek = SendMessageW(g_set->week, BM_GETCHECK, 0, 0) == BST_CHECKED;
    // v1.0.42 — 메모 표시 ON/OFF · 메모 위치 (꺼도 문서의 memos 는 그대로 보존)
    if (g_set->memoShow) {
        g_app.st.showMemo = SendMessageW(g_set->memoShow, BM_GETCHECK, 0, 0) == BST_CHECKED;
    }
    if (g_set->memoPos) {
        const int mpos = static_cast<int>(ComboData(g_set->memoPos));
        g_app.st.memoPosition = vc::MemoPositionKey(mpos);
    }
    bool wantStartup = SendMessageW(g_set->startup, BM_GETCHECK, 0, 0) == BST_CHECKED;
    // v1.0.25 — 체크 상태가 **지금과 같아도** 한 번 더 맞춘다.
    //   v1.0.24 는 `wantStartup != IsStartupEnabled()` 일 때만 등록해서, 예전 판의 경로가 남아 있거나
    //   Windows 시작 앱이 꺼져 있으면 아무 일도 하지 않았다(체크는 켜져 보이는데 부팅엔 안 켜졌다).
    {
        //   켜 두었는데 Run 값 · 시작프로그램 바로가기 중 하나라도 어긋나 있으면 다시 등록한다.
        //   (v1.0.26 — 두 경로를 모두 맞춰 둔다. 이미 정상이면 레지스트리를 건드리지 않는다)
        const sc::Registration r = StartupRegistration();
        const bool needFix = wantStartup ? !(r.runOk && r.folderOk) : (r.state != sc::StartupMissing);
        if (needFix) {
            std::wstring startupError;
            if (!StartupWrite(wantStartup, &startupError)) {
                MessageBoxW(g_set->hwnd, startupError.c_str(), L"시작프로그램", MB_OK | MB_ICONWARNING);
            }
            StartupLog(L"설정 창에서 저장");
        }
    }
    int mode = static_cast<int>(ComboData(g_set->mode));
    bool modeChanged = (mode != g_app.st.mode);
    g_app.st.mode = mode;
    const bool clickOk = vc::ClickThroughAllowed(mode);
    g_app.st.clickThrough = clickOk && (SendMessageW(g_set->click, BM_GETCHECK, 0, 0) == BST_CHECKED);
    if (!clickOk) SendMessageW(g_set->click, BM_SETCHECK, BST_UNCHECKED, 0);
    EnableWindow(g_set->click, clickOk ? TRUE : FALSE);
    // v1.0.20 — 할 일 패널의 켜짐/자리는 '화면 배치'에서 고른다(콤보의 '숨김' = 끔).
    {
        vc::PanelLayout L = CurrentPanelLayout();
        L.zone[vc::kPanelCalendar] = static_cast<int>(ComboData(g_set->zoneCal));
        L.zone[vc::kPanelTodo] = static_cast<int>(ComboData(g_set->zoneTodo));
        L.zone[vc::kPanelList] = static_cast<int>(ComboData(g_set->zoneList));
        SetApplyMemoLayout(&L);
        for (int i = 0; i < vc::kPanelCount; i++) g_app.st.panelZone[i] = L.zone[i];
        g_app.st.todoPanel = (L.zone[vc::kPanelTodo] != vc::ZoneHidden);
    }
    if (g_set->memoPos) EnableWindow(g_set->memoPos, g_app.st.showMemo ? TRUE : FALSE);
    SettingsSave();
    if (g_app.st.todoPanel && !wasTodo) WindowEnsureTodoPanelWidth();
    if (modeChanged) {
        g_app.bootIntentMode = -1;   // v1.0.25 — 사용자가 직접 고른 배치
        g_app.bootPinRetry = false;   // 예약된 '부팅 재시도' 취소
        WindowApplyMode(true);
    }
    WindowApplyClickThrough();
    NativeRefreshEvents();
    WindowRepaint();
    // 글씨체가 바뀌었으면 **이 설정 창**의 글씨도 바로 바꾼다(다른 창은 새로 열 때 그 글씨체).
    if (faceChanged) ReapplyDialogFont(g_set->hwnd);
}

LRESULT CALLBACK SetProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            int id = LOWORD(wParam);
            if (id == ID_SET_CLOSE || id == IDCANCEL || id == IDOK) {
                SetApply();
                if (g_set) g_set->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_SET_LOGIN) {
                if (DialogLogin(hwnd)) {
                    SyncStart(true);
                }
                SetRefreshAccount();
            } else if (id == ID_SET_LOGOUT) {
                if (MessageBoxW(hwnd, L"이 PC 에서 로그아웃할까요?\n일정은 서버에 그대로 남습니다.",
                                L"로그아웃", MB_YESNO | MB_ICONQUESTION) == IDYES) {
                    dc::SessionClear(g_app.sessionPath);
                    g_app.session = dc::Session();
                    dc::RtPublishSession();   // v1.0.37 — 실시간 연결도 끊는다
                    g_app.st.syncEmail.clear();
                    SettingsSave();
                    g_app.syncState = 0;
                    g_app.syncMessage.clear();
                    TrayUpdateTip();
                    SetRefreshAccount();
                    WindowRepaint();
                }
            } else if (id == ID_SET_SYNC) {
                SyncStart(true);
                SetRefreshAccount();
            } else if (id == ID_SET_EDGE) {
                OpenInEdge();
            } else if (id == ID_SET_CATEGORIES) {
                DialogManageCategories(hwnd);
                SettingsSave();
                NativeRefreshEvents();
                WindowRepaint();
            } else if (id == ID_SET_TODO_CATEGORIES) {
                // v1.0.19 — 할 일 분류 관리(달력 위·할 일 패널의 ⚙ 와 같은 창)
                const bool todoDirtyBefore = g_app.todoDirty;
                DialogManageTodoCategories(hwnd);
                if (!todoDirtyBefore && g_app.todoDirty) {
                    StoreSaveDoc();
                    SettingsSave();
                }
                NativeRefreshEvents();
                WindowRepaint();
            } else if (id == ID_SET_LAYOUT_PRESET && HIWORD(wParam) == CBN_SELCHANGE) {
                SetApplyZones(true);
            } else if ((id == ID_SET_ZONE_CAL || id == ID_SET_ZONE_TODO ||
                        id == ID_SET_ZONE_LIST) &&
                       HIWORD(wParam) == CBN_SELCHANGE) {
                SetApplyZones(false);
            } else if (id == ID_SET_SPLIT_RESET) {
                g_app.st.splitL = 0;
                g_app.st.splitR = 0;
                g_app.st.splitB = 0;
                SettingsSave();
                NativeRefreshEvents();
                WindowRepaint();
                SetFillLayoutCombos();
            } else if ((id == ID_SET_HOLIDAY || id == ID_SET_TERMS || id == ID_SET_WEEK ||
                        id == ID_SET_TODO) &&
                       HIWORD(wParam) == BN_CLICKED) {
                SetApply();
            } else if (id == ID_SET_MEMO_SHOW && HIWORD(wParam) == BN_CLICKED) {
                SetApply();
                SetFillLayoutCombos();
            } else if (id == ID_SET_MEMO_POS && HIWORD(wParam) == CBN_SELCHANGE) {
                SetApply();
                SetFillLayoutCombos();
            } else if (id == ID_SET_OPACITY && HIWORD(wParam) == CBN_SELCHANGE) {
                SetApply();
            } else if (id == ID_SET_MODE && HIWORD(wParam) == CBN_SELCHANGE) {
                g_app.st.mode = static_cast<int>(ComboData(g_set->mode));
                const bool ok = vc::ClickThroughAllowed(g_app.st.mode);
                EnableWindow(g_set->click, ok ? TRUE : FALSE);
                if (!ok) SendMessageW(g_set->click, BM_SETCHECK, BST_UNCHECKED, 0);
                SetApply();
            } else if (id == ID_SET_FACE_ADD) {
                // v1.0.29 — `+ 폰트 추가`: 고른 파일을 fonts/ 에 복사하고 바로 그 글씨체로 바꾼다.
                std::wstring path;
                if (PickFontFile(hwnd, &path)) {
                    std::wstring error, note;
                    const int added = UiFaceAddFromFile(path.c_str(), &error, &note);
                    if (added < 0) {
                        MessageBoxW(hwnd, error.c_str(), L"폰트 추가", MB_OK | MB_ICONWARNING);
                    } else {
                        g_app.st.fontFace = UiFaceSet(added);
                        g_app.st.faceKey = UiFaceKeyOf(g_app.st.fontFace);
                        SettingsSave();
                        SetFillFaceCombo(g_app.st.fontFace);
                        ReapplyDialogFont(hwnd);
                        NativeRefreshEvents();
                        WindowRepaint();
                        if (!note.empty()) {
                            MessageBoxW(hwnd, note.c_str(), L"폰트 추가", MB_OK | MB_ICONINFORMATION);
                        }
                    }
                }
            } else if (id == ID_SET_FACE_DEL) {
                // v1.0.29 — 사용자가 추가한 폰트만 지울 수 있다(파일도 함께 지운다).
                const int sel = static_cast<int>(ComboData(g_set->face));
                if (UiFaceCanRemove(sel)) {
                    std::wstring ask = L"이 폰트를 목록에서 지울까요?\n\n";
                    ask += UiFaceLabelOf(sel);
                    ask += L"\n폰트 폴더에 보관한 파일도 함께 지웁니다.";
                    if (MessageBoxW(hwnd, ask.c_str(), L"폰트 삭제",
                                    MB_YESNO | MB_ICONQUESTION) == IDYES) {
                        std::wstring error;
                        const int now = UiFaceRemove(sel, &error);
                        if (!error.empty()) {
                            MessageBoxW(hwnd, error.c_str(), L"폰트 삭제", MB_OK | MB_ICONWARNING);
                        }
                        g_app.st.fontFace = UiFaceSet(now);
                        g_app.st.faceKey = UiFaceKeyOf(g_app.st.fontFace);
                        SettingsSave();
                        SetFillFaceCombo(g_app.st.fontFace);
                        ReapplyDialogFont(hwnd);
                        NativeRefreshEvents();
                        WindowRepaint();
                    }
                }
            } else if ((id == ID_SET_FONT || id == ID_SET_THEME || id == ID_SET_TEXTCOLOR ||
                        id == ID_SET_FACE) &&
                       HIWORD(wParam) == CBN_SELCHANGE) {
                SetApply();
                if (id == ID_SET_FACE && g_set && g_set->faceDel) {
                    EnableWindow(g_set->faceDel,
                                 UiFaceCanRemove(static_cast<int>(ComboData(g_set->face))) ? TRUE
                                                                                           : FALSE);
                }
            } else if ((id == ID_SET_HOLIDAY || id == ID_SET_TERMS || id == ID_SET_WEEK) &&
                       HIWORD(wParam) == BN_CLICKED) {
                SetApply();
            }
            return 0;
        }
        case WM_TIMER:
            if (g_set && wParam == 1) {
                SetRefreshAccount();
                return 0;
            }
            break;
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                SetApply();
                if (g_set) g_set->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            SetApply();
            if (g_set) g_set->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogSettings(HWND owner) {
    if (!RegisterDialogClass(kUiClassSet, SetProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(470);
    const int pad = Dp(18);
    HFONT font = UiFont(false);
    int labelW = Dp(84);
    {
        const wchar_t* labels[] = {L"배경 투명도", L"글자 크기", L"바탕화면 고정"};
        for (const wchar_t* t : labels) {
            int w = TextPx(t, font) + Dp(12);
            if (w > labelW) labelW = w;
        }
    }
    const int fieldX = pad + labelW;
    // v1.0.20 — '화면 배치' 구역이 늘어 창이 화면보다 커지지 않게 행 높이를 조금 줄였다(42→38).
    //   v1.0.26 — 글씨체 줄이 하나 더 늘었다. 768px 높이 노트북(작업 영역 약 728px)에서는
    //   아래 단추가 화면 밖으로 나가므로, 화면 높이에 맞춰 **행 높이만** 줄인다(줄은 그대로 보인다).
    int rowH = Dp(38);
    {
        RECT work = {0, 0, 0, 0};
        SystemParametersInfoW(SPI_GETWORKAREA, 0, &work, 0);
        const int screenH = work.bottom - work.top;
        // 행 9개(rowH — v1.0.42 메모 줄이 늘었다) + 그 밖의 고정 높이(Dp(526)) + 제목줄·여유(Dp(40)).
        const int fixed = Dp(526) + Dp(40);
        if (screenH > 0 && 9 * rowH + fixed > screenH) {
            const int fit = (screenH - fixed) / 9;
            rowH = fit < Dp(26) ? Dp(26) : (fit > Dp(38) ? Dp(38) : fit);
            LogLine(L"설정 창: 화면 높이 %dpx 에 맞춰 행 높이를 %dpx 로 줄였습니다", screenH, rowH);
        }
    }
    const int btnH = Dp(34);
    const int comboW = Dp(160);

    int y = pad;
    const int yAccount = y;
    y += Dp(22) + Dp(22) + Dp(22) + Dp(22) + Dp(40);   // 제목 + 계정 + 동기화 + 실시간(v1.0.38) + 버튼
    const int yView = y;
    y += Dp(24);
    const int yOpacity = y; y += rowH;
    const int yTheme = y; y += rowH;
    const int yTextColor = y; y += rowH;
    const int yFont = y; y += rowH;
    // v1.0.26 — 글씨체(달력·일정 목록·할 일·창 전체에 바로 적용)
    //   v1.0.29 — 그 아래 한 줄: `+ 폰트 추가` · `삭제` · 목록 개수
    const int yFace = y; y += rowH;
    const int yFaceBtns = y; y += Dp(34);
    const int yChecks = y; y += Dp(34);
    const int yCat = y; y += Dp(36);
    // v1.0.20 — 화면 배치(세 패널의 자리). 경계 너비 단추는 위 '분류' 줄에 함께 둔다.
    const int yLayout = y; y += Dp(24);
    const int yPreset = y; y += rowH;
    const int yZones = y; y += rowH;
    const int yMemo = y; y += rowH;   // v1.0.42 — 메모 표시 ON/OFF · 메모 위치
    const int yWindow = y; y += Dp(24);
    const int yMode = y; y += rowH;
    const int yStartup = y; y += Dp(54);   // v1.0.25 — 체크 상자 + 등록 상태 줄
    const int yClick = y; y += Dp(30);
    const int yNote = y; y += Dp(64);
    y += Dp(4);
    const int yBtn = y;
    y += btnH + pad;

    const int clientW = W;
    const int clientH = y;
    int ow = clientW, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassSet, L"바탕화면 달력 설정",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    SetState st;
    g_set = &st;
    st.hwnd = hwnd;
    st.done = false;

    // ── 계정 · 동기화 ───────────────────────────────
    Label(hwnd, L"계정 · 동기화", pad, yAccount, W - pad * 2, Dp(20), true);
    st.account = Label(hwnd, L"", pad, yAccount + Dp(22), W - pad * 2, Dp(18));
    st.syncNote = Label(hwnd, L"", pad, yAccount + Dp(42), W - pad * 2, Dp(18));
    st.realtimeNote = Label(hwnd, L"", pad, yAccount + Dp(62), W - pad * 2, Dp(18));
    {
        const int yb = yAccount + Dp(86);
        const int bh = Dp(30);
        const int bw = Dp(88);
        Button(hwnd, ID_SET_LOGIN, L"로그인", RECT{pad, yb, pad + bw, yb + bh}, BtnSecondary);
        Button(hwnd, ID_SET_LOGOUT, L"로그아웃", RECT{pad + bw + Dp(6), yb, pad + bw * 2 + Dp(6), yb + bh},
               BtnSecondary);
        Button(hwnd, ID_SET_SYNC, L"지금 동기화",
               RECT{pad + bw * 2 + Dp(12), yb, pad + bw * 2 + Dp(12) + Dp(104), yb + bh},
               BtnSecondary);
        // v1.0.21 — 라벨을 `웹 일정수첩 열기` 로 바꾸며 폭을 조금 넓혔다(창 안쪽 452px 안).
        Button(hwnd, ID_SET_EDGE, L"웹 일정수첩 열기",
               RECT{pad + bw * 2 + Dp(12) + Dp(110), yb,
                    pad + bw * 2 + Dp(12) + Dp(110) + Dp(124), yb + bh},
               BtnSecondary);
        st.login = GetDlgItem(hwnd, ID_SET_LOGIN);
        st.logout = GetDlgItem(hwnd, ID_SET_LOGOUT);
        st.sync = GetDlgItem(hwnd, ID_SET_SYNC);
    }

    // ── 보기 ────────────────────────────────────────
    Label(hwnd, L"보기", pad, yView, W - pad * 2, Dp(20), true);
    Label(hwnd, L"배경 투명도", pad, yOpacity + Dp(9), labelW, Dp(20));
    st.opacity = Combo(hwnd, ID_SET_OPACITY, fieldX, yOpacity, comboW, Dp(320));
    for (int s = 100; s >= 0; s -= 10) {
        wchar_t buf[32];
        if (s == 0) swprintf(buf, 32, L"0%% (배경 투명)");
        else swprintf(buf, 32, L"%d%%", s);
        ComboAdd(st.opacity, buf, s);
    }
    SendMessageW(st.opacity, CB_SETCURSEL,
                 static_cast<WPARAM>(ComboIndexById(st.opacity, g_app.st.opacity)), 0);
    Label(hwnd, L"0% = 배경 없이 글씨만", fieldX + comboW + Dp(10), yOpacity + Dp(9),
          W - pad - (fieldX + comboW + Dp(10)), Dp(20));

    Label(hwnd, L"테마", pad, yTheme + Dp(9), labelW, Dp(20));
    st.theme = Combo(hwnd, ID_SET_THEME, fieldX, yTheme, comboW, Dp(200));
    ComboAdd(st.theme, L"시스템 설정 따름", 0);
    ComboAdd(st.theme, L"라이트", 1);
    ComboAdd(st.theme, L"다크", 2);
    SendMessageW(st.theme, CB_SETCURSEL,
                 static_cast<WPARAM>(ComboIndexById(st.theme, g_app.st.theme)), 0);

    Label(hwnd, L"글자색", pad, yTextColor + Dp(9), labelW, Dp(20));
    st.textColor = Combo(hwnd, ID_SET_TEXTCOLOR, fieldX, yTextColor, comboW, Dp(200));
    ComboAdd(st.textColor, L"자동 (테마·바탕화면)", vc::TextColorAuto());
    ComboAdd(st.textColor, L"흰색", vc::TextColorWhite());
    ComboAdd(st.textColor, L"검정", vc::TextColorBlack());
    SendMessageW(st.textColor, CB_SETCURSEL,
                 static_cast<WPARAM>(ComboIndexById(st.textColor, g_app.st.textColor)), 0);
    Label(hwnd, L"바탕이 어두우면 '흰색'", fieldX + comboW + Dp(10), yTextColor + Dp(9),
          W - pad - (fieldX + comboW + Dp(10)), Dp(20));

    Label(hwnd, L"글자 크기", pad, yFont + Dp(9), labelW, Dp(20));
    st.font = Combo(hwnd, ID_SET_FONT, fieldX, yFont, comboW, Dp(200));
    ComboAdd(st.font, L"작게 (85%)", 85);
    ComboAdd(st.font, L"보통 (100%)", 100);
    ComboAdd(st.font, L"크게 (115%)", 115);
    ComboAdd(st.font, L"아주 크게 (130%)", 130);
    SendMessageW(st.font, CB_SETCURSEL,
                 static_cast<WPARAM>(ComboIndexById(st.font, g_app.st.fontScale)), 0);

    // v1.0.26 — 글씨체(내장) + 맑은 고딕. v1.0.29 — 사용자 추가 폰트·PC 설치 폰트까지 한 목록에.
    //   고르면 앱 전체가 바로 바뀐다. 목록은 `내장 → 추가 → 설치` 순서이고,
    //   설치 폰트가 수십 개라도 드롭다운이 스크롤되어 창이 길어지지 않는다.
    Label(hwnd, L"글씨체", pad, yFace + Dp(9), labelW, Dp(20));
    // v1.0.29 — `+ 폰트 추가` · 선택한 추가 폰트 `삭제`(콤보 아래) · 지금 몇 개인지
    st.faceAdd = Button(hwnd, ID_SET_FACE_ADD, L"+ 폰트 추가",
                        RECT{fieldX, yFaceBtns, fieldX + Dp(126), yFaceBtns + Dp(30)}, BtnSecondary);
    st.faceDel = Button(hwnd, ID_SET_FACE_DEL, L"삭제",
                        RECT{fieldX + Dp(132), yFaceBtns, fieldX + Dp(200), yFaceBtns + Dp(30)},
                        BtnSecondary);
    st.faceNote = Label(hwnd, L"", fieldX + Dp(206), yFaceBtns + Dp(7),
                        W - pad - (fieldX + Dp(206)), Dp(20));
    st.face = Combo(hwnd, ID_SET_FACE, fieldX, yFace, Dp(250), Dp(340));
    SetFillFaceCombo(g_app.st.fontFace);

    st.holiday = Check(hwnd, ID_SET_HOLIDAY, L"공휴일 표시", fieldX, yChecks, Dp(110), Dp(24),
                       g_app.st.showHoliday);
    st.terms = Check(hwnd, ID_SET_TERMS, L"24절기 표시", fieldX + Dp(116), yChecks, Dp(110),
                     Dp(24), g_app.st.showTerms);
    st.week = Check(hwnd, ID_SET_WEEK, L"주차 표시", fieldX + Dp(232), yChecks, Dp(100), Dp(24),
                    g_app.st.showWeek);

    // v1.0.16 — 분류 관리(일정수첩·일정관리의 eventCategories 와 같은 목록)
    Button(hwnd, ID_SET_CATEGORIES, L"분류 관리…",
           RECT{fieldX, yCat, fieldX + Dp(120), yCat + Dp(30)}, BtnSecondary);
    // v1.0.19 — 할 일 분류 관리(할일관리의 todoCategories 와 같은 목록)
    Button(hwnd, ID_SET_TODO_CATEGORIES, L"할 일 분류 관리…",
           RECT{fieldX + Dp(126), yCat, fieldX + Dp(246), yCat + Dp(30)}, BtnSecondary);
    // v1.0.20 — 경계 너비를 기본값으로(경계는 화면에서 직접 끈다)
    Button(hwnd, ID_SET_SPLIT_RESET, L"경계 너비", RECT{fieldX + Dp(252), yCat, fieldX + Dp(348),
                                                    yCat + Dp(30)}, BtnSecondary);

    // ── 화면 배치 (v1.0.20) ────────────────────────────
    Label(hwnd, L"화면 배치", pad, yLayout, W - pad * 2, Dp(20), true);
    Label(hwnd, L"배치 프리셋", pad, yPreset + Dp(7), labelW, Dp(20));
    st.layoutPreset = Combo(hwnd, ID_SET_LAYOUT_PRESET, fieldX, yPreset, Dp(250), Dp(320));
    ComboAdd(st.layoutPreset, L"직접 고름", 0);
    for (int i = 0; i < vc::PresetCount; i++) {
        ComboAdd(st.layoutPreset, vc::PresetName(i), i + 1);
    }
    {
        const vc::PanelLayout cur = CurrentPanelLayout();
        const int preset = vc::PresetOfLayout(cur);
        SendMessageW(st.layoutPreset, CB_SETCURSEL,
                     static_cast<WPARAM>(preset < 0 ? 0 : preset + 1), 0);
    }

    // 세 패널의 자리 — 달력은 '숨김'이 없다(달력이 없는 달력은 뜻이 없다)
    Label(hwnd, L"달력", pad, yZones + Dp(7), Dp(44), Dp(20));
    st.zoneCal = Combo(hwnd, ID_SET_ZONE_CAL, pad + Dp(46), yZones, Dp(84), Dp(220));
    ComboAdd(st.zoneCal, L"가운데", vc::ZoneCenter);
    ComboAdd(st.zoneCal, L"왼쪽", vc::ZoneLeft);
    ComboAdd(st.zoneCal, L"오른쪽", vc::ZoneRight);
    ComboAdd(st.zoneCal, L"아래", vc::ZoneBottom);

    Label(hwnd, L"할 일", pad + Dp(138), yZones + Dp(7), Dp(44), Dp(20));
    st.zoneTodo = Combo(hwnd, ID_SET_ZONE_TODO, pad + Dp(184), yZones, Dp(84), Dp(260));
    ComboAdd(st.zoneTodo, L"오른쪽", vc::ZoneRight);
    ComboAdd(st.zoneTodo, L"왼쪽", vc::ZoneLeft);
    ComboAdd(st.zoneTodo, L"가운데", vc::ZoneCenter);
    ComboAdd(st.zoneTodo, L"아래", vc::ZoneBottom);
    ComboAdd(st.zoneTodo, L"숨김", vc::ZoneHidden);

    Label(hwnd, L"일정 목록", pad + Dp(276), yZones + Dp(7), Dp(66), Dp(20));
    st.zoneList = Combo(hwnd, ID_SET_ZONE_LIST, pad + Dp(344), yZones, Dp(90), Dp(300));
    ComboAdd(st.zoneList, L"아래", vc::ZoneBottom);
    ComboAdd(st.zoneList, L"오른쪽", vc::ZoneRight);
    ComboAdd(st.zoneList, L"왼쪽", vc::ZoneLeft);
    ComboAdd(st.zoneList, L"가운데", vc::ZoneCenter);
    ComboAdd(st.zoneList, L"숨김", vc::ZoneHidden);

    // v1.0.42 — 메모 표시 ON/OFF · 메모 위치(탭 / 오른쪽 / 왼쪽 / 아래)
    st.memoShow = Check(hwnd, ID_SET_MEMO_SHOW, L"메모 표시", fieldX, yMemo + Dp(6),
                        Dp(88), Dp(24), g_app.st.showMemo);
    Label(hwnd, L"위치", fieldX + Dp(98), yMemo + Dp(9), Dp(34), Dp(20));
    st.memoPos = Combo(hwnd, ID_SET_MEMO_POS, fieldX + Dp(134), yMemo, Dp(172), Dp(240));
    ComboAdd(st.memoPos, L"할 일 패널 탭 (기본)", vc::MemoPosTab);
    ComboAdd(st.memoPos, L"오른쪽 별도 칸", vc::MemoPosRight);
    ComboAdd(st.memoPos, L"왼쪽", vc::MemoPosLeft);
    ComboAdd(st.memoPos, L"아래쪽", vc::MemoPosBottom);
    SendMessageW(st.memoPos, CB_SETCURSEL,
                 static_cast<WPARAM>(ComboIndexById(
                     st.memoPos, vc::MemoPositionFromKey(g_app.st.memoPosition, vc::MemoPosTab))),
                 0);
    EnableWindow(st.memoPos, g_app.st.showMemo ? TRUE : FALSE);

    // (경계는 화면에서 경계선을 끌어 조절한다 — 지금 배치는 위 콤보에 그대로 보인다.)

    // ── 창 ──────────────────────────────────────────
    Label(hwnd, L"창", pad, yWindow, W - pad * 2, Dp(20), true);
    Label(hwnd, L"창 배치", pad, yMode + Dp(9), labelW, Dp(20));
    st.mode = Combo(hwnd, ID_SET_MODE, fieldX, yMode, Dp(180), Dp(200));
    ComboAdd(st.mode, L"바탕화면에 고정", MODE_DESKTOP);
    ComboAdd(st.mode, L"항상 위", MODE_TOP);
    ComboAdd(st.mode, L"일반 창", MODE_NORMAL);
    SendMessageW(st.mode, CB_SETCURSEL,
                 static_cast<WPARAM>(ComboIndexById(st.mode, g_app.st.mode)), 0);

    st.startup = Check(hwnd, ID_SET_STARTUP, L"Windows 시작 시 자동 실행 (권장)", fieldX, yStartup,
                       W - pad - fieldX, Dp(24), g_app.st.startup);
    // v1.0.25 — 그 아래에 **실제로 부팅 때 켜지는지**를 한 줄로 적는다(고칠 것이 있으면 같이 알린다).
    st.startupNote = Label(hwnd, L"", fieldX, yStartup + Dp(24), W - pad - fieldX, Dp(18));
    st.click = Check(hwnd, ID_SET_CLICK, L"마우스 클릭 통과 (바탕화면 고정에서만)", fieldX, yClick,
                     W - pad - fieldX, Dp(24), g_app.st.clickThrough);
    EnableWindow(st.click, vc::ClickThroughAllowed(g_app.st.mode) ? TRUE : FALSE);
    // (v1.0.20 — 할 일 패널의 켜짐은 아래 '화면 배치'의 자리 콤보가 맡는다: '숨김' = 끔)

    Label(hwnd, L"일정·할 일은 이 PC 와 Supabase(secretary_state)에 함께 저장됩니다.\n로그인한 다른 앱(일정수첩·일정관리·할일관리·메모관리)과 같은 목록을 씁니다.\n추가한 폰트는 이 PC 의 설정 폴더(fonts)에 보관됩니다 — 지우면 목록에서도 빠집니다.",
          pad, yNote, W - pad * 2, Dp(62));

    Button(hwnd, ID_SET_CLOSE, L"닫기", RECT{W - pad - Dp(92), yBtn, W - pad, yBtn + btnH},
           BtnPrimary);

    SetRefreshAccount();
    SetFillLayoutCombos();
    // v1.0.17 — 창이 떠 있는 동안 상태를 1초마다 다시 읽는다.
    //   v1.0.16 은 열 때 한 번만 그려서, 동기화가 끝나도 `동기화 중…` 이 그대로 남았다.
    SetTimer(hwnd, 1, 1000, nullptr);
    CenterOn(hwnd, owner, ow, oh);
    RunModal(hwnd, owner);
    g_set = nullptr;
    PutUi(outer);
    return true;
}

// ══════════════════════════════════════════════════════════
// 로그인
// ══════════════════════════════════════════════════════════
namespace {

enum LoginId { ID_LOGIN_EMAIL = 4001, ID_LOGIN_PASS, ID_LOGIN_OK, ID_LOGIN_CANCEL, ID_LOGIN_NOTE };

struct LoginState {
    HWND hwnd = nullptr;
    HWND email = nullptr, pass = nullptr, note = nullptr, ok = nullptr;
    bool done = false;
    bool success = false;
};

LoginState* g_login = nullptr;

void LoginSubmit() {
    if (!g_login) return;
    std::string email = WideToUtf8(TextOf(g_login->email));
    std::string pass = WideToUtf8(TextOf(g_login->pass));
    if (email.empty() || pass.empty()) {
        SetWindowTextW(g_login->note, L"이메일과 비밀번호를 적어 주세요.");
        return;
    }
    SetWindowTextW(g_login->note, L"로그인하는 중…");
    EnableWindow(g_login->ok, FALSE);
    UpdateWindow(g_login->hwnd);

    dc::Session s;
    std::string error;
    if (!dc::AuthSignIn(email, pass, &s, &error)) {
        SetWindowTextW(g_login->note, Utf8ToWide(error).c_str());
        EnableWindow(g_login->ok, TRUE);
        SetFocus(g_login->pass);
        return;
    }
    g_app.session = s;
    dc::RtPublishSession();   // v1.0.37 — 실시간 연결도 새 로그인으로 다시 붙는다
    g_app.st.syncEmail = s.email;
    SettingsSave();
    if (!dc::SessionSave(g_app.sessionPath, s)) {
        LogLine(L"로그인 정보를 저장하지 못했습니다 — 이번 실행 동안만 유지합니다");
    }
    LogLine(L"로그인 완료 — %s", Utf8ToWide(s.email).c_str());
    g_login->success = true;
    g_login->done = true;
    DestroyWindow(g_login->hwnd);
}

LRESULT CALLBACK LoginProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            int id = LOWORD(wParam);
            if (id == ID_LOGIN_OK || id == IDOK) {
                LoginSubmit();
            } else if (id == ID_LOGIN_CANCEL || id == IDCANCEL) {
                if (g_login) g_login->done = true;
                DestroyWindow(hwnd);
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_login) g_login->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            if (wParam == VK_RETURN) {
                LoginSubmit();
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_login) g_login->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogLogin(HWND owner) {
    if (!RegisterDialogClass(kUiClassLogin, LoginProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(400);
    const int pad = Dp(18);
    HFONT font = UiFont(false);
    int labelW = TextPx(L"비밀번호", font) + Dp(12);
    const int fieldX = pad + labelW;
    const int rowH = Dp(42);
    const int fieldH = Dp(34);
    const int btnH = Dp(34);

    int y = pad;
    const int yHint = y; y += Dp(22);
    const int yEmail = y; y += rowH;
    const int yPass = y; y += rowH;
    const int yNote = y; y += Dp(44);
    const int yBtn = y; y += btnH + pad;
    const int clientH = y;

    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassLogin, L"로그인 — 바탕화면 달력",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    LoginState st;
    g_login = &st;
    st.hwnd = hwnd;

    Label(hwnd, L"일정수첩·일정관리와 같은 계정으로 로그인합니다.", pad, yHint, W - pad * 2, Dp(20));

    Label(hwnd, L"이메일", pad, yEmail + Dp(8), labelW, Dp(20));
    std::wstring saved = Utf8ToWide(g_app.st.syncEmail);
    {
        RECT f{fieldX, yEmail, W - pad, yEmail + fieldH};
        g_fields.push_back(FieldRect{f, true});
        st.email = Edit(hwnd, ID_LOGIN_EMAIL, saved.c_str(), f);
    }

    Label(hwnd, L"비밀번호", pad, yPass + Dp(8), labelW, Dp(20));
    {
        RECT f{fieldX, yPass, W - pad, yPass + fieldH};
        g_fields.push_back(FieldRect{f, true});
        st.pass = Edit(hwnd, ID_LOGIN_PASS, L"", f, ES_PASSWORD);
    }

    st.note = Label(hwnd, L"웹 위젯에서 쓰던 계정 그대로입니다.", pad, yNote, W - pad * 2, Dp(36));

    {
        const int bw = Dp(86);
        RECT cancel{W - pad - bw, yBtn, W - pad, yBtn + btnH};
        RECT ok{cancel.left - Dp(8) - bw, yBtn, cancel.left - Dp(8), yBtn + btnH};
        Button(hwnd, ID_LOGIN_CANCEL, L"취소", cancel, BtnSecondary);
        st.ok = Button(hwnd, ID_LOGIN_OK, L"로그인", ok, BtnPrimary);
    }

    CenterOn(hwnd, owner, ow, oh);
    SetFocus(saved.empty() ? st.email : st.pass);
    RunModal(hwnd, owner);
    bool ok = st.success;
    g_login = nullptr;
    PutUi(outer);
    return ok;
}

// ══════════════════════════════════════════════════════════
// v1.0.32 — 일정 검색 (제목 · 메모 · 분류 · 날짜)
// ══════════════════════════════════════════════════════════
//
//   김진현 님 피클 요청(2026-12-11) "상단 툴바에 검색을 넣어 제목·내용·메모로 일정을 바로
//   찾아 그 날짜로 이동하거나 목록으로 볼 수 있게 해 달라".
//
//   · 머리말 🔍 · Ctrl+Alt+F · Ctrl+F(창에 초점이 있을 때) · 트레이 메뉴로 연다.
//   · 글자를 칠 때마다 **바로** 찾는다(EN_CHANGE → srch::SearchEvents).
//   · 결과 줄을 **클릭하거나 Enter** 를 누르면 그 날로 이동한다(앱이 달·선택일·강조를 바꾼다).
//   · ↑↓ 로 고르고, Esc 로 닫는다. 줄 수·자리는 srch::DialogLayout 하나가 정한다
//     (미리보기 · 단위 테스트가 같은 수치를 쓴다).
namespace {

enum SearchId {
    ID_SEARCH_EDIT = 4001,
    ID_SEARCH_CLEAR,
    ID_SEARCH_CLOSE,
};

struct SearchState {
    HWND hwnd = nullptr;
    HWND edit = nullptr;
    HWND clear = nullptr;
    srch::DialogMetrics m;
    std::vector<srch::Hit> hits;
    int sel = -1;
    int scroll = 0;
    int hover = -1;
    std::string query;   // 지금 결과를 만든 말
};

SearchState* g_search = nullptr;
std::string g_searchPickId;
dc::Date g_searchPickDate;
bool g_searchPicked = false;

void SearchRun(HWND hwnd) {
    if (!g_search) return;
    const std::string q = WideToUtf8(TextOf(g_search->edit));
    g_search->query = q;
    g_search->hits = srch::SearchEvents(g_app.doc, q, TodayDate(), 200);
    g_search->sel = g_search->hits.empty() ? -1 : 0;
    g_search->scroll = 0;
    g_search->hover = -1;
    InvalidateRect(hwnd, nullptr, TRUE);
}

void SearchMove(HWND hwnd, int delta) {
    if (!g_search || g_search->hits.empty()) return;
    const int n = static_cast<int>(g_search->hits.size());
    int next = g_search->sel + delta;
    if (next < 0) next = 0;
    if (next >= n) next = n - 1;
    g_search->sel = next;
    g_search->scroll = srch::ScrollToShow(g_search->scroll, g_search->sel, n, g_search->m);
    InvalidateRect(hwnd, nullptr, TRUE);
}

void SearchActivate(HWND hwnd) {
    if (!g_search || g_search->sel < 0 || g_search->sel >= static_cast<int>(g_search->hits.size())) {
        return;
    }
    const srch::Hit& h = g_search->hits[static_cast<size_t>(g_search->sel)];
    g_searchPickId = h.id;
    g_searchPickDate = h.date;
    g_searchPicked = true;
    LogLine(L"검색에서 고름: '%s' %s", Utf8ToWide(h.title).c_str(),
            Utf8ToWide(h.dateKey).c_str());
    DestroyWindow(hwnd);
}

// 입력칸에서 Enter·↑↓·Esc 를 받아 결과 목록을 조종한다(칸의 캐럿 이동은 막는다).
LRESULT CALLBACK SearchEditProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam,
                                UINT_PTR, DWORD_PTR) {
    if (msg == WM_KEYDOWN && g_search) {
        switch (wParam) {
            case VK_RETURN:
                SearchActivate(g_search->hwnd);
                return 0;
            case VK_DOWN:
                SearchMove(g_search->hwnd, 1);
                return 0;
            case VK_UP:
                SearchMove(g_search->hwnd, -1);
                return 0;
            case VK_ESCAPE:
                DestroyWindow(g_search->hwnd);
                return 0;
            default:
                break;
        }
    }
    return DefSubclassProc(hwnd, msg, wParam, lParam);
}

// 둥근 판 — 입력칸·목록 (PaintDialogBackground 와 같은 결)
void SearchPlate(HDC dc, const RECT& rc, bool filled) {
    const vc::VColor fillC = filled ? g_theme.field : g_theme.bg;
    HBRUSH fill = CreateSolidBrush(RGB(fillC.r, fillC.g, fillC.b));
    HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                         RGB(g_theme.line.r, g_theme.line.g, g_theme.line.b));
    HGDIOBJ oldB = SelectObject(dc, fill);
    HGDIOBJ oldP = SelectObject(dc, pen);
    RoundRect(dc, rc.left, rc.top, rc.right, rc.bottom, Dp(12), Dp(12));
    SelectObject(dc, oldB);
    SelectObject(dc, oldP);
    DeleteObject(fill);
    DeleteObject(pen);
}

std::wstring HitDateLine(const srch::Hit& h) {
    std::wstring s = std::to_wstring(h.date.m) + L"월 " + std::to_wstring(h.date.d) + L"일";
    s += L" (";
    s += vc::WeekdayKoShort(dc::WeekdayOf(h.date));
    s += L")";
    if (h.multiDay) {
        const dc::Date e = dc::ParseIso(h.endKey);
        if (e.valid() && !(e == h.date)) {
            s += L" – " + std::to_wstring(e.m) + L"월 " + std::to_wstring(e.d) + L"일";
        }
    } else if (!h.time.empty()) {
        s += L" · " + Utf8ToWide(h.time);
        if (!h.endTime.empty()) s += L"–" + Utf8ToWide(h.endTime);
    } else {
        s += L" · 종일";
    }
    return s;
}

void SearchPaint(HWND hwnd) {
    PAINTSTRUCT ps;
    HDC dc = BeginPaint(hwnd, &ps);
    RECT rc;
    GetClientRect(hwnd, &rc);
    HBRUSH bg = CreateSolidBrush(RGB(g_theme.bg.r, g_theme.bg.g, g_theme.bg.b));
    FillRect(dc, &rc, bg);
    DeleteObject(bg);
    for (const auto& f : g_fields) {
        HBRUSH fill = CreateSolidBrush(RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
        HPEN pen = CreatePen(PS_SOLID, std::max(1, Dp(1)),
                             RGB(g_theme.line.r, g_theme.line.g, g_theme.line.b));
        HGDIOBJ oldB = SelectObject(dc, fill);
        HGDIOBJ oldP = SelectObject(dc, pen);
        RoundRect(dc, f.rc.left, f.rc.top, f.rc.right, f.rc.bottom, Dp(11), Dp(11));
        SelectObject(dc, oldB);
        SelectObject(dc, oldP);
        DeleteObject(fill);
        DeleteObject(pen);
    }
    if (!g_search) {
        EndPaint(hwnd, &ps);
        return;
    }
    SetBkMode(dc, TRANSPARENT);
    const srch::DialogMetrics& m = g_search->m;
    const int total = static_cast<int>(g_search->hits.size());

    // ── 결과 목록 판 ─────────────────────────────
    RECT listRc{m.list.x, m.list.y, m.list.r(), m.list.b()};
    SearchPlate(dc, listRc, false);

    // ── 안내·건수 줄 ─────────────────────────────
    HGDIOBJ oldFont = SelectObject(dc, UiFont(false));
    SetTextColor(dc, RGB(g_theme.muted.r, g_theme.muted.g, g_theme.muted.b));
    RECT hintRc{m.hint.x, m.hint.y, m.hint.r(), m.hint.b()};
    std::wstring left;
    if (g_search->query.empty()) {
        left = L"제목 · 메모 · 분류 · 날짜로 찾습니다 — 띄어 쓴 말은 모두 들어간 일정만";
    } else if (total == 0) {
        left = L"찾는 일정이 없습니다 — 다른 말로 한번 써 보세요";
    } else if (total >= 200) {
        left = L"일정 200건 (많아서 앞에서 200건만)";
    } else {
        left = L"일정 " + std::to_wstring(total) + L"건";
    }
    DrawTextW(dc, left.c_str(), -1, &hintRc,
              DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS);
    RECT keyRc{m.hint.x, m.hint.y, m.hint.r(), m.hint.b()};
    DrawTextW(dc, L"↑↓ 고르기 · Enter 이동", -1, &keyRc,
              DT_RIGHT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);

    // ── 빈 결과 ─────────────────────────────────
    if (total == 0) {
        SetTextColor(dc, RGB(g_theme.muted.r, g_theme.muted.g, g_theme.muted.b));
        RECT empty{m.list.x + Dp(14), m.list.y, m.list.r() - Dp(14), m.list.b()};
        DrawTextW(dc,
                  g_search->query.empty() ? L"검색어를 넣으면 여기에 일정이 나옵니다."
                                          : L"제목·메모에 그 말이 들어간 일정이 없습니다.",
                  -1, &empty, DT_CENTER | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX);
    }

    // ── 줄들 ─────────────────────────────────────
    for (int i = 0; i < m.rows; i++) {
        const int index = g_search->scroll + i;
        if (index < 0 || index >= total) break;
        const srch::Hit& h = g_search->hits[static_cast<size_t>(index)];
        const int top = srch::RowTopY(m, i, g_search->scroll);
        RECT row{m.list.x + Dp(2), top + Dp(2), m.list.r() - Dp(2), top + m.rowH - Dp(2)};
        if (row.bottom > m.list.b()) row.bottom = m.list.b();
        if (row.bottom <= row.top) break;
        if (index == g_search->sel) {
            HBRUSH fill = CreateSolidBrush(RGB(g_theme.soft.r, g_theme.soft.g, g_theme.soft.b));
            HGDIOBJ oldB = SelectObject(dc, fill);
            HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
            RoundRect(dc, row.left, row.top, row.right, row.bottom, Dp(9), Dp(9));
            SelectObject(dc, oldB);
            SelectObject(dc, oldP);
            DeleteObject(fill);
        } else if (index == g_search->hover) {
            HBRUSH fill = CreateSolidBrush(RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
            HGDIOBJ oldB = SelectObject(dc, fill);
            HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
            RoundRect(dc, row.left, row.top, row.right, row.bottom, Dp(9), Dp(9));
            SelectObject(dc, oldB);
            SelectObject(dc, oldP);
            DeleteObject(fill);
        }

        // 분류 색 점
        const int colorIdx = vc::CategoryColorIndex(g_app.doc, h.kind);
        const int dotCx = row.left + Dp(12);
        const int dotCy = row.top + Dp(12);
        {
            const vc::VColor c = g_theme.dark ? g_theme.accent : g_theme.accent;
            (void)c;
            vc::Palette pv =
                vc::PaletteForViewEx(g_theme.dark, 100, g_app.desktopDark, g_app.st.textColor);
            vc::FillCustomColors(&pv, g_app.doc);   // v1.0.40 — 직접 고른 #RRGGBB 분류 색
            const vc::VColor dot = pv.bar[colorIdx % vc::kPaletteCount];
            HBRUSH b = CreateSolidBrush(RGB(dot.r, dot.g, dot.b));
            HGDIOBJ oldB = SelectObject(dc, b);
            HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
            Ellipse(dc, dotCx - Dp(4), dotCy - Dp(4), dotCx + Dp(4), dotCy + Dp(4));
            SelectObject(dc, oldB);
            SelectObject(dc, oldP);
            DeleteObject(b);
        }

        // 첫 줄 — 날짜 (+ 분류 이름은 오른쪽)
        SetTextColor(dc, RGB(g_theme.muted.r, g_theme.muted.g, g_theme.muted.b));
        RECT dateRc{row.left + Dp(22), row.top + Dp(4), row.right - Dp(88), row.top + Dp(22)};
        DrawTextW(dc, HitDateLine(h).c_str(), -1, &dateRc,
                  DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS);
        RECT catRc{row.right - Dp(92), row.top + Dp(4), row.right - Dp(10), row.top + Dp(22)};
        DrawTextW(dc, Utf8ToWide(dc::KindLabel(g_app.doc, h.kind)).c_str(), -1, &catRc,
                  DT_RIGHT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS);

        // 둘째 줄 — 제목(굵게)  ·  셋째 줄 — 메모 발췌
        SelectObject(dc, UiFont(true));
        SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
        RECT titleRc{row.left + Dp(22), row.top + Dp(20), row.right - Dp(12), row.top + Dp(39)};
        std::wstring title = Utf8ToWide(h.title);
        if (h.done) title = L"[완료] " + title;
        if (h.recurring) title = L"🔁 " + title;
        DrawTextW(dc, title.c_str(), -1, &titleRc,
                  DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS);
        SelectObject(dc, UiFont(false));
        if (!h.snippet.empty()) {
            SetTextColor(dc, RGB(g_theme.muted.r, g_theme.muted.g, g_theme.muted.b));
            RECT snipRc{row.left + Dp(22), row.top + Dp(36), row.right - Dp(12), row.top + m.rowH - Dp(3)};
            DrawTextW(dc, Utf8ToWide(h.snippet).c_str(), -1, &snipRc,
                      DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS);
        }
    }
    if (total > m.rows) {
        // 스크롤 표시 — 목록 오른쪽에 얇은 막대
        const int trackH = m.list.h - Dp(6) * 2;
        const int barH = std::max(Dp(16), trackH * m.rows / std::max(1, total));
        const int maxScroll = std::max(1, total - m.rows);
        const int y = m.list.y + Dp(6) + (trackH - barH) * g_search->scroll / maxScroll;
        HBRUSH b = CreateSolidBrush(RGB(g_theme.muted.r, g_theme.muted.g, g_theme.muted.b));
        HGDIOBJ oldB = SelectObject(dc, b);
        HGDIOBJ oldP = SelectObject(dc, GetStockObject(NULL_PEN));
        RoundRect(dc, m.list.r() - Dp(4), y, m.list.r() - Dp(1), y + barH, Dp(2), Dp(2));
        SelectObject(dc, oldB);
        SelectObject(dc, oldP);
        DeleteObject(b);
    }
    SelectObject(dc, oldFont);
    EndPaint(hwnd, &ps);
}

LRESULT CALLBACK SearchProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            const int code = HIWORD(wParam);
            if (id == ID_SEARCH_CLOSE || id == IDCANCEL) {
                DestroyWindow(hwnd);
            } else if (id == ID_SEARCH_EDIT && code == EN_CHANGE) {
                SearchRun(hwnd);
            } else if (id == ID_SEARCH_CLEAR) {
                if (g_search) {
                    SetWindowTextW(g_search->edit, L"");
                    SearchRun(hwnd);
                    SetFocus(g_search->edit);
                }
            }
            return 0;
        }
        case WM_ACTIVATE:
            // 창이 활성화되면 **입력칸**에 초점 — 열자마자 그냥 칠 수 있게.
            if (LOWORD(wParam) != WA_INACTIVE && g_search && g_search->edit) {
                SetFocus(g_search->edit);
            }
            return 0;
        case WM_LBUTTONDOWN: {
            if (!g_search) break;
            const int x = GET_X_LPARAM(lParam);
            const int y = GET_Y_LPARAM(lParam);
            const srch::DialogMetrics& m = g_search->m;
            if (x >= m.list.x && x < m.list.r() && y >= m.list.y && y < m.list.b()) {
                const int i = srch::RowIndexAtY(m, y);
                if (i >= 0) {
                    const int index = g_search->scroll + i;
                    if (index < static_cast<int>(g_search->hits.size())) {
                        g_search->sel = index;
                        SearchActivate(hwnd);   // 한 번 누르면 그 날로 이동한다
                    }
                }
            }
            return 0;
        }
        case WM_MOUSEMOVE: {
            if (!g_search) break;
            const int x = GET_X_LPARAM(lParam);
            const int y = GET_Y_LPARAM(lParam);
            const srch::DialogMetrics& m = g_search->m;
            int want = -1;
            if (x >= m.list.x && x < m.list.r()) {
                const int i = srch::RowIndexAtY(m, y);
                if (i >= 0 && g_search->scroll + i < static_cast<int>(g_search->hits.size())) {
                    want = g_search->scroll + i;
                }
            }
            if (want != g_search->hover) {
                g_search->hover = want;
                InvalidateRect(hwnd, nullptr, TRUE);
            }
            return 0;
        }
        case WM_MOUSEWHEEL: {
            if (!g_search) break;
            const int delta = GET_WHEEL_DELTA_WPARAM(wParam);
            const int step = delta > 0 ? -3 : 3;
            const int total = static_cast<int>(g_search->hits.size());
            g_search->scroll =
                srch::ClampScroll(g_search->scroll + step, total, g_search->m);
            InvalidateRect(hwnd, nullptr, TRUE);
            return 0;
        }
        case WM_KEYDOWN: {
            if (!g_search) break;
            if (wParam == VK_ESCAPE) {
                DestroyWindow(hwnd);
                return 0;
            }
            if (wParam == VK_RETURN) {
                SearchActivate(hwnd);
                return 0;
            }
            if (wParam == VK_DOWN) {
                SearchMove(hwnd, 1);
                return 0;
            }
            if (wParam == VK_UP) {
                SearchMove(hwnd, -1);
                return 0;
            }
            if (wParam == VK_NEXT) {
                SearchMove(hwnd, g_search->m.rows);
                return 0;
            }
            if (wParam == VK_PRIOR) {
                SearchMove(hwnd, -g_search->m.rows);
                return 0;
            }
            break;
        }
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
            return HandleCtlColor(msg, wParam);
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX: {
            HDC dc = reinterpret_cast<HDC>(wParam);
            SetTextColor(dc, RGB(g_theme.text.r, g_theme.text.g, g_theme.text.b));
            SetBkColor(dc, RGB(g_theme.field.r, g_theme.field.g, g_theme.field.b));
            return reinterpret_cast<LRESULT>(g_brushField);
        }
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND:
            return 1;
        case WM_PAINT:
            SearchPaint(hwnd);
            return 0;
        case WM_CLOSE:
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogEventSearch(HWND owner, std::string* eventId, dc::Date* date) {
    if (!RegisterDialogClass(kUiClassSearch, SearchProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    SearchState st;
    st.m = srch::DialogLayout(static_cast<int>(CurrentDpi()));
    g_search = &st;
    g_searchPicked = false;
    LogLine(L"일정 검색 창 열기 — 일정 %d건 · 창 %dx%d",
            static_cast<int>(g_app.doc["events"].items().size()), st.m.w, st.m.h);

    int ow = st.m.w, oh = st.m.h;
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassSearch,
                                L"일정 검색 — 바탕화면 달력", WS_POPUP | WS_CAPTION | WS_SYSMENU,
                                CW_USEDEFAULT, CW_USEDEFAULT, ow, oh, owner, nullptr, g_app.inst,
                                nullptr);
    if (!hwnd) {
        g_search = nullptr;
        PutUi(outer);
        return false;
    }
    st.hwnd = hwnd;
    StyleDialogChrome(hwnd);

    RECT plate{st.m.field.x, st.m.field.y, st.m.field.r(), st.m.field.b()};
    g_fields.push_back(FieldRect{plate, true});
    RECT editField{plate.left, plate.top, plate.right - Dp(32), plate.bottom};
    st.edit = Edit(hwnd, ID_SEARCH_EDIT, L"", editField, ES_AUTOHSCROLL);
    SetWindowSubclass(st.edit, SearchEditProc, 1, 0);
    RECT clearRc{plate.right - Dp(26), plate.top + Dp(7), plate.right - Dp(6),
                 plate.bottom - Dp(7)};
    st.clear = Button(hwnd, ID_SEARCH_CLEAR, L"×", clearRc, BtnSecondary);
    RECT closeRc{st.m.close.x, st.m.close.y, st.m.close.r(), st.m.close.b()};
    Button(hwnd, ID_SEARCH_CLOSE, L"닫기", closeRc, BtnSecondary);

    CenterOn(hwnd, owner, ow, oh);
    SetFocus(st.edit);
    RunModal(hwnd, owner);

    const bool picked = g_searchPicked;
    if (picked) {
        if (eventId) *eventId = g_searchPickId;
        if (date) *date = g_searchPickDate;
    }
    LogLine(L"일정 검색 창 닫힘 — 찾음=%d (결과 %d건)", picked ? 1 : 0,
            static_cast<int>(st.hits.size()));
    g_search = nullptr;
    PutUi(outer);
    return picked;
}

// ══════════════════════════════════════════════════════════
// v1.0.42 — 메모: 보기·수정 · 검색(실시간) · 보관함(memoTrash)
//   문서 모양은 일정수첩(웹) · 메모관리(폰) 와 같다 — memos · memoTrash · memoKinds.
// ══════════════════════════════════════════════════════════
namespace {

const wchar_t* kUiClassMemoEdit = L"DesktopCalendarUiMemoEditW142";
const wchar_t* kUiClassMemoSearch = L"DesktopCalendarUiMemoSearchW142";
const wchar_t* kUiClassMemoTrash = L"DesktopCalendarUiMemoTrashW142";

void CopyTextToClipboard(HWND hwnd, const std::wstring& text) {
    if (!OpenClipboard(hwnd)) return;
    EmptyClipboard();
    const size_t bytes = (text.size() + 1) * sizeof(wchar_t);
    HGLOBAL mem = GlobalAlloc(GMEM_MOVEABLE, bytes);
    if (mem) {
        void* p = GlobalLock(mem);
        if (p) {
            memcpy(p, text.c_str(), bytes);
            GlobalUnlock(mem);
        }
        SetClipboardData(CF_UNICODETEXT, mem);
    }
    CloseClipboard();
}

enum MemoEditId {
    ID_ME_TITLE = 9001,
    ID_ME_BODY,
    ID_ME_PIN,
    ID_ME_COPY,
    ID_ME_DELETE,
    ID_ME_OK,
    ID_ME_CANCEL,
};

struct MemoEditState {
    HWND hwnd = nullptr;
    HWND title = nullptr, body = nullptr, pin = nullptr, copy = nullptr;
    std::string editId;
    bool saved = false, deleted = false, done = false;
};

MemoEditState* g_memoEdit = nullptr;

std::wstring MemoEditComposedText() {
    if (!g_memoEdit) return std::wstring();
    const std::wstring t = TextOf(g_memoEdit->title);
    const std::wstring b = TextOf(g_memoEdit->body);
    if (b.empty()) return t;
    if (t.empty()) return b;
    return t + L"\n" + b;
}

void MemoEditCommit() {
    if (!g_memoEdit) return;
    dc::MemoInput in;
    in.title = WideToUtf8(TextOf(g_memoEdit->title));
    in.body = WideToUtf8(TextOf(g_memoEdit->body));
    in.pinned = Checked(g_memoEdit->pin);
    std::string error;
    const std::string now = dc::NowIso();
    bool ok = false;
    if (g_memoEdit->editId.empty()) {
        ok = dc::AddMemoToDoc(&g_app.doc, in, now, &error);
    } else {
        ok = dc::UpdateMemoInDoc(&g_app.doc, g_memoEdit->editId, in, now, &error);
    }
    if (!ok) {
        MessageBoxW(g_memoEdit->hwnd, Utf8ToWide(error.empty() ? "저장하지 못했습니다" : error).c_str(),
                    L"메모", MB_OK | MB_ICONWARNING);
        return;
    }
    StoreSaveDoc();
    g_app.memoDirty = true;
    g_app.docRevision += 1;
    LogLine(L"메모 %s: %s", g_memoEdit->editId.empty() ? L"추가" : L"수정",
            Utf8ToWide(in.title.empty() ? in.body.substr(0, 40) : in.title).c_str());
    g_memoEdit->saved = true;
    g_memoEdit->done = true;
    DestroyWindow(g_memoEdit->hwnd);
}

LRESULT CALLBACK MemoEditProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            if (id == ID_ME_OK || id == IDOK) {
                MemoEditCommit();
            } else if (id == ID_ME_CANCEL || id == IDCANCEL) {
                if (g_memoEdit) g_memoEdit->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_ME_COPY) {
                if (g_memoEdit) {
                    const std::wstring text = MemoEditComposedText();
                    CopyTextToClipboard(hwnd, text);
                    if (g_memoEdit->copy) SetWindowTextW(g_memoEdit->copy, L"복사됨");
                    LogLine(L"메모 복사: %d자", static_cast<int>(text.size()));
                }
            } else if (id == ID_ME_DELETE) {
                if (g_memoEdit && !g_memoEdit->editId.empty() &&
                    MessageBoxW(hwnd, L"이 메모를 보관함으로 옮길까요?\n보관함에서 다시 복구할 수 있습니다.",
                                L"메모 삭제", MB_YESNO | MB_ICONQUESTION) == IDYES) {
                    if (dc::MoveMemoToTrash(&g_app.doc, g_memoEdit->editId, dc::NowIso())) {
                        StoreSaveDoc();
                        g_app.memoDirty = true;
                        g_app.docRevision += 1;
                        LogLine(L"메모 삭제(보관함으로): %s", Utf8ToWide(g_memoEdit->editId).c_str());
                        g_memoEdit->deleted = true;
                        g_memoEdit->saved = true;
                        g_memoEdit->done = true;
                        DestroyWindow(hwnd);
                    }
                }
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_memoEdit) g_memoEdit->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            if (wParam == VK_RETURN && g_memoEdit && GetFocus() != g_memoEdit->body) {
                MemoEditCommit();
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_memoEdit) g_memoEdit->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogMemoEdit(HWND owner, const std::string& memoId) {
    if (!RegisterDialogClass(kUiClassMemoEdit, MemoEditProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    dc::MemoItem editing;
    bool hasEditing = false;
    if (!memoId.empty()) {
        for (const auto& m : dc::MemoItemsOf(g_app.doc)) {
            if (m.id == memoId) {
                editing = m;
                hasEditing = true;
                break;
            }
        }
        if (!hasEditing) return false;
    }

    const int W = Dp(470);
    const int pad = Dp(18);
    HFONT font = UiFont(false);
    const int titleH = Dp(36);
    const int bodyH = Dp(208);
    const int btnH = Dp(34);
    int y = pad;
    const int yTitleLbl = y;
    y += Dp(22);
    const int yTitle = y;
    y += titleH + Dp(10);
    const int yBodyLbl = y;
    y += Dp(22);
    const int yBody = y;
    y += bodyH + Dp(8);
    const int yHint = y;
    y += Dp(18) + Dp(8);
    const int yPin = y;
    y += Dp(28) + Dp(12);
    const int yBtn = y;
    y += btnH + pad;
    const int clientH = y;

    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);
    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassMemoEdit,
                                hasEditing ? L"메모 보기·수정" : L"새 메모",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);
    (void)font;

    MemoEditState st;
    g_memoEdit = &st;
    st.hwnd = hwnd;
    st.editId = hasEditing ? editing.id : std::string();

    Label(hwnd, L"제목", pad, yTitleLbl, W - pad * 2, Dp(20), true);
    {
        RECT f{pad, yTitle, W - pad, yTitle + titleH};
        g_fields.push_back(FieldRect{f, true});
        st.title = Edit(hwnd, ID_ME_TITLE, hasEditing ? Utf8ToWide(editing.title).c_str() : L"", f);
        SendMessageW(st.title, EM_SETLIMITTEXT, 120, 0);
    }
    Label(hwnd, L"본문", pad, yBodyLbl, W - pad * 2, Dp(20), true);
    {
        RECT f{pad, yBody, W - pad, yBody + bodyH};
        g_fields.push_back(FieldRect{f, true});
        st.body = Edit(hwnd, ID_ME_BODY, hasEditing ? Utf8ToWide(editing.body).c_str() : L"", f, 0, true);
    }
    Label(hwnd, L"제목·본문 합계 300자까지 저장됩니다 — 폰·웹 메모와 같은 한도예요.", pad, yHint,
          W - pad * 2, Dp(18));
    st.pin = Check(hwnd, ID_ME_PIN, L"고정 (목록 맨 위에 표시)", pad, yPin,
                   CheckWidth(L"고정 (목록 맨 위에 표시)"), Dp(26), hasEditing && editing.pinned);

    {
        const int bw = hasEditing ? Dp(76) : Dp(78);
        RECT cancel{W - pad - bw, yBtn, W - pad, yBtn + btnH};
        RECT ok{cancel.left - Dp(8) - bw, yBtn, cancel.left - Dp(8), yBtn + btnH};
        Button(hwnd, ID_ME_CANCEL, L"닫기", cancel, BtnSecondary);
        Button(hwnd, ID_ME_OK, hasEditing ? L"저장" : L"추가", ok, BtnPrimary);
        st.copy = Button(hwnd, ID_ME_COPY, L"복사",
                         RECT{pad, yBtn, pad + Dp(72), yBtn + btnH}, BtnSecondary);
        if (hasEditing) {
            Button(hwnd, ID_ME_DELETE, L"삭제",
                   RECT{pad + Dp(78), yBtn, pad + Dp(78) + Dp(72), yBtn + btnH}, BtnSecondary);
        }
    }

    CenterOn(hwnd, owner, ow, oh);
    SetFocus(hasEditing ? st.body : st.title);
    RunModal(hwnd, owner);

    const bool saved = st.saved;
    g_memoEdit = nullptr;
    PutUi(outer);
    return saved;
}

// ── 메모 검색 — 실시간(칠 때마다) 목록 거르기, 고르면 그 id 를 돌려준다 ──
namespace {

enum MemoSearchId { ID_MS_EDIT = 9101, ID_MS_LIST, ID_MS_OPEN, ID_MS_CLOSE };

struct MemoSearchState {
    HWND hwnd = nullptr, edit = nullptr, list = nullptr, open = nullptr;
    std::vector<dc::MemoItem> hits;
    std::string picked;
    bool done = false;
};

MemoSearchState* g_memoSearch = nullptr;

std::string LowerAsciiStr(std::string s) {
    for (char& c : s) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
    }
    return s;
}

std::string MemoSearchHaystack(const dc::MemoItem& m) {
    return LowerAsciiStr(m.title + "\n" + m.body + "\n" + m.text + "\n" + m.displayTitle() +
                         "\n" + m.summary());
}

void MemoSearchRefresh() {
    if (!g_memoSearch || !g_memoSearch->edit || !g_memoSearch->list) return;
    const std::string query = WideToUtf8(TextOf(g_memoSearch->edit));
    std::vector<std::string> tokens;
    {
        std::string cur;
        for (char c : query) {
            if (c == ' ' || c == '\t' || c == '\n') {
                if (!cur.empty()) {
                    tokens.push_back(LowerAsciiStr(cur));
                    cur.clear();
                }
            } else {
                cur.push_back(c);
            }
        }
        if (!cur.empty()) tokens.push_back(LowerAsciiStr(cur));
    }
    g_memoSearch->hits.clear();
    for (const auto& m : dc::MemoItemsOf(g_app.doc)) {
        const std::string hay = MemoSearchHaystack(m);
        bool all = true;
        for (const auto& t : tokens) {
            if (hay.find(t) == std::string::npos) {
                all = false;
                break;
            }
        }
        if (all) g_memoSearch->hits.push_back(m);
    }
    SendMessageW(g_memoSearch->list, LB_RESETCONTENT, 0, 0);
    for (const auto& m : g_memoSearch->hits) {
        std::string line = m.displayTitle();
        if (line.empty()) line = "(빈 메모)";
        std::string sum = m.summary();
        for (char& ch : sum) {
            if (ch == '\n' || ch == '\r' || ch == '\t') ch = ' ';
        }
        if (!sum.empty()) line += "  ·  " + sum;
        if (m.pinned) line = "★ " + line;
        SendMessageW(g_memoSearch->list, LB_ADDSTRING, 0,
                     reinterpret_cast<LPARAM>(Utf8ToWide(line).c_str()));
    }
    if (!g_memoSearch->hits.empty()) {
        SendMessageW(g_memoSearch->list, LB_SETCURSEL, 0, 0);
    }
    if (g_memoSearch->open) {
        EnableWindow(g_memoSearch->open, g_memoSearch->hits.empty() ? FALSE : TRUE);
    }
}

void MemoSearchOpenPicked() {
    if (!g_memoSearch) return;
    const int sel = static_cast<int>(SendMessageW(g_memoSearch->list, LB_GETCURSEL, 0, 0));
    if (sel < 0 || sel >= static_cast<int>(g_memoSearch->hits.size())) return;
    g_memoSearch->picked = g_memoSearch->hits[static_cast<size_t>(sel)].id;
    g_memoSearch->done = true;
    DestroyWindow(g_memoSearch->hwnd);
}

LRESULT CALLBACK MemoSearchProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            const int code = HIWORD(wParam);
            if (id == ID_MS_CLOSE || id == IDCANCEL) {
                if (g_memoSearch) g_memoSearch->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_MS_EDIT && code == EN_CHANGE) {
                MemoSearchRefresh();
            } else if (id == ID_MS_LIST && code == LBN_DBLCLK) {
                MemoSearchOpenPicked();
            } else if (id == ID_MS_OPEN) {
                MemoSearchOpenPicked();
            }
            return 0;
        }
        case WM_ACTIVATE:
            if (LOWORD(wParam) != WA_INACTIVE && g_memoSearch && g_memoSearch->edit) {
                SetFocus(g_memoSearch->edit);
            }
            return 0;
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_memoSearch) g_memoSearch->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            if (wParam == VK_RETURN && g_memoSearch && GetFocus() != g_memoSearch->edit) {
                MemoSearchOpenPicked();
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_memoSearch) g_memoSearch->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogMemoSearch(HWND owner, std::string* memoId) {
    if (!RegisterDialogClass(kUiClassMemoSearch, MemoSearchProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(450);
    const int pad = Dp(18);
    const int editH = Dp(38);
    const int listH = Dp(320);
    const int btnH = Dp(34);
    int y = pad;
    const int yEdit = y;
    y += editH + Dp(10);
    const int yList = y;
    y += listH + Dp(12);
    const int yBtn = y;
    y += btnH + pad;
    const int clientH = y;
    int ow = W, oh = clientH;
    ClientToOuterSize(&ow, &oh);

    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassMemoSearch, L"메모 검색",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    MemoSearchState st;
    g_memoSearch = &st;
    st.hwnd = hwnd;
    g_fields.push_back(FieldRect{RECT{pad, yEdit, W - pad, yEdit + editH}, true});
    st.edit = Edit(hwnd, ID_MS_EDIT, L"", RECT{pad, yEdit, W - pad, yEdit + editH}, ES_AUTOHSCROLL);
    SetWindowTextW(st.edit, L"");
    st.list = CreateWindowExW(0, L"LISTBOX", nullptr,
                              WS_CHILD | WS_VISIBLE | WS_TABSTOP | WS_VSCROLL | LBS_NOTIFY |
                                  LBS_NOINTEGRALHEIGHT,
                              pad, yList, W - pad * 2, listH, hwnd,
                              reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_MS_LIST)), g_app.inst,
                              nullptr);
    ApplyUiFont(st.list);
    ThemeCommonControl(st.list, L"DarkMode_Explorer");

    st.open = Button(hwnd, ID_MS_OPEN, L"열기",
                     RECT{W - pad - Dp(86) - Dp(8) - Dp(86), yBtn, W - pad - Dp(8) - Dp(86),
                          yBtn + btnH},
                     BtnPrimary);
    Button(hwnd, ID_MS_CLOSE, L"닫기", RECT{W - pad - Dp(86), yBtn, W - pad, yBtn + btnH},
           BtnSecondary);

    MemoSearchRefresh();
    CenterOn(hwnd, owner, ow, oh);
    SetFocus(st.edit);
    RunModal(hwnd, owner);

    const std::string picked = st.picked;
    LogLine(L"메모 검색 창 닫힘 — 고름=%d (결과 %d건)", picked.empty() ? 0 : 1,
            static_cast<int>(st.hits.size()));
    g_memoSearch = nullptr;
    PutUi(outer);
    if (picked.empty()) return false;
    if (memoId) *memoId = picked;
    return true;
}

// ── 메모 보관함(memoTrash) — 복구 · 영구 삭제 · 전체 비우기 ──
namespace {

enum MemoTrashId {
    ID_MT_LIST = 9201,
    ID_MT_RESTORE,
    ID_MT_PURGE,
    ID_MT_PURGE_ALL,
    ID_MT_CLOSE,
};

struct MemoTrashState {
    HWND hwnd = nullptr, list = nullptr, restore = nullptr, purge = nullptr, purgeAll = nullptr;
    HWND emptyNote = nullptr;
    std::vector<dc::Json> entries;
    bool changed = false;
    bool done = false;
};

MemoTrashState* g_memoTrash = nullptr;

void MemoTrashUpdateButtons() {
    if (!g_memoTrash) return;
    const int sel = static_cast<int>(SendMessageW(g_memoTrash->list, LB_GETCURSEL, 0, 0));
    const bool hasSel = sel >= 0 && sel < static_cast<int>(g_memoTrash->entries.size());
    EnableWindow(g_memoTrash->restore, hasSel ? TRUE : FALSE);
    EnableWindow(g_memoTrash->purge, hasSel ? TRUE : FALSE);
    EnableWindow(g_memoTrash->purgeAll, !g_memoTrash->entries.empty() ? TRUE : FALSE);
}

void MemoTrashRefreshList() {
    if (!g_memoTrash || !g_memoTrash->list) return;
    g_memoTrash->entries = dc::MemoTrashEntriesOf(g_app.doc);
    SendMessageW(g_memoTrash->list, LB_RESETCONTENT, 0, 0);
    for (const auto& e : g_memoTrash->entries) {
        dc::MemoItem m;
        std::string title = "(빈 메모)";
        if (dc::MemoFromJson(e, &m)) {
            title = m.displayTitle();
            if (title.empty()) title = "(빈 메모)";
        }
        const std::wstring line = Utf8ToWide(title) + L"  ·  " + TrashDeletedLabel(e["deletedAt"].asString());
        SendMessageW(g_memoTrash->list, LB_ADDSTRING, 0, reinterpret_cast<LPARAM>(line.c_str()));
    }
    if (g_memoTrash->emptyNote) {
        ShowWindow(g_memoTrash->emptyNote, g_memoTrash->entries.empty() ? SW_SHOW : SW_HIDE);
    }
    MemoTrashUpdateButtons();
    InvalidateRect(g_memoTrash->hwnd, nullptr, TRUE);
}

void MemoTrashMarkChanged(const wchar_t* what) {
    StoreSaveDoc();
    g_app.memoDirty = true;
    g_app.docRevision += 1;
    if (g_memoTrash) g_memoTrash->changed = true;
    NativeRefreshEvents();
    WindowRepaint();
    LogLine(L"메모 보관함: %s", what);
}

LRESULT CALLBACK MemoTrashProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_COMMAND: {
            const int id = LOWORD(wParam);
            const int code = HIWORD(wParam);
            if (id == ID_MT_CLOSE || id == IDCANCEL) {
                if (g_memoTrash) g_memoTrash->done = true;
                DestroyWindow(hwnd);
            } else if (id == ID_MT_LIST && code == LBN_SELCHANGE) {
                MemoTrashUpdateButtons();
            } else if (id == ID_MT_RESTORE) {
                if (g_memoTrash) {
                    const int sel = static_cast<int>(SendMessageW(g_memoTrash->list, LB_GETCURSEL, 0, 0));
                    if (sel < 0 || sel >= static_cast<int>(g_memoTrash->entries.size())) return 0;
                    const std::string memoId = g_memoTrash->entries[static_cast<size_t>(sel)]["id"].asString();
                    if (dc::RestoreMemoFromTrash(&g_app.doc, memoId, dc::NowIso())) {
                        MemoTrashMarkChanged(L"메모를 복구했습니다");
                        MemoTrashRefreshList();
                    } else {
                        MessageBoxW(hwnd, L"목록이 가득 차 복구하지 못했어요. 하나 지운 뒤 다시 해 보세요.",
                                    L"메모 보관함", MB_OK | MB_ICONINFORMATION);
                    }
                }
            } else if (id == ID_MT_PURGE) {
                if (g_memoTrash) {
                    const int sel = static_cast<int>(SendMessageW(g_memoTrash->list, LB_GETCURSEL, 0, 0));
                    if (sel < 0 || sel >= static_cast<int>(g_memoTrash->entries.size())) return 0;
                    if (MessageBoxW(hwnd,
                                    L"이 메모를 영구 삭제할까요?\n보관함에서도 완전히 지워지고 되돌릴 수 없어요.\n"
                                    L"다른 기기와 폰 앱에서도 함께 사라집니다.",
                                    L"영구 삭제", MB_YESNO | MB_ICONQUESTION) != IDYES) {
                        return 0;
                    }
                    const std::string memoId = g_memoTrash->entries[static_cast<size_t>(sel)]["id"].asString();
                    if (dc::PurgeMemoFromTrash(&g_app.doc, memoId, dc::NowIso())) {
                        MemoTrashMarkChanged(L"메모를 영구 삭제했습니다");
                        MemoTrashRefreshList();
                    }
                }
            } else if (id == ID_MT_PURGE_ALL) {
                if (g_memoTrash) {
                    const int n = static_cast<int>(g_memoTrash->entries.size());
                    if (n <= 0) return 0;
                    wchar_t ask[128];
                    swprintf(ask, 128, L"메모 보관함을 모두 비울까요? (%d개)\n비운 항목은 되돌릴 수 없습니다.", n);
                    if (MessageBoxW(hwnd, ask, L"전체 비우기", MB_YESNO | MB_ICONQUESTION) != IDYES) return 0;
                    if (dc::PurgeAllMemoTrash(&g_app.doc, dc::NowIso()) > 0) {
                        MemoTrashMarkChanged(L"보관함을 비웠습니다");
                        MemoTrashRefreshList();
                    }
                }
            }
            return 0;
        }
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) {
                if (g_memoTrash) g_memoTrash->done = true;
                DestroyWindow(hwnd);
                return 0;
            }
            break;
        case WM_CTLCOLORSTATIC:
        case WM_CTLCOLORBTN:
        case WM_CTLCOLOREDIT:
        case WM_CTLCOLORLISTBOX:
            return HandleCtlColor(msg, wParam);
        case WM_DRAWITEM:
            DrawOwnButton(reinterpret_cast<const DRAWITEMSTRUCT*>(lParam));
            return TRUE;
        case WM_ERASEBKGND: {
            RECT rc;
            GetClientRect(hwnd, &rc);
            FillRect(reinterpret_cast<HDC>(wParam), &rc, g_brushBg);
            return 1;
        }
        case WM_PAINT:
            PaintDialogBackground(hwnd);
            return 0;
        case WM_CLOSE:
            if (g_memoTrash) g_memoTrash->done = true;
            DestroyWindow(hwnd);
            return 0;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

}  // namespace

bool DialogMemoTrash(HWND owner) {
    if (!RegisterDialogClass(kUiClassMemoTrash, MemoTrashProc)) return false;
    UiState outer = TakeUi();
    InitTheme();
    MakeBrushes();

    const int W = Dp(470);
    const int pad = Dp(18);
    const int listH = Dp(260);
    const int btnH = Dp(34);
    int y = pad;
    const int yNote = y;
    y += Dp(44);
    const int yList = y;
    y += listH + Dp(12);
    const int yBtn = y;
    y += btnH + pad;
    int ow = W, oh = y;
    ClientToOuterSize(&ow, &oh);

    HWND hwnd = CreateWindowExW(WS_EX_DLGMODALFRAME, kUiClassMemoTrash, L"메모 보관함",
                                WS_POPUP | WS_CAPTION | WS_SYSMENU, CW_USEDEFAULT, CW_USEDEFAULT,
                                ow, oh, owner, nullptr, g_app.inst, nullptr);
    if (!hwnd) {
        PutUi(outer);
        return false;
    }
    StyleDialogChrome(hwnd);

    MemoTrashState st;
    g_memoTrash = &st;
    st.hwnd = hwnd;

    Label(hwnd, L"지운 메모는 여기 보관됩니다. 복구하면 원래 목록으로 돌아가고, 영구 삭제하면 되돌릴 수 없어요.\n"
                L"폰·웹 앱(메모관리·일정수첩)과 같은 보관함(memoTrash)을 씁니다.",
          pad, yNote, W - pad * 2, Dp(40));

    st.list = CreateWindowExW(0, L"LISTBOX", nullptr,
                              WS_CHILD | WS_VISIBLE | WS_TABSTOP | WS_VSCROLL | LBS_NOTIFY |
                                  LBS_NOINTEGRALHEIGHT,
                              pad, yList, W - pad * 2, listH, hwnd,
                              reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_MT_LIST)), g_app.inst,
                              nullptr);
    ApplyUiFont(st.list);
    ThemeCommonControl(st.list, L"DarkMode_Explorer");

    st.emptyNote = Label(hwnd, L"보관함이 비어 있어요", pad + Dp(14), yList + Dp(12), Dp(200), Dp(22));

    const int bw1 = Dp(76), bw2 = Dp(92), bw3 = Dp(104);
    st.restore = Button(hwnd, ID_MT_RESTORE, L"복구",
                        RECT{pad, yBtn, pad + bw1, yBtn + btnH}, BtnPrimary);
    st.purge = Button(hwnd, ID_MT_PURGE, L"영구 삭제",
                      RECT{pad + bw1 + Dp(6), yBtn, pad + bw1 + Dp(6) + bw2, yBtn + btnH},
                      BtnSecondary);
    st.purgeAll = Button(hwnd, ID_MT_PURGE_ALL, L"전체 비우기",
                         RECT{pad + bw1 + bw2 + Dp(12), yBtn,
                              pad + bw1 + bw2 + Dp(12) + bw3, yBtn + btnH},
                         BtnSecondary);
    Button(hwnd, ID_MT_CLOSE, L"닫기", RECT{W - pad - Dp(86), yBtn, W - pad, yBtn + btnH},
           BtnSecondary);

    MemoTrashRefreshList();
    CenterOn(hwnd, owner, ow, oh);
    RunModal(hwnd, owner);

    const bool changed = st.changed;
    g_memoTrash = nullptr;
    PutUi(outer);
    return changed;
}
