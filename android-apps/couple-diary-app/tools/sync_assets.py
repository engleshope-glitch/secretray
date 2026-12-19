#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
웹앱(deliverables/couple-diary/)을 앱 자산(assets/www/)으로 복사한다.

웹앱은 한 글자도 고치지 않고 그대로 넣는다(브리지는 assets/android/bridge.js 로 따로 주입).
  python3 tools/sync_assets.py            # 복사 + 해시 출력
  python3 tools/sync_assets.py --check    # 복사하지 않고 같은지만 확인(다르면 종료코드 1)
"""
import hashlib
import pathlib
import shutil
import sys

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parent                      # deliverables/couple-diary-app
# 기준본은 같은 폴더 옆(deliverables) 또는 저장소들 옆(repos/couple-diary)에 있을 수 있다.
_WEB_CANDIDATES = [
    ROOT.parent / 'couple-diary',
    ROOT.parents[2] / 'couple-diary',
]
WEB = next((p for p in _WEB_CANDIDATES if (p / 'index.html').is_file()), _WEB_CANDIDATES[0])
ASSETS = ROOT / 'app' / 'src' / 'main' / 'assets' / 'www'

FILES = ['index.html', 'manifest.webmanifest', 'sw.js']
ICONS = ['icon.svg', 'icon-192.png', 'icon-512.png', 'icon-maskable-512.png', 'apple-touch-icon.png']
# v1.1.24 · Pretendard Variable 자체 호스팅(v1.1.21) — CSS + woff2 조각 + OFL 을 그대로 번들한다.
FONTS = 'fonts'


def sha256(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with path.open('rb') as fp:
        for block in iter(lambda: fp.read(65536), b''):
            h.update(block)
    return h.hexdigest()


def main() -> int:
    check = '--check' in sys.argv
    if not (WEB / 'index.html').is_file():
        print('웹앱 기준본이 없습니다:', WEB)
        return 1
    rows = []
    for name in FILES:
        src = WEB / name
        dst = ASSETS / name
        if not src.is_file():
            print('  (없음) ' + name)
            continue
        same = dst.is_file() and sha256(src) == sha256(dst)
        rows.append((name, sha256(src), same))
        if not check and not same:
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)
    for name in ICONS:
        src = WEB / 'icons' / name
        dst = ASSETS / 'icons' / name
        if not src.is_file():
            continue
        same = dst.is_file() and sha256(src) == sha256(dst)
        rows.append(('icons/' + name, sha256(src), same))
        if not check and not same:
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)

    font_dir = WEB / FONTS
    if font_dir.is_dir():
        for src in sorted(font_dir.iterdir()):
            if not src.is_file():
                continue
            dst = ASSETS / FONTS / src.name
            same = dst.is_file() and sha256(src) == sha256(dst)
            rows.append((FONTS + '/' + src.name, sha256(src), same))
            if not check and not same:
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(src, dst)

    stale = [r for r in rows if not r[2]]
    for name, digest, same in rows:
        print(('  = ' if same else '  > ') + name + '  ' + digest)
    if check:
        if stale:
            print('\n자산이 기준본과 다릅니다: ' + ', '.join(r[0] for r in stale))
            return 1
        print('\n모든 자산이 기준본과 같습니다.')
        return 0
    print('\n복사 완료 · 바뀐 파일 %d개' % len(stale))
    return 0


if __name__ == '__main__':
    sys.exit(main())
