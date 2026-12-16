#!/usr/bin/env python3
"""가계부 v1.0.5 런처 아이콘 — 김진현 님이 보낸 플랫 아이콘(0-ledger-flat-2.png)을 adaptive icon 으로 만든다.

- 배경: 원본 모서리 색을 그대로 써서 단색 배경 레이어로
- 전경: 원본에서 배경색을 지워 흰 글리프만 남긴 PNG(투명 배경, 108dp 캔버스 중앙)
  → 글리프가 차지하는 비율(약 56%)이 adaptive icon 의 안전 영역(66/108dp = 61%) 안에 들어온다
- monochrome: 같은 글리프(안드로이드 13 테마 아이콘에서 시스템이 색을 입힌다)
"""
import pathlib
from collections import Counter
from PIL import Image

SRC = pathlib.Path('/workspace/memory/clones/ab430751-kimjinhyun/pickle/2026-12-03-1219/received/0-ledger-flat-2.png')
RES = pathlib.Path('/workspace/deliverables/ledger-app/app/src/main/res')
OUT = RES / 'drawable-nodpi'

img = Image.open(SRC).convert('RGB')
w, h = img.size
print('source', w, h)

# 배경색 — 모서리 4곳에서 가장 흔한 색
corners = [img.getpixel(p) for p in [(2, 2), (w - 3, 2), (2, h - 3), (w - 3, h - 3)]]
bg = Counter(corners).most_common(1)[0][0]
print('corner colors', corners, '-> bg', bg)

# 글리프 알파 — 배경색과의 거리로 계산(가장자리 안티에일리어싱 유지)
px = img.load()
glyph = Image.new('RGBA', (w, h), (0, 0, 0, 0))
gp = glyph.load()
# 빨강 채널로 가른다 — 배경(청록)은 r≈7~24, 글리프(흰색)는 r≈255 라 경계가 가장 또렷하다.
# (배경에 아주 옅은 명암 변화가 있어 색 거리로 자르면 배경 가장자리가 살아남는다)
lo, hi = 30, 250
for y in range(h):
    for x in range(w):
        r = px[x, y][0]
        if r <= lo:
            continue
        a = 255 if r >= hi else int(round((r - lo) * 255 / (hi - lo)))
        if a < 8:
            continue
        gp[x, y] = (255, 255, 255, a)

# 글리프 경계 상자(투명 여백 잘라 내고 비율 확인)
bbox = glyph.getbbox()
print('glyph bbox', bbox, 'ratio w=%.3f h=%.3f' % ((bbox[2] - bbox[0]) / w, (bbox[3] - bbox[1]) / h))

# adaptive icon 안전 영역 — 108dp 캔버스의 66dp 원(반지름 33dp).
# 글리프의 가장 먼 점이 반지름 32dp 에 오도록 줄여서 어떤 모양의 마스크(원·스퀘어클)에도 잘리지 않게 한다.
import math
cx, cy = w / 2.0, h / 2.0
r_max = max(math.hypot(x - cx, y - cy) for y in range(0, h, 2) for x in range(0, w, 2)
            if glyph.getpixel((x, y))[3] > 16)
scale = 32.0 / (r_max / w * 108.0)
print('glyph r_max = %.1fpx (%.2fdp at full bleed) → scale %.3f' % (r_max, r_max / w * 108, scale))

OUT.mkdir(parents=True, exist_ok=True)
SIZES = { 'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432 }
for name, size in SIZES.items():
    d = RES / ('drawable-' + name)
    d.mkdir(parents=True, exist_ok=True)
    side = int(round(size * scale))
    small = glyph.resize((side, side), Image.LANCZOS)
    canvas = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    canvas.alpha_composite(small, ((size - side) // 2, (size - side) // 2))
    canvas.save(d / 'ic_launcher_foreground.png')
    # monochrome(안드로이드 13 테마 아이콘) — 알파만 쓰고 시스템이 색을 입힌다. 검정 실루엣으로 둔다.
    mono = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    black = Image.new('RGBA', (size, size), (0, 0, 0, 255))
    mono.paste(black, (0, 0), canvas)
    mono.save(d / 'ic_launcher_monochrome.png')
    print('wrote', d / 'ic_launcher_foreground.png', size)

# 미리보기 — 원형·스퀘어클 마스크로 잘리는 곳이 없는지 확인용
from PIL import ImageDraw
for label, mask_ratio in (('full', 1.0), ('circle72', 0.6667), ('squircle72', 0.6667)):
    size = 432
    canvas = Image.new('RGBA', (size, size), bg + (255,))
    side = int(round(size * scale))
    canvas.alpha_composite(glyph.resize((side, side), Image.LANCZOS), ((size - side) // 2, (size - side) // 2))
    if mask_ratio < 1.0:
        m = Image.new('L', (size, size), 0)
        d = ImageDraw.Draw(m)
        box = [(size - int(size * mask_ratio)) // 2] * 2
        box = [box[0], box[1], box[0] + int(size * mask_ratio), box[1] + int(size * mask_ratio)]
        if label == 'circle72':
            d.ellipse(box, fill=255)
        else:
            d.rounded_rectangle(box, radius=int(size * mask_ratio * 0.28), fill=255)
        out = Image.new('RGBA', (size, size), (255, 255, 255, 0))
        out.paste(canvas, (0, 0), m)
        canvas = out
    canvas.convert('RGB').save('/workspace/tmp/icon-preview-%s.png' % label)
print('bg hex #%02X%02X%02X' % bg)
