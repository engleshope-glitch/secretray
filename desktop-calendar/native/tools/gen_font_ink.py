#!/usr/bin/env python3
"""내장 글씨체별 **막대 글자 잉크 높이 표**를 만든다 (v1.0.26).

왜 필요한가
-----------
달력 칸의 일정 막대 높이·위아래 여백은 '그 글씨체가 실제로 칠하는 줄 수(잉크)'에서
거꾸로 잡는다(v1.0.25 — 115% 잘림). 그런데 글씨체마다 같은 글자 크기에서도 잉크가
1~3줄 다르다. 나눔스퀘어라운드 표만 있으면 다른 글씨체를 고를 때 막대가 좁아 글자가
테두리에 닿거나, 반대로 남는다.

어떻게 재나
----------
1. 글씨체 파일을 PIL(FreeType)로 글자 크기 px 마다 그려, **한 글자씩** 잉크의
   위(베이스라인 위)·아래(베이스라인 아래) 범위를 잰다 → worstUp + worstDown.
2. FreeType 은 'px = em' 으로 그리지만 GDI 는 `lfHeight=-px` 일 때 **셀 높이**
   (OS/2 usWinAscent + usWinDescent)를 px 로 맞춘다 → GDI 의 em 은 px·upem/셀 이다.
   그래서 잰 값에 `upem/셀` 을 곱해 **GDI 기준**으로 옮긴다.
3. 반올림으로 1줄이 모자라지 않게 **올림 + 1줄** 안전 여백을 둔다.
   (나눔스퀘어라운드는 v1.0.25 에서 실기기로 검증한 표를 그대로 쓴다 — 회귀 없음)

  python3 native/tools/gen_font_ink.py            # 표를 찍는다
  python3 native/tools/gen_font_ink.py --check     # font_core.h 의 표와 대조(검사용)
"""
import pathlib
import sys

from PIL import Image, ImageDraw, ImageFont
from fontTools.ttLib import TTFont

ROOT = pathlib.Path(__file__).resolve().parents[1]          # native/
ASSETS = ROOT / "assets"

MIN_PX, MAX_PX = 8, 48

# 일정 제목에 실제로 들어오는 글자 — 받침·겹받침·ㅜ·ㅠ·ㅁ·ㅇ, 숫자, 기호, 이모지 대체 글자
SAMPLE = (
    "경형인의초원판입고휴무월급자기치과예약김장담그기정기점검회의"
    "뷁흙뚫꿿닮쌌없앉젊핥몫뷔쉬위유규뉴듀류튜표효묘요용옹왕왜외웨"
    "가나다라마바사아자차카타파하거너더러머버서어저처커터퍼허"
    "0123456789년월일시분~-·:,.()[]{}<>+★♥☆※→←↑↓％%"
)


def font_cell(path):
    """(upem, 셀 높이 = usWinAscent + usWinDescent)"""
    t = TTFont(str(path), fontNumber=0)
    upem = t["head"].unitsPerEm
    o = t["OS/2"]
    cell = int(o.usWinAscent) + int(o.usWinDescent)
    t.close()
    return upem, max(1, cell)


def worst_ink(path, px):
    """그 크기에서 한 글자가 차지하는 가장 큰 잉크 높이(FreeType px 기준)."""
    f = ImageFont.truetype(str(path), px)
    asc, desc = f.getmetrics()
    base = asc + 2 * px
    h = asc + desc + 4 * px
    worst = 0
    for ch in SAMPLE:
        im = Image.new("L", (px * 3, h), 0)
        ImageDraw.Draw(im).text((px, base - asc), ch, font=f, fill=255)
        bb = im.getbbox()
        if not bb:
            continue
        worst = max(worst, bb[3] - bb[1])
    return worst


def table(path):
    upem, cell = font_cell(path)
    ratio = upem / cell
    rows = []
    for px in range(MIN_PX, MAX_PX + 1):
        gdi = worst_ink(path, px) * ratio
        rows.append(int(-(-gdi // 1)) + 1 if gdi > 0 else px + 2)   # ceil + 1줄
    return rows, upem, cell


FACES = [
    # (id, 표시 이름, 파일)
    (1, "Pretendard", ASSETS / "Pretendard-Regular.otf"),
    (2, "배달의민족 주아", ASSETS / "BMJUA_ttf.ttf"),
]


def c_array(name, rows):
    out = [f"inline const unsigned char {name}[] = {{"]
    for i in range(0, len(rows), 16):
        out.append("    " + ", ".join(f"{v:2d}" for v in rows[i:i + 16]) + ",")
    out.append("};")
    return "\n".join(out)


def main():
    if "--check" in sys.argv:
        sys.path.insert(0, str(ROOT / "src"))
        src = (ROOT / "src" / "font_core.h").read_text(encoding="utf-8")
        bad = 0
        for fid, name, path in FACES:
            rows, _, _ = table(path)
            key = f"kInk{fid}"
            line = next((l for l in src.splitlines() if key in l and "[]" in l), "")
            nums = [int(x) for x in line.replace("{", " ").replace("}", " ").replace(",", " ").split()
                    if x.isdigit()]
            if nums != rows:
                print(f"!! {name} 표가 파일과 다릅니다\n   파일: {nums}\n   새로: {rows}")
                bad += 1
            else:
                print(f"  {name:16s} 표 일치 ({len(rows)}개)")
        return 1 if bad else 0
    for fid, name, path in FACES:
        rows, upem, cell = table(path)
        print(f"// {name} — upem {upem}, 셀 {cell} (GDI 보정 {upem / cell:.3f})")
        print(c_array(f"kInk{fid}", rows))
        print()
    return 0


if __name__ == "__main__":
    sys.exit(main())
