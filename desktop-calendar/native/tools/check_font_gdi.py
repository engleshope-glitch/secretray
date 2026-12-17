#!/usr/bin/env python3
"""내장 글꼴 파일이 GDI 에 등록될 수 있는 형식인지 점검한다 (v1.0.27).

AddFontMemResourceEx 는 다음 경우 실패한다(실측 보고들):
  · OpenType CFF(OTTO) 인데 GSUB 에 세로쓰기 기능(vert/vrt2)이 있는데 vhea/vmtx 가 없다
  · glyf(TrueType) 도 CFF 도 아닌 파일
그래서 파일마다 sfnt 태그·테이블 목록·세로쓰기 조합을 확인한다.
"""
import sys
import pathlib
from fontTools.ttLib import TTFont

ASSETS = pathlib.Path(__file__).resolve().parents[1] / "assets"
FILES = ["NanumSquareRoundR.ttf", "NanumSquareRoundB.ttf",
         "Pretendard-Regular.otf", "Pretendard-Bold.otf", "BMJUA_ttf.ttf"]

bad = 0
for name in FILES:
    p = ASSETS / name
    t = TTFont(p, lazy=True)
    tags = set(t.keys())
    sfnt = "TrueType(glyf)" if "glyf" in tags else ("OpenType CFF" if "CFF " in tags else "알 수 없음")
    gsub_vert = False
    if "GSUB" in tags:
        g = t["GSUB"].table
        feats = set()
        try:
            if g.FeatureList:
                for fr in g.FeatureList.FeatureRecord:
                    feats.add(fr.FeatureTag)
        except Exception:
            pass
        gsub_vert = bool(feats & {"vert", "vrt2"})
    has_v = "vhea" in tags and "vmtx" in tags
    risk = ""
    if sfnt == "OpenType CFF" and gsub_vert and not has_v:
        risk = "  <-- GSUB vert/vrt2 + vhea/vmtx 없음 → AddFontMemResourceEx 실패 위험"
        bad += 1
    print(f"{name:26s} {sfnt:15s} vert/vrt2={'Y' if gsub_vert else 'N'} vhea/vmtx={'Y' if has_v else 'N'}"
          f" tables={len(tags)}{risk}")
    t.close()

print("위험 파일:", bad)
sys.exit(1 if bad else 0)
