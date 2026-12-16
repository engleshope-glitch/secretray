#!/usr/bin/env python3
"""원판재고 관리 런처 아이콘 — 겹쳐 쌓은 판재 3장을 단순하게 그린다.

- 배경: 청록 단색(adaptive icon background layer)
- 전경: 흰 판재 3장(투명 배경, 108dp 캔버스). adaptive icon 안전 영역(반지름 33dp) 안에 들어오게 그린다.
- monochrome: 같은 모양(안드로이드 13 테마 아이콘에서 시스템이 색을 입힌다)
"""
import math
import pathlib
from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/res'
SS = 8  # 슈퍼샘플 배율(안티에일리어싱)

# 판재 3장 — (왼쪽, 위, 오른쪽, 아래), 캔버스 108dp 기준
PLATES = [
    (34, 36, 78, 45),
    (31, 50, 75, 59),
    (28, 64, 72, 73),
]


def draw_glyph(size_px: int, color=(255, 255, 255, 255)) -> Image.Image:
    """108dp 캔버스에 판재를 그려 size_px 로 줄인다."""
    big = Image.new('RGBA', (108 * SS, 108 * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    radius = 3 * SS
    for (l, t, r, b) in PLATES:
        d.rounded_rectangle([l * SS, t * SS, r * SS, b * SS], radius=radius, fill=color)
    # 가운데 판재에만 살짝 결(두 줄)을 넣어 판재로 읽히게 한다 — 단색 실루엣에서는 생략.
    if color[3] == 255 and color[:3] == (255, 255, 255):
        for y in (67.0, 69.2):
            d.rounded_rectangle([36 * SS, int(y * SS), 64 * SS, int((y + 1.0) * SS)],
                                radius=int(0.5 * SS), fill=(15, 118, 110, 255))
    return big.resize((size_px, size_px), Image.LANCZOS)


def main() -> None:
    # 안전 영역 확인 — 가장 먼 점이 33dp 안에 있는지
    far = max(math.hypot(x - 54, y - 54) for x in (28, 72, 78, 34) for y in (36, 73))
    print('가장 먼 점 %.1fdp (안전 반지름 33dp)' % far)
    assert far <= 33, '글리프가 adaptive icon 안전 영역을 넘는다'

    sizes = {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}
    for bucket, px in sizes.items():
        out = RES / f'drawable-{bucket}'
        out.mkdir(parents=True, exist_ok=True)
        draw_glyph(px).save(out / 'ic_launcher_foreground.png')
        draw_glyph(px, color=(255, 255, 255, 255)).save(out / 'ic_launcher_monochrome.png')
    print('아이콘 생성 완료:', ', '.join(sizes))


if __name__ == '__main__':
    main()
