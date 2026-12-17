// DesktopCalendar v1.0.9 — 웹 화면이 '실제로 화면에 그려졌는가' 판단하는 규칙 (Win32 비의존)
//
// v1.0.5 실기기 로그에서 드러난 문제:
//   WebView2 컨트롤러·페이지·위젯의 {t:'painted'} 까지 모두 정상이었는데,
//   Chrome_WidgetWin 자식 창이 보임=0 이고 화면에는 '여는 중' 화면만 남았다.
//   즉 "스크립트가 돌았다"와 "화면에 칠해졌다"는 다른 문제였다.
//
// v1.0.7 실기기 로그(2026-12-04 14:31:06~14:31:11 · 김진현 님 PC · WebView2 158.0.4370.45)에서
// **v1.0.6~7 의 판정 자체가 틀렸다**는 것이 드러났다:
//
//     CreateCoreWebView2EnvironmentWithOptions → 0x00000000
//     WebView2 컨트롤러 생성 완료 (시도 1)
//     웹 자식 창[로드 완료]: 모두 3개 · 보임 3개 · 클라이언트 620x820
//     위젯 그렸다 신호: visibility=visible cells=42
//     화면 사진 검사: 자식=됨 36색 · 창=됨 36색 · '여는 중' 대비 차이 0.2
//     → 화면이 '여는 중' 화면에서 바뀌지 않았습니다 → 내장 달력으로
//
//   자식 창의 ex 스타일이 ex=0x00200000 = **WS_EX_NOREDIRECTIONBITMAP** 이었다.
//   WebView2 는 화면을 DirectComposition 으로 합성해 그리므로 이 창에는 GDI 리다이렉션
//   비트맵(= PrintWindow 로 읽을 수 있는 표면)이 없다. 그래서 PrintWindow 는 웹 화면이 아니라
//   **부모가 그려 둔 '여는 중' 화면**을 돌려주고, 자식 사진과 창 사진이 같은 그림(36색·차이 0.0)이 된다.
//   v1.0.6~7 은 이 한 가지 값('여는 중' 대비 차이 >= 2.0)만으로 화면을 죽였기 때문에,
//   실제로는 정상 표시 중이던 웹 화면을 1.2초 만에 버렸다.
//
// v1.0.8 의 판단 순서 (근거가 강한 것부터):
//   ① ICoreWebView2::CapturePreview — WebView2 렌더러가 실제로 그린 그림을 받아 픽셀을 본다.
//      (DirectComposition·GDI 와 무관한 공식 API. 이것이 '그려졌다'의 가장 강한 근거)
//   ② 위젯 신호 + 자식 창: visibility=visible · 자식이 클라이언트를 덮음 · 달력 칸 >= 28
//      → 화면을 **일단 살려 둔다**(PrintWindow 로 확인되지 않는다는 이유로 죽이지 않는다)
//   ③ GDI 창 사진: PrintWindow 가 이 PC 에서 웹 화면을 담을 수 있을 때(printBlind=false)만 근거로 쓴다.
//
// v1.0.9 — v1.0.8 의 판정도 틀렸다. v1.0.8 은 CapturePreview 사진에 내용이 있으면 '확인'으로
//   확정했는데, 그것은 "렌더러가 그림을 그렸다"는 뜻일 뿐 "그 그림이 모니터에 나왔다"는 뜻이 아니다.
//   v1.0.8 실기기 로그(2026-12-04 15:06:14, 김진현 님 PC)는 `캡처=됨 174색 · 48‰` 로 '확인'했지만
//   사용자 화면에는 '여는 중' 화면이 그대로 남아 있었다(같은 PC 사진).
//   → v1.0.9 는 **화면 DC 에서 떠 온 실제 화면 픽셀**을 본다. 화면 DC 는 DWM 이 합성한 결과라
//     DirectComposition 으로 그린 웹 화면도 담긴다(PrintWindow 와 다르다).
//     화면이 '여는 중' 사진과 같으면 → 웹 화면이 표시되지 않은 것이 확실하다(다음 시도).
//     화면이 CapturePreview 위젯 사진과 같으면 → 실제로 보이는 것이 확인된 것이다(가장 강한 근거).
//
// 이 파일은 Win32 없이 계산만 하므로 Linux 테스트(tests/test_desktop.cpp)에서 그대로 검증한다.
#pragma once

#include <string>
#include <vector>

namespace dc {

enum WebVerdict {
    WEB_ESCALATE = 0,   // 지금 방법으로는 화면이 안 뜬다 → 다음 방법(또는 내장 달력)
    WEB_CONFIRMED = 1,  // 화면에 그려진 것을 확인했다
    WEB_UNSURE = 2,     // 캡처가 애매하고 다른 근거만으로 판단할 수 없다 → 살려 두고 다시 본다
};

// 무엇으로 '그려졌다'를 확인했는가 (실행 기록·안내문에 그대로 쓴다)
enum WebProof {
    WEB_PROOF_NONE = 0,     // 근거 없음
    WEB_PROOF_CAPTURE = 1,  // WebView2 CapturePreview 사진(픽셀)
    WEB_PROOF_SIGNAL = 2,   // 위젯 신호 + 자식 창(보임·덮음·달력 칸)
    WEB_PROOF_PIXELS = 3,   // GDI 창 사진(PrintWindow 가 이 PC 에서 유효할 때만)
    WEB_PROOF_SCREEN = 4,   // v1.0.9: 실제 화면 픽셀(화면 DC) — 사용자가 보는 그 화면
    WEB_PROOF_FRAME = 5,    // v1.0.10: '그림으로 표시' — 받은 그림과 실제 화면이 같다
};

// v1.0.9: 화면에 지금 무엇이 보이는가
enum WebOnScreen {
    WEB_SCREEN_UNKNOWN = 0,  // 판단할 수 없다(창이 가려졌거나 화면을 못 떴다)
    WEB_SCREEN_VISIBLE = 1,  // 화면에 웹 화면이 보인다
    WEB_SCREEN_STALE = 2,    // 화면이 '여는 중' 화면 그대로다 — 웹 화면이 안 나왔다
};

struct WebScreenState {
    bool pageVisible = true;      // document.visibilityState == 'visible'
    bool childVisible = false;    // 보이는 WebView2 자식 창이 있는가
    bool childCoversClient = false;  // 그 자식 창이 클라이언트의 90% 이상을 덮는가
    int cells = -1;               // 위젯이 그린 달력 칸 수 (-1 = 아직 모름)
    int childColors = -1;         // GDI 자식 창 사진의 색 가짓수 (-1 = 못 떰)
    int changedTenths = -1;       // GDI 창 사진의 '여는 중' 대비 밝기 차이 ×10 (-1 = 못 떰)
    bool printBlind = false;      // 이 PC 의 PrintWindow 는 웹 화면을 담지 못한다(DirectComposition)
    int capture = 0;              // 0 = 시도 안 함/못 함 · 1 = 사진을 받아 픽셀까지 봤다 · 2 = 시도했지만 결과 없음
    int captureColors = -1;       // 캡처 사진의 색 가짓수 (-1 = 모름)
    int captureWidth = 0;         // 캡처 사진 크기(픽셀)
    int captureHeight = 0;
    int captureInkPermille = -1;  // 배경색과 다른 픽셀 비율(0~1000, -1 = 모름)
    // v1.0.9: 화면 DC 로 떠 온 실제 화면과의 비교 결과
    int screen = 0;               // dc::WebOnScreen (0 모름 · 1 보인다 · 2 '여는 중' 그대로)
    int screenDiffWidget = -1;    // 실제 화면 ↔ 위젯 사진 차이 ×10 (-1 = 못 쟀다)
    int screenDiffSplash = -1;    // 실제 화면 ↔ '여는 중' 사진 차이 ×10 (-1 = 못 쟀다)
};

const int kWebChangedMinTenths = 20;        // GDI 사진: 2.0 이상 바뀌어야 '화면이 바뀌었다'
const int kWebBlankColors = 2;              // 이만큼의 색뿐이면 '아무것도 안 그려짐'
const int kWebGridCellsMin = 28;            // 달력 격자 최소 칸(4주×7). 실기기 위젯은 42칸을 그린다
const int kWebCaptureMinColors = 8;         // 캡처 사진이 이만큼 다양한 색이면 '무언가 그려졌다'
const int kWebCaptureInkMinPermille = 10;   // 배경과 다른 픽셀이 1% 이상이면 '글자·격자가 있다'
const int kWebCaptureMinSide = 200;         // 캡처 사진이 이보다 작으면 판단 근거로 쓰지 않는다

// 캡처 사진이 '무언가 그려졌다'를 증명하는가
inline bool WebCaptureProvesContent(const WebScreenState& s) {
    if (s.capture != 1) return false;
    if (s.captureWidth < kWebCaptureMinSide || s.captureHeight < kWebCaptureMinSide) return false;
    if (s.captureColors >= 0 && s.captureColors < kWebCaptureMinColors) return false;
    if (s.captureInkPermille >= 0 && s.captureInkPermille < kWebCaptureInkMinPermille) return false;
    return s.captureColors >= 0 || s.captureInkPermille >= 0;
}

// 캡처 사진이 '빈 화면'을 똑똑히 보여 주는가 (이때는 정말 안 그려진 것이다)
inline bool WebCaptureShowsBlank(const WebScreenState& s) {
    if (s.capture != 1) return false;
    if (s.captureWidth <= 0 || s.captureHeight <= 0) return false;
    if (s.captureColors >= 0 && s.captureColors <= kWebBlankColors) return true;
    return s.captureInkPermille >= 0 && s.captureInkPermille < kWebCaptureInkMinPermille;
}

inline WebProof WebScreenProof(const WebScreenState& s) {
    if (s.screen == WEB_SCREEN_VISIBLE) return WEB_PROOF_SCREEN;   // 사용자가 실제로 보는 화면
    if (WebCaptureProvesContent(s)) return WEB_PROOF_CAPTURE;
    if (s.childVisible && s.childCoversClient && s.cells >= kWebGridCellsMin) return WEB_PROOF_SIGNAL;
    if (!s.printBlind && s.childColors > kWebBlankColors && s.changedTenths >= kWebChangedMinTenths) {
        return WEB_PROOF_PIXELS;
    }
    return WEB_PROOF_NONE;
}

inline WebVerdict DecideWebScreen(const WebScreenState& s) {
    // ⓪ v1.0.9: 실제 화면 픽셀이 가장 강한 근거다 — 사용자가 보는 그 화면.
    //    화면이 '여는 중' 화면 그대로면, 렌더러가 무엇을 그렸든 지금 화면에는 웹 화면이 없다.
    if (s.screen == WEB_SCREEN_STALE) return WEB_ESCALATE;
    if (s.screen == WEB_SCREEN_VISIBLE) return s.pageVisible ? WEB_CONFIRMED : WEB_UNSURE;
    // ① WebView2 가 그린 사진 — 그 다음으로 강한 근거. 이 그림에 글자·격자가 있으면 화면은 그려진 것이다.
    if (WebCaptureProvesContent(s)) return s.pageVisible ? WEB_CONFIRMED : WEB_UNSURE;
    // ② 캡처가 '빈 화면'을 직접 보여 줬다 → 이때만 화면을 버린다.
    if (WebCaptureShowsBlank(s)) return WEB_ESCALATE;
    if (!s.childVisible) return WEB_ESCALATE;
    // ③ 위젯이 42칸을 그렸고 페이지도 보이며 자식 창이 화면을 덮는다 → 일단 살려 둔다.
    WebProof proof = WebScreenProof(s);
    if (proof == WEB_PROOF_SIGNAL) return s.pageVisible ? WEB_CONFIRMED : WEB_UNSURE;
    if (!s.pageVisible) return WEB_ESCALATE;
    if (proof == WEB_PROOF_PIXELS) return WEB_CONFIRMED;
    // ④ 캡처를 받았는데 판단이 애매하다 → 살려 두고 잠시 뒤 다시 본다(죽이지 않는다).
    if (s.capture == 1) return WEB_UNSURE;
    return WEB_ESCALATE;
}

inline const wchar_t* WebScreenReason(const WebScreenState& s) {
    if (s.screen == WEB_SCREEN_STALE) return L"화면에 '여는 중' 화면이 그대로 보입니다(웹 화면이 표시되지 않음)";
    if (WebCaptureShowsBlank(s)) return L"웹 화면 사진(CapturePreview)이 빈 화면입니다";
    if (!s.childVisible) return L"웹 화면 자식 창이 보이지 않습니다";
    if (!s.pageVisible) return L"위젯이 스스로 '보이지 않음' 상태라고 알렸습니다(가림 계산)";
    return L"웹 화면이 그려졌는지 확인하지 못했습니다";
}

inline const wchar_t* WebProofName(WebProof p) {
    switch (p) {
        case WEB_PROOF_SCREEN: return L"실제 화면 픽셀";
        case WEB_PROOF_FRAME: return L"그림으로 표시(받은 그림과 화면이 같음)";
        case WEB_PROOF_CAPTURE: return L"웹 화면 사진(CapturePreview)";
        case WEB_PROOF_SIGNAL: return L"위젯 신호·자식 창";
        case WEB_PROOF_PIXELS: return L"창 사진(PrintWindow)";
        case WEB_PROOF_NONE:
        default: return L"근거 없음";
    }
}

// 이 PC 에서 GDI 사진(PrintWindow)을 판정 근거로 쓸 수 있는가.
//   웹 화면 자식 창이 WS_EX_NOREDIRECTIONBITMAP(0x00200000) 이면 DirectComposition 으로 그리는 창이라
//   PrintWindow 에 웹 화면이 담기지 않는다. 그때는 '여는 중' 대비 차이를 근거로 쓰면 안 된다.
const unsigned long kWebExNoRedirectionBitmap = 0x00200000ul;

inline bool WebPrintWindowIsBlind(unsigned long childExStyle, int childColors, int changedTenths,
                                  bool childShotEqualsHost) {
    if ((childExStyle & kWebExNoRedirectionBitmap) != 0) return true;
    // 자식 사진과 부모 사진이 사실상 같은 그림이면, 자식 사진은 웹 화면이 아니다.
    if (childShotEqualsHost && childColors > 0 && changedTenths >= 0) return true;
    return false;
}

// ── CapturePreview 사진(BGRA) 통계 ─────────────────────────────
//   사진을 보고 '무언가 그려졌는가'를 판단하려면 두 가지가 필요하다.
//     · 색 가짓수(colors) — 배경 한 색뿐이면 아무것도 안 그려졌다.
//     · 배경과 다른 픽셀 비율(inkPermille) — 글자·격자가 있으면 배경색과 다른 픽셀이 생긴다.
//   Win32 없이 계산만 하므로 Linux 단위 테스트에서 합성 그림으로 검증한다.
struct WebPreviewStats {
    int colors = -1;
    int inkPermille = -1;
};

inline WebPreviewStats AnalyzePreviewPixels(const unsigned char* bgra, int width, int height, int stride) {
    WebPreviewStats out;
    if (!bgra || width < 8 || height < 8 || stride < width * 4) return out;
    std::vector<unsigned> seen(32768, 0);   // 5비트×3
    for (int y = 0; y < height; y += 2) {
        const unsigned char* row = bgra + static_cast<size_t>(y) * stride;
        for (int x = 0; x < width; x += 2) {
            const unsigned char* p = row + x * 4;
            unsigned key = ((static_cast<unsigned>(p[2]) >> 3) << 10) |
                           ((static_cast<unsigned>(p[1]) >> 3) << 5) | (static_cast<unsigned>(p[0]) >> 3);
            seen[key]++;
        }
    }
    int colors = 0;
    unsigned modalKey = 0, modalCount = 0;
    for (unsigned k = 0; k < seen.size(); k++) {
        if (!seen[k]) continue;
        colors++;
        if (seen[k] > modalCount) {
            modalCount = seen[k];
            modalKey = k;
        }
    }
    int bgB = static_cast<int>(modalKey & 31u) * 255 / 31;
    int bgG = static_cast<int>((modalKey >> 5) & 31u) * 255 / 31;
    int bgR = static_cast<int>((modalKey >> 10) & 31u) * 255 / 31;
    long long ink = 0, total = 0;
    for (int y = 0; y < height; y += 2) {
        const unsigned char* row = bgra + static_cast<size_t>(y) * stride;
        for (int x = 0; x < width; x += 2) {
            const unsigned char* p = row + x * 4;
            int d = (p[2] > bgR ? p[2] - bgR : bgR - p[2]) +
                    (p[1] > bgG ? p[1] - bgG : bgG - p[1]) + (p[0] > bgB ? p[0] - bgB : bgB - p[0]);
            if (d > 24) ink++;
            total++;
        }
    }
    out.colors = colors;
    out.inkPermille = total ? static_cast<int>(ink * 1000 / total) : -1;
    return out;
}

// ── v1.0.9: 화면 서명(칸별 밝기) — 실제 화면 · 위젯 사진 · '여는 중' 사진을 같은 잣대로 비교 ──
//   화면 DC 에서 떠 온 사진이나 CapturePreview 사진이나 '클라이언트 전체'를 찍는다.
//   크기가 달라도(DPI 배율) 칸 수가 같으면 같은 잣대로 비교할 수 있다.
const int kLumaCols = 24;
const int kLumaRows = 32;

inline void LumaSignature(const unsigned char* bgra, int width, int height, int stride,
                          std::vector<unsigned char>* out) {
    if (!out) return;
    out->clear();
    if (!bgra || width <= 8 || height <= 8 || stride < width * 4) return;
    out->assign(static_cast<size_t>(kLumaCols) * kLumaRows, 0);
    for (int cy = 0; cy < kLumaRows; cy++) {
        for (int cx = 0; cx < kLumaCols; cx++) {
            int x0 = cx * width / kLumaCols;
            int x1 = (cx + 1) * width / kLumaCols;
            int y0 = cy * height / kLumaRows;
            int y1 = (cy + 1) * height / kLumaRows;
            if (x1 <= x0) x1 = x0 + 1;
            if (y1 <= y0) y1 = y0 + 1;
            long long sum = 0;
            int n = 0;
            for (int y = y0; y < y1; y += 2) {
                const unsigned char* row = bgra + static_cast<size_t>(y) * stride;
                for (int x = x0; x < x1; x += 2) {
                    const unsigned char* p = row + x * 4;
                    sum += (p[2] * 29 + p[1] * 150 + p[0] * 77) >> 8;
                    n++;
                }
            }
            (*out)[static_cast<size_t>(cy) * kLumaCols + cx] =
                n ? static_cast<unsigned char>(sum / n) : 0;
        }
    }
}

// 두 서명의 칸별 밝기 차이(0~255 평균). 크기가 다르면 -1.
inline double SignatureDiff(const std::vector<unsigned char>& a, const std::vector<unsigned char>& b) {
    if (a.empty() || a.size() != b.size()) return -1.0;
    long long sum = 0;
    for (size_t i = 0; i < a.size(); i++) {
        int d = static_cast<int>(a[i]) - static_cast<int>(b[i]);
        sum += d < 0 ? -d : d;
    }
    return static_cast<double>(sum) / static_cast<double>(a.size());
}

// 화면 판정 기준 (칸별 밝기 차이 평균, 0~255)
const double kScreenSameWidget = 12.0;  // 화면이 위젯 사진과 이 안쪽이면 '같은 그림'
const double kScreenSameSplash = 8.0;   // 화면이 '여는 중' 사진과 이 안쪽이면 '여는 중 그대로'
const double kScreenMargin = 4.0;       // 둘 다 있을 때 '더 가까운 쪽'을 고르는 여유

// 실제 화면이 무엇을 보여 주는가.
//   확신할 수 없으면 WEB_SCREEN_UNKNOWN — 그때는 v1.0.8 처럼 CapturePreview·위젯 신호로 판단한다.
inline WebOnScreen DecideWebOnScreen(double diffWidget, double diffSplash) {
    const bool haveWidget = diffWidget >= 0.0;
    const bool haveSplash = diffSplash >= 0.0;
    if (!haveWidget && !haveSplash) return WEB_SCREEN_UNKNOWN;
    // 둘 다 있으면 "더 가까운 쪽"이 답이다. 차이가 충분할 때만 확정한다.
    if (haveWidget && haveSplash) {
        if (diffWidget + kScreenMargin < diffSplash) return WEB_SCREEN_VISIBLE;
        if (diffSplash + kScreenMargin < diffWidget) return WEB_SCREEN_STALE;
        // 차이가 크지 않아도 한쪽이 '거의 같음' 수준이면 그쪽으로 본다.
        //   (위젯 쪽 기준이 더 넓은 이유: '웹 화면을 살려 두는' 쪽이 안전한 기본값이기 때문)
        if (diffWidget <= kScreenSameWidget && diffWidget < diffSplash) return WEB_SCREEN_VISIBLE;
        if (diffSplash <= kScreenSameSplash && diffSplash < diffWidget) return WEB_SCREEN_STALE;
        return WEB_SCREEN_UNKNOWN;
    }
    // 한쪽만 있을 때는 그 사진과 '거의 같다'고 볼 수 있을 만큼 가까워야 한다.
    if (haveWidget && diffWidget <= kScreenSameWidget) return WEB_SCREEN_VISIBLE;
    if (haveSplash && diffSplash <= kScreenSameSplash) return WEB_SCREEN_STALE;
    return WEB_SCREEN_UNKNOWN;
}

// 시도별 마감 시간(ms) — 이 시간까지 확인되지 않으면 다음 방법으로 넘어간다.
inline int WebAttemptDeadlineMs(int attempt) {
    static const int kMs[5] = {7000, 5000, 5000, 5000, 5000};
    if (attempt < 0 || attempt > 4) return 5000;
    return kMs[attempt];
}

// 시도별 Chromium 인자.
//   0: 그대로 (대부분의 PC)
//   1: 가림 계산 끊 — Chromium 이 창을 '가려졌다'고 판단하면 페이지를 그리지 않는다
//   2: + 화면 합성을 CPU 로 — v1.0.9 의 핵심.
//      WebView2 의 DirectComposition 표시 버그(MicrosoftEdge/WebView2Feedback #5574:
//      "렌더러는 새 그림을 그렸는데 OS 가 호스트 창에 제시하지 않는다")의 공식 회피책이
//      --disable-gpu-compositing 이다. v1.0.7 이 이 인자를 넣었지만 GDI 사진만 보는
//      판정이 이를 쓰지도 않고 버렸다.
//   3: + 소프트웨어 렌더링 전체 (GPU·드라이버 문제가 의심될 때)
//   4: + 두꺼운 테두리·도구 창(WS_EX_TOOLWINDOW)을 뺀 일반 창에서 (v1.0.10)
//      WS_EX_TOOLWINDOW 창은 작업 표시줄에 나오지 않는 대신, 일부 PC 에서
//      DirectComposition 자식 창의 표시 경로가 다르게 잡힌다는 보고가 있다 — 확인용 단계다.
inline std::wstring WebAttemptArgs(int attempt) {
    std::wstring args;
    if (attempt >= 1) {
        args += L"--disable-features=CalculateNativeWinOcclusion,WebContentsOcclusion ";
        args += L"--disable-backgrounding-occluded-windows ";
        args += L"--disable-renderer-backgrounding";
    }
    if (attempt >= 2) {
        if (!args.empty()) args += L" ";
        args += L"--disable-gpu-compositing";
    }
    if (attempt >= 3) {
        if (!args.empty()) args += L" ";
        // --disable-direct-composition 은 Chromium 이 실제로 읽는 스위치다(없는 인자를 넣으면
        //   로그에서 '적용됨'을 확인할 방법이 없으므로, 아는 스위치만 넣는다).
        args += L"--disable-gpu --disable-direct-composition ";
        args += L"--disable-gpu-rasterization --disable-accelerated-2d-canvas --use-angle=swiftshader";
    }
    return args;
}

// v1.0.10: 이 시도가 창 스타일까지 바꾸어야 하는가(일반 창으로 다시 만들기)
inline bool WebAttemptNeedsPlainWindow(int attempt) { return attempt >= 4; }

inline const wchar_t* WebAttemptName(int attempt) {
    if (attempt == 1) return L"가림 계산을 끄고";
    if (attempt == 2) return L"화면 합성을 CPU로 바꾸고";
    if (attempt == 3) return L"소프트웨어 렌더링으로";
    if (attempt == 4) return L"일반 창(도구 창 아님)에서 소프트웨어 렌더링으로";
    return L"기본 설정으로";
}

// ══════════════════════════════════════════════════════════════════
// v1.0.7 — 환경 생성 실패의 원인을 정확히 남기고, 폴더·인자 충돌을 없앤다
//
//   v1.0.6 실기기 로그(2026-12-04 14:01:54~14:02:03, 김진현 님 PC · WebView2 158.0.4370.45):
//     시도 1(인자 없음)·2(가림 계산 끔)·3(소프트웨어)을 합쳐 **9번 모두**
//     CreateCoreWebView2EnvironmentWithOptions → 0x80070057 (E_INVALIDARG)
//   같은 PC 의 v1.0.5 는 같은 사용자 데이터 폴더로 0x00000000 으로 성공했다.
//   두 버전의 차이는 하나뿐 — v1.0.6 이 직접 만든 ICoreWebView2EnvironmentOptions 를 넘긴 것.
//   (그 객체는 TargetCompatibleBrowserVersion 을 nullptr 로 돌려주었는데, 공식 구현은 항상
//    SDK 버전 문자열을 넣는다. 런타임은 이 값을 버전으로 파싱하므로 비어 있으면 E_INVALIDARG.)
//
//   → v1.0.7 은 그 객체를 **없앤다**: 옵션은 nullptr 로 넘기고(v1.0.5 와 같은 방식),
//     추가 인자는 WebView2 가 공식으로 읽는 환경 변수로 넘긴다.
//   → 그리고 같은 사용자 데이터 폴더에 **다른 인자**로 환경을 다시 만들면
//     WebView2 가 ERROR_INVALID_STATE(0x8007139F) 로 거절하므로, 시도마다 폴더를 나눈다.
//     (시도 1 = 기존 폴더 → 로그인·저장 문서 그대로 / 시도 2·3 = 별도 폴더 + 원래 프로필 이어받기)

// 시도별 사용자 데이터 폴더 이름. 시도 1 은 지금까지 쓰던 폴더 그대로다.
inline const wchar_t* WebStageFolderName(int attempt) {
    if (attempt == 1) return L"webview2-s2";
    if (attempt == 2) return L"webview2-s3";
    if (attempt == 3) return L"webview2-s4";
    if (attempt == 4) return L"webview2-s5";
    return L"webview2";
}

// 로그인·저장 문서(localStorage)가 들어 있는 원래 프로필을 쓰는 시도인가
inline bool WebStageIsMainProfile(int attempt) { return attempt <= 0; }

// HRESULT 이름 (로그·안내문에 함께 남긴다)
inline const wchar_t* WebHrName(long hr) {
    switch (static_cast<unsigned long>(hr)) {
        case 0x80070057ul: return L"E_INVALIDARG";
        case 0x8007139Ful: return L"ERROR_INVALID_STATE";
        case 0x80070020ul: return L"ERROR_SHARING_VIOLATION";
        case 0x80070005ul: return L"E_ACCESSDENIED";
        case 0x80070002ul: return L"ERROR_FILE_NOT_FOUND";
        case 0x80070490ul: return L"ERROR_NOT_FOUND";
        case 0x800700AAul: return L"ERROR_BUSY";
        case 0x80004005ul: return L"E_FAIL";
        default: return L"";
    }
}

// 사람이 읽는 설명 — 풍선 도움말과 실행 기록에 그대로 쓴다.
inline const wchar_t* WebHrExplain(long hr) {
    switch (static_cast<unsigned long>(hr)) {
        case 0x80070057ul:
            return L"환경 옵션 값이 잘못되었습니다(인자 형식·옵션)";
        case 0x8007139Ful:
            return L"같은 폴더를 다른 설정으로 쓰는 웹 프로세스가 남아 있습니다";
        case 0x80070020ul:
            return L"폴더를 다른 프로그램이 쓰고 있습니다";
        case 0x80070005ul:
            return L"폴더에 쓸 권한이 없습니다";
        case 0x80070002ul:
            return L"WebView2 런타임이나 폴더를 찾지 못했습니다";
        case 0x80070490ul:
            return L"WebView2 런타임을 찾지 못했습니다";
        case 0x800700AAul:
            return L"다른 프로그램이 쓰는 중입니다";
        case 0x80004005ul:
            return L"알 수 없는 오류";
        default:
            return L"";
    }
}

// 잠깐 기다렸다 같은 폴더로 다시 해 볼 만한 실패인가?
//   (남아 있는 msedgewebview2.exe 가 폴더를 놓으면 풀린다 — 그 밖의 실패는 곧바로 다음 방법)
inline bool WebHrRetryable(long hr) {
    unsigned long v = static_cast<unsigned long>(hr);
    return v == 0x8007139Ful || v == 0x80070020ul || v == 0x800700AAul;
}

// ══════════════════════════════════════════════════════════════════
// v1.0.10 — 브라우저가 어떤 렌더러로 그리는가 (인자가 브라우저까지 도달했는지 보는 근거)
//
//   v1.0.9 는 CDP `SystemInfo.getInfo` 로 브라우저 명령줄을 읽으려 했지만
//   0x80070057(E_INVALIDARG) 로 실패했다 — SystemInfo 는 **브라우저 대상**에서만 되는 도메인이고,
//   WebView2 의 CallDevToolsProtocolMethod 는 페이지 대상에만 보낸다.
//   → v1.0.10 은 페이지에 직접 물어본다: WebGL 렌더러 문자열(UNMASKED_RENDERER_WEBGL).
//     --disable-gpu 가 실제로 도달했다면 이 값이 SwiftShader(소프트웨어)로 바뀔다.
enum GpuRendererClass {
    GPU_UNKNOWN = 0,   // 못 물어봤다(WebGL 없음·페이지 오류)
    GPU_HARDWARE = 1,  // GPU 로 그린다 → 인자가 도달하지 않았거나 필요 없다
    GPU_SOFTWARE = 2,  // 소프트웨어 렌더러(SwiftShader·WARP·Basic Render) → 인자가 도달했다
};

inline GpuRendererClass ClassifyGpuRenderer(const std::string& renderer) {
    std::string s;
    s.reserve(renderer.size());
    for (char c : renderer) s.push_back(static_cast<char>(c >= 'A' && c <= 'Z' ? c - 'A' + 'a' : c));
    if (s.empty()) return GPU_UNKNOWN;
    static const char* kSoftware[] = {"swiftshader", "software", "llvmpipe", "warp",
                                      "basic render", "microsoft basic"};
    for (const char* k : kSoftware) {
        if (s.find(k) != std::string::npos) return GPU_SOFTWARE;
    }
    static const char* kHardware[] = {"angle", "direct3d", "d3d", "opengl", "vulkan", "metal",
                                      "nvidia", "amd", "intel", "radeon", "geforce"};
    for (const char* k : kHardware) {
        if (s.find(k) != std::string::npos) return GPU_HARDWARE;
    }
    return GPU_HARDWARE;   // 렌더러 이름은 있는데 소프트웨어 표기가 없다 → 하드웨어로 본다
}

inline const wchar_t* GpuRendererClassName(GpuRendererClass c) {
    switch (c) {
        case GPU_SOFTWARE: return L"소프트웨어 렌더러(인자 도달)";
        case GPU_HARDWARE: return L"하드웨어 렌더러";
        case GPU_UNKNOWN:
        default: return L"알 수 없음";
    }
}

}  // namespace dc
