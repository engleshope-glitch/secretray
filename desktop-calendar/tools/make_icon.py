#!/usr/bin/env python3
"""DesktopCalendar 아이콘 생성 — indigo 바탕에 흰 달력 + 파란 책갈피."""
import pathlib

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "native" / "assets" / "desktop_calendar.ico"
SIZE = 256


def rounded(draw, box, radius, fill):
    draw.rounded_rectangle(box, radius=radius, fill=fill)


def make(size):
    s = size / 256.0
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    rounded(d, [0, 0, size - 1, size - 1], int(56 * s), (62, 56, 200, 255))
    # 달력 몸체
    rounded(d, [int(58 * s), int(46 * s), int(198 * s), int(212 * s)], int(20 * s), (254, 254, 254, 255))
    # 위쪽 머리 띠
    rounded(d, [int(58 * s), int(46 * s), int(198 * s), int(96 * s)], int(18 * s), (255, 255, 255, 255))
    # 고리
    d.rectangle([int(84 * s), int(30 * s), int(98 * s), int(66 * s)], fill=(254, 254, 254, 255))
    d.rectangle([int(158 * s), int(30 * s), int(172 * s), int(66 * s)], fill=(254, 254, 254, 255))
    # 날짜 칸
    left, top, cell, gap = int(76 * s),int(112 * s), int(22 * s), int(9 * s)
    for row in range(3):
        for col in range(3):
            x = left + col * (cell + gap)
            y = top + row * (cell + gap)
            if row == 0 and col == 1:
                d.rounded_rectangle([x, y, x + cell, y + cell], radius=int(5 * s), fill=(62, 56, 200, 255))
            else:
                d.rounded_rectangle([x, y, x + cell, y + cell], radius=int(5 * s), fill=(226, 228, 246, 255))
    # 책갈피
    d.polygon(
        [
            (int(150 * s), int(40 * s)),
            (int(178 * s), int(40 * s)),
            (int(178 * s), int(78 * s)),
            (int(164 * s), int(66 * s)),
            (int(150 * s), int(78 * s)),
        ],
        fill=(85, 166, 246, 255),
    )
    return img


def main():
    OUT.parent.mkdir(parents=True, exist_ok=True)
    base = make(SIZE)
    base.save(OUT, format="ICO", sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    print("wrote", OUT)


if __name__ == "__main__":
    main()
