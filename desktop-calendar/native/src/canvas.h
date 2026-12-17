// 퍼픽셀 알파 그림판 (Windows) — 미리 곱한 BGRA 버퍼에 직접 그린다.
//
//   · 배경 카드는 알파 = 투명도(0~100%) 로 칠한다 → 0% 면 완전히 비친다.
//   · 글자·막대·버튼은 알파 255 → 배경이 투명해도 그대로 선명하다.
//   · 글자는 GDI 로 '회색조 마스크'에 그린 뒤 그 마스크를 알파로 써서 합성한다.
//     (GDI 가 32비트 DIB 에 직접 그리면 알파를 쓰지 않으므로, 이렇게 해야 글자 가장자리가 부드럽다.)
#pragma once

#include <windows.h>

#include <string>
#include <vector>

#include "canvas_core.h"

namespace dc {

class Canvas {
   public:
    Canvas() = default;
    ~Canvas();
    Canvas(const Canvas&) = delete;
    Canvas& operator=(const Canvas&) = delete;

    void Resize(int w, int h);
    void Clear();
    bool empty() const { return w_ <= 0 || h_ <= 0 || px_.empty(); }
    int width() const { return w_; }
    int height() const { return h_; }
    int stride() const { return stride_; }
    unsigned char* data() { return px_.empty() ? nullptr : px_.data(); }
    const unsigned char* data() const { return px_.empty() ? nullptr : px_.data(); }

    // ── 도형 ─────────────────────────────────────────
    void FillAll(Color c, int alpha);
    void FillRectC(int x, int y, int w, int h, Color c, int alpha);
    void FillRoundRectC(int x, int y, int w, int h, int radius, Color c, int alpha);
    void StrokeRoundRectC(int x, int y, int w, int h, int radius, Color c, int alpha, int thickness);
    void FillCircleC(int cx, int cy, int radius, Color c, int alpha);
    void StrokeCircleC(int cx, int cy, int radius, int thickness, Color c, int alpha);
    // 원의 왼쪽 절반만(투명도 표시 ◐ 대신) — leftHalf=false 면 오른쪽 절반
    void FillHalfCircleC(int cx, int cy, int radius, bool leftHalf, Color c, int alpha);
    void FillTriangleC(int x1, int y1, int x2, int y2, int x3, int y3, Color c, int alpha);
    // v1.0.20 — 톱니바퀴(⚙). 글꼴 글리프가 없는 PC 에서도 같은 모양이 나오게 도형으로 그린다.
    void FillGearC(int cx, int cy, int rOuter, int rBody, int rHole, int teeth, Color c, int alpha);
    void HLine(int x, int y, int w, Color c, int alpha);
    void VLine(int x, int y, int h, Color c, int alpha);

    // ── 글자 ─────────────────────────────────────────
    //   rect 안에 글자를 그린다(넘치면 DT_END_ELLIPSIS 등 fmt 대로).
    void DrawTextC(const std::wstring& text, int x, int y, int w, int h, Color c, HFONT font,
                   UINT fmt, int alpha);
    // v1.0.19 — 글자의 **잉크(실제로 칠해진 픽셀) 상자**를 기준으로 세로 정중앙에 그린다.
    //   DT_VCENTER 는 '줄 상자'(어센트+디센트)의 가운데를 맞춘다. 한글은 그 줄 상자 안에서
    //   위쪽에 치우쳐 있어, 박스(종일 일정 막대) 안에서 글자가 위로 붙어 보였다(실기기 피드백).
    //   → 넉넉한 높이의 마스크에 그린 뒤 잉크의 첫 줄·마지막 줄을 찾아 그 높이의 중앙을 맞춘다.
    //   글꼴·크기에 상관없이 정확하다(잉크를 직접 재므로 어센트를 가정하지 않는다).
    void DrawTextInkVC(const std::wstring& text, int x, int y, int w, int h, Color c, HFONT font,
                       UINT fmt, int alpha);
    // 어두운 바탕 위에서도 읽히도록 살짝 그림자를 깔고 그린다(배경 투명도가 낮을 때).
    void DrawTextShadow(const std::wstring& text, int x, int y, int w, int h, Color c, Color shadow,
                        HFONT font, UINT fmt, int alpha, int shadowAlpha);
    // 한 줄 글자의 실제 폭(px) — 말줄임 없이 배치할 때 쓴다.
    int MeasureText(const std::wstring& text, HFONT font);

   private:
    void BlendSpan(int x, int y, int w, Color c, int alpha, double cov);
    // 글자 마스크용 재사용 표면 — 글자 하나마다 DIB 를 새로 만들면 느리다.
    bool EnsureScratch(int w, int h);
    HDC scratchDc_ = nullptr;
    HBITMAP scratchBmp_ = nullptr;
    HGDIOBJ scratchOld_ = nullptr;
    void* scratchBits_ = nullptr;
    int scratchW_ = 0, scratchH_ = 0;

    std::vector<unsigned char> px_;
    int w_ = 0, h_ = 0, stride_ = 0;
};

// 만들어진 캔버스 버퍼를 WS_EX_LAYERED 창에 그대로 올린다(ULW_ALPHA).
//   창은 반드시 WS_EX_LAYERED 이고 WS_EX_NOREDIRECTIONBITMAP 이 아니어야 한다.
bool PresentLayered(HWND hwnd, Canvas& canvas, int windowW, int windowH);

}  // namespace dc
