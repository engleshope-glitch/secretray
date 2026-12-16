#!/usr/bin/env python3
"""
⛳ 골프 샷 분석 v1.0.0 — 웹 화면(assets/index.html) Chromium E2E 검증.

- 풀스윙/어프로치 입력·자동 계산(비거리·스매시), L/R 표기 파싱
- 클럽별 필터, 탄도/탄착 SVG, 클럽별 막대 비교
- 어프로치 MAE·±3m/±5m 안착률·스윙 크기표
- shots/approaches 통합 JSON 내보내기/불러오기(중복 방지·복원)
- 사진 첨부 미리보기·모달, 안드로이드 뒤로가기, 속도 단위
- 콘솔/페이지 에러 0건
"""
import base64
import json
import pathlib
import socketserver
import threading
import http.server
import sys

from playwright.sync_api import sync_playwright

ROOT = pathlib.Path('/workspace/deliverables/golf-app/app/src/main/assets')
SHOTS_JSON = pathlib.Path('/workspace/deliverables/golf-app/driver-10-shots.json')
SHOTS = pathlib.Path('/workspace/deliverables/golf-app/qa/screens')
PORT = 8807

SHOTS.mkdir(parents=True, exist_ok=True)

# 1x1 JPEG (사진 첨부 흐름 확인용)
TINY_JPEG = base64.b64decode(
    '/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0a'
    'HBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAABAAEBAREA/8QAFAABAAAAAAAA'
    'AAAAAAAAAAAACf/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AKp//2Q=='
)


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

RESULTS = []
ERRORS = []


def check(name, ok, detail=''):
    RESULTS.append((name, bool(ok), detail))
    mark = 'PASS  ' if ok else 'FAIL  '
    line = mark + name
    if detail and not ok:
        line += '  — ' + str(detail)[:400]
    print(line)


def section(title):
    print('\n### ' + title)


def read_doc(pg):
    raw = pg.evaluate("localStorage.getItem('golf.analyzer.doc.v2')")
    return json.loads(raw) if raw else None


def new_context(browser, dark=False, width=390, height=844):
    ctx = browser.new_context(
        viewport={'width': width, 'height': height},
        is_mobile=True,
        has_touch=True,
        locale='ko-KR',
        timezone_id='Asia/Seoul',
        color_scheme='dark' if dark else 'light',
    )
    pg = ctx.new_page()
    pg.on('console', lambda m: ERRORS.append((m.type, m.text)) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: ERRORS.append(('pageerror', str(e))))
    pg.goto(f'http://127.0.0.1:{PORT}/index.html', wait_until='load')
    pg.wait_for_timeout(350)
    return ctx, pg


with sync_playwright() as p:
    browser = p.chromium.launch()

    # ===================================================== A. 기본 화면
    section('A. 기본 화면')
    ctx, pg = new_context(browser)
    check('제목이 골프 샷 분석', pg.title() == '골프 샷 분석', pg.title())
    check('탭 4개', pg.locator('#tabs .tab').count() == 4, pg.locator('#tabs .tab').count())
    check('첫 탭 풀스윙 활성', 'on' in (pg.get_attribute('#tabs .tab[data-tab="full"]', 'class') or ''))
    check('390px 가로 스크롤 없음',
          pg.evaluate('document.documentElement.scrollWidth <= window.innerWidth + 1'),
          pg.evaluate('[document.documentElement.scrollWidth, window.innerWidth]'))
    check('빈 상태 안내', '아직 기록이 없어요' in pg.inner_text('#recent-full'))
    check('인라인 스크립트 문법 오류 없음', pg.evaluate('typeof window.__golfTest') == 'object')
    pg.screenshot(path=str(SHOTS / '01-full-empty.png'), full_page=True)

    # ===================================================== B. 풀스윙 입력
    section('B. 풀스윙 입력 · 자동 계산 · L/R 표기')
    pg.fill('#f-carry', '164.1')
    pg.fill('#f-run', '11.9')
    pg.wait_for_timeout(150)
    check('비거리 자동 = 캐리+런', pg.input_value('#f-total') == '176', pg.input_value('#f-total'))
    pg.fill('#f-total', '176.1')
    pg.fill('#f-head', '37.3')
    pg.fill('#f-ball', '53.1')
    pg.wait_for_timeout(150)
    check('스매시 자동 1.42', pg.input_value('#f-smash') == '1.42', pg.input_value('#f-smash'))
    check('스매시 자동 배지', '자동 1.42' in pg.inner_text('#smash-auto'), pg.inner_text('#smash-auto'))
    pg.fill('#f-launch', '14.5')
    pg.fill('#f-offline', 'L36.8')
    pg.fill('#f-direction', 'L3.5')
    pg.fill('#f-back', '2267')
    pg.fill('#f-side', 'L835')
    pg.fill('#f-note', '임팩트 굿, 페이스 살짝 열림')
    pg.click('#btn-save-full')
    pg.wait_for_timeout(250)

    d = read_doc(pg)
    s0 = d['shots'][0] if d and d['shots'] else {}
    check('샷 1건 저장', len(d['shots']) == 1, len(d['shots']))
    check('비거리 입력값 유지(176.1)', s0.get('total') == 176.1, s0.get('total'))
    check('캐리·런 보존', s0.get('carry') == 164.1 and s0.get('run') == 11.9, (s0.get('carry'), s0.get('run')))
    check('헤드/볼스피드 m/s 저장', s0.get('headSpeed') == 37.3 and s0.get('ballSpeed') == 53.1)
    check('스매시 1.42 저장', abs((s0.get('smashFactor') or 0) - 1.42) < 1e-6, s0.get('smashFactor'))
    check('좌우 L36.8 → -36.8', s0.get('offline') == -36.8, s0.get('offline'))
    check('방향각 L3.5 → -3.5', s0.get('direction') == -3.5, s0.get('direction'))
    check('사이드스핀 L835 → -835', s0.get('sideSpin') == -835, s0.get('sideSpin'))
    check('백스핀 2267', s0.get('backSpin') == 2267)
    check('클럽 DR', s0.get('club') == 'DR')
    check('kind=full', s0.get('kind') == 'full')

    rec = pg.inner_text('#list-full')
    check('기록 카드에 176.1m', '176.1' in rec, rec[:120])
    check('기록 카드 L36.8m 표기', 'L36.8m' in rec, rec[:200])
    check('기록 카드 스매시 1.42', '1.42' in rec)
    check('기록 카드 백스핀 콤마 표기', '2,267' in rec, rec[:200])

    tbl = pg.inner_text('#recent-full')
    for token in ['Dr', '176.1m', '164.1m', '53', '14.5°', '-3.5°']:
        check(f'최근 5타 표: {token}', token in tbl, tbl)
    check('저장 후 폼 비움', pg.input_value('#f-carry') == '')
    check('기록 수 1타', '1타' in pg.inner_text('#count-full'))

    # 두 번째 샷 (7번 아이언)
    pg.select_option('#f-club', '7I')
    pg.fill('#f-carry', '143')
    pg.fill('#f-run', '7')
    pg.fill('#f-head', '33.0')
    pg.fill('#f-ball', '44.0')
    pg.fill('#f-launch', '18.5')
    pg.fill('#f-offline', 'R2.4')
    pg.fill('#f-direction', 'R1.1')
    pg.fill('#f-back', '6200')
    pg.fill('#f-side', 'R120')
    pg.click('#btn-save-full')
    pg.wait_for_timeout(250)
    d = read_doc(pg)
    check('샷 2건', len(d['shots']) == 2, len(d['shots']))
    s1 = d['shots'][0]
    check('7I 저장 + 비거리 150 자동', s1['total'] == 150, s1['total'])
    check('7I 스매시 자동(1.33)', abs((s1.get('smashFactor') or 0) - 1.33) < 1e-6, s1.get('smashFactor'))
    check('R2.4 → +2.4', s1['offline'] == 2.4, s1['offline'])
    check('최근 표 2줄', pg.locator('#recent-full tbody tr').count() == 2)

    # 입력 검증: 아무 값 없이 저장
    pg.click('#btn-save-full')
    pg.wait_for_timeout(200)
    check('빈 입력 저장 거부', len(read_doc(pg)['shots']) == 2, len(read_doc(pg)['shots']))

    # ===================================================== C. 어프로치
    section('C. 어프로치 입력')
    pg.click('#tabs .tab[data-tab="approach"]')
    pg.wait_for_timeout(200)
    pg.click('#a-target-chips [data-target="50"]')
    pg.wait_for_timeout(120)
    check('목표 거리 칩 → 50', pg.input_value('#a-target') == '50')
    check('목표 칩 활성', 'on' in (pg.get_attribute('#a-target-chips [data-target="50"]', 'class') or ''))
    pg.select_option('#a-club', '52')
    pg.fill('#a-carry', '50.1')
    pg.fill('#a-run', '2.5')
    pg.wait_for_timeout(150)
    check('어프로치 비거리 자동', pg.input_value('#a-total') == '52.6', pg.input_value('#a-total'))
    pg.fill('#a-offline', 'R2.1')
    pg.fill('#a-direction', 'R1.2')
    pg.fill('#a-head', '23.1')
    pg.fill('#a-ball', '28.4')
    pg.fill('#a-back', '9200')
    pg.fill('#a-side', 'L120')
    pg.click('#btn-save-approach')
    pg.wait_for_timeout(250)
    d = read_doc(pg)
    a0 = d['approaches'][0]
    check('어프로치 1건', len(d['approaches']) == 1)
    check('목표 50 저장', a0['target'] == 50)
    check('클럽 52°', a0['club'] == '52')
    check('스윙 크기 9시', a0['swing'] == '9시', a0.get('swing'))
    check('비거리 52.6', a0['total'] == 52.6)
    check('좌우 +2.1', a0['offline'] == 2.1)
    check('어프로치 헤드/볼스피드 저장', a0['headSpeed'] == 23.1 and a0['ballSpeed'] == 28.4)
    check('어프로치 스매시 자동(1.23)', abs((a0.get('smashFactor') or 0) - 1.23) < 0.005, a0.get('smashFactor'))
    atbl = pg.inner_text('#recent-approach')
    check('어프로치 표 Ball.Spd 표시', 'Ball.Spd' in atbl and '28' in atbl, atbl)
    check('어프로치 표 목표 열', '목표' in atbl and '50m' in atbl, atbl)
    check('기록 오차 +2.6', '+2.6' in pg.inner_text('#list-approach'), pg.inner_text('#list-approach')[:200])

    # 두 번째 어프로치 (짧게)
    pg.click('#a-target-chips [data-target="30"]')
    pg.select_option('#a-club', '56')
    pg.fill('#a-carry', '26.0')
    pg.fill('#a-run', '1.5')
    pg.fill('#a-offline', 'L0.8')
    pg.click('#btn-save-approach')
    pg.wait_for_timeout(250)
    d = read_doc(pg)
    check('어프로치 2건', len(d['approaches']) == 2)
    check('두 번째 목표 30', d['approaches'][0]['target'] == 30)
    check('두 번째 오차 -2.5', '-2.5' in pg.inner_text('#list-approach'), pg.inner_text('#list-approach')[:160])
    pg.screenshot(path=str(SHOTS / '02-approach.png'), full_page=True)

    # ===================================================== D. 분석
    section('D. 분석 · 차트 · 클럽 필터')
    pg.click('#tabs .tab[data-tab="analysis"]')
    pg.wait_for_timeout(350)
    check('KPI 8개(비거리·캐리·볼·스매시·발사각·백스핀·편향·편차)', pg.locator('#ana-kpis .kpi').count() == 8, pg.locator('#ana-kpis .kpi').count())
    check('클럽 칩 3개(전체·DR·7I)', pg.locator('#ana-clubs .chip').count() == 3, pg.locator('#ana-clubs .chip').count())
    check('진단 메시지 있음', pg.locator('#ana-diag .diag-item').count() >= 2, pg.locator('#ana-diag .diag-item').count())
    check('탄도 SVG 경로 3개(2샷+평균)', pg.locator('#traj svg path').count() == 3, pg.locator('#traj svg path').count())
    check('탄착 점 2개', pg.locator('#disp svg circle').count() == 2, pg.locator('#disp svg circle').count())
    check('클럽 막대 2개', pg.locator('#club-bars .bar-row').count() == 2, pg.locator('#club-bars .bar-row').count())
    check('탄도 최고점 라벨', '평균 최고' in pg.inner_text('#traj'), pg.inner_text('#traj')[:120])

    # v1.0.3: y축 단위 `m` 과 최상단 눈금(예: 80)이 겹치지 않아야 합니다.
    geo = pg.evaluate("""() => {
      const svg = document.querySelector('#traj svg');
      if (!svg) return null;
      const texts = Array.from(svg.querySelectorAll('text'));
      const unit = texts.find(function (t) { return t.textContent.trim() === 'm'; });
      const nums = texts.filter(function (t) { return /^\\d+$/.test(t.textContent.trim()); })
        .map(function (t) { return { v: Number(t.textContent.trim()), b: t.getBBox() }; });
      if (!unit || !nums.length) return null;
      const top = nums.reduce(function (a, c) { return c.v > a.v ? c : a; });
      const ub = unit.getBBox();
      const gap = top.b.y - (ub.y + ub.height);
      const overlap = !(ub.y + ub.height <= top.b.y || top.b.y + top.b.height <= ub.y ||
                        ub.x + ub.width <= top.b.x || top.b.x + top.b.width <= ub.x);
      return { overlap: overlap, gap: gap, topValue: top.v,
               unitY: ub.y, unitH: ub.height, tickY: top.b.y };
    }""")
    check('탄도 y축 단위 m 분리(최상단 눈금과 안 겹침)',
          bool(geo) and not geo['overlap'], geo)
    check('탄도 y축 단위 m 최상단 눈금 위에 위치',
          bool(geo) and geo['gap'] >= 2, geo)
    pg.locator('#traj').screenshot(path=str(SHOTS / '05-traj-axis.png'))

    pg.click('#ana-clubs [data-club="DR"]')
    pg.wait_for_timeout(300)
    kpi = pg.inner_text('#ana-kpis')
    check('DR 필터 후 KPI 8개', pg.locator('#ana-kpis .kpi').count() == 8)
    check('DR 스매시 1.42 표시', '1.42' in kpi, kpi[:200])
    check('DR 판정 문구', '기준보다 낮음' in kpi, kpi[:300])
    check('DR 필터 탄도 곡선 2개', pg.locator('#traj svg path').count() == 2, pg.locator('#traj svg path').count())
    pg.screenshot(path=str(SHOTS / '03-analysis-dr.png'), full_page=True)

    pg.click('#ana-mode [data-mode="approach"]')
    pg.wait_for_timeout(350)
    check('어프로치 모드 KPI 7개', pg.locator('#ana-kpis .kpi').count() == 7, pg.locator('#ana-kpis .kpi').count())
    kpi = pg.inner_text('#ana-kpis')
    check('어프로치 ±3m 안착률 100%', '±3m 안착률' in kpi and '100' in kpi, kpi[:300])
    check('어프로치 안착 존 2개(3m·5m 직사각형)', pg.locator('#disp svg rect').count() == 2, pg.locator('#disp svg rect').count())
    check('스윙 크기표 1줄(9시)', pg.locator('#swing-table tbody tr').count() == 1, pg.locator('#swing-table tbody tr').count())
    check('목표 거리표 2줄(30·50)', pg.locator('#target-table tbody tr').count() == 2, pg.locator('#target-table tbody tr').count())
    check('어프로치 MAE 문구', '절대 오차' in pg.inner_text('#ana-diag'), pg.inner_text('#ana-diag')[:200])
    pg.screenshot(path=str(SHOTS / '04-analysis-approach.png'), full_page=True)

    # ===================================================== E. JSON
    section('E. JSON 내보내기 · 불러오기')
    pg.click('#tabs .tab[data-tab="backup"]')
    pg.wait_for_timeout(250)
    exported = json.loads(pg.input_value('#json-out'))
    check('내보내기 버전 2', exported['version'] == 2)
    check('내보내기 app 이름', exported['app'] == 'golf-shot-analyzer')
    check('내보내기 shots 2', len(exported['shots']) == 2, len(exported['shots']))
    check('내보내기 approaches 2', len(exported['approaches']) == 2, len(exported['approaches']))

    with pg.expect_download() as dl:
        pg.click('#btn-save-json')
    download = dl.value
    saved_path = SHOTS / 'download.json'
    download.save_as(str(saved_path))
    downloaded = json.loads(pathlib.Path(saved_path).read_text())
    check('파일 저장 이름', download.suggested_filename == 'golf-shots-2026-12-03.json', download.suggested_filename)
    check('파일 내용 shots 2', len(downloaded['shots']) == 2)

    # 같은 파일 다시 불러오기 → 중복 없음
    pg.fill('#json-in', pg.input_value('#json-out'))
    pg.click('#btn-import')
    pg.wait_for_timeout(300)
    check('중복 불러오기 무시', len(read_doc(pg)['shots']) == 2 and len(read_doc(pg)['approaches']) == 2)

    # 초기화 후 복원
    pg.evaluate("localStorage.clear()")
    pg.reload(wait_until='load')
    pg.wait_for_timeout(300)
    check('초기화 후 0건', len(read_doc(pg)['shots']) == 0 if read_doc(pg) else True)
    pg.click('#tabs .tab[data-tab="backup"]')
    pg.wait_for_timeout(250)
    pg.fill('#json-in', json.dumps(downloaded, ensure_ascii=False))
    pg.click('#btn-import')
    pg.wait_for_timeout(300)
    restored = read_doc(pg)
    check('복원 shots 2', len(restored['shots']) == 2, len(restored['shots']))
    check('복원 approaches 2', len(restored['approaches']) == 2, len(restored['approaches']))
    check('복원 후 좌우값 유지', any(abs(s.get('offline') or 0) == 36.8 for s in restored['shots']))

    # 실측 8타 파일 불러오기
    pg.set_input_files('#json-file', str(SHOTS_JSON))
    pg.wait_for_timeout(200)
    pg.click('#btn-import')
    pg.wait_for_timeout(400)
    d = read_doc(pg)
    check('실측 파일 8타 추가', len(d['shots']) == 10, len(d['shots']))
    check('실측 217.6m 포함', any(s.get('total') == 217.6 for s in d['shots']))
    check('실측 좌우 -36.8 유지', any(s.get('offline') == -36.8 for s in d['shots']))
    check('실측 스매시 1.47', any(abs((s.get('smashFactor') or 0) - 1.47) < 1e-9 for s in d['shots']))
    pg.screenshot(path=str(SHOTS / '05-backup.png'), full_page=True)

    # ===================================================== F. 사진 · 뒤로가기
    section('F. 사진 첨부 · 안드로이드 뒤로가기')
    pg.click('#tabs .tab[data-tab="full"]')
    pg.wait_for_timeout(200)
    with pg.expect_file_chooser() as fc:
        pg.click('#btn-gal')
    fc.value.set_files({'name': 'impact.jpg', 'mimeType': 'image/jpeg', 'buffer': TINY_JPEG})
    pg.wait_for_timeout(500)
    check('사진 미리보기 표시', pg.locator('#photo-slot img').count() == 1)
    check('미리보기 data URL', (pg.get_attribute('#photo-slot img', 'src') or '').startswith('data:image/jpeg;base64,'))
    pg.fill('#f-carry', '140')
    pg.fill('#f-total', '150')
    pg.click('#btn-save-full')
    pg.wait_for_timeout(350)
    d = read_doc(pg)
    check('사진 포함 저장', bool(d['shots'][0].get('photo')))
    check('기록 썸네일', pg.locator('#list-full img.thumb').count() == 1)
    pg.click('#list-full img.thumb')
    pg.wait_for_timeout(250)
    check('사진 모달 열림', 'on' in (pg.get_attribute('#modal', 'class') or ''))
    check('모달 캡션', 'm' in pg.inner_text('#modal-cap'))
    check('뒤로가기 → 모달 닫기', pg.evaluate('window.__androidBack()') is True)
    check('모달 닫힘', 'on' not in (pg.get_attribute('#modal', 'class') or ''))
    pg.click('#tabs .tab[data-tab="analysis"]')
    pg.wait_for_timeout(200)
    check('다른 탭에서 뒤로가기 true', pg.evaluate('window.__androidBack()') is True)
    pg.wait_for_timeout(250)
    check('뒤로가기 후 풀스윙 탭', 'on' in (pg.get_attribute('#tabs .tab[data-tab="full"]', 'class') or ''))
    check('첫 탭에서 뒤로가기 false', pg.evaluate('window.__androidBack()') is False)

    # ===================================================== G. 단위 전환
    section('G. 속도 단위 전환')
    pg.click('#btn-unit')
    pg.wait_for_timeout(300)
    check('버튼이 mph 로', 'mph' in pg.inner_text('#btn-unit'))
    tbl = pg.inner_text('#recent-full')
    check('표 볼스피드 mph(53.1→118)', '118' in tbl, tbl)
    pg.click('#tabs .tab[data-tab="analysis"]')
    pg.wait_for_timeout(300)
    check('KPI 단위 mph', 'mph' in pg.inner_text('#ana-kpis'), pg.inner_text('#ana-kpis')[:200])
    pg.click('#btn-unit')
    pg.wait_for_timeout(250)
    check('m/s 로 복귀', 'm/s' in pg.inner_text('#btn-unit'))

    # ===================================================== H. 예시 데이터(새 세션)
    section('H. 예시 데이터 · 삭제 · 다크 모드')
    ctx2, pg2 = new_context(browser, dark=True)
    pg2.click('#tabs .tab[data-tab="backup"]')
    pg2.wait_for_timeout(200)
    pg2.click('#btn-sample')
    pg2.wait_for_timeout(400)
    d = read_doc(pg2)
    check('예시 풀스윙 8타', len(d['shots']) == 8, len(d['shots']))
    check('예시 어프로치 6타', len(d['approaches']) == 6, len(d['approaches']))
    check('예시는 sample 표시', all(s.get('sample') for s in d['shots']))
    pg2.click('#tabs .tab[data-tab="analysis"]')
    pg2.wait_for_timeout(400)
    kpi = pg2.inner_text('#ana-kpis')
    check('예시 드라이버 평균 비거리', '평균 비거리' in kpi and 'm' in kpi)
    check('예시 진단: 풍선 탄도', '풍선 탄도' in pg2.inner_text('#ana-diag'), pg2.inner_text('#ana-diag')[:300])
    check('예시 탄도 9개 경로', pg2.locator('#traj svg path').count() == 9, pg2.locator('#traj svg path').count())
    check('다크 모드 배경', pg2.evaluate("getComputedStyle(document.body).backgroundColor") == 'rgb(14, 21, 17)',
          pg2.evaluate("getComputedStyle(document.body).backgroundColor"))
    pg2.screenshot(path=str(SHOTS / '06-analysis-dark.png'), full_page=True)
    pg2.click('#tabs .tab[data-tab="full"]')
    pg2.wait_for_timeout(250)
    pg2.screenshot(path=str(SHOTS / '07-full-dark.png'), full_page=True)

    # 삭제 2단계
    pg2.click('#list-full .del')
    pg2.wait_for_timeout(200)
    check('삭제 1차 확인 문구', '삭제 확인' in pg2.inner_text('#list-full .del'))
    check('1차에는 삭제 안 됨', len(read_doc(pg2)['shots']) == 8)
    pg2.click('#list-full .del')
    pg2.wait_for_timeout(250)
    check('2차 클릭에 삭제', len(read_doc(pg2)['shots']) == 7, len(read_doc(pg2)['shots']))

    pg2.click('#tabs .tab[data-tab="backup"]')
    pg2.wait_for_timeout(200)
    pg2.click('#btn-sample-del')
    pg2.wait_for_timeout(300)
    d = read_doc(pg2)
    check('예시만 지우기', not any(s.get('sample') for s in d['shots'] + d['approaches']))

    # 좁은 화면(360) 가로 넘침
    ctx3, pg3 = new_context(browser, width=360, height=780)
    pg3.click('#tabs .tab[data-tab="analysis"]')
    pg3.wait_for_timeout(250)
    check('360px 가로 스크롤 없음',
          pg3.evaluate('document.documentElement.scrollWidth <= window.innerWidth + 1'),
          pg3.evaluate('[document.documentElement.scrollWidth, window.innerWidth]'))

    check('콘솔·페이지 에러 0건', len(ERRORS) == 0, ERRORS[:5])

    browser.close()

httpd.shutdown()

passed = sum(1 for _, ok, _ in RESULTS if ok)
total = len(RESULTS)
print('\n=====================================================')
print(f'결과: {passed}/{total} 통과')
if ERRORS:
    print('콘솔 에러:')
    for t, m in ERRORS[:10]:
        print('  -', t, m)
failed = [r for r in RESULTS if not r[1]]
if failed:
    print('실패 항목:')
    for name, _, detail in failed:
        print('  -', name, '|', str(detail)[:200])
sys.exit(0 if passed == total and not ERRORS else 1)
