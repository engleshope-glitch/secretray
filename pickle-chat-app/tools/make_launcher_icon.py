#!/usr/bin/env python3
"""🥒 피클 단톡방 런처 아이콘 — 초록 바탕에 흰 말풍선, 그 안에 오이(피클) 하나.

- adaptive icon: 배경은 단색(#12945A), 전경은 투명 배경의 말풍선+피클(108dp 캔버스).
  안전 영역(중심 반지름 33dp) 안에 들어오게 그린다.
- monochrome: 같은 모양(안드로이드 13 테마 아이콘이 시스템 색을 입힌다). 피클은 뚫린 구멍.
- Android 7.x 용 레거시 mipmap(ic_launcher / ic_launcher_round)도 같이 만든다.

실행: python3 tools/make_launcher_icon.py
"""
import math
import pathlib

from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/res'
SS = 8  # 슈퍼샘플 배율(안티에일리어싱)
BRAND = (18, 148, 90, 255)
WHITE = (255, 255, 255, 255)
CLEAR = (0, 0, 0, 0)

DENSITIES = {'mdpi': 1.0, 'hdpi': 1.5, 'xhdpi': 2.0, 'xxhdpi': 3.0, 'xxxhdpi': 4.0}

# 108dp 캔버스 기준 도형 (안전 영역 안)
BUBBLE = (24, 24, 84, 76)          # 말풍선 둥근 사각형
BUBBLE_R = 17
TAIL = [(37, 74), (37, 88), (55, 74)]
PICKLE_CENTER = (54.0, 50.0)
PICKLE_W, PICKLE_H = 13.0, 39.0    # 회전 전 타원(가로, 세로)
PICKLE_ANGLE = -32                 # 도(반시계)
BUMPS = 11


def pickle_layer(color, hole=False):
    """회전한 오이 한 개를 담은 108dp 캔버스(투명 배경)."""
    big = Image.new('RGBA', (108 * SS, 108 * SS), CLEAR)
    layer = Image.new('RGBA', (300, 300), CLEAR)
    d = ImageDraw.Draw(layer)
    cx = cy = 150
    w = PICKLE_W * SS
    h = PICKLE_H * SS
    paint = CLEAR if hole else color
    d.ellipse([cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2], fill=paint)
    # 오이 돌기 — 몸통 좌우에 작은 원
    for i in range(BUMPS):
        t = -0.36 + 0.72 * (i / (BUMPS - 1))
        y = cy + t * h * 0.5
        x_off = w * 0.50
        r = 1.9 * SS
        for sign in (-1, 1):
            d.ellipse([cx + sign * x_off - r, y - r, cx + sign * x_off + r, y + r], fill=paint)
    # 꼭지
    stem_w = 4 * SS
    stem_h = 6 * SS
    d.rounded_rectangle(
        [cx - stem_w / 2, cy - h / 2 - stem_h * 0.55, cx + stem_w / 2, cy - h / 2 + stem_h * 0.45],
        radius=1.6 * SS,
        fill=paint,
    )
    layer = layer.rotate(PICKLE_ANGLE, resample=Image.BICUBIC, center=(cx, cy))
    big.paste(layer, (int(PICKLE_CENTER[0] * SS) - cx, int(PICKLE_CENTER[1] * SS) - cy), layer)
    return big


def foreground(hole=False) -> Image.Image:
    """흰 말풍선 + 오이(또는 오이가 뚫린 말풍선)."""
    big = Image.new('RGBA', (108 * SS, 108 * SS), CLEAR)
    d = ImageDraw.Draw(big)
    d.rounded_rectangle(
        [BUBBLE[0] * SS, BUBBLE[1] * SS, BUBBLE[2] * SS, BUBBLE[3] * SS],
        radius=BUBBLE_R * SS,
        fill=WHITE,
    )
    d.polygon([(x * SS, y * SS) for (x, y) in TAIL], fill=WHITE)
    pickle = pickle_layer(BRAND, hole=hole)
    if hole:
        # 말풍선에서 오이 모양을 오려 낸다(구멍).
        mask = pickle.split()[3]
        solid = Image.new('RGBA', big.size, WHITE)
        solid.putalpha(mask)
        # 흰색만 지우고 나머지 말풍선은 그대로: 오이 영역의 알파를 0 으로
        px = big.load()
        mp = mask.load()
        for y in range(big.size[1]):
            for x in range(big.size[0]):
                if mp[x, y] > 0:
                    r, g, b, a = px[x, y]
                    px[x, y] = (r, g, b, 0)
    else:
        big.alpha_composite(pickle)
    return big


def legacy_icon(size_px: int, round_shape: bool) -> Image.Image:
    """레거시 아이콘 — 초록 바탕(둥근 사각/원) 위에 말풍선+오이."""
    big = Image.new('RGBA', (108 * SS, 108 * SS), CLEAR)
    d = ImageDraw.Draw(big)
    if round_shape:
        d.ellipse([0, 0, 108 * SS, 108 * SS], fill=BRAND)
    else:
        d.rounded_rectangle([0, 0, 108 * SS, 108 * SS], radius=24 * SS, fill=BRAND)
    icon = foreground()
    # 레거시는 가장자리가 잘리지 않게 조금 줄여 가운데 놓는다.
    scaled = icon.resize((int(108 * SS * 0.82), int(108 * SS * 0.82)), Image.LANCZOS)
    off = (108 * SS - scaled.size[0]) // 2
    big.alpha_composite(scaled, (off, off))
    return big.resize((size_px, size_px), Image.LANCZOS)


def main() -> None:
    fg = foreground()
    mono = foreground(hole=True)
    for name, scale in DENSITIES.items():
        fg_size = int(round(108 * scale))
        (RES / f'drawable-{name}').mkdir(parents=True, exist_ok=True)
        fg.resize((fg_size, fg_size), Image.LANCZOS).save(
            RES / f'drawable-{name}/ic_launcher_foreground.png')
        mono.resize((fg_size, fg_size), Image.LANCZOS).save(
            RES / f'drawable-{name}/ic_launcher_monochrome.png')

        legacy = int(round(48 * scale))
        (RES / f'mipmap-{name}').mkdir(parents=True, exist_ok=True)
        legacy_icon(legacy, False).save(RES / f'mipmap-{name}/ic_launcher.png')
        legacy_icon(legacy, True).save(RES / f'mipmap-{name}/ic_launcher_round.png')
        print(f'{name}: foreground {fg_size}px, legacy {legacy}px')
    preview = pathlib.Path(__file__).resolve().parents[1] / 'docs/아이콘-미리보기.png'
    preview.parent.mkdir(parents=True, exist_ok=True)
    fg.save(preview)
    print('완료')


if __name__ == '__main__':
    main()
