#!/usr/bin/env python3
"""내장 글꼴 파일의 name 테이블을 전부 찍는다 (v1.0.27 원인 점검용)."""
import sys
from fontTools.ttLib import TTFont

FILES = [
    "NanumSquareRoundR.ttf",
    "NanumSquareRoundB.ttf",
    "Pretendard-Regular.otf",
    "Pretendard-Bold.otf",
    "BMJUA_ttf.ttf",
]

for p in FILES:
    t = TTFont(p, lazy=True)
    kind = "glyf(TrueType)" if "glyf" in t else ("CFF(OpenType)" if "CFF " in t else "?")
    print("==", p, kind)
    for r in t["name"].names:
        try:
            s = r.toUnicode()
        except Exception as e:  # noqa
            s = "<decode error: %s>" % e
        print("   id=%-3d plat=%d enc=%d lang=%#06x  %r"
              % (r.nameID, r.platformID, r.platEncID, r.langID, s))
    os2 = t["OS/2"]
    head = t["head"]
    print("   upem=%d  winAsc=%d winDesc=%d  typoAsc=%d typoDesc=%d  fsSelection=%#06x  macStyle=%#06x"
          % (head.unitsPerEm, os2.usWinAscent, os2.usWinDescent,
             os2.sTypoAscender, os2.sTypoDescender, os2.fsSelection, head.macStyle))
    t.close()
