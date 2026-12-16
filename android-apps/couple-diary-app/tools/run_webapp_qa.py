#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
웹앱 기준본(`deliverables/couple-diary/qa/run_qa.py`, Chromium E2E)을
앱에 들어간 자산(assets/www)에 그대로 돌린다.

앱 자산에는 서버용 SQL(`couple-supabase.sql`)이 들어가지 않으므로(웹 배포 폴더에만 있음),
그 검사만 기준본 폴더의 파일을 읽도록 바꾼다. 나머지 검사는 앱에 들어간 파일 그대로 돌린다.

  python3 tools/run_webapp_qa.py
  QA_ROOT=<폴더> python3 tools/run_webapp_qa.py
"""
import os
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
APP = HERE.parent
WEB = APP.parent / 'couple-diary'
QA = WEB / 'qa' / 'run_qa.py'
ROOT = pathlib.Path(os.environ.get('QA_ROOT') or (APP / 'app' / 'src' / 'main' / 'assets' / 'www'))
SHOTS = pathlib.Path(os.environ.get('QA_SHOTS') or (HERE / 'qa-out' / 'webapp'))
REPORT = pathlib.Path(os.environ.get('QA_REPORT') or (HERE / 'qa-out' / 'webapp-결과.md'))
SHOTS.mkdir(parents=True, exist_ok=True)
REPORT.parent.mkdir(parents=True, exist_ok=True)

src = QA.read_text(encoding='utf-8')
patches = [
    ('ROOT = pathlib.Path(__file__).resolve().parents[1]', 'ROOT = pathlib.Path(%r)' % str(ROOT)),
    ("SHOTS = ROOT / 'qa' / 'screenshots'", 'SHOTS = pathlib.Path(%r)' % str(SHOTS)),
    ("(ROOT / 'qa' / '결과.md').write_text", '(pathlib.Path(%r)).write_text' % str(REPORT)),
    # 앱 자산에는 없는 서버 SQL 은 웹앱 기준본 폴더에서 읽는다.
    ("sql = (ROOT / 'couple-supabase.sql').read_text(encoding='utf-8')",
     'sql = pathlib.Path(%r).read_text(encoding=\'utf-8\')' % str(WEB / 'couple-supabase.sql')),
]
missing = [old for old, _new in patches if old not in src]
if missing:
    print('QA 스크립트에서 바꿀 지점을 찾지 못했습니다. 원본을 확인해 주세요:', QA)
    for old in missing:
        print('  -', old)
    sys.exit(2)
for old, new in patches:
    src = src.replace(old, new)

print('대상:', ROOT)
print('SQL  :', WEB / 'couple-supabase.sql')
exec(compile(src, str(QA), 'exec'), {'__name__': '__main__', '__file__': str(QA)})
