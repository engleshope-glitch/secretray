#!/usr/bin/env python3
"""원판재고 관리 런처 아이콘 — 넓고 얇은 알루미늄 복합판넬 판재 3장이 어긋나 겹쳐 쌓인 모습.

- 배경: 청록 단색(adaptive icon background layer, colors.xml `#0F766E`)
- 전경: 기울여 본 판재 3장(윗면 + 아랫면 두께 밴드). 108dp 캔버스 중심에 두고
  가장 먼 꼭짓점이 반지름 31dp(안전 영역 33dp 안)에 오도록 맞춘다.
- monochrome: 같은 모양의 단색(알파) 실루엣. 앞 판재 둘레에 투명 간격을 두어
  판재가 겹쳐 쌓인 게 보이게 한다(안드로이드 13 테마 아이콘에서 시스템이 색을 입힌다).

2026-12-19 2차 수정: 김진현님 "복합판넬은 코일이 아니고 평판 판재" 지적에 따라
동심원 코일 모티프를 평판 판재 3장 모티프로 교체(틸 배경은 유지).
"""
import math
import pathlib

from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/res'
SS = 8  # 슈퍼샘플 배율(안티에일리어싱)

# 512 좌표 판재 3장: (x, y, alpha_top) — 뒤(위) → 앞(아래) 순, 캔버스 중심 = (256, 256)
W, H, SHEAR, THICK = 310, 100, 40, 20
SHEETS = [
    (108, 104, 200),
    (81, 196, 228),
    (54, 288, 255),
]


def poly_top(x, y):
    return [(x + SHEAR, y), (x + W + SHEAR, y), (x + W, y + H), (x, y + H)]


def poly_front(x, y):
    return [(x, y + H), (x + W, y + H), (x + W, y + H + THICK), (x, y + H + THICK)]


def poly_sheet(x, y):
    """윗면 + 두께 밴드를 합친 한 장의 판재 육각형."""
    return [(x + SHEAR, y), (x + W + SHEAR, y), (x + W, y + H),
            (x + W, y + H + THICK), (x, y + H + THICK), (x, y + H)]


def offset_convex(poly, g):
    """볼록 다각형을 바깥쪽으로 g만큼 넓힌 다각형(모서리 선 교점)."""
    n = len(poly)
    area = sum(poly[i][0] * poly[(i + 1) % n][1] - poly[(i + 1) % n][0] * poly[i][1] for i in range(n))
    sign = 1.0 if area > 0 else -1.0
    lines = []
    for i in range(n):
        x1, y1 = poly[i]
        x2, y2 = poly[(i + 1) % n]
        dx, dy = x2 - x1, y2 - y1
        ln = math.hypot(dx, dy)
        nx, ny = sign * dy / ln, -sign * dx / ln
        lines.append((x1 + nx * g, y1 + ny * g, dx, dy))
    out = []
    for i in range(n):
        ax, ay, adx, ady = lines[i - 1]
        bx, by, bdx, bdy = lines[i]
        den = adx * bdy - ady * bdx
        t = ((bx - ax) * bdy - (by - ay) * bdx) / den
        out.append((ax + adx * t, ay + ady * t))
    return out


GLYPH_RADIUS = max(
    math.hypot(px - 256, py - 256)
    for x, y, _ in SHEETS
    for px, py in poly_top(x, y) + poly_front(x, y)
)


def draw_glyph(size_px: int, monochrome: bool = False) -> Image.Image:
    """108dp 캔버스에 판재 3장을 그려 size_px 로 줄인다(안전 반지름 31dp)."""
    w = size_px * SS
    dp_px = w / 108.0
    s = (31.0 / GLYPH_RADIUS) * dp_px  # 512 단위 → 픽셀
    layer = Image.new('RGBA', (w, w), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    ox = oy = w / 2 - 256 * s

    def map_pts(pts):
        return [(ox + px * s, oy + py * s) for px, py in pts]

    for i, (x, y, a) in enumerate(SHEETS):
        if monochrome:
            if i > 0:
                d.polygon(map_pts(offset_convex(poly_sheet(x, y), 4.5)), fill=(0, 0, 0, 0))
            d.polygon(map_pts(poly_sheet(x, y)), fill=(255, 255, 255, 255))
        else:
            d.polygon(map_pts(poly_front(x, y)), fill=(255, 255, 255, int(a * 0.5)))
            d.polygon(map_pts(poly_top(x, y)), fill=(255, 255, 255, a))
    return layer.resize((size_px, size_px), Image.LANCZOS)


def main() -> None:
    far_dp = 31.0
    print('가장 먼 점 %.1fdp (안전 반지름 33dp)' % far_dp)
    assert far_dp <= 33, '글리프가 adaptive icon 안전 영역을 넘는다'

    sizes = {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}
    for bucket, px in sizes.items():
        out = RES / f'drawable-{bucket}'
        out.mkdir(parents=True, exist_ok=True)
        draw_glyph(px).save(out / 'ic_launcher_foreground.png')
        draw_glyph(px, monochrome=True).save(out / 'ic_launcher_monochrome.png')
    print('아이콘 생성 완료:', ', '.join(sizes))


if __name__ == '__main__':
    main()
