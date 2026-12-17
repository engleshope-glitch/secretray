#include "canvas.h"

#include "app.h"

#include <algorithm>
#include <cstring>

namespace dc {

Canvas::~Canvas() {
    if (scratchDc_) {
        if (scratchOld_) SelectObject(scratchDc_, scratchOld_);
        if (scratchBmp_) DeleteObject(scratchBmp_);
        DeleteDC(scratchDc_);
    }
}

bool Canvas::EnsureScratch(int w, int h) {
    if (w <= 0 || h <= 0) return false;
    if (!scratchDc_) {
        HDC screen = GetDC(nullptr);
        if (!screen) return false;
        scratchDc_ = CreateCompatibleDC(screen);
        ReleaseDC(nullptr, screen);
        if (!scratchDc_) return false;
    }
    if (scratchBmp_ && w <= scratchW_ && h <= scratchH_) return true;
    int nw = w > scratchW_ ? w : scratchW_;
    int nh = h > scratchH_ ? h : scratchH_;
    if (nw < 16) nw = 16;
    if (nh < 16) nh = 16;
    if (scratchBmp_) {
        if (scratchOld_) SelectObject(scratchDc_, scratchOld_);
        DeleteObject(scratchBmp_);
        scratchBmp_ = nullptr;
        scratchOld_ = nullptr;
        scratchBits_ = nullptr;
    }
    BITMAPINFO bi = {};
    bi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bi.bmiHeader.biWidth = nw;
    bi.bmiHeader.biHeight = -nh;
    bi.bmiHeader.biPlanes = 1;
    bi.bmiHeader.biBitCount = 32;
    bi.bmiHeader.biCompression = BI_RGB;
    scratchBmp_ = CreateDIBSection(scratchDc_, &bi, DIB_RGB_COLORS, &scratchBits_, nullptr, 0);
    if (!scratchBmp_ || !scratchBits_) {
        scratchBmp_ = nullptr;
        scratchBits_ = nullptr;
        return false;
    }
    scratchOld_ = SelectObject(scratchDc_, scratchBmp_);
    scratchW_ = nw;
    scratchH_ = nh;
    return true;
}

void Canvas::Resize(int w, int h) {
    if (w < 1) w = 1;
    if (h < 1) h = 1;
    if (w == w_ && h == h_) {
        Clear();
        return;
    }
    w_ = w;
    h_ = h;
    stride_ = w * 4;
    px_.assign(static_cast<size_t>(stride_) * static_cast<size_t>(h), 0);
}

void Canvas::Clear() {
    if (px_.empty()) return;
    std::memset(px_.data(), 0, px_.size());
}

void Canvas::BlendSpan(int x, int y, int w, Color c, int alpha, double cov) {
    if (y < 0 || y >= h_ || w <= 0) return;
    int x0 = x < 0 ? 0 : x;
    int x1 = x + w;
    if (x1 > w_) x1 = w_;
    if (x1 <= x0) return;
    unsigned char* row = px_.data() + static_cast<size_t>(y) * stride_;
    double a = alpha / 255.0;
    for (int px = x0; px < x1; px++) BlendPixel(row + static_cast<size_t>(px) * 4, c, a, cov);
}

void Canvas::FillAll(Color c, int alpha) {
    if (empty()) return;
    for (int y = 0; y < h_; y++) {
        unsigned char* row = px_.data() + static_cast<size_t>(y) * stride_;
        for (int x = 0; x < w_; x++) BlendPixel(row + static_cast<size_t>(x) * 4, c, alpha / 255.0, 1.0);
    }
}

void Canvas::FillRectC(int x, int y, int w, int h, Color c, int alpha) {
    if (w <= 0 || h <= 0 || alpha <= 0) return;
    for (int yy = y; yy < y + h; yy++) BlendSpan(x, yy, w, c, alpha, 1.0);
}

void Canvas::HLine(int x, int y, int w, Color c, int alpha) { FillRectC(x, y, w, 1, c, alpha); }
void Canvas::VLine(int x, int y, int h, Color c, int alpha) { FillRectC(x, y, 1, h, c, alpha); }

void Canvas::FillRoundRectC(int x, int y, int w, int h, int radius, Color c, int alpha) {
    if (w <= 0 || h <= 0 || alpha <= 0) return;
    double a = alpha / 255.0;
    for (int yy = y; yy < y + h; yy++) {
        if (yy < 0 || yy >= h_) continue;
        unsigned char* row = px_.data() + static_cast<size_t>(yy) * stride_;
        for (int xx = x; xx < x + w; xx++) {
            if (xx < 0 || xx >= w_) continue;
            double cov = RoundRectCoverage(xx, yy, x, y, w, h, radius);
            if (cov <= 0.0) continue;
            BlendPixel(row + static_cast<size_t>(xx) * 4, c, a, cov);
        }
    }
}

void Canvas::StrokeRoundRectC(int x, int y, int w, int h, int radius, Color c, int alpha,
                              int thickness) {
    if (w <= 0 || h <= 0 || alpha <= 0 || thickness <= 0) return;
    double a = alpha / 255.0;
    for (int yy = y; yy < y + h; yy++) {
        if (yy < 0 || yy >= h_) continue;
        unsigned char* row = px_.data() + static_cast<size_t>(yy) * stride_;
        for (int xx = x; xx < x + w; xx++) {
            if (xx < 0 || xx >= w_) continue;
            double outer = RoundRectCoverage(xx, yy, x, y, w, h, radius);
            double inner = RoundRectCoverage(xx, yy, x + thickness, y + thickness,
                                             w - thickness * 2, h - thickness * 2,
                                             radius - thickness);
            double cov = outer - inner;
            if (cov <= 0.0) continue;
            BlendPixel(row + static_cast<size_t>(xx) * 4, c, a, cov);
        }
    }
}

void Canvas::FillCircleC(int cx, int cy, int radius, Color c, int alpha) {
    if (radius <= 0 || alpha <= 0) return;
    double a = alpha / 255.0;
    int x0 = cx - radius - 1, x1 = cx + radius + 1;
    int y0 = cy - radius - 1, y1 = cy + radius + 1;
    for (int yy = y0; yy <= y1; yy++) {
        if (yy < 0 || yy >= h_) continue;
        unsigned char* row = px_.data() + static_cast<size_t>(yy) * stride_;
        for (int xx = x0; xx <= x1; xx++) {
            if (xx < 0 || xx >= w_) continue;
            double cov = CircleCoverage(xx, yy, cx, cy, radius);
            if (cov <= 0.0) continue;
            BlendPixel(row + static_cast<size_t>(xx) * 4, c, a, cov);
        }
    }
}

void Canvas::StrokeCircleC(int cx, int cy, int radius, int thickness, Color c, int alpha) {
    if (radius <= 0 || alpha <= 0 || thickness <= 0) return;
    double a = alpha / 255.0;
    int x0 = cx - radius - 1, x1 = cx + radius + 1;
    int y0 = cy - radius - 1, y1 = cy + radius + 1;
    for (int yy = y0; yy <= y1; yy++) {
        if (yy < 0 || yy >= h_) continue;
        unsigned char* row = px_.data() + static_cast<size_t>(yy) * stride_;
        for (int xx = x0; xx <= x1; xx++) {
            if (xx < 0 || xx >= w_) continue;
            double outer = CircleCoverage(xx, yy, cx, cy, radius);
            double inner = CircleCoverage(xx, yy, cx, cy, radius - thickness);
            double cov = outer - inner;
            if (cov <= 0.0) continue;
            BlendPixel(row + static_cast<size_t>(xx) * 4, c, a, cov);
        }
    }
}

void Canvas::FillHalfCircleC(int cx, int cy, int radius, bool leftHalf, Color c, int alpha) {
    if (radius <= 0 || alpha <= 0) return;
    double a = alpha / 255.0;
    for (int yy = cy - radius - 1; yy <= cy + radius + 1; yy++) {
        if (yy < 0 || yy >= h_) continue;
        unsigned char* row = px_.data() + static_cast<size_t>(yy) * stride_;
        for (int xx = cx - radius - 1; xx <= cx + radius + 1; xx++) {
            if (xx < 0 || xx >= w_) continue;
            if (leftHalf ? (xx > cx) : (xx < cx)) continue;
            double cov = CircleCoverage(xx, yy, cx, cy, radius);
            if (cov <= 0.0) continue;
            BlendPixel(row + static_cast<size_t>(xx) * 4, c, a, cov);
        }
    }
}

void Canvas::FillTriangleC(int x1, int y1, int x2, int y2, int x3, int y3, Color c, int alpha) {
    if (alpha <= 0) return;
    double a = alpha / 255.0;
    int minX = std::min(std::min(x1, x2), x3), maxX = std::max(std::max(x1, x2), x3);
    int minY = std::min(std::min(y1, y2), y3), maxY = std::max(std::max(y1, y2), y3);
    for (int yy = minY; yy <= maxY; yy++) {
        if (yy < 0 || yy >= h_) continue;
        unsigned char* row = px_.data() + static_cast<size_t>(yy) * stride_;
        for (int xx = minX; xx <= maxX; xx++) {
            if (xx < 0 || xx >= w_) continue;
            double cov = TriangleCoverage(xx, yy, x1, y1, x2, y2, x3, y3);
            if (cov <= 0.0) continue;
            BlendPixel(row + static_cast<size_t>(xx) * 4, c, a, cov);
        }
    }
}

void Canvas::FillGearC(int cx, int cy, int rOuter, int rBody, int rHole, int teeth, Color c,
                       int alpha) {
    if (rOuter <= 0 || alpha <= 0) return;
    if (rBody <= 0) rBody = rOuter * 3 / 4;
    if (rHole < 0) rHole = 0;
    double a = alpha / 255.0;
    const int x0 = cx - rOuter - 1, x1 = cx + rOuter + 1;
    const int y0 = cy - rOuter - 1, y1 = cy + rOuter + 1;
    for (int yy = y0; yy <= y1; yy++) {
        if (yy < 0 || yy >= h_) continue;
        unsigned char* row = px_.data() + static_cast<size_t>(yy) * stride_;
        for (int xx = x0; xx <= x1; xx++) {
            if (xx < 0 || xx >= w_) continue;
            double cov = GearCoverage(xx, yy, cx, cy, rOuter, rBody, rHole, teeth);
            if (cov <= 0.0) continue;
            BlendPixel(row + static_cast<size_t>(xx) * 4, c, a, cov);
        }
    }
}

void Canvas::DrawTextC(const std::wstring& text, int x, int y, int w, int h, Color c, HFONT font,
                       UINT fmt, int alpha) {
    if (text.empty() || w <= 0 || h <= 0 || alpha <= 0 || !font) return;
    if (x >= w_ || y >= h_) return;
    if (!EnsureScratch(w, h)) return;

    const int stride = scratchW_ * 4;
    std::memset(scratchBits_, 0, static_cast<size_t>(stride) * static_cast<size_t>(scratchH_));
    SetBkMode(scratchDc_, TRANSPARENT);
    SetBkColor(scratchDc_, RGB(0, 0, 0));
    SetTextColor(scratchDc_, RGB(255, 255, 255));
    HGDIOBJ oldFont = SelectObject(scratchDc_, font);
    RECT rc = {0, 0, w, h};
    DrawTextW(scratchDc_, text.c_str(), static_cast<int>(text.size()), &rc, fmt | DT_NOPREFIX);
    SelectObject(scratchDc_, oldFont);
    GdiFlush();

    const unsigned char* mask = static_cast<const unsigned char*>(scratchBits_);
    double a = alpha / 255.0;
    for (int yy = 0; yy < h; yy++) {
        int ty = y + yy;
        if (ty < 0 || ty >= h_) continue;
        const unsigned char* mrow = mask + static_cast<size_t>(yy) * static_cast<size_t>(stride);
        unsigned char* drow = px_.data() + static_cast<size_t>(ty) * stride_;
        for (int xx = 0; xx < w; xx++) {
            int tx = x + xx;
            if (tx < 0 || tx >= w_) continue;
            const unsigned char* m = mrow + static_cast<size_t>(xx) * 4;
            int cov8 = std::max(std::max(m[0], m[1]), m[2]);
            if (cov8 <= 2) continue;
            BlendPixel(drow + static_cast<size_t>(tx) * 4, c, a, cov8 / 255.0);
        }
    }
}

void Canvas::DrawTextInkVC(const std::wstring& text, int x, int y, int w, int h, Color c,
                           HFONT font, UINT fmt, int alpha) {
    if (text.empty() || w <= 0 || h <= 0 || alpha <= 0 || !font) return;
    if (x >= w_ || y >= h_) return;

    // 위아래로 h 만큼 더 넉넉한 마스크 — 글자가 잘리지 않게 그리고 나서 잉크를 잰다.
    //   그리는 사각형도 h 보다 넉넉하게(2h) 준다: 글자 크기를 키운(130%) 사용자에게서
    //   줄 높이가 막대 높이보다 커지면 DrawText 가 아래쪽을 잘라 버리기 때문이다.
    const int pad = h;
    const int sh = h + pad * 2;
    if (!EnsureScratch(w, sh)) return;
    const int stride = scratchW_ * 4;
    std::memset(scratchBits_, 0, static_cast<size_t>(stride) * static_cast<size_t>(scratchH_));
    SetBkMode(scratchDc_, TRANSPARENT);
    SetBkColor(scratchDc_, RGB(0, 0, 0));
    SetTextColor(scratchDc_, RGB(255, 255, 255));
    HGDIOBJ oldFont = SelectObject(scratchDc_, font);
    RECT rc = {0, pad, w, pad + h + pad};
    //   DT_VCENTER 없이 그린다(그 위치는 우리가 잉크로 정한다). 말줄임은 그대로 fmt 대로.
    DrawTextW(scratchDc_, text.c_str(), static_cast<int>(text.size()), &rc,
              (fmt & ~(DT_VCENTER | DT_BOTTOM | DT_TOP)) | DT_TOP | DT_NOPREFIX | DT_SINGLELINE);
    SelectObject(scratchDc_, oldFont);
    GdiFlush();

    const unsigned char* mask = static_cast<const unsigned char*>(scratchBits_);
    auto rowHasInk = [&](int yy) {
        const unsigned char* row = mask + static_cast<size_t>(yy) * static_cast<size_t>(stride);
        for (int xx = 0; xx < w; xx++) {
            const unsigned char* m = row + static_cast<size_t>(xx) * 4;
            if (std::max(std::max(m[0], m[1]), m[2]) > 8) return true;
        }
        return false;
    };
    int inkTop = -1, inkBot = -1;
    for (int yy = 0; yy < sh; yy++) {
        if (rowHasInk(yy)) {
            inkTop = yy;
            break;
        }
    }
    if (inkTop < 0) return;
    for (int yy = sh - 1; yy >= inkTop; yy--) {
        if (rowHasInk(yy)) {
            inkBot = yy;
            break;
        }
    }
    // 잉크의 세로 중심을 목표 상자의 중심에 맞추는 이동량(계산은 canvas_core 의 순수 함수).
    //   v1.0.24 — 2배 좌표로 계산해 0.5px 를 잃지 않는다(남는 반 픽셀은 **아래 여백**: 글자가 살짝 위).
    //   예전에는 (inkTop+inkBot)/2 로 먼저 반으로 나누어 0.5px 을 버렸고, 그것이 늘 아래로 작용해
    //   막대 글자가 1px 내려앉았다(실기기 피드백 2026-12-08).
    const int dy = dc::InkCenterOffsetY(h, inkTop, inkBot, pad);

    double a = alpha / 255.0;
    for (int yy = 0; yy < sh; yy++) {
        const int ty = y + yy - pad + dy;
        if (ty < 0 || ty >= h_) continue;
        const unsigned char* mrow = mask + static_cast<size_t>(yy) * static_cast<size_t>(stride);
        unsigned char* drow = px_.data() + static_cast<size_t>(ty) * stride_;
        for (int xx = 0; xx < w; xx++) {
            const int tx = x + xx;
            if (tx < 0 || tx >= w_) continue;
            const unsigned char* m = mrow + static_cast<size_t>(xx) * 4;
            const int cov8 = std::max(std::max(m[0], m[1]), m[2]);
            if (cov8 <= 2) continue;
            BlendPixel(drow + static_cast<size_t>(tx) * 4, c, a, cov8 / 255.0);
        }
    }
}

void Canvas::DrawTextShadow(const std::wstring& text, int x, int y, int w, int h, Color c,
                            Color shadow, HFONT font, UINT fmt, int alpha, int shadowAlpha) {
    if (text.empty()) return;
    DrawTextC(text, x, y + 1, w, h, shadow, font, fmt, shadowAlpha);
    DrawTextC(text, x, y, w, h, c, font, fmt, alpha);
}

int Canvas::MeasureText(const std::wstring& text, HFONT font) {
    if (text.empty() || !font) return 0;
    HDC screen = GetDC(nullptr);
    if (!screen) return 0;
    HDC dc = CreateCompatibleDC(screen);
    ReleaseDC(nullptr, screen);
    if (!dc) return 0;
    HGDIOBJ oldFont = SelectObject(dc, font);
    SIZE sz = {0, 0};
    GetTextExtentPoint32W(dc, text.c_str(), static_cast<int>(text.size()), &sz);
    SelectObject(dc, oldFont);
    DeleteDC(dc);
    return sz.cx;
}

// 화면을 창에 올린다 — **창 크기를 절대 바꾸지 않는다**.
//
//   v1.0.17 실기기: "화면을 클릭할때 마다 작아져".
//   원인: UpdateLayeredWindow 의 psize 는 그림 크기가 아니라 **레이어드 창의 새 크기**다
//   (Windows 문서: psize — "the new size of the layered window"). 창이 620x820 인데
//   클라이언트 크기(606x806)를 넘기면, 그릴 때마다 창을 606x806 으로 **줄인다**.
//   그리고 줄어든 클라이언트(592)로 또 그리면 14px 씩 계속 줄어든다.
//
//   v1.0.18 — 그림을 **창 사각형 크기의 표면**에 놓고, 그 크기(창 크기)를 넘긴다.
//     · psize == 지금 창 크기 → ULW 는 크기를 바꾸지 않는다(줄어들 수 없다).
//     · 그림(클라이언트 크기)은 그 표면의 **클라이언트 원점**에 놓는다 → 테두리가 남아 있어도
//       내용이 7px 밀리지 않는다.
//     · 창 = 클라이언트(테두리 없음)이면 곧바로 복사하는 빠른 길을 쓴다.
bool PresentLayered(HWND hwnd, Canvas& canvas, int windowW, int windowH) {
    if (!hwnd || canvas.empty()) return false;
    (void)windowW;
    (void)windowH;

    RECT wr, cr;
    GetWindowRect(hwnd, &wr);
    GetClientRect(hwnd, &cr);
    const int ww = static_cast<int>(wr.right - wr.left);
    const int wh = static_cast<int>(wr.bottom - wr.top);
    const int cw = static_cast<int>(cr.right - cr.left);
    const int ch = static_cast<int>(cr.bottom - cr.top);
    if (ww <= 0 || wh <= 0) return false;

    // 클라이언트 원점이 창 안에서 갖는 자리(테두리가 있으면 0 이 아니다).
    POINT origin = {0, 0};
    ClientToScreen(hwnd, &origin);
    int ox = static_cast<int>(origin.x - wr.left);
    int oy = static_cast<int>(origin.y - wr.top);
    if (ox < 0) ox = 0;
    if (oy < 0) oy = 0;

    const bool sameSize = (canvas.width() == ww && canvas.height() == wh && ox == 0 && oy == 0);
    if (!sameSize) {
        static bool loggedMismatch = false;
        if (!loggedMismatch) {
            loggedMismatch = true;
            LogLine(L"창 %dx%d · 클라이언트 %dx%d · 그림 %dx%d · 오프셋 %d,%d — 창 크기를 바꾸지 않고 그립니다",
                    ww, wh, cw, ch, canvas.width(), canvas.height(), ox, oy);
        }
    }

    HDC screen = GetDC(nullptr);
    if (!screen) return false;
    HDC mem = CreateCompatibleDC(screen);
    if (!mem) {
        ReleaseDC(nullptr, screen);
        return false;
    }
    BITMAPINFO bi = {};
    bi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bi.bmiHeader.biWidth = ww;
    bi.bmiHeader.biHeight = -wh;
    bi.bmiHeader.biPlanes = 1;
    bi.bmiHeader.biBitCount = 32;
    bi.bmiHeader.biCompression = BI_RGB;
    void* bits = nullptr;
    HBITMAP bmp = CreateDIBSection(mem, &bi, DIB_RGB_COLORS, &bits, nullptr, 0);
    if (!bmp || !bits) {
        DeleteDC(mem);
        ReleaseDC(nullptr, screen);
        return false;
    }
    HGDIOBJ oldBmp = SelectObject(mem, bmp);

    if (sameSize) {
        std::memcpy(bits, canvas.data(), static_cast<size_t>(canvas.stride()) * canvas.height());
    } else {
        // 창 크기 표면을 투명(0)으로 깔고, 클라이언트 자리에 그림을 놓는다.
        std::memset(bits, 0, static_cast<size_t>(ww) * static_cast<size_t>(wh) * 4u);
        unsigned char* dst = static_cast<unsigned char*>(bits);
        const unsigned char* srcPx = canvas.data();
        const int copyW = std::min(canvas.width(), ww - ox);
        const int copyH = std::min(canvas.height(), wh - oy);
        for (int y = 0; y < copyH; y++) {
            std::memcpy(dst + (static_cast<size_t>(y + oy) * static_cast<size_t>(ww) + ox) * 4u,
                        srcPx + static_cast<size_t>(y) * static_cast<size_t>(canvas.stride()),
                        static_cast<size_t>(copyW) * 4u);
        }
    }
    GdiFlush();

    SIZE size = {ww, wh};   // == 지금 창 크기 → ULW 가 창 크기를 바꾸지 않는다
    POINT src = {0, 0};
    BLENDFUNCTION blend = {AC_SRC_OVER, 0, 255, AC_SRC_ALPHA};
    BOOL ok = UpdateLayeredWindow(hwnd, screen, nullptr, &size, mem, &src, 0, &blend, ULW_ALPHA);
    DWORD err = ok ? 0 : GetLastError();

    SelectObject(mem, oldBmp);
    DeleteObject(bmp);
    DeleteDC(mem);
    ReleaseDC(nullptr, screen);

    if (!ok) {
        // 진단: 창이 정말 레이어드인지, 어떤 값으로 거절됐는지 남긴다(다음 피드백의 근거).
        LONG_PTR ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
        wchar_t buf[256];
        swprintf(buf, 256, L"UpdateLayeredWindow 실패: 오류 %lu · ex=0x%08lX · 그림 %dx%d · 창 %dx%d",
                 static_cast<unsigned long>(err), static_cast<unsigned long>(ex), static_cast<int>(size.cx),
                 static_cast<int>(size.cy), ww, wh);
        LogLine(L"%s", buf);
    }
    return ok != FALSE;
}

}  // namespace dc
