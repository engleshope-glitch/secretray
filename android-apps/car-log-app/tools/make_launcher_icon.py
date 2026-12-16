#!/usr/bin/env python3
"""차계부 런처 아이콘 — 파란 바탕에 흰 승용차 실루엣 하나.

- adaptive icon: 배경은 단색(#2E6BE6), 전경은 투명 배경의 흰 차(108dp 캔버스).
  안전 영역(중심 반지름 33dp) 안에 들어오게 그린다.
- monochrome: 같은 모양(안드로이드 13 테마 아이콘에서 시스템이 색을 입힌다).
- Android 7.x 용 레거시 mipmap(ic_launcher / ic_launcher_round)도 같이 만든다.

실행: python3 tools/make_launcher_icon.py
"""
import math
import pathlib

from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/res'
SS = 8  # 슈퍼샘플 배율(안티에일리어싱)
BRAND = (46, 107, 230, 255)
WHITE = (255, 255, 255, 255)
CLEAR = (0, 0, 0, 0)

DENSITIES = {'mdpi': 1.0, 'hdpi': 1.5, 'xhdpi': 2.0, 'xxhdpi': 3.0, 'xxxhdpi': 4.0}

# 108dp 캔버스 기준 도형
ROOF = (36, 32, 72, 47)
BODY = (27, 44, 81, 66)
WINDOW = (42, 36, 66, 44)
WHEELS = [(41, 68, 8.0), (67, 68, 8.0)]
HUBS = 3.2


def car_canvas() -> Image.Image:
    """108dp × SS 크기의 투명 캔버스에 차를 그린다. 바퀴는 도넛 모양."""
    big = Image.new('RGBA', (108 * SS, 108 * SS), CLEAR)
    d = ImageDraw.Draw(big)

    def rr(box, radius, color):
        d.rounded_rectangle([box[0] * SS, box[1] * SS, box[2] * SS, box[3] * SS],
                            radius=radius * SS, fill=color)

    rr(ROOF, 7, WHITE)
    rr(BODY, 9, WHITE)
    rr(WINDOW, 2, CLEAR)
    for (cx, cy, rad) in WHEELS:
        d.ellipse([(cx - rad) * SS, (cy - rad) * SS, (cx + rad) * SS, (cy + rad) * SS], fill=WHITE)
    for (cx, cy, _rad) in WHEELS:
        d.ellipse([(cx - HUBS) * SS, (cy - HUBS) * SS, (cx + HUBS) * SS, (cy + HUBS) * SS], fill=CLEAR)
    return big


def draw_car(size_px: int) -> Image.Image:
    return car_canvas().resize((size_px, size_px), Image.LANCZOS)


def legacy_icon(size_px: int, round_shape: bool, scale: float = 0.7) -> Image.Image:
    """레거시 아이콘 — 파란 바탕(둥근 사각/원) 위에 흰 차."""
    big = Image.new('RGBA', (108 * SS, 108 * SS), CLEAR)
    d = ImageDraw.Draw(big)
    if round_shape:
        d.ellipse([0, 0, 108 * SS, 108 * SS], fill=BRAND)
    else:
        d.rounded_rectangle([0, 0, 108 * SS, 108 * SS], radius=23 * SS, fill=BRAND)
    gw = int(108 * SS * scale)
    glyph = car_canvas().resize((gw, gw), Image.LANCZOS)
    off = (108 * SS - gw) // 2
    big.alpha_composite(glyph, (off, off))
    return big.resize((size_px, size_px), Image.LANCZOS)


def check_safe_zone() -> float:
    far = 0.0
    for (x, y) in [(ROOF[0], ROOF[1]), (ROOF[2], ROOF[1]), (BODY[0], BODY[3]), (BODY[2], BODY[3])]:
        far = max(far, math.hypot(x - 54, y - 54))
    for (cx, cy, rad) in WHEELS:
        for (dx, dy) in [(-rad, rad), (rad, rad), (0, rad)]:
            far = max(far, math.hypot(cx + dx - 54, cy + dy - 54))
    return far


def main() -> None:
    far = check_safe_zone()
    if far > 33:
        raise SystemExit(f'아이콘이 adaptive 안전 영역을 벗어났습니다: {far:.1f}dp > 33dp')
    for name, scale in DENSITIES.items():
        dd = RES / f'drawable-{name}'
        dd.mkdir(parents=True, exist_ok=True)
        draw_car(int(108 * scale)).save(dd / 'ic_launcher_foreground.png')
        draw_car(int(108 * scale)).save(dd / 'ic_launcher_monochrome.png')

        mm = RES / f'mipmap-{name}'
        mm.mkdir(parents=True, exist_ok=True)
        legacy_icon(int(48 * scale), round_shape=False).save(mm / 'ic_launcher.png')
        legacy_icon(int(48 * scale), round_shape=True).save(mm / 'ic_launcher_round.png')
        print(f'{name}: foreground {int(108 * scale)}px, legacy {int(48 * scale)}px')
    print(f'안전 영역 최대 반지름 {far:.1f}dp (기준 33dp)')


if __name__ == '__main__':
    main()
