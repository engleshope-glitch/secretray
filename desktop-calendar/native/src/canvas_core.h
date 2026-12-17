// 퍼픽셀 알파 그림판의 '계산' 부분 (Win32 비의존)
//
// 왜 직접 픽셀을 만드나
//   v1.0.10 까지는 WebView2 가 그린 화면을 CapturePreview 로 받아 GDI(StretchDIBits)로 그렸다.
//   GDI 는 픽셀마다 알파를 칠하지 못하므로(알파를 무시하고 복사한다) 창이 통째로 불투명했다 —
//   투명도 0% 로 두어도 배경이 짙게 남았다(2026-12-05 실기기 사진).
//   그래서 v1.0.11 은 화면을 **미리 곱한(premultiplied) BGRA 32비트 버퍼**에 직접 그리고,
//   WS_EX_LAYERED 창에 UpdateLayeredWindow(ULW_ALPHA) 로 그대로 넘긴다.
//
//   · 미리 곱한 값: 저장하는 색은 color × alpha. 이렇게 해야 반투명 픽셀을 겹칠 때
//     색이 밝아지지 않고 정확히 합성된다(UpdateLayeredWindow 가 요구하는 형식이기도 하다).
//   · 글자·막대는 알파 255, 배경 카드만 알파 = 투명도. 그래서 0% 에서도 글씨는 선명하다.
//
// 이 파일은 Linux 단위 테스트(tests/test_native.cpp)에서 합성 그림으로 검증한다.
#pragma once

#include <cmath>
#include <cstdint>
#include <cstring>

namespace dc {

struct Color {
    unsigned char r = 0, g = 0, b = 0;
};

inline Color Rgb(int r, int g, int b) {
    Color c;
    c.r = static_cast<unsigned char>(r < 0 ? 0 : (r > 255 ? 255 : r));
    c.g = static_cast<unsigned char>(g < 0 ? 0 : (g > 255 ? 255 : g));
    c.b = static_cast<unsigned char>(b < 0 ? 0 : (b > 255 ? 255 : b));
    return c;
}

// 두 색을 섞는다(t=0 이면 a, t=1 이면 b).
inline Color Mix(Color a, Color b, double t) {
    if (t <= 0.0) return a;
    if (t >= 1.0) return b;
    return Rgb(static_cast<int>(a.r + (b.r - a.r) * t + 0.5),
               static_cast<int>(a.g + (b.g - a.g) * t + 0.5),
               static_cast<int>(a.b + (b.b - a.b) * t + 0.5));
}

inline Color Lighten(Color c, double amount) { return Mix(c, Rgb(255, 255, 255), amount); }
inline Color Darken(Color c, double amount) { return Mix(c, Rgb(0, 0, 0), amount); }

// 미리 곱한 BGRA 픽셀 하나에 색을 덮는다.
//   a   = 색의 불투명도(0~1)  · cov = 모양이 그 픽셀을 덮는 정도(0~1, 가장자리 부드럽게)
inline void BlendPixel(unsigned char* p, Color c, double a, double cov) {
    double sa = a * cov;
    if (sa <= 0.0) return;
    if (sa > 1.0) sa = 1.0;
    double db = p[0] / 255.0, dg = p[1] / 255.0, dr = p[2] / 255.0, da = p[3] / 255.0;
    double sb = (c.b / 255.0) * sa, sg = (c.g / 255.0) * sa, sr = (c.r / 255.0) * sa;
    double ob = sb + db * (1.0 - sa);
    double og = sg + dg * (1.0 - sa);
    double orr = sr + dr * (1.0 - sa);
    double oa = sa + da * (1.0 - sa);
    p[0] = static_cast<unsigned char>(ob * 255.0 + 0.5);
    p[1] = static_cast<unsigned char>(og * 255.0 + 0.5);
    p[2] = static_cast<unsigned char>(orr * 255.0 + 0.5);
    p[3] = static_cast<unsigned char>(oa * 255.0 + 0.5);
}

// 둥근 사각형 안쪽인가 — 모서리만 원으로 깎는다.
// 글자를 상자의 **세로 정중앙**에 놓기 위한 이동량(px).
//
//   § DrawTextInkVC(canvas.cpp) — 글자를 넉넉한 높이의 마스크에 그린 뒤, 실제로 칠해진
//   첫 줄(inkTop)·마지막 줄(inkBottom)을 찾아 그 상자의 중심을 목표 상자의 중심에 맞춘다.
//   pad = 마스크 위쪽 여백(마스크 좌표 → 상자 좌표).
//   DT_VCENTER 는 '줄 상자'(어센트+디센트)를 맞추므로 한글이 위로 붙었다(v1.0.19 실기기 피드백).
//
//   v1.0.24 — 실기기 피드백 "막대 글자가 아래 테두리에 닿아 보인다"의 원인 둘을 고친다.
//
//   (1) **0.5px 를 버리던 것.** 예전에는 (inkTop+inkBottom)/2 로 먼저 반으로 나눈 뒤 빼서,
//       잉크 높이가 홀수면(한글 10px 글자의 잉크는 9줄·11줄인 일이 잦다) 그 0.5px 을 **아래로**
//       버렸다 → 같은 상자에서 글자가 1px 아래로 내려앉았다. 이제 **2배 좌표**로 계산해
//       0.5px 을 잃지 않고, 남는 0.5px 은 **아래쪽 여백**에 준다(글자를 살짝 위로).
//       한글은 받침·ㅜ·ㅠ 처럼 기준선 아래로 내려오는 획이 있어, 같은 잉크 상자라도
//       눈에는 아래가 더 무겁게 보인다. 그래서 반 픽셀은 아래로 두는 쪽이 정중앙으로 읽힌다.
//   (2) **잉크가 상자를 거의 채우던 것.** 15px 막대에 10px 글자면 잉크 10줄 + 테두리 2줄 =
//       13줄이라 위아래 여백이 1.5px 뿐이었다 → 반 픽셀만 틀어져도 '닿은' 것처럼 보인다.
//       막대 높이를 글자 크기에 맞춰 키우는 것은 view_core.h(BarLaneMetrics)가 맡는다.
inline int InkCenterOffsetY(int h, int inkTop, int inkBottom, int pad) {
    if (h <= 0 || inkBottom < inkTop) return 0;
    // 2배 좌표: 상자 중심 = h-1, 잉크 중심 = (inkTop+inkBottom) - 2*pad.
    const int shift2 = (h - 1) - (inkTop + inkBottom - pad * 2);
    // floor 나눗셈 — C++ 의 / 는 음수에서 0 쪽으로 자르므로 직접 내림한다.
    const int dy = shift2 >= 0 ? shift2 / 2 : -((-shift2 + 1) / 2);
    return dy;
}

// 글자 잉크 높이(px)를 재서 상자(h) 안에서 위·아래에 남는 줄 수를 돌려준다 — 문서·테스트용.
inline int InkSlackTop(int h, int inkTop, int inkBottom, int pad) {
    return inkTop - pad + InkCenterOffsetY(h, inkTop, inkBottom, pad);
}
inline int InkSlackBottom(int h, int inkTop, int inkBottom, int pad) {
    return (h - 1) - (inkBottom - pad + InkCenterOffsetY(h, inkTop, inkBottom, pad));
}

inline bool InsideRoundRect(double px, double py, double x, double y, double w, double h, double r) {
    if (w <= 0 || h <= 0) return false;
    if (px < x || py < y || px >= x + w || py >= y + h) return false;
    if (r <= 0) return true;
    double maxR = (w < h ? w : h) / 2.0;
    if (r > maxR) r = maxR;
    double cx = px < x + r ? x + r : (px > x + w - r ? x + w - r : px);
    double cy = py < y + r ? y + r : (py > y + h - r ? y + h - r : py);
    if (cx == px || cy == py) return true;   // 변 쪽(모서리 밖)
    double dx = px - cx, dy = py - cy;
    return dx * dx + dy * dy <= r * r;
}

// 픽셀 하나의 덮임 정도 — 4×4 로 나눠 세어 가장자리를 부드럽게 만든다.
inline double RoundRectCoverage(double px, double py, double x, double y, double w, double h, double r) {
    if (r <= 0.5) {
        return (px >= x && py >= y && px < x + w && py < y + h) ? 1.0 : 0.0;
    }
    int inside = 0;
    for (int sy = 0; sy < 4; sy++) {
        for (int sx = 0; sx < 4; sx++) {
            double qx = px + (sx + 0.5) / 4.0;
            double qy = py + (sy + 0.5) / 4.0;
            if (InsideRoundRect(qx, qy, x, y, w, h, r)) inside++;
        }
    }
    return inside / 16.0;
}

// 삼각형(화살표) 덮임 정도 — 4×4 샘플
inline double EdgeSign(double px, double py, double ax, double ay, double bx, double by) {
    return (px - bx) * (ay - by) - (ax - bx) * (py - by);
}

inline double TriangleCoverage(double px, double py, double x1, double y1, double x2, double y2,
                               double x3, double y3) {
    int inside = 0;
    for (int sy = 0; sy < 4; sy++) {
        for (int sx = 0; sx < 4; sx++) {
            double qx = px + (sx + 0.5) / 4.0;
            double qy = py + (sy + 0.5) / 4.0;
            double d1 = EdgeSign(qx, qy, x1, y1, x2, y2);
            double d2 = EdgeSign(qx, qy, x2, y2, x3, y3);
            double d3 = EdgeSign(qx, qy, x3, y3, x1, y1);
            bool neg = (d1 < 0 && d2 < 0 && d3 < 0);
            bool pos = (d1 > 0 && d2 > 0 && d3 > 0);
            if (neg || pos) inside++;
        }
    }
    return inside / 16.0;
}

// 톱니바퀴(⚙) 덮임 정도 — v1.0.20
//
//   v1.0.19 는 작은 네모 여덟 개를 원 둘레에 찍고 원을 굵게 그려 '톱니'를 흉내 냈다.
//   실기기에서 그것이 **투명도 아이콘(◐)** 처럼 보인다는 지적을 받았다(작은 원 + 삐죽삐죽한 점).
//   → 이제 **진짜 톱니바퀴 도형**을 그린다: 바깥 반지름(이빨 끝) · 몸통 반지름 · 가운데 구멍,
//     이빨 여덟 개. 각도로 반지름을 정하는 해석적(analytic) 판정이라 크기와 무관하게 같은 모양이다.
inline double GearCoverage(double px, double py, double cx, double cy, double rOuter, double rBody,
                           double rHole, int teeth) {
    if (rOuter <= 0.0 || teeth < 3) return 0.0;
    if (rBody > rOuter) rBody = rOuter;
    int inside = 0;
    for (int sy = 0; sy < 4; sy++) {
        for (int sx = 0; sx < 4; sx++) {
            const double qx = px + (sx + 0.5) / 4.0 - cx;
            const double qy = py + (sy + 0.5) / 4.0 - cy;
            const double d = std::sqrt(qx * qx + qy * qy);
            if (d > rOuter + 0.5) continue;
            if (d <= rHole) continue;                 // 가운데 구멍
            // 각도를 이빨 하나의 폭으로 접는다 — 이빨 구간이면 바깥 반지름까지 살이 붙는다.
            double a = std::atan2(qy, qx) + 3.14159265358979;   // 0 ~ 2π
            const double step = 2.0 * 3.14159265358979 / teeth;
            double t = std::fmod(a, step);
            if (t < 0) t += step;
            // 이빨은 주기의 앞 40%만 — 나머지는 골(몸통 반지름)
            const double toothW = step * 0.42;
            // 이빨 옆면은 살짝 비스듬히(사다리꼴) — 0.35~0.75 구간에서 몸통으로 내려간다.
            double r = rBody;
            if (t < toothW) {
                const double e = std::min(t, toothW - t);
                const double slant = std::min(1.0, e / (step * 0.07) + 0.55);
                r = rBody + (rOuter - rBody) * slant;
            }
            if (d <= r) inside++;
        }
    }
    return inside / 16.0;
}

// ＋(더하기) 표시 덮임 정도 — v1.0.22
//
//   분류 칩 줄 끝의 단추가 v1.0.19~21 의 톱니(⚙)에서 **＋** 로 바뀌었다(김진현 님 요청).
//   자리는 그대로 두고 **글리프만** 바꾸므로, 모양은 크기에서 바로 나오게 한다:
//     · arm   = 중심에서 팔 끝까지 (단추 짧은 변의 32%)
//     · thick = 팔 굵기          (단추 짧은 변의 11%, 최소 2)
//   화면(native_view.cpp)·미리보기(preview_native.py)·단위 테스트가 같은 값을 쓰도록
//   비율 계산을 여기에 둔다 — '앱에서는 굵은데 미리보기에서는 얇은' 일이 없게.
inline int PlusArmFor(int size) { return std::max(3, (size * 32 + 50) / 100); }
inline int PlusThickFor(int size) { return std::max(2, (size * 11 + 50) / 100); }

inline double PlusCoverage(double px, double py, double cx, double cy, double arm, double thick) {
    if (arm <= 0.0 || thick <= 0.0) return 0.0;
    const double half = thick * 0.5;
    int inside = 0;
    for (int sy = 0; sy < 4; sy++) {
        for (int sx = 0; sx < 4; sx++) {
            const double qx = px + (sx + 0.5) / 4.0 - cx;
            const double qy = py + (sy + 0.5) / 4.0 - cy;
            const bool horizontal = std::fabs(qx) <= arm && std::fabs(qy) <= half;
            const bool vertical = std::fabs(qy) <= arm && std::fabs(qx) <= half;
            if (horizontal || vertical) inside++;
        }
    }
    return inside / 16.0;
}

inline double CircleCoverage(double px, double py, double cx, double cy, double radius) {
    if (radius <= 0.0) return 0.0;
    int inside = 0;
    for (int sy = 0; sy < 4; sy++) {
        for (int sx = 0; sx < 4; sx++) {
            double qx = px + (sx + 0.5) / 4.0 - cx;
            double qy = py + (sy + 0.5) / 4.0 - cy;
            if (qx * qx + qy * qy <= radius * radius) inside++;
        }
    }
    return inside / 16.0;
}

// 버퍼를 완전히 투명하게(미리 곱한 값 0).
inline void ClearPremultiplied(uint8_t* px, int w, int h, int stride) {
    for (int y = 0; y < h; y++) memset(px + static_cast<size_t>(y) * stride, 0, static_cast<size_t>(w) * 4);
}

// 진단용: 알파의 최소·최대와 '거의 투명한 픽셀' 비율(‰).
struct AlphaStats {
    int minA = 255;
    int maxA = 0;
    int transparentPermille = 0;
    int opaquePermille = 0;
};

inline AlphaStats AnalyzeAlpha(const uint8_t* px, int w, int h, int stride) {
    AlphaStats s;
    if (!px || w <= 0 || h <= 0 || stride < w * 4) return s;
    long long transparent = 0, opaque = 0, total = 0;
    for (int y = 0; y < h; y++) {
        const uint8_t* row = px + static_cast<size_t>(y) * stride;
        for (int x = 0; x < w; x++) {
            int a = row[x * 4 + 3];
            if (a < s.minA) s.minA = a;
            if (a > s.maxA) s.maxA = a;
            if (a < 2) transparent++;
            if (a > 250) opaque++;
            total++;
        }
    }
    if (total > 0) {
        s.transparentPermille = static_cast<int>(transparent * 1000 / total);
        s.opaquePermille = static_cast<int>(opaque * 1000 / total);
    }
    if (h == 0) s.minA = 0;
    return s;
}

// 알파 0 인 픽셀은 Windows 가 마우스를 '뒤로 통과'시킨다(레이어드 창의 히트테스트 규칙).
//   그래서 아주 옅게(알파 1)라도 칠해 두어야 창을 끌고 누를 수 있다 — 눈으로는 보이지 않는다.
inline int EnforceMinAlpha(uint8_t* px, int w, int h, int stride, int minAlpha) {
    if (!px || minAlpha <= 0) return 0;
    int changed = 0;
    for (int y = 0; y < h; y++) {
        uint8_t* row = px + static_cast<size_t>(y) * stride;
        for (int x = 0; x < w; x++) {
            uint8_t* p = row + x * 4;
            if (p[3] >= minAlpha) continue;
            // 미리 곱한 값의 불변식(색 <= 알파)을 지키면서 알파만 올린다.
            p[3] = static_cast<uint8_t>(minAlpha);
            if (p[0] > p[3]) p[0] = p[3];
            if (p[1] > p[3]) p[1] = p[3];
            if (p[2] > p[3]) p[2] = p[3];
            changed++;
        }
    }
    return changed;
}

// 미리 곱한 BGRA 행을 다른 크기로 늘리거나 줄인다(가장 가까운 픽셀).
//   알파를 그대로 가져오므로 미리 곱한 값의 불변식이 유지된다.
inline void ScalePremultipliedNearest(const uint8_t* src, int sw, int sh, int sstride, uint8_t* dst,
                                      int dw, int dh, int dstride) {
    if (!src || !dst || sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) return;
    for (int y = 0; y < dh; y++) {
        int sy = static_cast<int>((static_cast<long long>(y) * sh) / dh);
        if (sy >= sh) sy = sh - 1;
        const uint8_t* srow = src + static_cast<size_t>(sy) * sstride;
        uint8_t* drow = dst + static_cast<size_t>(y) * dstride;
        for (int x = 0; x < dw; x++) {
            int sx = static_cast<int>((static_cast<long long>(x) * sw) / dw);
            if (sx >= sw) sx = sw - 1;
            memcpy(drow + static_cast<size_t>(x) * 4, srow + static_cast<size_t>(sx) * 4, 4);
        }
    }
}

}  // namespace dc
