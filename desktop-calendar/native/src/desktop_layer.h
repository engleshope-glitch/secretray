// 바탕화면 레이어(아이콘 아래)에 창을 붙일 때 "어디에 붙이나"를 정하는 순수 로직.
// Windows API 없이 계산만 하므로 Linux 에서 단위 테스트한다(tests/test_desktop.cpp).
// 실제 HWND 탐색·SetParent 는 desktop_layer.cpp 가 맡는다.
#pragma once

namespace dc {

// 탐색한 바탕화면 구조 (Progman / WorkerW / SHELLDLL_DefView)
struct DesktopProbe {
    bool progmanFound = false;      // Progman 창을 찾았는가
    bool raisedDesktop = false;     // Progman 이 WS_EX_NOREDIRECTIONBITMAP (Win11 24H2+ 의 'raised desktop')
    bool defViewInProgman = false;  // 0x052C 를 보낸 뒤에도 SHELLDLL_DefView 가 Progman 의 직접 자식인가
    bool defViewHostWorkerW = false;  // SHELLDLL_DefView 를 자식으로 가진 최상위 WorkerW 가 있는가
    bool workerWBelowHost = false;    // 그 WorkerW 보다 아래(z 순서)에 또 다른 최상위 WorkerW 가 있는가
    bool anyTopWorkerW = false;       // 최상위 WorkerW 가 하나라도 있는가
};

enum class LayerParentKind {
    None = 0,           // 붙일 곳을 찾지 못함 → 바탕화면 고정 실패로 처리
    Progman = 1,        // Progman 의 자식으로 (SHELLDLL_DefView 바로 아래)
    DefViewWorkerW = 2, // SHELLDLL_DefView 를 가진 WorkerW 의 자식으로 (DefView 바로 아래)
    WallpaperWorkerW = 3,  // 배경화면만 그리는 WorkerW 의 자식으로 (맨 위)
};

struct LayerChoice {
    LayerParentKind parent = LayerParentKind::None;
    bool insertRightBelowDefView = false;  // (v1.0.13 이하의 자식 창 방식에서만 쓰던 값)
    bool needsLayeredChild = false;        // (v1.0.13 이하의 자식 창 방식에서만 쓰던 값)
    const char* why = "";                  // 실행 기록에 남길 짧은 설명
};

// v1.0.14 — 창을 **자식으로 넣지 않는다**. 소유자(GWLP_HWNDPARENT)만 바꾸고 z 순서만 정한다.
//   Bottom              : 바탕화면(Progman·DefView WorkerW) 아래 맨 밑에 둔다 (24H2 raised desktop).
//   AboveWallpaperWorker: 배경화면을 그리는 WorkerW **바로 위**에 둔다 (Win10·23H2 — 그 아래면 배경에 가린다).
enum class LayerAnchorKind { None = 0, Bottom = 1, AboveWallpaperWorker = 2 };

inline LayerAnchorKind AnchorOf(const DesktopProbe& p) {
    if (!p.progmanFound) return LayerAnchorKind::None;
    if (p.defViewInProgman) return LayerAnchorKind::Bottom;
    if (p.defViewHostWorkerW && p.workerWBelowHost) return LayerAnchorKind::AboveWallpaperWorker;
    if (p.defViewHostWorkerW) return LayerAnchorKind::Bottom;
    if (p.anyTopWorkerW) return LayerAnchorKind::AboveWallpaperWorker;
    return LayerAnchorKind::None;
}

// Win10 ~ Win11 23H2(classic)와 Win11 24H2+(raised)를 모두 다룬다.
//   1) 아이콘(SHELLDLL_DefView)이 Progman 안에 그대로 있으면 Progman 을 소유자로.
//   2) 0x052C 로 셸이 WorkerW 를 하나 더 만들었으면(classic) 배경 WorkerW 를 소유자로.
//   3) DefView 를 가진 WorkerW 만 있으면 그 WorkerW 를 소유자로.
//   4) WorkerW 가 하나뿐이면 그것을 쓴다.  (모두 없으면 실패)
//   ※ v1.0.13 까지는 이 결과를 SetParent(자식 창)에 썼고, 24H2 에서 달력이 사라졌다.
//     v1.0.14 부터는 소유자(GWLP_HWNDPARENT)로만 쓴다 — 창은 최상위(WS_POPUP) 그대로.
inline LayerChoice ChooseDesktopLayer(const DesktopProbe& p) {
    LayerChoice c;
    if (!p.progmanFound) {
        c.why = "Progman 없음";
        return c;
    }
    if (p.defViewInProgman) {
        c.parent = LayerParentKind::Progman;
        c.insertRightBelowDefView = true;
        // 24H2 는 Progman 자식이 layered 여야 그려진다(셸이 raised desktop 으로 바뀐 경우).
        c.needsLayeredChild = p.raisedDesktop;
        c.why = p.raisedDesktop ? "Progman/DefView 아래 (24H2 raised)" : "Progman/DefView 아래";
        return c;
    }
    if (p.defViewHostWorkerW && p.workerWBelowHost) {
        c.parent = LayerParentKind::WallpaperWorkerW;
        c.insertRightBelowDefView = false;
        c.why = "배경 WorkerW (DefView 호스트 아래)";
        return c;
    }
    if (p.defViewHostWorkerW) {
        c.parent = LayerParentKind::DefViewWorkerW;
        c.insertRightBelowDefView = true;
        c.why = "DefView 호스트 WorkerW 안, DefView 바로 아래";
        return c;
    }
    if (p.anyTopWorkerW) {
        c.parent = LayerParentKind::WallpaperWorkerW;
        c.insertRightBelowDefView = false;
        c.why = "WorkerW (DefView 를 찾지 못함)";
        return c;
    }
    c.why = "WorkerW 없음";
    return c;
}

}  // namespace dc
