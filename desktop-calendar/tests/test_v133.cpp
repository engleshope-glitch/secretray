// v1.0.33 단위 테스트 — **윈도우를 시작할 때마다 설정이 초기값으로 돌아가던 것**
//
//   김진현 님 피클 제보(2026-12-14, v1.0.32 실기기)
//     "윈도우 시작할 때마다 초기설정으로 돌아와(창위치 크기 투명도 이런것들)"
//
//   원인은 두 갈래였고 둘 다 **부팅할 때만** 일어난다.
//     ① 부팅 자동 실행이 두 번 걸린다(Run 키 + 시작프로그램 바로가기, v1.0.26 부터 함께 등록).
//        두 번째 프로세스가 이긴 쪽 창에 `WM_DC_RESCUE`(보이게 복구)를 보냈고, 그 함수가
//        투명도 100% · 일반 창 · 기본 사각형으로 되돌린 뒤 **그대로 저장**했다.
//        → 이 경로는 Win32 메시지라 여기서 돌릴 수 없다. 대신 **설정 파일 쪽**에서 확인한다:
//          부팅 뒤에도 사용자의 사각형이 살아 있는가(= 그 값을 덮어쓰지 않는가).
//     ② 부팅 직후 화면이 아직 최종 해상도가 아니면, 저장된 사각형을 화면에 맞춰 줄인 값을
//        그대로 저장해 사용자의 크기가 사라졌다.
//
//   여기서 검사하는 것 (settings_core.h — Win32 없이 도는 규칙)
//     A. 설정 파일 상태 판정 — '없음'과 '읽지 못함'(0바이트·잘림·잠김)을 구분하는가
//     B. settings.ini 해석 — BOM·CRLF·주석·공백·중복 키
//     C. 창 사각형 계획 — 저장값을 지킬 것인가, 지금만 맞출 것인가 (부팅/평시·화면 크기)
//     D. 저장할 사각형 — 가드 중에는 저장값
//     E. 모니터 구성 변경 — 저장값이 들어오면 되돌리고 가드를 푸는가
//     F. **시나리오 재현** — v1.0.32 는 부팅마다 크기가 줄어들었다 / v1.0.33 은 그대로다
//     G. 회귀 — 해상도를 진짜로 줄인 경우, 모니터를 뺀 경우, 다중 모니터 음수 좌표
//
//   g++ -std=c++17 -O2 -o test_v133 tests/test_v133.cpp native/src/json.cpp native/src/core.cpp
#include <cstdio>
#include <string>

#include "../native/src/settings_core.h"
#include "../native/src/startup_core.h"

using stc::WinRect;
using vc::WinRectOf;   // stc 는 vc::WinRect 를 그대로 쓴다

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

static std::string RectText(const WinRect& r) {
    return std::to_string(r.l) + "," + std::to_string(r.t) + " " + std::to_string(r.w()) + "x" +
           std::to_string(r.h());
}

static void EqRect(const WinRect& got, const WinRect& want, const std::string& what) {
    Check(stc::SameRect(got, want), what, "got=" + RectText(got) + " want=" + RectText(want));
}

static const char* KindName(stc::GeometryKind k) {
    switch (k) {
        case stc::kGeometryReset: return "reset";
        case stc::kGeometrySaved: return "saved";
        case stc::kGeometryFit: return "fit";
        case stc::kGeometryTemporary: return "temporary";
    }
    return "?";
}

// 화면 크기 helper — 실제 실기기에서 온 값들
static WinRect Screen(int w, int h, int l = 0, int t = 0) {
    return WinRectOf(l, t, l + w, t + h);
}

// ══════════════════════════════════════════════════════════════
// A. 설정 파일 상태 — '없음'과 '읽지 못함'은 다르다
// ══════════════════════════════════════════════════════════════
static void TestClassifyInit() {
    // 처음 실행: 파일이 없다 → 기본값으로 시작해도 된다
    Check(stc::ClassifyInit(false, false, 0, false) == stc::kInitFirstRun,
          "INIT: 파일이 없으면 첫 실행");
    Check(stc::ClassifyInit(false, true, 0, false) == stc::kInitFirstRun,
          "INIT: 파일이 없으면(읽기 결과와 무관) 첫 실행");

    // 파일이 있는데 읽지 못했다 — **덮으면 안 된다**(보관하고 나서 기본값)
    Check(stc::ClassifyInit(true, false, 0, false) == stc::kInitDamaged,
          "INIT: 있는데 읽지 못함 = 손상(잠김)");
    // 0바이트 — 쓰다 만 파일
    Check(stc::ClassifyInit(true, true, 0, false) == stc::kInitDamaged,
          "INIT: 0바이트 = 손상(쓰다 만 파일)");
    // w 키가 없다 — 잘린 파일(창 크기 키는 모든 판이 적었다)
    Check(stc::ClassifyInit(true, true, 120, false) == stc::kInitDamaged,
          "INIT: 창 크기 키가 없음 = 손상(잘림)");
    // 정상
    Check(stc::ClassifyInit(true, true, 120, true) == stc::kInitLoaded,
          "INIT: 정상 파일");
}

// ══════════════════════════════════════════════════════════════
// B. settings.ini 해석
// ══════════════════════════════════════════════════════════════
static void TestParseIni() {
    // 실기기 settings.ini 와 같은 모양(CRLF · 주석 · 빈 줄)
    const std::string text =
        "# DesktopCalendar settings\r\n"
        "; 주석입니다\r\n"
        "\r\n"
        "x=140\r\n"
        "y=60\r\n"
        "w=1580\r\n"
        "h=1011\r\n"
        "opacity=35\r\n"
        "fontFaceKey=round\r\n"
        "eventFilter=all\r\n";
    auto m = stc::ParseIni(text);
    Check(m.size() == 7, "INI: 키 7개를 읽는다", "got=" + std::to_string(m.size()));
    Check(m["x"] == "140" && m["y"] == "60", "INI: x·y");
    Check(m["w"] == "1580" && m["h"] == "1011", "INI: w·h");
    Check(m["opacity"] == "35", "INI: opacity");
    Check(m["fontFaceKey"] == "round", "INI: 문자열 값");
    Check(m.find("# DesktopCalendar settings") == m.end(), "INI: # 주석은 키가 아니다");

    // UTF-8 BOM 이 붙어 있어도 첫 키를 읽는다(v1.0.32 는 BOM 이 있으면 x 를 못 읽었다)
    const std::string bom = "\xEF\xBB\xBF" "x=10\nw=620\n";
    auto b = stc::ParseIni(bom);
    Check(b.find("x") != b.end() && b["x"] == "10", "INI: BOM 이 있어도 첫 키를 읽는다");
    Check(b.find("\xEF\xBB\xBFx") == b.end(), "INI: 키 이름에 BOM 이 섞이지 않는다");

    // 좌우 공백 — 값 앞 공백은 떼고, 값 뒤 공백도 떼어 낸다
    auto sp = stc::ParseIni("  w = 620  \n\t h\t=\t820\n");
    Check(sp["w"] == "620", "INI: 값 앞 공백 제거", "w='" + sp["w"] + "'");
    Check(sp["h"] == "820", "INI: 탭·공백 제거", "h='" + sp["h"] + "'");

    // `=` 없는 줄은 건너뛴다(잘린 줄이 있어도 나머지를 읽는다)
    auto trunc = stc::ParseIni("w=1580\nh=1011\nopaci");
    Check(trunc.size() == 2 && trunc["w"] == "1580" && trunc["h"] == "1011",
          "INI: 잘린 줄이 있어도 앞의 키는 산다");

    // 같은 키가 두 번 — 뒤 값이 이긴다(임시 파일이 섞여도 안전)
    auto dup = stc::ParseIni("w=620\nw=1580\n");
    Check(dup["w"] == "1580", "INI: 같은 키는 뒤 값이 이긴다");

    // 빈 본문
    Check(stc::ParseIni("").empty(), "INI: 빈 본문은 빈 표");
    // 마지막 줄에 개행이 없어도 읽는다
    auto noEol = stc::ParseIni("w=620\nh=820");
    Check(noEol["h"] == "820", "INI: 마지막 줄 개행 없음");
}

// ══════════════════════════════════════════════════════════════
// B-2. 옛 판 일회성 복구(v1.0.5) — 매 시작마다 돌지 않는다
// ══════════════════════════════════════════════════════════════
static void TestVisibleReset() {
    // 아지 돌지 않았고 옛 설정이다 → 한 번 돌린다
    Check(stc::NeedsVisibleReset(false, 0, true), "RESET: 옛 설정은 한 번 복구한다");
    Check(stc::NeedsVisibleReset(false, 104, true), "RESET: configVersion 104도 한 번");
    // 이미 돌았다 — 다시 돌면 매 시작마다 초기화된다
    Check(!stc::NeedsVisibleReset(true, 0, true), "RESET: migrated105 이면 다시 돌지 않는다");
    Check(!stc::NeedsVisibleReset(true, 104, true), "RESET: migrated105 이면 configVersion 와 무관");
    // 지금 판의 설정은 그대로
    Check(!stc::NeedsVisibleReset(false, 129, true), "RESET: 지금 판 configVersion 은 그대로");
    Check(!stc::NeedsVisibleReset(false, stc::kVisibleResetVersion, true),
          "RESET: 기준 버전은 돌지 않는다");
    // 읽은 것이 없으면(첫 실행·빈 파일) 돌릴 것이 없다
    Check(!stc::NeedsVisibleReset(false, 0, false), "RESET: 빈 파일이면 복구할 것이 없다");
    Check(stc::kVisibleResetVersion == 105, "RESET: 기준은 v1.0.5(105)");
}

// ══════════════════════════════════════════════════════════════
// C. 창 사각형 계획
// ══════════════════════════════════════════════════════════════
static void TestPlanGeometry() {
    const int minW = 380, minH = 520;
    const WinRect saved = WinRectOf(2099, 2, 2099 + 1580, 2 + 1011);   // 실기기 로그의 값

    // (1) 저장값이 쓸 수 없다 → 기본 자리
    {
        auto p = stc::PlanGeometry(WinRectOf(0, 0, 0, 0), Screen(1920, 1080), minW, minH, false);
        Check(p.kind == stc::kGeometryReset, "PLAN: w/h 가 0 이면 기본 자리", KindName(p.kind));
        Check(!p.guarded, "PLAN: 기본 자리일 때는 가드 없음");
        auto p2 = stc::PlanGeometry(WinRectOf(0, 0, 20000, 900), Screen(1920, 1080), minW, minH, true);
        Check(p2.kind == stc::kGeometryReset, "PLAN: 터무니없이 큰 값도 기본 자리");
    }

    // (2) 화면이 아직 0×0 — 부팅 직후 구성 중. 저장값을 그대로 쓰고 **저장은 미룬다**
    {
        auto p = stc::PlanGeometry(saved, Screen(0, 0), minW, minH, true);
        Check(p.kind == stc::kGeometrySaved, "PLAN: 화면 0×0 이면 저장값 유지", KindName(p.kind));
        Check(p.guarded, "PLAN: 화면 0×0 이면 가드");
        Check(p.refitLater, "PLAN: 화면 0×0 이면 나중에 다시 맞춘다");
        Check(!p.trusted, "PLAN: 화면 0×0 은 믿지 않는다");
        EqRect(p.live, saved, "PLAN: 화면 0×0 이면 저장 사각형 그대로 띄운다");
        EqRect(p.keep, saved, "PLAN: 화면 0×0 이면 저장 사각형을 지킨다");
    }

    // (3) 저장값이 화면 안에 들어온다 → 그대로
    {
        auto p = stc::PlanGeometry(saved, Screen(3840, 2160), minW, minH, true);
        Check(p.kind == stc::kGeometrySaved, "PLAN: 들어오면 저장값 그대로", KindName(p.kind));
        Check(!p.guarded, "PLAN: 들어오면 가드 없음");
        EqRect(p.live, saved, "PLAN: 들어오면 저장 사각형");
        EqRect(p.keep, saved, "PLAN: 들어오면 저장 사각형 유지");
    }

    // (4) **부팅** 직후 화면이 저장값보다 작다(1024×768) → 지금만 맞추고 저장값은 지킨다
    {
        auto p = stc::PlanGeometry(saved, Screen(1024, 768), minW, minH, true);
        Check(p.kind == stc::kGeometryTemporary, "PLAN: 부팅 + 화면이 작으면 임시", KindName(p.kind));
        Check(p.guarded, "PLAN: 부팅 + 화면이 작으면 가드");
        Check(p.refitLater, "PLAN: 부팅 + 화면이 작으면 다시 맞춘다");
        EqRect(p.keep, saved, "PLAN: 부팅 + 화면이 작아도 저장값은 그대로");
        Check(p.live.w() <= 1024 && p.live.h() <= 768, "PLAN: 지금 창은 화면 안에",
              RectText(p.live));
        Check(p.live.w() >= minW && p.live.h() >= minH, "PLAN: 지금 창은 최소 크기 이상",
              RectText(p.live));
    }

    // (5) 부팅이 아닌데 화면이 작다 = 사용자가 해상도를 진짜로 줄였다 → 맞춘 값을 저장한다
    {
        auto p = stc::PlanGeometry(saved, Screen(1024, 768), minW, minH, false);
        Check(p.kind == stc::kGeometryFit, "PLAN: 평시 + 화면이 작으면 맞춰서 저장", KindName(p.kind));
        Check(!p.guarded, "PLAN: 평시 변경은 저장한다");
        EqRect(p.keep, p.live, "PLAN: 평시에는 맞춘 값이 저장값");
        Check(p.live.w() <= 1024 && p.live.h() <= 768, "PLAN: 맞춘 창은 화면 안", RectText(p.live));
    }

    // (6) 창이 화면 밖으로 나갔다(모니터를 뺐다) — 크기는 그대로, 자리만 민다
    {
        const WinRect off = WinRectOf(2400, 100, 2400 + 1580, 100 + 1011);
        auto p = stc::PlanGeometry(off, Screen(1920, 1080), minW, minH, false);
        Check(p.kind == stc::kGeometryFit, "PLAN: 화면 밖 창은 안으로 민다", KindName(p.kind));
        Check(p.live.r <= 1920 && p.live.b <= 1080, "PLAN: 화면 안으로 들어온다", RectText(p.live));
        Check(p.live.w() == 1580 && p.live.h() == 1011, "PLAN: 크기는 그대로", RectText(p.live));
    }

    // (7) 다중 모니터 — 음수 좌표(왼쪽에 둔 두 번째 모니터)도 정상
    {
        const WinRect virt = WinRectOf(-1920, 0, 1920, 1080);
        const WinRect onLeft = WinRectOf(-1500, 40, -1500 + 1000, 40 + 900);
        auto p = stc::PlanGeometry(onLeft, virt, minW, minH, true);
        Check(p.kind == stc::kGeometrySaved, "PLAN: 음수 좌표도 화면 안", KindName(p.kind));
        EqRect(p.live, onLeft, "PLAN: 음수 좌표 그대로");
    }

    // (8) 화면 판정 — 최소 창 크기보다 작은 화면은 '아직 구성 중'
    Check(!stc::ScreenLooksUsable(Screen(320, 240), minW, minH), "SCREEN: 320×240 은 믿지 않는다");
    Check(!stc::ScreenLooksUsable(Screen(0, 1080), minW, minH), "SCREEN: 폭 0 은 믿지 않는다");
    Check(stc::ScreenLooksUsable(Screen(1024, 768), minW, minH), "SCREEN: 1024×768 은 쓸 수 있다");
    Check(stc::ScreenLooksUsable(Screen(1366, 768), 475, 650), "SCREEN: 1366×768 @125% 쓸 수 있다");
    Check(!stc::ScreenLooksUsable(WinRectOf(0, 0, 0, 0), minW, minH), "SCREEN: 빈 사각형은 못 믿는다");
}

// ══════════════════════════════════════════════════════════════
// D. 저장할 사각형
// ══════════════════════════════════════════════════════════════
static void TestSaveGeometry() {
    const WinRect keep = WinRectOf(2099, 2, 2099 + 1580, 2 + 1011);
    const WinRect live = WinRectOf(0, 0, 1024, 768);
    EqRect(stc::SaveGeometry(true, keep, live), keep, "SAVE: 가드 중이면 저장값을 적는다");
    EqRect(stc::SaveGeometry(false, keep, live), live, "SAVE: 가드가 없으면 지금 창을 적는다");
    EqRect(stc::SaveGeometry(true, WinRectOf(0, 0, 0, 0), live), live,
           "SAVE: 가드인데 저장값이 비었으면 지금 창");
}

// ══════════════════════════════════════════════════════════════
// E. 모니터 구성 변경
// ══════════════════════════════════════════════════════════════
static void TestPlanDisplayChange() {
    const int minW = 380, minH = 520;
    const WinRect saved = WinRectOf(209, 60, 209 + 1580, 60 + 1011);
    const WinRect liveSmall = WinRectOf(0, 0, 1024, 768);

    // (1) 화면이 아직 이상하다 → 아무 것도 하지 않는다(v1.0.32 는 기본값으로 되돌렸다)
    {
        auto d = stc::PlanDisplayChange(saved, liveSmall, Screen(0, 0), minW, minH, true);
        Check(!d.usable, "DISP: 화면 0×0 이면 건드리지 않는다");
        EqRect(d.apply, liveSmall, "DISP: 화면 0×0 이면 지금 창 그대로");
        Check(!d.clearGuard, "DISP: 화면 0×0 이면 가드 유지");
    }

    // (2) 가드 중 — 화면이 제자리를 찾아 저장값이 들어온다 → **저장값으로 되돌리고** 가드를 푼다
    {
        auto d = stc::PlanDisplayChange(saved, liveSmall, Screen(1920, 1080), minW, minH, true);
        EqRect(d.apply, saved, "DISP: 저장값이 들어오면 그 값으로 되돌린다");
        Check(d.clearGuard, "DISP: 되돌렸으면 가드를 푼다");
    }

    // (3) 가드 중 — 아직 안 들어온다(1280×720) → 지금 화면에만 맞추고 가드 유지
    {
        auto d = stc::PlanDisplayChange(saved, liveSmall, Screen(1280, 720), minW, minH, true);
        Check(!d.clearGuard, "DISP: 아직 안 들어오면 가드 유지");
        Check(d.apply.w() <= 1280 && d.apply.h() <= 720, "DISP: 지금 화면 안", RectText(d.apply));
    }

    // (4) 가드 없음 — 창이 화면 밖 → 안으로 민다(기본값으로 되돌리지 않는다)
    {
        const WinRect off = WinRectOf(2200, 10, 2200 + 1000, 10 + 900);
        auto d = stc::PlanDisplayChange(off, off, Screen(1920, 1080), minW, minH, false);
        Check(d.usable && !d.clearGuard, "DISP: 평시에는 가드를 건드리지 않는다");
        Check(d.apply.r <= 1920, "DISP: 화면 안으로 들어온다", RectText(d.apply));
        Check(d.apply.w() == 1000 && d.apply.h() == 900, "DISP: 크기는 유지", RectText(d.apply));
    }
}

// ══════════════════════════════════════════════════════════════
// F. 시나리오 재현 — 부팅 세 번을 지나도 사용자의 사각형이 살아 있는가
// ══════════════════════════════════════════════════════════════
static void TestBootScenario() {
    const int minW = 380, minH = 520;
    const WinRect saved = WinRectOf(209, 60, 209 + 1580, 60 + 1011);

    // v1.0.32 의 길 — 화면에 맞춘 값을 그대로 저장했다.
    const WinRect oldWay = vc::FitWindowToBounds(saved, Screen(1024, 768), minW, minH);
    Check(!stc::SameRect(oldWay, saved),
          "SCENARIO: v1.0.32 는 부팅 직후 화면에 맞춰 줄어든 값을 저장했다(원인 재현)");

    // v1.0.33 의 길 — 세 번의 부팅을 지나도 저장값이 그대로다.
    WinRect stored = saved;
    for (int boot = 0; boot < 3; boot++) {
        // 부팅 직후: 화면이 아직 작다
        auto p = stc::PlanGeometry(stored, Screen(1024, 768), minW, minH, true);
        stored = stc::SaveGeometry(p.guarded, p.keep, p.live);   // SettingsSave 가 적는 값
        EqRect(stored, saved, "SCENARIO: 부팅 " + std::to_string(boot + 1) +
                                  "번째에도 저장 사각형은 그대로");
    }
    // 화면이 제자리를 찾았을 때 → 창이 저장 사각형으로 돌아온다
    {
        const WinRect live = WinRectOf(0, 0, 1024, 768);
        auto d = stc::PlanDisplayChange(stored, live, Screen(1920, 1080), minW, minH, true);
        EqRect(d.apply, saved, "SCENARIO: 해상도가 제자리를 찾으면 저장 사각형으로 복귀");
        Check(d.clearGuard, "SCENARIO: 복귀하면 가드를 푼다");
    }

    // 화면을 진짜로 줄였다(부팅 아님) — 그때는 사용자가 보는 값이 저장된다
    {
        auto p = stc::PlanGeometry(saved, Screen(1280, 800), minW, minH, false);
        Check(p.kind == stc::kGeometryFit, "SCENARIO: 평시 해상도 축소는 맞춘 값을 저장",
              KindName(p.kind));
        EqRect(stc::SaveGeometry(p.guarded, p.keep, p.live), p.live,
               "SCENARIO: 평시에는 지금 창 사각형을 저장");
    }
}

// ══════════════════════════════════════════════════════════════
// G. 보이게 복구(WM_DC_RESCUE · 트레이 · Ctrl+Alt+R) — **설정을 초기화하지 않는다**
//   2026-12-14 실기기 로그: 부팅 두 번 실행이 이 함수를 불러
//     opacity=0 · 1592x1033 @2072,2 → opacity=100 · 620x820 으로 **저장**해 버렸다.
// ══════════════════════════════════════════════════════════════
static void TestRescuePlan() {
    const int minW = 380, minH = 520;
    const WinRect screen = Screen(1920, 1080);
    const WinRect live = WinRectOf(207, 2, 207 + 1592, 2 + 1033);   // 화면보다 조금 큰 창(실기기)
    const int desktop = vc::ModeDesktopValue();

    // (1) 창이 보이고 화면 안에 있다 — 아무 것도 바꾸지 않는다
    {
        const WinRect inside = WinRectOf(200, 40, 200 + 1000, 40 + 800);
        auto p = stc::PlanRescue(inside, screen, minW, minH, true, desktop);
        Check(!p.changeOpacity && !p.changeMode, "RESCUE: 투명도·배치를 바꾸지 않는다");
        Check(!p.bringIntoView && !p.showWindow, "RESCUE: 보이면 아무 것도 하지 않는다");
        EqRect(p.apply, inside, "RESCUE: 창 사각형 그대로");
    }
    // (2) 숨겨져 있었다 → 보여 주기만
    {
        auto p = stc::PlanRescue(WinRectOf(200, 40, 1200, 840), screen, minW, minH, false, 1);
        Check(p.showWindow, "RESCUE: 숨겨졌으면 보여 준다");
        Check(!p.changeOpacity, "RESCUE: 숨겨졌어도 투명도는 그대로");
        Check(p.raiseTop, "RESCUE: 일반/항상위 창은 앞으로 올린다");
        Check(!p.changeMode, "RESCUE: 배치(mode)는 그대로");
    }
    // (3) 화면 밖으로 나갔다 → 화면 안으로 민다. **크기는 지킨다**(화면보다 작을 때)
    {
        const WinRect off = WinRectOf(2600, 100, 2600 + 900, 100 + 700);
        auto p = stc::PlanRescue(off, screen, minW, minH, true, desktop);
        Check(p.bringIntoView, "RESCUE: 화면 밖이면 안으로 민다");
        Check(p.apply.r <= 1920 && p.apply.b <= 1080, "RESCUE: 화면 안", RectText(p.apply));
        Check(p.apply.w() == 900 && p.apply.h() == 700, "RESCUE: 크기는 그대로", RectText(p.apply));
        Check(p.rememberRect, "RESCUE: 옮긴 사각형을 저장한다(사용자가 요청한 이동)");
        Check(!p.changeOpacity && !p.changeMode, "RESCUE: 화면 밖 복구도 투명도·배치 그대로");
    }
    // (4) 화면보다 큰 창이 거의 다 나가 있다 — 화면 안으로 밀되 **기본값 620x820 으로 줄이지 않는다**
    {
        const WinRect huge = WinRectOf(-1570, 2, -1570 + 1592, 2 + 1033);
        auto p = stc::PlanRescue(huge, Screen(1280, 720), minW, minH, true, desktop);
        Check(p.bringIntoView, "RESCUE: 거의 다 나간 창은 안으로 민다");
        Check(p.apply.w() <= 1280 && p.apply.h() <= 720, "RESCUE: 화면 안", RectText(p.apply));
        Check(p.apply.w() > 620, "RESCUE: 기본 폭(620)으로 줄이지 않는다", RectText(p.apply));
    }
    // (4-2) 화면보다 크지만 **충분히 보이는** 창은 그대로 둔다(사용자가 일부러 크게 둔 것)
    {
        auto p = stc::PlanRescue(live, Screen(1280, 720), minW, minH, true, desktop);
        Check(!p.bringIntoView, "RESCUE: 화면에 보이는 큰 창은 건드리지 않는다");
    }
    // (5) 화면 영역이 0×0 — 판단하지 않고 그대로 둔다
    {
        auto p = stc::PlanRescue(live, Screen(0, 0), minW, minH, true, desktop);
        Check(!p.bringIntoView, "RESCUE: 화면을 모르면 옮기지 않는다");
        EqRect(p.apply, live, "RESCUE: 화면을 모르면 창 그대로");
    }
    // (6) **실제 제보 값 그대로** — 투명도 0% · 1592×1033 은 복구 뒤에도 그대로여야 한다
    {
        auto p = stc::PlanRescue(live, screen, minW, minH, true, 2);
        Check(!p.changeOpacity, "RESCUE: opacity=0 인 사용자의 투명도를 100 으로 바꾸지 않는다");
        Check(!p.changeMode, "RESCUE: mode=2(일반 창)를 다른 배치로 바꾸지 않는다");
        Check(p.apply.w() == live.w() || p.apply.w() > 620, "RESCUE: 620 폭으로 줄이지 않는다",
              RectText(p.apply));
    }
}

// ══════════════════════════════════════════════════════════════
// H. 두 번 실행 — 부팅이면 조용히, 사용자가 직접이면 창만 앞으로
// ══════════════════════════════════════════════════════════════
static void TestDuplicateLaunch() {
    Check(sc::DuplicateLaunchAction(true, true) == sc::kDuplicateQuietExit,
          "DUP: 부팅 자동 실행 + 이미 실행 중 → 조용히 종료");
    Check(sc::DuplicateLaunchAction(false, true) == sc::kDuplicateShowWindow,
          "DUP: 직접 실행 + 이미 실행 중 → 창만 앞으로");
    Check(sc::DuplicateLaunchAction(true, false) == sc::kDuplicateNothing,
          "DUP: 창을 못 찾으면 아무 것도 하지 않는다");
    Check(sc::DuplicateLaunchAction(false, false) == sc::kDuplicateNothing,
          "DUP: 창을 못 찾으면(직접 실행) 아무 것도 하지 않는다");
}

// ══════════════════════════════════════════════════════════════
// I. 자동 실행은 **한 경로만** — 부팅 두 번 실행의 뿌리
// ══════════════════════════════════════════════════════════════
static void TestStartupSinglePath() {
    Check(sc::ChooseStartupPath(false) == sc::kStartupPathRun,
          "STARTUP: Run 키를 막는 정책이 없으면 Run 하나");
    Check(sc::ChooseStartupPath(true) == sc::kStartupPathShortcut,
          "STARTUP: 정책이 Run 키를 막으면 바로가기 하나");
    Check(!sc::StartupHasDuplicate(false, false), "STARTUP: 둘 다 없으면 중복 아님");
    Check(!sc::StartupHasDuplicate(true, false), "STARTUP: Run 만 있으면 중복 아님");
    Check(!sc::StartupHasDuplicate(false, true), "STARTUP: 바로가기만 있으면 중복 아님");
    Check(sc::StartupHasDuplicate(true, true), "STARTUP: 둘 다 있으면 중복(부팅 두 번 실행)");

    // 등록 상태 — Run 하나만 있어도 '켜짐' 이고, 둘 다면 중복으로 본다
    const std::wstring exe = L"C:\\Apps\\DesktopCalendar.exe";
    const std::wstring cmd = sc::BuildStartupCommand(exe);
    auto runOnly = sc::EvaluateRegistration(true, cmd, false, false, L"", exe, false);
    Check(runOnly.state == sc::StartupOk && runOnly.runOk && !runOnly.folderOk,
          "STARTUP: Run 하나만 있어도 정상");
    Check(!sc::StartupHasDuplicate(runOnly.runOk, runOnly.folderOk), "STARTUP: Run 하나는 중복 아님");
    auto both = sc::EvaluateRegistration(true, cmd, false, true, exe, exe, false);
    Check(sc::StartupHasDuplicate(both.runOk, both.folderOk),
          "STARTUP: Run + 바로가기 → 중복으로 판정(정리 대상)");
    auto policyShortcut = sc::EvaluateRegistration(false, L"", false, true, exe, exe, true);
    Check(policyShortcut.state == sc::StartupOk && policyShortcut.folderOk,
          "STARTUP: 정책 PC 는 바로가기로 켜짐");
    Check(sc::ChooseStartupPath(policyShortcut.policyBlocked) == sc::kStartupPathShortcut,
          "STARTUP: 정책 PC 의 고른 경로는 바로가기");
}

int main() {
    TestClassifyInit();
    TestParseIni();
    TestVisibleReset();
    TestPlanGeometry();
    TestSaveGeometry();
    TestPlanDisplayChange();
    TestBootScenario();
    TestRescuePlan();
    TestDuplicateLaunch();
    TestStartupSinglePath();

    std::printf("\nv1.0.33 테스트: %d 통과 · %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
