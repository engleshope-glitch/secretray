// 바탕화면 레이어 선택 로직 검증 — Linux 에서 실행 (Win32 없이 계산만 확인)
//   실제 HWND 탐색·SetParent 는 Windows 에서만 돌지만, "어느 부모에 붙일지"를 정하는 규칙은
//   여기서 Win10(classic) · Win11 24H2(raised) · 예외 상황까지 표로 검증한다.
#include <cstdio>
#include <string>
#include <vector>

#include "../native/src/desktop_layer.h"
#include "../native/src/web_screen.h"

using namespace dc;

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

static const char* KindName(LayerParentKind k) {
    switch (k) {
        case LayerParentKind::None: return "None";
        case LayerParentKind::Progman: return "Progman";
        case LayerParentKind::DefViewWorkerW: return "DefViewWorkerW";
        case LayerParentKind::WallpaperWorkerW: return "WallpaperWorkerW";
    }
    return "?";
}

static void Expect(const char* name, const DesktopProbe& p, LayerParentKind wantKind,
                   bool wantBelowDefView, bool wantLayered) {
    LayerChoice c = ChooseDesktopLayer(p);
    Check(c.parent == wantKind, std::string(name) + " → 부모",
          std::string("got=") + KindName(c.parent) + " want=" + KindName(wantKind));
    Check(c.insertRightBelowDefView == wantBelowDefView, std::string(name) + " → DefView 바로 아래",
          std::string("got=") + (c.insertRightBelowDefView ? "1" : "0"));
    Check(c.needsLayeredChild == wantLayered, std::string(name) + " → layered 필요",
          std::string("got=") + (c.needsLayeredChild ? "1" : "0"));
    Check(c.why && c.why[0], std::string(name) + " → 설명 있음");
}

int main() {
    // 1) Progman 이 없으면 붙이지 않는다
    {
        DesktopProbe p;
        Expect("Progman 없음", p, LayerParentKind::None, false, false);
    }

    // 2) Windows 11 24H2+ (raised desktop): DefView 가 Progman 안에 남고 Progman 이 표면 없는 창
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.raisedDesktop = true;
        p.defViewInProgman = true;
        p.defViewHostWorkerW = false;
        p.workerWBelowHost = false;
        p.anyTopWorkerW = false;
        Expect("24H2 raised (Progman 자식)", p, LayerParentKind::Progman, true, true);
    }

    // 3) Windows 10 / 11 23H2 이하 (classic): 0x052C 로 배경 WorkerW 가 생긴 경우
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.raisedDesktop = false;
        p.defViewInProgman = false;
        p.defViewHostWorkerW = true;
        p.workerWBelowHost = true;
        p.anyTopWorkerW = true;
        Expect("classic (배경 WorkerW)", p, LayerParentKind::WallpaperWorkerW, false, false);
    }

    // 4) WorkerW 가 하나뿐이라 DefView 안에서 바로 아래에 넣는 경우
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.defViewInProgman = false;
        p.defViewHostWorkerW = true;
        p.workerWBelowHost = false;
        p.anyTopWorkerW = true;
        Expect("WorkerW 하나 (DefView 바로 아래)", p, LayerParentKind::DefViewWorkerW, true, false);
    }

    // 5) DefView 를 못 찾고 WorkerW 만 있는 경우 — 그래도 그 WorkerW 를 쓴다
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.anyTopWorkerW = true;
        Expect("WorkerW 만 있음", p, LayerParentKind::WallpaperWorkerW, false, false);
    }

    // 6) 아무 WorkerW 도 없으면 실패(호출 쪽이 '항상 위'로 물러난다)
    {
        DesktopProbe p;
        p.progmanFound = true;
        Expect("WorkerW 없음", p, LayerParentKind::None, false, false);
    }

    // 7) 표면 있는 Progman 에 DefView 가 있는 예외(구형·셸 재시작 직후) — layered 는 필요 없다
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.raisedDesktop = false;
        p.defViewInProgman = true;
        p.defViewHostWorkerW = false;
        Expect("Progman + DefView (raised 아님)", p, LayerParentKind::Progman, true, false);
    }

    // 8) 24H2 인데 DefView 가 Progman 에 보이지 않는 순간 — 다른 근거로 붙인다
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.raisedDesktop = true;
        p.defViewInProgman = false;
        p.defViewHostWorkerW = true;
        p.workerWBelowHost = true;
        p.anyTopWorkerW = true;
        Expect("24H2 인데 Progman 에 DefView 없음", p, LayerParentKind::WallpaperWorkerW, false, false);
    }

    // ══════════════════════════════════════════════════════════
    // v1.0.14: 소유자 + z 순서 기준 — 창을 자식으로 넣지 않는다
    //   24H2 실기기에서 Progman 자식 + UpdateLayeredWindow 가 화면에 안 그려졌다.
    //   → 24H2(raised)는 맨 아래(Bottom), Win10·classic 은 배경 WorkerW 바로 위.
    // ══════════════════════════════════════════════════════════
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.raisedDesktop = true;
        p.defViewInProgman = true;
        Check(AnchorOf(p) == LayerAnchorKind::Bottom, "24H2 raised → HWND_BOTTOM 에 둔다");
    }
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.defViewInProgman = true;
        Check(AnchorOf(p) == LayerAnchorKind::Bottom, "Progman + DefView → HWND_BOTTOM 에 둔다");
    }
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.defViewHostWorkerW = true;
        p.workerWBelowHost = true;
        p.anyTopWorkerW = true;
        Check(AnchorOf(p) == LayerAnchorKind::AboveWallpaperWorker,
              "classic(배경 WorkerW) → 그 바로 위에 둔다(배경에 가리지 않게)");
    }
    {
        DesktopProbe p;
        p.progmanFound = true;
        p.defViewHostWorkerW = true;
        Check(AnchorOf(p) == LayerAnchorKind::Bottom, "WorkerW 하나뿐 → HWND_BOTTOM");
    }
    {
        DesktopProbe p;
        Check(AnchorOf(p) == LayerAnchorKind::None, "Progman 없음 → 기준 없음(고정 실패)");
    }

    // ──────────────────────────────────────────────────────────────────
    // v1.0.8: "웹 화면이 실제로 화면에 그려졌는가" 판단 규칙
    //   v1.0.7 실기기 로그(김진현 님 PC): 컨트롤러·페이지·자식 3개·visibility=visible·cells=42 까지
    //   모두 성공했는데, 화면 사진 검사가 '자식 36색 · 창 36색 · 여는 중 대비 0.2' 를 내며
    //   "화면이 바뀌지 않았습니다" 로 3번 모두 버렸다.
    //   자식 창은 ex=0x00200000 (WS_EX_NOREDIRECTIONBITMAP) — DirectComposition 화면이라
    //   PrintWindow 에 웹 화면이 담기지 않고 부모의 '여는 중' 화면이 찍힌 것이다.
    //   → GDI 사진 하나로 죽이지 않는다. CapturePreview(공식 API)가 가장 강한 근거다.
    // ──────────────────────────────────────────────────────────────────
    {
        WebScreenState s;   // 기본: 페이지 보임 · 자식 안 보임 · 근거 없음
        Check(DecideWebScreen(s) == WEB_ESCALATE, "자식 창이 안 보이면 → 다음 방법");

        // ① 실제 로그와 같은 상태 — DirectComposition 이라 GDI 사진이 '여는 중' 그대로
        WebScreenState real;
        real.childVisible = true;
        real.childCoversClient = true;
        real.cells = 42;
        real.childColors = 36;
        real.changedTenths = 2;     // 0.2 — 예전 규칙은 이것만 보고 버렸다
        real.printBlind = true;
        Check(WebScreenProof(real) == WEB_PROOF_SIGNAL, "DirectComposition 이어도 위젯 신호로 근거가 선다");
        Check(DecideWebScreen(real) == WEB_CONFIRMED,
              "v1.0.7 로그 상황은 이제 '확인' — 화면을 죽이지 않는다",
              std::to_string(static_cast<int>(DecideWebScreen(real))));

        // ② CapturePreview 사진이 '그려졌다'를 증명하면 가장 강한 근거
        WebScreenState cap;
        cap.childVisible = true;
        cap.childCoversClient = true;
        cap.cells = 42;
        cap.printBlind = true;
        cap.changedTenths = 0;
        cap.capture = 1;
        cap.captureWidth = 620;
        cap.captureHeight = 820;
        cap.captureColors = 118;
        cap.captureInkPermille = 123;
        Check(WebCaptureProvesContent(cap), "캡처 사진에 색·글자가 있으면 그려진 것");
        Check(WebScreenProof(cap) == WEB_PROOF_CAPTURE, "캡처가 가장 강한 근거");
        Check(DecideWebScreen(cap) == WEB_CONFIRMED, "캡처로 확인되면 → 확인");

        // 캡처가 증명해도 페이지가 숨김이면 '보류(살려 둠)' — 죽이지 않는다
        cap.pageVisible = false;
        Check(DecideWebScreen(cap) == WEB_UNSURE, "캡처는 그려졌는데 페이지가 숨김이면 → 보류");
        cap.pageVisible = true;

        // ③ 캡처가 '빈 화면'을 똑똑히 보여 주면 그때는 정말 안 그려진 것 — 버린다
        WebScreenState blank = cap;
        blank.captureColors = 1;
        blank.captureInkPermille = 0;
        Check(WebCaptureShowsBlank(blank), "한 색뿐인 캡처는 '빈 화면'");
        Check(DecideWebScreen(blank) == WEB_ESCALATE, "캡처가 비었으면(위젯 신호가 있어도) → 다음 방법");
        Check(std::wstring(WebScreenReason(blank)).find(L"빈 화면") != std::wstring::npos,
              "빈 화면 이유를 남긴다");

        // ④ 캡처를 못 받아도 위젯 신호(보임·덮음·42칸)만으로 살려 둔다
        WebScreenState sig;
        sig.childVisible = true;
        sig.childCoversClient = true;
        sig.cells = 42;
        sig.printBlind = true;
        sig.changedTenths = 0;
        Check(DecideWebScreen(sig) == WEB_CONFIRMED, "캡처를 못 받아도 위젯 신호로 → 확인");
        sig.pageVisible = false;
        Check(DecideWebScreen(sig) == WEB_UNSURE, "페이지가 숨김이면 → 보류(살려 둠)");
        sig.pageVisible = true;

        // 달력 칸이 기준(28)보다 적으면 '42칸을 그렸다'는 근거가 아니다
        sig.cells = 27;
        Check(WebScreenProof(sig) == WEB_PROOF_NONE, "칸이 27개면 신호 근거가 안 된다");
        Check(DecideWebScreen(sig) == WEB_ESCALATE, "근거가 없으면 → 다음 방법");
        sig.cells = 28;
        Check(WebScreenProof(sig) == WEB_PROOF_SIGNAL, "28칸(4주)부터 신호 근거");

        // ⑤ GDI 사진은 이 PC 에서 믿을 수 있을 때만 근거로 쓴다
        WebScreenState gdi;
        gdi.childVisible = true;
        gdi.childCoversClient = true;
        gdi.cells = 42;
        gdi.childColors = 40;
        gdi.changedTenths = 19;
        Check(WebScreenProof(gdi) == WEB_PROOF_SIGNAL, "신호가 먼저 선다(42칸·덮음)");
        gdi.cells = -1;   // 위젯 신호를 모르는 경우
        Check(WebScreenProof(gdi) == WEB_PROOF_NONE && DecideWebScreen(gdi) == WEB_ESCALATE,
              "GDI 차이 1.9 는 아직 '그대로'");
        gdi.changedTenths = 20;
        Check(WebScreenProof(gdi) == WEB_PROOF_PIXELS && DecideWebScreen(gdi) == WEB_CONFIRMED,
              "GDI 사진이 유효하면 차이 2.0 으로 확인");
        gdi.printBlind = true;   // DirectComposition — GDI 사진을 믿을 수 없다
        Check(WebScreenProof(gdi) == WEB_PROOF_NONE, "GDI 사진을 믿을 수 없으면 그 차이를 근거로 쓰지 않는다");
        Check(DecideWebScreen(gdi) == WEB_ESCALATE, "근거가 없으면 다음 방법(캡처가 이미 실패한 경우)");

        // ⑥ 캡처를 받았는데 판단이 애매하면 죽이지 않고 '보류'
        WebScreenState vague = cap;
        vague.captureColors = -1;       // 사진은 왔지만 픽셀을 세지 못했다
        vague.captureInkPermille = -1;
        Check(!WebCaptureProvesContent(vague) && !WebCaptureShowsBlank(vague), "애매한 캡처");
        vague.childVisible = true;   // 자식 창은 보이지만 위젯 칸 수를 모른다
        vague.cells = -1;
        Check(DecideWebScreen(vague) == WEB_UNSURE, "애매한 캡처면 → 보류(살려 둠)");

        // 아주 작은 사진(예: 1x1 축소)은 근거로 쓰지 않는다
        WebScreenState tiny = cap;
        tiny.captureWidth = 100;
        tiny.captureHeight = 100;
        Check(!WebCaptureProvesContent(tiny) && !WebCaptureShowsBlank(tiny), "작은 사진은 근거로 쓰지 않는다");

        // 캡처 시도가 결과 없이 끝났으면(capture=2) 근거 없음 → 다음 방법
        WebScreenState timedOut = vague;
        timedOut.capture = 2;
        Check(DecideWebScreen(timedOut) == WEB_ESCALATE, "캡처가 결과 없이 끝났으면 → 다음 방법");

        // ⑦ PrintWindow 를 믿을 수 있는지 판단하는 규칙
        Check(WebPrintWindowIsBlind(0x00200000ul, 36, 2, false),
              "WS_EX_NOREDIRECTIONBITMAP(DirectComposition) 창은 PrintWindow 로 볼 수 없다");
        Check(WebPrintWindowIsBlind(0ul, 36, 2, true),
              "자식 사진이 부모 사진과 같으면 자식 사진은 웹 화면이 아니다");
        Check(!WebPrintWindowIsBlind(0ul, 36, 200, false), "일반 창은 PrintWindow 를 근거로 쓸 수 있다");

        // 근거 이름은 실행 기록에 그대로 남는다
        Check(std::wstring(WebProofName(WEB_PROOF_CAPTURE)).find(L"CapturePreview") != std::wstring::npos,
              "캡처 근거 이름");
        Check(std::wstring(WebProofName(WEB_PROOF_SIGNAL)).find(L"자식") != std::wstring::npos,
              "신호 근거 이름");
        Check(std::wstring(WebProofName(WEB_PROOF_PIXELS)).find(L"PrintWindow") != std::wstring::npos,
              "GDI 사진 근거 이름");
    }

    // ⑧ CapturePreview 사진 통계 — 합성 그림으로 확인 (Linux 에서도 계산 검증)
    {
        const int W = 620, H = 820, S = W * 4;
        std::vector<unsigned char> blank(static_cast<size_t>(S) * H, 255);
        WebPreviewStats bs = AnalyzePreviewPixels(blank.data(), W, H, S);
        Check(bs.colors == 1, "빈 사진은 한 색뿐", std::to_string(bs.colors));
        Check(bs.inkPermille == 0, "빈 사진은 배경과 다른 픽셀이 없다", std::to_string(bs.inkPermille));
        WebScreenState blankShot;
        blankShot.capture = 1;
        blankShot.captureWidth = W;
        blankShot.captureHeight = H;
        blankShot.captureColors = bs.colors;
        blankShot.captureInkPermille = bs.inkPermille;
        Check(WebCaptureShowsBlank(blankShot), "빈 사진은 '빈 화면'으로 판정");

        // 달력처럼 격자·글자가 있는 사진 (흰 바탕 + 회색 격자 + 진한 글자 띠)
        std::vector<unsigned char> cal(static_cast<size_t>(S) * H, 255);
        auto pen = [&](int x, int y, unsigned char r, unsigned char g, unsigned char b) {
            size_t i = static_cast<size_t>(y) * S + static_cast<size_t>(x) * 4;
            cal[i + 0] = b;
            cal[i + 1] = g;
            cal[i + 2] = r;
            cal[i + 3] = 255;
        };
        for (int x = 0; x < W; x++) {
            for (int t = 0; t < 2; t++) {
                pen(x, 100 + t, 200, 200, 210);
                pen(x, 200 + t, 200, 200, 210);
            }
        }
        for (int y = 0; y < H; y++) {
            for (int t = 0; t < 2; t++) {
                pen(10 + t, y, 200, 200, 210);
                pen(300 + t, y, 200, 200, 210);
            }
        }
        for (int y = 120; y < 140; y++)
            for (int x = 30; x < 120; x++) pen(x, y, 30, 30, 40);
        for (int y = 220; y < 240; y++)
            for (int x = 30; x < 200; x++) pen(x, y, 30, 30, 40);
        // 일정 막대·오늘 강조 등 실제 달력에 있는 색 몇 가지
        const unsigned char accents[5][3] = {
            {60, 90, 200}, {200, 80, 90}, {40, 140, 110}, {90, 70, 170}, {220, 160, 50}};
        for (int a = 0; a < 5; a++) {
            int top = 300 + a * 60;
            for (int y = top; y < top + 26; y++)
                for (int x = 30; x < 60 + a * 30; x++) pen(x, y, accents[a][0], accents[a][1], accents[a][2]);
        }
        // 글자 가장자리처럼 중간 밝기 몇 단계 (실제 렌더링에는 안티에일리어싱이 있다)
        for (int g = 0; g < 4; g++) {
            int v = 120 + g * 30;
            for (int y = 600 + g * 30; y < 610 + g * 30; y++)
                for (int x = 40; x < 500; x++) pen(x, y, v, v, v);
        }
        WebPreviewStats cs = AnalyzePreviewPixels(cal.data(), W, H, S);
        Check(cs.colors >= 8, "달력 사진은 여러 색", std::to_string(cs.colors));
        Check(cs.inkPermille >= 10, "달력 사진은 글자·격자가 1% 이상", std::to_string(cs.inkPermille));
        WebScreenState calShot;
        calShot.capture = 1;
        calShot.captureWidth = W;
        calShot.captureHeight = H;
        calShot.captureColors = cs.colors;
        calShot.captureInkPermille = cs.inkPermille;
        Check(WebCaptureProvesContent(calShot), "달력 사진은 '그려졌다'를 증명");
        Check(!WebCaptureShowsBlank(calShot), "달력 사진을 '빈 화면'으로 보지 않는다");

        // 너무 작은 사진은 근거로 쓰지 않는다
        std::vector<unsigned char> tiny(16 * 16 * 4, 255);
        Check(AnalyzePreviewPixels(tiny.data(), 4, 4, 16).colors == -1, "작은 사진은 분석하지 않는다");
    }

    // 시도별 마감·인자 (v1.0.10: 5단계)
    Check(WebAttemptDeadlineMs(0) == 7000 && WebAttemptDeadlineMs(1) == 5000 &&
          WebAttemptDeadlineMs(2) == 5000 && WebAttemptDeadlineMs(3) == 5000 &&
          WebAttemptDeadlineMs(4) == 5000 && WebAttemptDeadlineMs(9) == 5000,
          "시도별 마감 시간(7초 · 5초 · 5초 · 5초 · 5초)");
    Check(WebAttemptArgs(0).empty(), "시도 1 은 추가 인자 없음");
    {
        std::wstring a1 = WebAttemptArgs(1);
        Check(a1.find(L"CalculateNativeWinOcclusion") != std::wstring::npos,
              "시도 2 는 가림 계산(occlusion)을 끈다");
        Check(a1.find(L"disable-backgrounding-occluded-windows") != std::wstring::npos,
              "시도 2 는 가려진 창 백그라운드 처리도 끈다");
        Check(a1.find(L"--disable-gpu") == std::wstring::npos, "시도 2 는 아직 GPU 를 끄지 않는다");
        // v1.0.9: 세 번째 시도가 WebView2 DComp 표시 버그(#5574)의 공식 회피책이다.
        std::wstring a2 = WebAttemptArgs(2);
        Check(a2.find(L"--disable-gpu-compositing") != std::wstring::npos,
              "시도 3 은 화면 합성을 CPU 로 바꾼다(DComp 표시 버그 회피)");
        Check(a2.find(L"CalculateNativeWinOcclusion") != std::wstring::npos,
              "시도 3 은 가림 계산 끄기를 이어 받는다");
        Check(a2.find(L"--disable-gpu ") == std::wstring::npos, "시도 3 은 아직 GPU 자체를 끄지 않는다");
        std::wstring a3 = WebAttemptArgs(3);
        Check(a3.find(L"--disable-gpu ") != std::wstring::npos &&
                  a3.find(L"--disable-gpu-compositing") != std::wstring::npos,
              "시도 4 는 소프트웨어 렌더링 전체");
        Check(std::wstring(WebAttemptName(1)).find(L"가림 계산") != std::wstring::npos,
              "시도 이름을 사람이 읽을 수 있게");
        Check(std::wstring(WebAttemptName(2)).find(L"CPU") != std::wstring::npos,
              "시도 3 이름에 CPU 합성이 드러난다");
        Check(std::wstring(WebAttemptName(3)).find(L"소프트웨어") != std::wstring::npos,
              "시도 4 이름에 소프트웨어 렌더링이 드러난다");

        // ── v1.0.10 ────────────────────────────────────────────
        // 시도 5: 도구 창(WS_EX_TOOLWINDOW)을 뺀 일반 창에서 소프트웨어 렌더링
        std::wstring a4 = WebAttemptArgs(4);
        Check(a4.find(L"--disable-gpu ") != std::wstring::npos &&
                  a4.find(L"--disable-gpu-compositing") != std::wstring::npos,
              "시도 5 는 시도 4 의 렌더러 설정을 그대로 이어 받는다");
        Check(a4.find(L"--disable-direct-composition") != std::wstring::npos,
              "시도 5 는 DirectComposition 도 끈다");
        Check(WebAttemptNeedsPlainWindow(4) && !WebAttemptNeedsPlainWindow(3) &&
                  !WebAttemptNeedsPlainWindow(0),
              "창 스타일을 바꾸는 것은 시도 5 뿐이다");
        Check(std::wstring(WebAttemptName(4)).find(L"일반 창") != std::wstring::npos,
              "시도 5 이름에 일반 창이 드러난다");
        Check(std::wstring(WebStageFolderName(4)) != std::wstring(WebStageFolderName(3)) &&
                  std::wstring(WebStageFolderName(4)) != std::wstring(WebStageFolderName(0)),
              "시도 5 는 별도 사용자 데이터 폴더(같은 폴더·다른 인자 충돌 방지)");
        Check(std::wstring(WebProofName(WEB_PROOF_FRAME)).find(L"그림") != std::wstring::npos,
              "v1.0.10 근거 이름 — '그림으로 표시'");
    }

    // ── v1.0.10: 브라우저 렌더러 판별 (인자가 브라우저까지 도달했는지) ──
    {
        Check(ClassifyGpuRenderer("") == GPU_UNKNOWN, "렌더러를 못 읽으면 모름");
        Check(ClassifyGpuRenderer("ANGLE (NVIDIA, NVIDIA GeForce GTX 1660 Direct3D11 vs_5_0 ps_5_0, D3D11)") ==
                  GPU_HARDWARE,
              "Direct3D11 하드웨어 렌더러");
        Check(ClassifyGpuRenderer("Google SwiftShader") == GPU_SOFTWARE,
              "--disable-gpu 가 닿으면 SwiftShader(소프트웨어)");
        Check(ClassifyGpuRenderer("ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device (Subzero)))") ==
                  GPU_SOFTWARE,
              "Vulkan SwiftShader 도 소프트웨어로 본다");
        Check(ClassifyGpuRenderer("Mesa/X.org llvmpipe (LLVM 15.0.6, 256 bits)") == GPU_SOFTWARE,
              "llvmpipe(소프트웨어 OpenGL)도 소프트웨어");
        Check(ClassifyGpuRenderer("Microsoft Basic Render Driver") == GPU_SOFTWARE,
              "WARP(Microsoft Basic Render)도 소프트웨어");
        Check(ClassifyGpuRenderer("Intel(R) UHD Graphics 630") == GPU_HARDWARE,
              "Intel 내장 GPU 는 하드웨어");
        Check(std::wstring(GpuRendererClassName(GPU_SOFTWARE)).find(L"인자 도달") != std::wstring::npos,
              "소프트웨어 렌더러는 '인자가 도달했다'는 뜻으로 설명한다");
        Check(std::wstring(GpuRendererClassName(GPU_HARDWARE)).find(L"하드웨어") != std::wstring::npos,
              "하드웨어 렌더러 이름");
    }

    // ── v1.0.7: 시도별 사용자 데이터 폴더 · HRESULT 해석 ─────────
    {
        // 같은 폴더에 다른 인자로 환경을 만들면 0x8007139F → 시도마다 폴더가 달라야 한다.
        std::wstring f0 = WebStageFolderName(0);
        std::wstring f1 = WebStageFolderName(1);
        std::wstring f2 = WebStageFolderName(2);
        std::wstring f3 = WebStageFolderName(3);
        Check(f0 == L"webview2", "시도 1 은 지금까지 쓰던 폴더(로그인·저장 문서 그대로)", std::string(f0.begin(), f0.end()));
        Check(f1 != f0 && f2 != f0 && f3 != f0 && f1 != f2 && f1 != f3 && f2 != f3,
              "시도마다 사용자 데이터 폴더가 다르다(같은 폴더·다른 인자 충돌 없음)");
        Check(WebStageIsMainProfile(0) && !WebStageIsMainProfile(1) && !WebStageIsMainProfile(2) &&
                  !WebStageIsMainProfile(3),
              "원래 프로필(로그인)을 쓰는 시도는 1번뿐");
        Check(WebStageFolderName(9) == f0, "범위 밖 시도는 기본 폴더");

        // v1.0.6 실기기 로그의 실패 코드를 그대로 설명할 수 있어야 한다.
        Check(std::wstring(WebHrName(0x80070057L)) == L"E_INVALIDARG", "0x80070057 이름");
        Check(std::wstring(WebHrExplain(0x80070057L)).find(L"옵션") != std::wstring::npos,
              "0x80070057 은 '환경 옵션 값' 문제로 설명");
        Check(std::wstring(WebHrName(0x8007139FL)) == L"ERROR_INVALID_STATE", "0x8007139F 이름");
        Check(std::wstring(WebHrExplain(0x8007139FL)).find(L"같은 폴더") != std::wstring::npos,
              "0x8007139F 는 '같은 폴더를 쓰는 웹 프로세스' 문제로 설명");
        Check(std::wstring(WebHrName(0x80070020L)) == L"ERROR_SHARING_VIOLATION", "0x80070020 이름");
        Check(std::wstring(WebHrExplain(0x00000000L)).empty(), "성공 코드에는 설명이 없다");

        // 기다렸다 다시 해 볼 실패 / 곧바로 다음 방법으로 넘어갈 실패
        Check(WebHrRetryable(0x8007139FL) && WebHrRetryable(0x80070020L) && WebHrRetryable(0x800700AAL),
              "폴더 잠금·상태 충돌은 잠깐 뒤 다시 시도");
        Check(!WebHrRetryable(0x80070057L), "E_INVALIDARG(옵션 문제)는 기다려도 풀리지 않는다 → 바로 다음 방법");
        Check(!WebHrRetryable(0) && !WebHrRetryable(0x80070005L), "성공·권한 오류는 재시도 대상이 아니다");
    }

    // ──────────────────────────────────────────────────────────────────
    // v1.0.9: '실제 화면' 판정 — 화면 DC 로 떠 온 사진과 위젯/스플래시 사진을 비교
    //   v1.0.8 실기기(김진현 님 PC): 캡처=됨 174색 · 48‰ 로 '확인'했는데 사용자 화면에는
    //   '여는 중' 화면이 그대로 남아 있었다. → 화면 픽셀이 답이다.
    // ──────────────────────────────────────────────────────────────────
    {
        // 서명(칸별 밝기) 만들기 — 합성 그림으로 계산을 검증한다.
        const int W = 240, H = 320, S = W * 4;
        std::vector<unsigned char> white(static_cast<size_t>(S) * H, 255);
        std::vector<unsigned char> splash, widget;
        LumaSignature(white.data(), W, H, S, &splash);
        Check(static_cast<int>(splash.size()) == kLumaCols * kLumaRows, "서명은 24x32 칸",
              std::to_string(splash.size()));
        Check(splash[0] == 255, "흰 화면 서명은 255", std::to_string(static_cast<int>(splash[0])));

        // 달력처럼 생긴 그림 — 위쪽 띠 + 격자
        std::vector<unsigned char> cal = white;
        auto pen = [&](int x, int y, unsigned char v) {
            size_t i = static_cast<size_t>(y) * S + static_cast<size_t>(x) * 4;
            cal[i] = v; cal[i + 1] = v; cal[i + 2] = v; cal[i + 3] = 255;
        };
        for (int y = 10; y < 40; y++)
            for (int x = 10; x < W - 10; x++) pen(x, y, 40);
        for (int y = 60; y < H - 10; y += 40)
            for (int x = 10; x < W - 10; x++) pen(x, y, 190);
        LumaSignature(cal.data(), W, H, S, &widget);

        double sameSelf = SignatureDiff(splash, splash);
        Check(sameSelf == 0.0, "같은 사진의 차이는 0");
        double dCal = SignatureDiff(splash, widget);
        Check(dCal > kScreenSameSplash, "흰 화면과 달력 그림은 충분히 다르다", std::to_string(dCal));
        Check(SignatureDiff(splash, std::vector<unsigned char>()) < 0, "크기가 다르면 비교하지 않는다(-1)");

        // 화면이 '여는 중' 사진과 같다 → STALE (웹 화면이 표시되지 않음)
        Check(DecideWebOnScreen(-1.0, 0.0) == WEB_SCREEN_STALE, "화면이 '여는 중' 그대로면 STALE");
        Check(DecideWebOnScreen(-1.0, 2.5) == WEB_SCREEN_STALE, "약간 흐려도 '여는 중'으로 본다");
        Check(DecideWebOnScreen(-1.0, 20.0) == WEB_SCREEN_UNKNOWN, "'여는 중'과 멀면 단정하지 않는다");
        // 화면이 위젯 사진과 같다 → VISIBLE
        Check(DecideWebOnScreen(0.0, -1.0) == WEB_SCREEN_VISIBLE, "화면이 위젯 사진과 같으면 VISIBLE");
        Check(DecideWebOnScreen(3.0, 18.0) == WEB_SCREEN_VISIBLE, "위젯 쪽이 더 가까우면 VISIBLE");
        Check(DecideWebOnScreen(18.0, 3.0) == WEB_SCREEN_STALE, "'여는 중' 쪽이 더 가까우면 STALE");
        // 위젯 쪽 기준(12)이 더 넓은 이유: '살려 두는' 쪽이 안전한 기본값이다.
        Check(DecideWebOnScreen(9.0, 11.0) == WEB_SCREEN_VISIBLE, "위젯과 가까우면 살려 둔다");
        Check(DecideWebOnScreen(11.0, 9.0) == WEB_SCREEN_UNKNOWN, "'여는 중'과의 차이가 크지 않으면 단정하지 않는다");
        Check(DecideWebOnScreen(9.5, 7.0) == WEB_SCREEN_STALE, "'여는 중' 사진과 거의 같으면 STALE");
        Check(DecideWebOnScreen(-1.0, -1.0) == WEB_SCREEN_UNKNOWN, "비교할 사진이 없으면 모름");

        // 판정 통합 — 화면이 '여는 중'이면 렌더러 사진이 완벽해도 '다음 방법'
        WebScreenState stale;
        stale.childVisible = true;
        stale.childCoversClient = true;
        stale.cells = 42;
        stale.capture = 1;
        stale.captureWidth = 620;
        stale.captureHeight = 820;
        stale.captureColors = 174;
        stale.captureInkPermille = 48;
        stale.screen = WEB_SCREEN_STALE;
        Check(WebCaptureProvesContent(stale), "렌더러 사진은 정상(174색·48‰)");
        Check(DecideWebScreen(stale) == WEB_ESCALATE,
              "v1.0.8 실기기 상황(캡처 정상·화면은 스플래시) → 다음 방법",
              std::to_string(static_cast<int>(DecideWebScreen(stale))));
        Check(std::wstring(WebScreenReason(stale)).find(L"여는 중") != std::wstring::npos,
              "실패 이유를 '여는 중 화면이 그대로'로 남긴다");

        // 화면에 웹 화면이 보이면 가장 강한 근거로 '확인'
        stale.screen = WEB_SCREEN_VISIBLE;
        Check(WebScreenProof(stale) == WEB_PROOF_SCREEN, "실제 화면 픽셀이 가장 강한 근거");
        Check(DecideWebScreen(stale) == WEB_CONFIRMED, "화면에 보이면 → 확인");
        stale.pageVisible = false;
        Check(DecideWebScreen(stale) == WEB_UNSURE, "화면에 보여도 페이지가 숨김이면 → 보류");
        stale.pageVisible = true;
        Check(std::wstring(WebProofName(WEB_PROOF_SCREEN)).find(L"화면") != std::wstring::npos,
              "화면 근거 이름");

        // 화면을 판단하지 못하면 v1.0.8 과 같은 근거로 이어 간다(정상 PC 를 망가뜨리지 않는다)
        stale.screen = WEB_SCREEN_UNKNOWN;
        Check(DecideWebScreen(stale) == WEB_CONFIRMED, "화면을 못 떠도 캡처가 정상이면 → 확인");
    }

    std::printf("%d 통과, %d 실패\n", g_pass, g_fail);
    return g_fail == 0 ? 0 : 1;
}
