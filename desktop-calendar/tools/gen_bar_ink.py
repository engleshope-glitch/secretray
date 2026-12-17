#!/usr/bin/env python3
"""v1.0.25 — 달력 막대 글자의 **잉크 높이 표**를 만든다.

막대 높이는 "글자 px + 고정 여백"이 아니라 **실제로 칠해지는 줄 수(잉크)** 에서 거꾸로 정해야
글자 크기(85·100·115·130%)와 DPI(96~240) 어느 조합에서도 잘리지 않는다. v1.0.24 는
`글자 + 5px` 로 잡았는데, 나눔스퀘어라운드의 잉크는 같은 px 라도 글자에 따라 1~2줄 더 나온다
(10px → 10줄, **11px → 12줄**). 그래서 115%(10px×1.15 = 11.5 → 11px)에서만 막대(16px)가
모자랐다 — 실기기 제보와 같은 자리다.

이 스크립트는 앱·미리보기가 같은 값을 쓰도록, 글꼴 파일에서 **px 별 잉크 높이**를 재어
C++ 표(`view_core.h` 의 kBarInkRows)로 출력한다.

  · 잰 대상 = 실기기에서 실제로 쓰는 제목들(한글 받침·ㅜ·ㅠ·이모지·라틴 내림·숫자·시각)
  · 잉크 = PIL 로 그린 뒤 안티앨리어싱까지 포함한 줄 수와 글꼴 bbox 줄 수 중 큰 쪽
  · GDI 는 lfHeight=-px 일 때 em 이 px 의 약 90.5%(어센트 850·디센트 255/1000)라
    실제 앱의 잉크는 이 표보다 크지 않다 → 표는 **안전한 쪽(넉넉한 쪽)** 이다.
  · 표는 단조 증가로 다듬는다(같은 글자 크기에서 막대가 들쭉날쭉하지 않게).

  python3 tools/gen_bar_ink.py            # 표를 표준출력
  python3 tools/gen_bar_ink.py --write    # view_core.h 의 kBarInkRows 를 고쳐 쓴다
"""
import pathlib
import re
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parents[1]        # deliverables/desktop-calendar
FONT = ROOT / "native" / "assets" / "NanumSquareRoundR.ttf"
VIEW = ROOT / "native" / "src" / "view_core.h"

MIN_PX, MAX_PX = 8, 48
REF = [
    "경형 인의초 원판 입고", "휴무", "월급", "자기♥️", "관리감독자 교육",
    "광주 광산구 우산동", "뉴욕 출장", "gjipqy", "08:30", "★ 세미나", "H워크숍",
]


def ink_rows(size):
    font = ImageFont.truetype(str(FONT), size)
    best = 0
    for text in REF:
        img = Image.new("L", (700, 120), 0)
        ImageDraw.Draw(img).text((5, 30), text, font=font, fill=255)
        rows = np.where((np.asarray(img) > 20).any(axis=1))[0]
        drawn = int(rows.max() - rows.min() + 1) if len(rows) else 0
        bb = font.getbbox(text)
        best = max(best, drawn, int(bb[3] - bb[1]))
    return best


def table():
    out = {}
    prev = 0
    for px in range(MIN_PX, MAX_PX + 1):
        v = max(ink_rows(px), prev, px)      # 단조 증가 · 최소 글자 px
        out[px] = v
        prev = v
    return out


def emit(tab):
    lines = []
    for start in range(MIN_PX, MAX_PX + 1, 16):
        chunk = [tab[p] for p in range(start, min(start + 16, MAX_PX + 1))]
        lines.append("    " + ", ".join("%2d" % v for v in chunk) + ",")
    return "\n".join(lines)


def main():
    tab = table()
    if "--write" not in sys.argv:
        for px in range(MIN_PX, MAX_PX + 1):
            print(px, tab[px])
        print("\n// C++ 표 (px %d~%d)" % (MIN_PX, MAX_PX))
        print(emit(tab))
        return 0

    src = VIEW.read_text(encoding="utf-8")
    new = emit(tab)
    src2, n = re.subn(r"(static const unsigned char kBarInkRows\[\] = \{\n)(?:.*?\n)(\};)",
                      lambda m: m.group(1) + new + "\n" + m.group(2), src, flags=re.S)
    if n != 1:
        print("!! kBarInkRows 표를 찾지 못했습니다 (%d)" % n)
        return 1
    VIEW.write_text(src2, encoding="utf-8")
    print("view_core.h 갱신 — px %d~%d" % (MIN_PX, MAX_PX))
    return 0


if __name__ == "__main__":
    sys.exit(main())
