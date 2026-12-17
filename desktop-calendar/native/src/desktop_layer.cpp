// 바탕화면 고정 — Progman/WorkerW/SHELLDLL_DefView 를 실제로 찾아 창을 아이콘 '아래' 레이어에 둔다.
//
//   v1.0.14 (핵심 변경): 창을 **자식(WS_CHILD + SetParent)으로 만들지 않는다.**
//     v1.0.13 실기기(2026-12-05 · Win11 24H2) 로그:
//       `progman=…1023C raised=1 defViewInProgman=1 … 부모=…1023C 삽입=…10240 (Progman/DefView 아래 (24H2 raised))`
//     그 뒤 달력이 화면에서 사라졌다. 24H2 에서 Progman 의 WS_CHILD 로 들어간
//     `UpdateLayeredWindow` 창은 합성되지 않는다(그려지지 않는다).
//     → **최상위 창(WS_POPUP · WS_EX_LAYERED | WS_EX_TOOLWINDOW) 을 그대로 두고**
//       소유자(GWLP_HWNDPARENT)만 Progman/WorkerW 로 두고, z 순서만 바탕화면 맨 아래로 내린다.
//       클릭해도 위로 올라오지 않도록 window.cpp 의 WM_WINDOWPOSCHANGING 이 다시 맨 아래로 되돌린다.
//   · Windows 10 / 11 (23H2 이하): 배경화면은 맨 아래 WorkerW 가 그린다 → 그 WorkerW '바로 위'가 기준점.
//   · Windows 11 24H2+ (raised desktop): Progman 이 배경을 합성한다 → 그 아래(HWND_BOTTOM)에 둔다.
#include "app.h"

#include "desktop_layer.h"

namespace {

const wchar_t* kShellDefView = L"SHELLDLL_DefView";
const wchar_t* kWorkerW = L"WorkerW";
const UINT kSpawnWorkerWMsg = 0x052C;

struct WorkerWList {
    HWND host = nullptr;       // SHELLDLL_DefView 를 자식으로 가진 최상위 WorkerW
    HWND belowHost = nullptr;  // host 보다 z 순서 아래에 있는 최상위 WorkerW (배경화면 담당)
    HWND first = nullptr;      // 가장 위에 있는 최상위 WorkerW
    bool any = false;
};

bool HasDefView(HWND hwnd) {
    return FindWindowExW(hwnd, nullptr, kShellDefView, nullptr) != nullptr;
}

BOOL CALLBACK EnumWorkerW(HWND hwnd, LPARAM lparam) {
    auto* list = reinterpret_cast<WorkerWList*>(lparam);
    wchar_t cls[64] = {0};
    if (!GetClassNameW(hwnd, cls, 64)) return TRUE;
    if (wcscmp(cls, kWorkerW) != 0) return TRUE;
    list->any = true;
    if (!list->first) list->first = hwnd;
    if (!list->host) {
        if (HasDefView(hwnd)) list->host = hwnd;
    } else if (!list->belowHost && !HasDefView(hwnd)) {
        list->belowHost = hwnd;
    }
    return TRUE;
}

struct ProbeResult {
    dc::DesktopProbe probe;
    HWND progman = nullptr;
    HWND defView = nullptr;  // 우리가 기준으로 삼는 SHELLDLL_DefView
    WorkerWList workers;
};

ProbeResult Probe() {
    ProbeResult r;
    r.progman = FindWindowW(L"Progman", nullptr);
    if (!r.progman) {
        LogLine(L"바탕화면 탐색: Progman 을 찾지 못했습니다");
        return r;
    }
    r.probe.progmanFound = true;
    r.probe.raisedDesktop =
        (GetWindowLongPtrW(r.progman, GWL_EXSTYLE) & WS_EX_NOREDIRECTIONBITMAP) != 0;

    // 셸에 '배경화면 레이어(WorkerW) 분리'를 요청한다. 0xD/1 조합이 Win10·Win11 모두에서 통한다.
    DWORD_PTR result = 0;
    SendMessageTimeoutW(r.progman, kSpawnWorkerWMsg, 0xD, 1, SMTO_NORMAL, 1200, &result);
    SendMessageTimeoutW(r.progman, kSpawnWorkerWMsg, 0, 0, SMTO_NORMAL, 1200, &result);

    // 분리는 셸이 비동기로 하므로 잠깐 기다리며 다시 본다(최대 300ms).
    for (int i = 0; i < 6; i++) {
        WorkerWList workers;
        EnumWindows(EnumWorkerW, reinterpret_cast<LPARAM>(&workers));
        HWND defInProgman = FindWindowExW(r.progman, nullptr, kShellDefView, nullptr);

        r.workers = workers;
        r.probe.defViewInProgman = defInProgman != nullptr;
        r.probe.defViewHostWorkerW = workers.host != nullptr;
        r.probe.workerWBelowHost = workers.belowHost != nullptr;
        r.probe.anyTopWorkerW = workers.any;
        r.defView = defInProgman ? defInProgman
                                 : (workers.host ? FindWindowExW(workers.host, nullptr, kShellDefView, nullptr)
                                                 : nullptr);

        if (!r.probe.defViewInProgman && r.probe.defViewHostWorkerW) break;
        if (i == 5) break;
        Sleep(50);
    }

    LogLine(L"바탕화면 탐색: progman=%p raised=%d defViewInProgman=%d defViewHostWorkerW=%p "
            L"workerWBelow=%p anyWorkerW=%d",
            r.progman, r.probe.raisedDesktop ? 1 : 0, r.probe.defViewInProgman ? 1 : 0,
            r.workers.host, r.workers.belowHost, r.probe.anyTopWorkerW ? 1 : 0);
    return r;
}

}  // namespace

bool DesktopLayerPin(HWND hwnd) {
    if (!hwnd) return false;
    ProbeResult p = Probe();
    dc::LayerChoice choice = dc::ChooseDesktopLayer(p.probe);

    HWND owner = nullptr;      // GWLP_HWNDPARENT — 창은 최상위 그대로, 주인만 바꾼다
    HWND insertAfter = nullptr;  // z 순서 기준(이 창 바로 아래에 놓는다). nullptr = 맨 아래
    const dc::LayerAnchorKind anchorKind = dc::AnchorOf(p.probe);
    const wchar_t* why = L"";
    switch (choice.parent) {
        case dc::LayerParentKind::Progman:
            owner = p.progman;
            why = L"Progman 소유 · 맨 아래";
            break;
        case dc::LayerParentKind::DefViewWorkerW:
            owner = p.workers.host;
            why = L"DefView WorkerW 소유 · 맨 아래";
            break;
        case dc::LayerParentKind::WallpaperWorkerW:
            owner = p.workers.belowHost ? p.workers.belowHost : p.workers.first;
            // 배경 WorkerW 는 달력보다 아래에 있어야 한다 → 그 위에 있는 DefView 호스트 바로 아래에 둔다.
            if (anchorKind == dc::LayerAnchorKind::AboveWallpaperWorker) insertAfter = p.workers.host;
            why = L"배경 WorkerW 소유 · 아이콘 아래";
            break;
        default:
            break;
    }
    if (!owner) {
        LogLine(L"바탕화면 고정 실패: 붙일 레이어를 찾지 못했습니다 (%s)",
                Utf8ToWide(choice.why).c_str());
        return false;
    }

    RECT rc;
    GetWindowRect(hwnd, &rc);
    int w = rc.right - rc.left;
    int h = rc.bottom - rc.top;

    LONG_PTR style = GetWindowLongPtrW(hwnd, GWL_STYLE);
    LONG_PTR ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
    const bool wasChild = (style & WS_CHILD) != 0;

    // 레이어드 + 툴윈도우 + 활성화되지 않음 — 최상위 창 그대로.
    //   WS_CHILD 는 절대 넣지 않는다(24H2 에서 자식 layered 창이 사라지는 원인).
    LONG_PTR newStyle = (style | WS_POPUP) & ~static_cast<LONG_PTR>(WS_CHILD);
    LONG_PTR newEx = ex | WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE;
    if (!(ex & WS_EX_LAYERED)) LogLine(L"바탕화면 고정: WS_EX_LAYERED 를 더했습니다(UpdateLayeredWindow 경로)");
    SetWindowLongPtrW(hwnd, GWL_STYLE, newStyle);
    if (newEx != ex) SetWindowLongPtrW(hwnd, GWL_EXSTYLE, newEx);

    // 예전 판(v1.0.13 이하)이 자식 창으로 만들어 두었으면 먼저 떼어 낸다.
    if (wasChild || GetParent(hwnd)) {
        SetParent(hwnd, nullptr);
        if (wasChild) LogLine(L"바탕화면 고정: 예전 판의 자식 창을 떼어 냈습니다");
    }

    // 소유자만 바꾼다 — 창은 최상위로 남아 UpdateLayeredWindow 가 그대로 동작한다.
    SetWindowLongPtrW(hwnd, GWLP_HWNDPARENT, reinterpret_cast<LONG_PTR>(owner));

    g_app.pinParent = owner;
    g_app.pinInsertAfter = insertAfter;
    g_app.pinLayered = true;

    // z 순서 — 기준 창이 있으면 그 바로 아래, 없으면 맨 아래.
    SetWindowPos(hwnd, insertAfter ? insertAfter : HWND_BOTTOM, rc.left, rc.top, w, h,
                 SWP_NOACTIVATE | SWP_FRAMECHANGED | SWP_SHOWWINDOW);

    // Progman 아래로 넣었으면, 셸이 그리는 배경 WorkerW 가 달력을 덮지 않도록 맨 아래로 내린다.
    if (choice.parent == dc::LayerParentKind::Progman) {
        HWND shellWorker = FindWindowExW(p.progman, nullptr, kWorkerW, nullptr);
        if (shellWorker) {
            SetWindowPos(shellWorker, HWND_BOTTOM, 0, 0, 0, 0,
                         SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        }
    }

    if (reinterpret_cast<HWND>(GetWindowLongPtrW(hwnd, GWLP_HWNDPARENT)) != owner) {
        LogLine(L"바탕화면 고정 실패: 소유자 설정 결과가 다릅니다 (owner=%p 실제=%p)", owner,
                reinterpret_cast<HWND>(GetWindowLongPtrW(hwnd, GWLP_HWNDPARENT)));
        return false;
    }

    LogLine(L"바탕화면 고정 완료: 소유자=%p 기준=%p (%s · 최상위 창 유지)", owner, insertAfter, why);
    return true;
}

bool DesktopLayerUnpin(HWND hwnd) {
    if (!hwnd) return false;
    bool hadOwner = GetWindowLongPtrW(hwnd, GWLP_HWNDPARENT) != 0;
    if (!hadOwner) {
        g_app.pinParent = nullptr;
        g_app.pinInsertAfter = nullptr;
        g_app.pinVerified = false;
        g_app.pinCovered = false;
        return false;
    }
    RECT rc;
    GetWindowRect(hwnd, &rc);
    int w = rc.right - rc.left;
    int h = rc.bottom - rc.top;

    LONG_PTR style = GetWindowLongPtrW(hwnd, GWL_STYLE);
    LONG_PTR ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
    // 상태를 **먼저** 지운다 — window.cpp 의 WM_WINDOWPOSCHANGING 이 남은 값으로 맨 아래에 묶어 두지 않도록.
    g_app.pinParent = nullptr;
    g_app.pinInsertAfter = nullptr;
    g_app.pinLayered = false;
    g_app.pinVerified = false;
    g_app.pinCovered = false;
    SetWindowLongPtrW(hwnd, GWL_STYLE, (style & ~static_cast<LONG_PTR>(WS_CHILD)) | WS_POPUP);
    // WS_EX_LAYERED 는 떼지 않는다 — 화면을 UpdateLayeredWindow 로 그리는 창이라 없으면 아무것도 안 보인다.
    SetWindowLongPtrW(hwnd, GWL_EXSTYLE, ex & ~static_cast<LONG_PTR>(WS_EX_NOACTIVATE));
    SetWindowLongPtrW(hwnd, GWLP_HWNDPARENT, 0);   // 소유자 해제 → 다시 평범한 최상위 창
    SetWindowPos(hwnd, HWND_TOP, rc.left, rc.top, w, h,
                 SWP_NOACTIVATE | SWP_FRAMECHANGED | SWP_SHOWWINDOW);
    LogLine(L"바탕화면 고정 해제");
    return true;
}
