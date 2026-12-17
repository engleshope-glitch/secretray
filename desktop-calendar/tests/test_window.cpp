// 창 기하 계산 검증 — Linux 에서 실행 (Win32 없이 순수 함수만)
//
//   v1.0.18 실기기 피드백: "바탕화면 달력 크기 조절 안되고 화면을 클릭할때 마다 작아져"
//   원인은 두 가지 계산이었다.
//     ① 테두리 판정: 클라이언트 좌표에 **창 크기**를 넣어 계산 → 창에 테두리(7px)가 남아 있으면
//        오른쪽·아래 테두리 영역(x = 610~620)은 클릭 좌표(최대 605)로 닿지 않았다.
//     ② 크기 조절: 시작 사각형 + 커서 이동량으로 계산해야 하는데, 그리는 도중 창이 달라지면
//        오차가 쌓였다.
//   여기서는 ① 화면 좌표 기준 테두리 판정 ② 리사이즈 결과(최소 크기·화면 밖 방지)
//   ③ 저장 사각형을 화면 안으로 맞추기를 표로 검증한다.
#include <cstdio>
#include <string>

#include "../native/src/view_core.h"

using namespace vc;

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
    Check(got.l == want.l && got.t == want.t && got.r == want.r && got.b == want.b, what,
          "got=" + RectText(got) + " want=" + RectText(want));
}

int main() {
    // ══════════════════════════════════════════════════════════
    // A. 테두리 판정 — 화면 좌표 + 창 사각형
    // ══════════════════════════════════════════════════════════
    {
        // 창 620x820 @1276,24 — v1.0.17 실기기 로그의 값
        const WinRect win = WinRectOf(1276, 24, 1276 + 620, 24 + 820);
        const int b = 8;

        Check(EdgeAtScreen(1276 + 300, 24 + 400, win, b) == EdgeNone, "EDGE: 한가운데는 테두리 아님");
        Check(EdgeAtScreen(1276, 24 + 400, win, b) == EdgeLeft, "EDGE: 왼쪽 테두리");
        Check(EdgeAtScreen(1276 + 619, 24 + 400, win, b) == EdgeRight, "EDGE: 오른쪽 테두리(창 620 기준)");
        Check(EdgeAtScreen(1276 + 300, 24, win, b) == EdgeTop, "EDGE: 위 테두리");
        Check(EdgeAtScreen(1276 + 300, 24 + 819, win, b) == EdgeBottom, "EDGE: 아래 테두리(창 820 기준)");
        Check(EdgeAtScreen(1276 + 2, 24 + 2, win, b) == EdgeTopLeft, "EDGE: 왼쪽 위 모서리");
        Check(EdgeAtScreen(1276 + 618, 24 + 818, win, b) == EdgeBottomRight,
              "EDGE: 오른쪽 아래 모서리");

        // v1.0.17 의 버그 재현 — 클라이언트 좌표 + 창 크기로 계산하면 오른쪽·아래가 잡히지 않는다.
        //   클라이언트는 창보다 7px 작았다(606x806). 클릭할 수 있는 최대 클라이언트 좌표는 605,805.
        const int clientW = 606, clientH = 806;
        const int xMaxClient = clientW - 1, yMaxClient = clientH - 1;
        const EdgeCode oldWay = EdgeAt(xMaxClient, yMaxClient, 620, 820, b);
        Check(oldWay == EdgeNone, "EDGE(v1.0.17 재현): 클라이언트 좌표로는 오른쪽 아래가 잡히지 않는다");

        // 새 방식 — 같은 자리를 화면 좌표로 바꾸면 (7px 테두리만큼) 정확히 모서리다.
        const WinRect withFrame = WinRectOf(1276, 24, 1276 + 620, 24 + 820);
        const int screenX = 1276 + 7 + xMaxClient;   // 클라이언트 605 → 화면 1888
        const int screenY = 24 + 7 + yMaxClient;
        Check(EdgeAtScreen(screenX, screenY, withFrame, b) == EdgeBottomRight,
              "EDGE: 화면 좌표로 바꾸면 오른쪽 아래 모서리가 잡힌다");

        // 테두리 안쪽(가장자리에서 12px)은 테두리가 아니다.
        Check(EdgeAtScreen(1276 + 12, 24 + 12, withFrame, b) == EdgeNone,
              "EDGE: 가장자리에서 12px 안쪽은 테두리가 아니다");
    }

    // ══════════════════════════════════════════════════════════
    // B. 리사이즈 — 시작 사각형 + 커서 이동량
    // ══════════════════════════════════════════════════════════
    {
        const WinRect start = WinRectOf(1276, 24, 1276 + 620, 24 + 820);
        const WinRect bounds = WinRectOf(0, 0, 1920, 1080);
        const int minW = 380, minH = 520;

        // 아래 테두리만 끌면 폭·위치는 그대로, 높이만 바뀐다(v1.0.17 은 폭도 줄었다).
        EqRect(ResizeWindowRect(start, EdgeBottom, 0, -100, minW, minH, bounds),
               WinRectOf(1276, 24, 1896, 744), "RESIZE: 아래로 끌어 줄이면 폭은 그대로");
        EqRect(ResizeWindowRect(start, EdgeBottom, 0, 60, minW, minH, bounds),
               WinRectOf(1276, 24, 1896, 904), "RESIZE: 아래로 끌어 늘리면 높이만 커진다");

        // 오른쪽 테두리 — 오른쪽·아래 판정이 살아났으므로 폭이 바뀐다.
        EqRect(ResizeWindowRect(start, EdgeRight, -120, 0, minW, minH, bounds),
               WinRectOf(1276, 24, 1776, 844), "RESIZE: 오른쪽을 끌면 폭이 바뀐다(높이는 그대로)");

        // 왼쪽 위 모서리 — 왼쪽·위가 같이 움직이고 오른쪽·아래는 고정(위는 화면 밖으로 못 나간다).
        EqRect(ResizeWindowRect(start, EdgeTopLeft, -40, -30, minW, minH, bounds),
               WinRectOf(1236, 0, 1896, 844), "RESIZE: 왼쪽 위 모서리");

        // 최소 크기 — 아무리 당겨도 380x520 아래로는 줄지 않는다.
        EqRect(ResizeWindowRect(start, EdgeBottomRight, -2000, -2000, minW, minH, bounds),
               WinRectOf(1276, 24, 1276 + minW, 24 + minH), "RESIZE: 최소 크기에서 멈춘다");

        // 화면 오른쪽 밖으로는 커지지 않는다(붙잡은 왼쪽은 그대로).
        EqRect(ResizeWindowRect(start, EdgeRight, 2000, 0, minW, minH, bounds),
               WinRectOf(1276, 24, 1920, 844), "RESIZE: 화면 오른쪽 밖으로 나가지 않는다");

        // 여러 번 나눠 끌어도 결과는 한 번에 끌어 같은 거리만큼 간 것과 같다(누적 오차 없음).
        //   (화면 밖 제한이 걸리지 않게 넓은 화면으로 확인한다)
        const WinRect wide = WinRectOf(0, 0, 3840, 2160);
        WinRect step = start;
        for (int i = 0; i < 6; i++) step = ResizeWindowRect(step, EdgeRight, 20, 0, minW, minH, wide);
        const WinRect once = ResizeWindowRect(start, EdgeRight, 120, 0, minW, minH, wide);
        EqRect(step, once, "RESIZE: 6번 나눠 끌어도 한 번에 끌 때와 같다");

        // 6번 끌어도 폭이 줄지 않는다 — v1.0.17 은 여기서 14px 씩 줄었다.
        Check(step.w() == start.w() + 120, "RESIZE: 폭은 정확히 이동량만큼만 늘어난다",
              std::to_string(step.w()) + " vs " + std::to_string(start.w() + 120));

        // 모서리가 아닌 변으로 시작하면 반대 축은 절대 바뀌지 않는다.
        for (int i = 0; i < 5; i++) {
            const WinRect r = ResizeWindowRect(start, EdgeBottom, 0, -200, minW, minH, bounds);
            Check(r.w() == start.w() && r.l == start.l, "RESIZE: 아래 변은 폭·왼쪽을 건드리지 않는다",
                  RectText(r));
        }
    }

    // ══════════════════════════════════════════════════════════
    // C. 저장 사각형을 화면 안으로 맞추기 (설정 불러오기)
    // ══════════════════════════════════════════════════════════
    {
        const WinRect bounds = WinRectOf(0, 0, 1920, 1080);
        const int minW = 380, minH = 520;

        // 화면 안에 그대로 들어오면 손대지 않는다 — 켤 때마다 크기가 달라지면 안 된다.
        EqRect(FitWindowToBounds(WinRectOf(1276, 24, 1896, 844), bounds, minW, minH),
               WinRectOf(1276, 24, 1896, 844), "FIT: 화면 안이면 그대로");

        // 화면보다 크면 화면 크기로 줄고, 위치도 화면 안으로 민다.
        EqRect(FitWindowToBounds(WinRectOf(2079, 2, 2079 + 1580, 2 + 1011), bounds, minW, minH),
               WinRectOf(340, 2, 1920, 2 + 1011), "FIT: 화면 오른쪽으로 나간 창은 안으로 민다");

        // 오른쪽 아래로 나가 있으면 안쪽으로 민다.
        EqRect(FitWindowToBounds(WinRectOf(1800, 900, 2400, 1500), bounds, minW, minH),
               WinRectOf(1320, 480, 1920, 1080), "FIT: 화면 밖으로 나간 창은 안으로 민다");

        // 너무 작으면 최소 크기로 올린다.
        EqRect(FitWindowToBounds(WinRectOf(100, 100, 200, 200), bounds, minW, minH),
               WinRectOf(100, 100, 100 + minW, 100 + minH), "FIT: 너무 작으면 최소 크기");

        // 두 번째 모니터(가상 화면)도 허용 — 화면이 넓으면 그대로 둔다.
        const WinRect virt = WinRectOf(0, 0, 3840, 1080);
        EqRect(FitWindowToBounds(WinRectOf(2091, 3, 3640, 925), virt, minW, minH),
               WinRectOf(2091, 3, 3640, 925), "FIT: 모니터 두 대면 두 번째 화면도 그대로");
    }

    std::printf("\n%d/%d 통과\n", g_pass, g_pass + g_fail);
    if (g_fail) {
        std::printf("실패 %d건\n", g_fail);
        return 1;
    }
    return 0;
}
