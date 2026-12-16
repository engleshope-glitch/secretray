#!/usr/bin/env python3
"""
⛳ 실측 데이터(임팩트비전 드라이버 8타 + 웨지 20타) 불러오기·분석 검증.

`practice-shots-sample.json` 을 앱의 'JSON 불러오기' 로 그대로 넣어
클럽 구분(SW/PW), 목표 70m, L/R 부호, 스매시 계산, 어프로치 분석·차트가
실제 기계 값으로 맞게 나오는지 확인합니다.
"""
import json
import pathlib
import socketserver
import threading
import http.server
import sys

from playwright.sync_api import sync_playwright

ROOT = pathlib.Path('/workspace/deliverables/golf-app/app/src/main/assets')
DATA = pathlib.Path('/workspace/deliverables/golf-app/practice-shots-sample.json')
SHOTS = pathlib.Path('/workspace/deliverables/golf-app/qa/screens')
PORT = 8808

RESULTS = []
ERRORS = []


def check(name, ok, detail=''):
    RESULTS.append((name, bool(ok), detail))
    print(('PASS  ' if ok else 'FAIL  ') + name + (('  — ' + str(detail)[:300]) if detail and not ok else ''))


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(ROOT), **kwargs)

    def log_message(self, *args):
        pass


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


httpd = Server(('127.0.0.1', PORT), Handler)
threading.Thread(target=httpd.serve_forever, daemon=True).start()

raw = json.loads(DATA.read_text())

with sync_playwright() as p:
    browser = p.chromium.launch()
    ctx = browser.new_context(viewport={'width': 390, 'height': 844}, is_mobile=True,
                              has_touch=True, locale='ko-KR', timezone_id='Asia/Seoul')
    pg = ctx.new_page()
    pg.on('console', lambda m: ERRORS.append((m.type, m.text)) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: ERRORS.append(('pageerror', str(e))))
    pg.goto(f'http://127.0.0.1:{PORT}/index.html', wait_until='load')
    pg.wait_for_timeout(300)

    pg.click('#tabs .tab[data-tab="backup"]')
    pg.wait_for_timeout(200)
    pg.set_input_files('#json-file', str(DATA))
    pg.wait_for_timeout(250)
    pg.click('#btn-import')
    pg.wait_for_timeout(500)

    doc = json.loads(pg.evaluate("localStorage.getItem('golf.analyzer.doc.v2')"))
    check('실측 통합본 풀스윙 8타', len(doc['shots']) == len(raw['shots']), len(doc['shots']))
    check('실측 통합본 어프로치 20타', len(doc['approaches']) == len(raw['approaches']), len(doc['approaches']))
    sw = [a for a in doc['approaches'] if a['club'] == 'SW']
    pw = [a for a in doc['approaches'] if a['club'] == 'PW']
    check('SW 12타', len(sw) == 12, len(sw))
    check('PW 8타', len(pw) == 8, len(pw))
    check('목표 70m 유지', all(a['target'] == 70 for a in doc['approaches']))
    check('SW 스매시 1.20~1.26', all(1.20 <= (a.get('smashFactor') or 0) <= 1.26 for a in sw if a.get('smashFactor')),
          [a.get('smashFactor') for a in sw])
    check('왼쪽 표기 음수 유지', any(a.get('offline') == -9.4 for a in doc['approaches'])
          and any(s.get('offline') == -36.8 for s in doc['shots']))
    check('드라이버 217.6m 유지', any(s['total'] == 217.6 for s in doc['shots']))

    pg.click('#tabs .tab[data-tab="approach"]')
    pg.wait_for_timeout(300)
    check('어프로치 목록 20타', '20타' in pg.inner_text('#count-approach'), pg.inner_text('#count-approach'))
    tbl = pg.inner_text('#recent-approach')
    check('어프로치 표에 Ball.Spd', 'Ball.Spd' in tbl and '목표' in tbl, tbl)
    check('최근 5타 클럽 표기 SW/PW', 'SW' in tbl or 'PW' in tbl, tbl)

    pg.click('#tabs .tab[data-tab="analysis"]')
    pg.wait_for_timeout(300)
    pg.click('#ana-mode [data-mode="approach"]')
    pg.wait_for_timeout(400)
    kpi = pg.inner_text('#ana-kpis')
    check('어프로치 KPI 7개', pg.locator('#ana-kpis .kpi').count() == 7, pg.locator('#ana-kpis .kpi').count())
    check('평균 오차 표시', '평균 오차' in kpi, kpi[:200])
    check('±3m 안착률 표시', '±3m 안착률' in kpi and '%' in kpi)
    check('목표 거리표 1줄(70m)', pg.locator('#target-table tbody tr').count() == 1,
          pg.locator('#target-table tbody tr').count())
    check('목표표 20타', '20' in pg.inner_text('#target-table'), pg.inner_text('#target-table'))
    check('스윙 크기표 비어 있음(기계에 없음)', '스윙 크기를 골라 저장하면' in pg.inner_text('#swing-table'))
    check('탄도 곡선 21개(20타+평균)', pg.locator('#traj svg path').count() == 21,
          pg.locator('#traj svg path').count())
    check('탄착 점 20개', pg.locator('#disp svg circle').count() == 20, pg.locator('#disp svg circle').count())
    check('클럽 막대 2개(SW·PW)', pg.locator('#club-bars .bar-row').count() == 2, pg.locator('#club-bars .bar-row').count())
    check('SW/PW 칩', pg.locator('#ana-clubs .chip').count() == 3, pg.locator('#ana-clubs .chip').count())

    pg.click('#ana-clubs [data-club="SW"]')
    pg.wait_for_timeout(300)
    check('SW 필터 12타', '12' in pg.inner_text('#ana-clubs [data-club="SW"]'), pg.inner_text('#ana-clubs'))
    check('SW 탄도 13개', pg.locator('#traj svg path').count() == 13, pg.locator('#traj svg path').count())
    pg.screenshot(path=str(SHOTS / '08-approach-real-sw.png'), full_page=True)

    pg.click('#ana-mode [data-mode="full"]')
    pg.wait_for_timeout(300)
    pg.click('#ana-clubs [data-club="DR"]')
    pg.wait_for_timeout(300)
    check('드라이버 8타 KPI', '8타' in pg.inner_text('#ana-kpis'), pg.inner_text('#ana-kpis')[:150])
    pg.screenshot(path=str(SHOTS / '09-driver-real.png'), full_page=True)

    check('콘솔·페이지 에러 0건', len(ERRORS) == 0, ERRORS[:3])
    browser.close()

httpd.shutdown()

passed = sum(1 for _, ok, _ in RESULTS if ok)
print('\n=====================================================')
print(f'결과: {passed}/{len(RESULTS)} 통과')
if passed != len(RESULTS) or ERRORS:
    for name, ok, detail in RESULTS:
        if not ok:
            print('  실패 -', name, '|', str(detail)[:200])
    sys.exit(1)
