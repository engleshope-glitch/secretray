// 설정(settings.ini) — **Win32 와 무관한 판단 규칙**만 모은 곳 (v1.0.33)
//
//   실기기 제보(2026-12-14, v1.0.32):
//     "윈도우 시작할 때마다 초기설정으로 돌아와(창위치 크기 투명도 이런것들)"
//
//   원인은 두 갈래였고, 둘 다 **부팅할 때만** 일어난다.
//     ① 부팅 자동 실행이 **두 번** 걸린다 — v1.0.26 부터 Run 키와 시작프로그램 바로가기를
//        함께 등록하므로 프로세스 두 개가 거의 동시에 뜬다. 진 쪽(두 번째)은 이긴 쪽 창에
//        `WM_DC_RESCUE`(='보이게 복구')를 보냈는데, 그 함수는 창 위치·크기를 기본값으로 돌리고
//        투명도 100% · 일반 창으로 바꾼 뒤 **그대로 저장**한다. → 부팅마다 사용자의 설정이
//        초기값으로 덮였다. (v1.0.33 부터는 '앞으로 보여 주기'만 한다 — window.cpp)
//     ② 부팅 직후에는 화면(가상 화면)이 아직 **최종 해상도가 아닐 수 있다.** v1.0.18 부터
//        `SettingsLoad` 가 저장된 사각형을 지금 화면 안으로 맞추고, 그 값을 그대로 쓰고 저장했다.
//        화면이 잠시 작으면 큰 창이 작은 화면에 맞춰 **줄어든 채로 저장**된다.
//
//   이 파일은 ②의 규칙(저장값을 지킬 것인가 · 지금만 맞출 것인가)과 설정 파일 상태 판정을
//   순수 함수로 두어 앱·단위 테스트가 같은 규칙을 쓰게 한다. 파일 입출력은 settings.cpp.
#pragma once

#include <cstddef>
#include <map>
#include <string>

#include "view_core.h"

namespace stc {

using vc::WinRect;

// ── 설정 파일 상태 ───────────────────────────────────────
//   '없음'과 '읽지 못함'을 구분한다. 읽지 못한 파일을 기본값으로 덮어쓰면 사용자의 설정이
//   그 자리에서 사라지므로, 덮어쓰기 전에 원본을 `settings.ini.bad` 로 보관한다(settings.cpp).
enum InitKind {
    kInitFirstRun = 0,   // 파일이 없다 — 처음 실행. 기본값으로 시작해도 된다
    kInitLoaded,         // 읽었고 창 크기 키(w)가 있다
    kInitDamaged,        // 있다는데 읽지 못했다 · 0바이트 · 잘렸다(w 키 없음)
};

inline InitKind ClassifyInit(bool existed, bool readOk, std::size_t bytes, bool hasWidthKey) {
    if (!existed) return kInitFirstRun;
    if (!readOk) return kInitDamaged;
    if (bytes == 0) return kInitDamaged;
    if (!hasWidthKey) return kInitDamaged;
    return kInitLoaded;
}

// 앞뒤 공백(스페이스 · 탭)을 떼어 낸다.
inline std::string TrimAscii(const std::string& in) {
    std::size_t b = 0;
    std::size_t e = in.size();
    while (b < e && (in[b] == ' ' || in[b] == '\t')) b++;
    while (e > b && (in[e - 1] == ' ' || in[e - 1] == '\t')) e--;
    return in.substr(b, e - b);
}

// settings.ini 본문 → 키·값 표.
//   · UTF-8 BOM · CRLF · `#`/`;` 주석 · `=` 없는 줄 · 좌우 공백을 견딘다
//   · 같은 키가 두 번 나오면 **뒤 값**이 이긴다(원자적 저장 전의 임시 파일이 섞여도 안전)
inline std::map<std::string, std::string> ParseIni(const std::string& raw) {
    std::map<std::string, std::string> out;
    std::string text = raw;
    if (text.size() >= 3 && static_cast<unsigned char>(text[0]) == 0xEF &&
        static_cast<unsigned char>(text[1]) == 0xBB && static_cast<unsigned char>(text[2]) == 0xBF) {
        text = text.substr(3);
    }
    std::size_t pos = 0;
    while (pos < text.size()) {
        std::size_t end = text.find('\n', pos);
        if (end == std::string::npos) end = text.size();
        std::string line = text.substr(pos, end - pos);
        pos = end + 1;
        while (!line.empty() && (line.back() == '\r' || line.back() == ' ' || line.back() == '\t')) {
            line.pop_back();
        }
        while (!line.empty() && (line.front() == ' ' || line.front() == '\t')) line.erase(line.begin());
        if (line.empty() || line[0] == '#' || line[0] == ';') continue;
        const std::size_t eq = line.find('=');
        if (eq == std::string::npos) continue;
        // 키와 값의 앞뒤 공백은 떼고 적는다(· `w = 620` · 사용자가 손으로 고친 파일).
        out[TrimAscii(line.substr(0, eq))] = TrimAscii(line.substr(eq + 1));
    }
    return out;
}

// ── 옛 판의 일회성 복구(v1.0.5) ────────────────────
//   v1.0.5 는 단 한 번(2026-12-03) 모든 사용자를 관찰 창·불투명으로 되돌렸다. 그 뒤에 마줄이 있는
//   설정은 **건드리지 않는다** — 매 시작마다 돌면 사용자 설정이 계속 초기화된다.
//   `migrated105`(한 번 돌렸다) · `configVersion`(그 뒤의 판)이 그 역할을 한다.
inline constexpr int kVisibleResetVersion = 105;

inline bool NeedsVisibleReset(bool migrated105, int configVersion, bool iniRead) {
    if (migrated105) return false;
    if (configVersion >= kVisibleResetVersion) return false;
    return iniRead;   // 읽은 설정이 있을 때만(빈 파일·첨사용은 그대로)
}

// ── 창 사각형 ───────────────────────────────────────────
inline bool SavedGeometryValid(int w, int h) {
    if (w <= 0 || h <= 0) return false;
    if (w > 10000 || h > 10000) return false;
    return true;
}

// 지금 화면(가상 화면) 영역을 **믿을 수 있는가** — 부팅 직후 0×0 이거나 임시 해상도일 때 거른다.
//   최소 창 크기보다도 작은 화면은 '아직 구성 중'으로 본다.
inline bool ScreenLooksUsable(const WinRect& bounds, int minW, int minH) {
    if (bounds.empty()) return false;
    const int needW = minW > 0 ? minW : 1;
    const int needH = minH > 0 ? minH : 1;
    if (bounds.w() < needW || bounds.h() < needH) return false;
    return true;
}

enum GeometryKind {
    kGeometryReset = 0,   // 저장값이 쓸 수 없다 — 기본 창(오른쪽 위)으로
    kGeometrySaved,       // 저장값 그대로 — 화면 안에 들어온다
    kGeometryFit,         // 화면에 맞춰 조정하고 **그 값을 저장한다**(해상도를 줄인 진짜 변경)
    kGeometryTemporary,   // 지금만 맞춘다 — 저장값은 지키고, 화면이 제자리를 찾으면 되돌린다
};

struct GeometryPlan {
    WinRect live;               // 창을 띄울 사각형
    WinRect keep;               // 설정 파일에 남길 사각형
    bool guarded = false;       // true = keep 을 지킨다(지금 창 사각형을 저장하면 안 된다)
    bool refitLater = false;    // 화면이 바뀌면 다시 맞춰 볼 것인가
    bool trusted = true;        // 지금 화면 영역을 믿었는가
    GeometryKind kind = kGeometrySaved;
};

inline bool SameRect(const WinRect& a, const WinRect& b) {
    return a.l == b.l && a.t == b.t && a.r == b.r && a.b == b.b;
}

// 저장된 사각형 · 지금 화면 → 창을 띄울 사각형과 **저장할** 사각형을 정한다.
//   atBoot = 부팅 자동 실행으로 켜졌는가(이때는 화면이 아직 최종이 아닐 수 있다)
inline GeometryPlan PlanGeometry(const WinRect& saved, const WinRect& bounds, int minW, int minH,
                                 bool atBoot) {
    GeometryPlan out;
    if (!SavedGeometryValid(saved.w(), saved.h())) {
        out.kind = kGeometryReset;
        out.live = WinRect{};
        out.keep = WinRect{};
        return out;
    }
    const int needW = minW > 0 ? minW : 1;
    const int needH = minH > 0 ? minH : 1;
    out.trusted = ScreenLooksUsable(bounds, needW, needH);
    if (!out.trusted) {
        // 화면을 믿을 수 없다(0×0 · 아직 구성 중) — 저장값을 그대로 쓰고 저장도 덮지 않는다.
        out.kind = kGeometrySaved;
        out.live = saved;
        if (out.live.w() < needW) out.live.r = out.live.l + needW;
        if (out.live.h() < needH) out.live.b = out.live.t + needH;
        out.keep = saved;
        out.guarded = true;
        out.refitLater = true;
        return out;
    }
    const WinRect fit = vc::FitWindowToBounds(saved, bounds, needW, needH);
    if (SameRect(fit, saved)) {
        out.kind = kGeometrySaved;
        out.live = saved;
        out.keep = saved;
        return out;
    }
    // 저장값보다 **화면이 작다** = 부팅 직후 최종 해상도가 아직 아닐 수 있다.
    //   이때 줄여서 저장하면 사용자의 크기가 영영 사라진다 → 지금만 맞추고 저장은 미룬다.
    const bool shrink = saved.w() > bounds.w() || saved.h() > bounds.h();
    if (atBoot && shrink) {
        out.kind = kGeometryTemporary;
        out.live = fit;
        out.keep = saved;
        out.guarded = true;
        out.refitLater = true;
        return out;
    }
    out.kind = kGeometryFit;
    out.live = fit;
    out.keep = fit;
    return out;
}

// SettingsSave 가 적을 창 사각형 — 가드 중이면 **저장값**을 지킨다.
inline WinRect SaveGeometry(bool guarded, const WinRect& keep, const WinRect& live) {
    if (guarded && !keep.empty()) return keep;
    return live;
}

// 화면 구성이 바뀌었을 때(WM_DISPLAYCHANGE) — 창을 어디로 옮길 것인가, 가드를 풀 것인가.
//   · 가드 중이고 저장값이 이제 화면에 들어오면 → 저장값으로 **되돌리고** 가드를 푼다
//   · 가드 중인데 아직 안 들어오면 → 지금 화면에만 맞춘다(가드 유지)
//   · 가드가 없으면 → 지금 창을 화면 안으로만 민다(기본값으로 되돌리지 않는다)
struct DisplayPlan {
    WinRect apply;
    bool clearGuard = false;
    bool usable = true;
};

inline DisplayPlan PlanDisplayChange(const WinRect& saved, const WinRect& live, const WinRect& bounds,
                                     int minW, int minH, bool guarded) {
    DisplayPlan out;
    out.apply = live;
    if (!ScreenLooksUsable(bounds, minW, minH)) {
        out.usable = false;
        return out;
    }
    if (guarded) {
        const WinRect fit = vc::FitWindowToBounds(saved, bounds, minW, minH);
        const bool fitsNow = SameRect(fit, saved);
        out.apply = fitsNow ? saved : fit;
        out.clearGuard = fitsNow;
        return out;
    }
    out.apply = vc::FitWindowToBounds(live, bounds, minW, minH);
    return out;
}

// ── 보이게 복구(WM_DC_RESCUE · 트레이 · Ctrl+Alt+R) ─────────────
//   v1.0.32 까지는 이 경로가 투명도를 100%로, 배치를 '일반 창'으로, 창을 기본
//   사각형(620x820)으로 되돌린 뒤 **그대로 저장**했다. 그래서 부팅 두 번 실행이 부른
//   '보이게 복구'가 사용자 설정을 초기값으로 만들었다(제보 2026-12-14).
//   이제는 **보이지 않게 만든 원인만** 치우하고, 사용자가 고른 투명도·배치·
//   크기는 그대로 둔다.
struct RescuePlan {
    bool showWindow = false;      // 숨겨져 있었다 → 보여 준다
    bool bringIntoView = false;   // 화면 밖으로 나갔다 → 화면 안으로 밀다(크기는 지킨다)
    WinRect apply;                // bringIntoView 일 때 적용할 사각형
    bool rememberRect = false;    // 옵겨서 옮겼으니 그 사각형을 새 저장값으로 삼는다
    bool raiseTop = false;        // 다른 창에 가려졌다 → 앞으로(배치는 그대로)
    // **항상 false** — 사용자 설정을 건드리지 않는다는 약속을 타입으로 남긴다.
    bool changeOpacity = false;
    bool changeMode = false;
};

// 화면 안에 충분히 보이는가(겹친 너비 · 높이가 이 정도는 되는가)
inline bool RectEnoughVisible(const WinRect& r, const WinRect& b, int minVisibleW, int minVisibleH) {
    if (r.empty() || b.empty()) return false;
    const int w = std::min(r.r, b.r) - std::max(r.l, b.l);
    const int h = std::min(r.b, b.b) - std::max(r.t, b.t);
    return w >= minVisibleW && h >= minVisibleH;
}

inline RescuePlan PlanRescue(const WinRect& live, const WinRect& bounds, int minW, int minH,
                             bool visible, int mode) {
    RescuePlan p;
    p.apply = live;
    p.raiseTop = (mode != vc::ModeDesktopValue());   // 바탕화면에 고정된 창은 앞으로 올리지 않는다
    if (!visible) p.showWindow = true;
    if (ScreenLooksUsable(bounds, minW, minH) && !RectEnoughVisible(live, bounds, 60, 40)) {
        p.bringIntoView = true;
        p.apply = vc::FitWindowToBounds(live, bounds, minW, minH);
        p.rememberRect = !SameRect(p.apply, live);
    }
    return p;
}

}  // namespace stc
