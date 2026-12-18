#!/usr/bin/env python3
"""원판재고 관리 런처 아이콘 — 알루미늄 복합판넬 원판(코일)의 동심원을 단순하게 그린다.

- 배경: 청록 단색(adaptive icon background layer, colors.xml `#0F766E`)
- 전경: 흰 동심원 3겹(투명 배경, 108dp 캔버스). adaptive icon 안전 영역(반지름 33dp) 안에 들어오게 그린다.
- monochrome: 같은 모양의 단색(알파) 실루엣(안드로이드 13 테마 아이콘에서 시스템이 색을 입힌다)

2026-12-19 구분 리디자인: 자재관리(파란 쌓인 박스)와 헷갈리지 않게
원판재고는 청록 배경 + 동그란 원판(동심원)으로 바꿨다.
"""
import math
import pathlib
from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/res'
SS = 8  # 슈퍼샘플 배율(안티에일리어싱)

# 동심원 3겹 — (바깥 반지름, 안쪽 반지름, 알파), 108dp 캔버스 중심 (54, 54) 기준
# 웹 아이콘(512 좌표 170/112, 88/50, 28)을 안전 반지름 31dp에 맞춰 축소한 비율.
RINGS = [
    (31.0, 20.4, 255),
    (16.0, 9.1, 217),
    (5.1, 0.0, 179),
]


def draw_glyph(size_px: int, monochrome: bool = False) -> Image.Image:
    """108dp 캔버스에 동심원을 그려 size_px 로 줄인다."""
    big = Image.new('RGBA', (108 * SS, 108 * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    cx = cy = 54 * SS
    for r_out, r_in, alpha in RINGS:
        a = 255 if monochrome else alpha
        ro, ri = r_out * SS, r_in * SS
        d.ellipse([cx - ro, cy - ro, cx + ro, cy + ro], fill=(255, 255, 255, a))
        if ri > 0:
            d.ellipse([cx - ri, cy - ri, cx + ri, cy + ri], fill=(0, 0, 0, 0))
    return big.resize((size_px, size_px), Image.LANCZOS)


def main() -> None:
    # 안전 영역 확인 — 가장 먼 점이 33dp 안에 있는지
    far = max(r_out for r_out, _, _ in RINGS)
    print('가장 먼 점 %.1fdp (안전 반지름 33dp)' % far)
    assert far <= 33, '글리프가 adaptive icon 안전 영역을 넘는다'

    sizes = {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}
    for bucket, px in sizes.items():
        out = RES / f'drawable-{bucket}'
        out.mkdir(parents=True, exist_ok=True)
        draw_glyph(px).save(out / 'ic_launcher_foreground.png')
        draw_glyph(px, monochrome=True).save(out / 'ic_launcher_monochrome.png')
    print('아이콘 생성 완료:', ', '.join(sizes))


if __name__ == '__main__':
    main()
