#!/usr/bin/env python3
"""부자재 재고관리 런처 아이콘 — 육각 너트 + 볼트(부자재) 글리프를 단순하게 그린다.

- 배경: 앰버/오렌지 단색(adaptive icon background layer, colors.xml `#D97706`)
- 전경: 흰 육각 너트(구멍 뚫림) + 나사산 홈이 있는 볼트 (투명 배경, 108dp 캔버스).
  adaptive icon 안전 영역(반지름 33dp) 안에 들어오게 그린다.
- monochrome: 같은 모양의 단색(알파) 실루엣(안드로이드 13 테마 아이콘에서 시스템이 색을 입힌다)

원판재고(틸 동심원 코일)·자재관리(블루 쌓인 박스)와 한눈에 구분되도록
앰버 배경 + 너트/볼트 모티프로 그린다. 웹 아이콘(512 좌표)과 같은 도형이다.
"""
import math
import pathlib
from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/res'
SS = 8  # 슈퍼샘플 배율(안티에일리어싱)

# ---- 512 좌표 기준 글리프 (웹 icon.svg 와 같은 도형) ----
NUT_C = (206.0, 308.0)
NUT_R = 126.0
NUT_HOLE = 52.0
BOLT_CX = 361.0
BOLT_HEAD_CY = 140.0
BOLT_HEAD_R = 60.0
BOLT_SHAFT_W = 62.0
BOLT_SHAFT_TOP = 150.0
BOLT_SHAFT_BOTTOM = 436.0
BOLT_THREADS = [336, 362, 388, 414]
BOLT_THREAD_H = 9.0

# 글리프 중심(512 좌표)과 가장 먼 점까지의 거리
GLYPH_CENTER = (255.0, 258.0)
SAFE_RADIUS_DP = 31.0   # 안전 반지름 33dp 안쪽으로 여유 있게


def hex_points(cx, cy, r):
    return [(cx + r * math.cos(math.radians(-90 + 60 * i)), cy + r * math.sin(math.radians(-90 + 60 * i))) for i in range(6)]


def glyph_points():
    pts = []
    pts += hex_points(NUT_C[0], NUT_C[1], NUT_R)
    pts += hex_points(BOLT_CX, BOLT_HEAD_CY, BOLT_HEAD_R)
    pts += [(BOLT_CX - BOLT_SHAFT_W / 2, BOLT_SHAFT_TOP), (BOLT_CX + BOLT_SHAFT_W / 2, BOLT_SHAFT_TOP),
            (BOLT_CX - BOLT_SHAFT_W / 2, BOLT_SHAFT_BOTTOM), (BOLT_CX + BOLT_SHAFT_W / 2, BOLT_SHAFT_BOTTOM)]
    return pts


def draw_glyph(size_px: int, monochrome: bool = False) -> Image.Image:
    """108dp 캔버스에 너트+볼트를 그려 size_px 로 줄인다."""
    w = 108 * SS
    layer = Image.new('RGBA', (w, w), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    far = max(math.hypot(x - GLYPH_CENTER[0], y - GLYPH_CENTER[1]) for x, y in glyph_points())
    k = SAFE_RADIUS_DP / far          # 512 단위 → dp
    u = k * SS                        # 512 단위 → 픽셀
    cx = cy = 54.0 * SS
    white = (255, 255, 255, 255)

    def P(x, y):
        return (cx + (x - GLYPH_CENTER[0]) * u, cy + (y - GLYPH_CENTER[1]) * u)

    # 볼트 머리 + 몸통
    d.polygon([P(x, y) for x, y in hex_points(BOLT_CX, BOLT_HEAD_CY, BOLT_HEAD_R)], fill=white)
    sx0 = BOLT_CX - BOLT_SHAFT_W / 2
    sx1 = BOLT_CX + BOLT_SHAFT_W / 2
    d.rounded_rectangle([*P(sx0, BOLT_SHAFT_TOP), *P(sx1, BOLT_SHAFT_BOTTOM)], radius=10 * u, fill=white)
    # 나사산 홈 — 투명하게 뚫는다
    for ty in BOLT_THREADS:
        d.rounded_rectangle([*P(sx0 + 4, ty), *P(sx1 - 4, ty + BOLT_THREAD_H)], radius=4 * u, fill=(0, 0, 0, 0))
    # 너트 육각형 + 가운데 구멍
    d.polygon([P(x, y) for x, y in hex_points(NUT_C[0], NUT_C[1], NUT_R)], fill=white)
    hx, hy = P(*NUT_C)
    hr = NUT_HOLE * u
    d.ellipse([hx - hr, hy - hr, hx + hr, hy + hr], fill=(0, 0, 0, 0))
    return layer.resize((size_px, size_px), Image.LANCZOS)


def main() -> None:
    far = max(math.hypot(x - GLYPH_CENTER[0], y - GLYPH_CENTER[1]) for x, y in glyph_points())
    print('가장 먼 점 %.1fdp (안전 반지름 33dp)' % SAFE_RADIUS_DP)
    assert SAFE_RADIUS_DP <= 33, '글리프가 adaptive icon 안전 영역을 넘는다'

    sizes = {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}
    for bucket, px in sizes.items():
        out = RES / f'drawable-{bucket}'
        out.mkdir(parents=True, exist_ok=True)
        draw_glyph(px).save(out / 'ic_launcher_foreground.png')
        draw_glyph(px, monochrome=True).save(out / 'ic_launcher_monochrome.png')
    print('아이콘 생성 완료:', ', '.join(sizes))


if __name__ == '__main__':
    main()
