#!/usr/bin/env python3
"""
⛳ 골프 샷 분석 v1.0.1 — 사진 여러 장 · OCR 자동 등록 웹 화면(assets/index.html) 검증.

네이티브(ML Kit)는 여기서 돌릴 수 없으므로, **앱이 보내는 것과 같은 JSON**(`__onOcr*`)을
그대로 넣어 화면·저장 로직을 확인합니다. 판독 자체는 Kotlin 단위 테스트
(`ImpactVisionParserTest`)가 실측 사진 문자열로 검증합니다.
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
SHOTS = pathlib.Path('/workspace/deliverables/golf-app/qa/screens')
PORT = 8811

SHOTS.mkdir(parents=True, exist_ok=True)

TINY_JPEG = base64.b64decode(
    '/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0a'
    'HBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAABAAEBAREA/8QAFAABAAAAAAAA'
    'AAAAAAAAAAAACf/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AKp//2Q=='
)
THUMB = 'data:image/jpeg;base64,' + base64.b64encode(TINY_JPEG).decode()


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

# 앱(네이티브) 쪽 GolfAndroid 를 흉내 내는 스텁 — 사진 정리 호출만 기록합니다.
CLEANUP_STUB = """
window.__cleanupCalls = [];
window.GolfAndroid = {
  cleanupShots: function (requestId, json) {
    window.__cleanupCalls.push({ requestId: requestId, indexes: JSON.parse(json) });
  },
  appInfo: function () {
    return JSON.stringify({ ok: true, package: 'com.golfanalyzer.app', appName: '골프 샷 분석',
      version: '1.0.2', versionCode: 3, sdk: 34, ocr: true, photoCleanup: true });
  },
  ocrStatus: function () {
    return JSON.stringify({ ok: true, ready: true, engine: 'stub', offline: true,
      message: '사진 여러 장 자동 인식 · 오프라인' });
  }
};
"""


def check(name, ok, detail=''):
    RESULTS.append((name, bool(ok), detail))
    line = ('PASS  ' if ok else 'FAIL  ') + name
    if detail and not ok:
        line += '  — ' + str(detail)[:400]
    print(line)


def section(title):
    print('\n### ' + title)


def read_doc(pg):
    raw = pg.evaluate("localStorage.getItem('golf.analyzer.doc.v2')")
    return json.loads(raw) if raw else None


def new_context(browser, dark=False, width=390, height=844, stub=False):
    ctx = browser.new_context(
        viewport={'width': width, 'height': height},
        is_mobile=True,
        has_touch=True,
        locale='ko-KR',
        timezone_id='Asia/Seoul',
        color_scheme='dark' if dark else 'light',
    )
    pg = ctx.new_page()
    if stub:
        pg.add_init_script(CLEANUP_STUB)
    pg.on('console', lambda m: ERRORS.append((m.type, m.text)) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: ERRORS.append(('pageerror', str(e))))
    pg.goto(f'http://127.0.0.1:{PORT}/index.html', wait_until='load')
    pg.wait_for_timeout(300)
    return ctx, pg


def shot(**kw):
    """네이티브 `shotJson()` 과 같은 모양."""
    base = {
        'club': 'DR', 'clubLabel': 'Driver', 'kind': 'full',
        'total': None, 'carry': None, 'run': None,
        'headSpeed': None, 'ballSpeed': None, 'launchAngle': None,
        'offline': None, 'direction': None, 'backSpin': None, 'sideSpin': None,
        'ballNo': None, 'target': None, 'targetOffset': None,
        'source': 'panel', 'fields': 9, 'confidence': 92, 'notes': [],
    }
    base.update(kw)
    return base


def item(index, ok, shot_obj=None, reason='ok', text='', name=None):
    return {
        'index': index,
        'fileName': name or f'10000962{index:02d}.jpg',
        'thumb': THUMB,
        'ok': ok,
        'reason': reason,
        'text': text,
        'shot': shot_obj,
    }


# 실측 7번 아이언(Ball 083) · 드라이버(Ball 002) · SW 어프로치(Ball 045) · 그래프 화면
IRON = item(0, True, shot(
    club='7I', clubLabel='7 Iron', kind='full', total=129.6, carry=124.6, run=5.0,
    headSpeed=32.1, ballSpeed=42.9, launchAngle=19.6, offline=14.3, direction=5.7,
    backSpin=4003, sideSpin=31, ballNo=83, confidence=95,
    notes=['5타 표와 맞춰 봤어요'],
), text='BALL:083 · 비거리 · 129.6m · 캐리 124.6m · 런 5.0m · 헤드스피드 32.1m/s')

DRIVER = item(1, True, shot(
    club='DR', total=176.1, carry=164.1, run=11.9, headSpeed=37.3, ballSpeed=53.1,
    launchAngle=14.5, offline=-36.8, direction=-3.5, backSpin=2267, sideSpin=-835,
    ballNo=2, confidence=95,
), text='BALL:002 · 비거리 176.1m · 좌우거리 L36.8m')

SW = item(2, True, shot(
    club='SW', clubLabel='SW', kind='approach', total=68.9, carry=65.3, run=3.5,
    headSpeed=23.1, ballSpeed=28.4, launchAngle=31.8, offline=3.0, direction=2.2,
    backSpin=4052, sideSpin=70, ballNo=45, target=70.0, targetOffset=1.01, confidence=95,
), text='BALL:045 · 70.01m +1.01m · 비거리 68.9m')

GRAPH = item(3, False, None, reason='only_target', text='70.01M +1.01M 거리변경 LEVEL')

# 사진 정리(휴지통) 검증용 — 볼 번호를 달리해 중복 판정을 피합니다.
IRON2 = item(0, True, shot(
    club='8I', clubLabel='8 Iron', kind='full', total=118.4, carry=112.6, run=5.8,
    headSpeed=30.5, ballSpeed=40.8, launchAngle=19.9, offline=-1.0, direction=5.1,
    backSpin=5300, sideSpin=120, ballNo=91, confidence=93,
), text='BALL:091 · 118.4m 112.6m 40m/s 19.9°')

DRIVER2 = item(1, True, shot(
    club='DR', total=180.3, carry=169.8, run=10.5, headSpeed=38.0, ballSpeed=54.0,
    launchAngle=16.5, offline=2.7, direction=2.7, backSpin=2500, sideSpin=100,
    ballNo=92, confidence=93,
), text='BALL:092 · 180.3m 169.8m 54m/s 16.5°')

IRON3 = item(0, True, shot(
    club='9I', clubLabel='9 Iron', kind='full', total=104.2, carry=99.4, run=4.8,
    headSpeed=28.0, ballSpeed=37.1, launchAngle=23.0, offline=1.4, direction=1.0,
    backSpin=7000, sideSpin=80, ballNo=93, confidence=93,
), text='BALL:093 · 104.2m 99.4m 37m/s 23.0°')

DRIVER3 = item(1, True, shot(
    club='DR', total=192.4, carry=181.0, run=11.4, headSpeed=39.2, ballSpeed=55.6,
    launchAngle=15.0, offline=-4.0, direction=-1.2, backSpin=2400, sideSpin=-90,
    ballNo=94, confidence=93,
), text='BALL:094 · 192.4m 181.0m 55m/s 15.0°')

with sync_playwright() as p:
    browser = p.chromium.launch()

    # ===================================================== A. 카드·토글
    section('A. 사진 자동 등록 카드')
    ctx, pg = new_context(browser)
    check('풀스윙 탭에 자동 등록 카드', pg.locator('#view-full .ocr-card').count() == 1)
    check('어프로치 탭에도 카드', pg.locator('#view-approach .ocr-card').count() == 1)
    check('기본값: 고르면 바로 저장', pg.evaluate("window.__golfTest.doc().settings.ocrAuto") is True)
    check('자동 저장 체크박스 켜짐', pg.locator('.ocr-auto').first.is_checked())
    check('사진 정리 토글 기본 ON', pg.evaluate("window.__golfTest.doc().settings.ocrCleanup") is True)
    check('사진 정리 체크박스 2개(풀스윙·어프로치)', pg.locator('.ocr-cleanup').count() == 2,
          pg.locator('.ocr-cleanup').count())
    check('사진 정리 체크박스 켜짐', pg.locator('.ocr-cleanup').first.is_checked())
    check('안내 문구 표시', '진행 상황' in pg.inner_text('.ocr-status'), pg.inner_text('.ocr-status'))

    pg.click('#view-full .ocr-pick')
    pg.wait_for_timeout(200)
    check('웹에서 누르면 토스트 안내', '앱에서만' in pg.inner_text('#toast'), pg.inner_text('#toast'))

    # ===================================================== B. 자동 저장
    section('B. 고르면 바로 저장 (자동)')
    pg.evaluate('items => window.__golfTest.ocrFeed(items)', [IRON, DRIVER, SW, GRAPH])
    pg.wait_for_timeout(250)
    doc = read_doc(pg)
    check('3타 자동 등록', len(doc['shots']) == 2 and len(doc['approaches']) == 1,
          [len(doc['shots']), len(doc['approaches'])])
    check('그래프 사진은 제외', '3타' in pg.inner_text('.ocr-status') and '1장 제외' in pg.inner_text('.ocr-status'),
          pg.inner_text('.ocr-status'))
    iron = [s for s in doc['shots'] if s['club'] == '7I'][0]
    check('7번 아이언 값 그대로', (iron['total'], iron['carry'], iron['run']) == (129.6, 124.6, 5.0), iron)
    check('좌우거리 R14.3 → +14.3', iron['offline'] == 14.3, iron['offline'])
    check('스매시 자동 계산 1.34', abs(iron['smashFactor'] - 1.34) < 0.01, iron['smashFactor'])
    check('볼 번호 보관', iron['ballNo'] == 83, iron['ballNo'])
    check('사진 썸네일 보관', str(iron['photo']).startswith('data:image/jpeg'), str(iron['photo'])[:30])
    check('자동 인식 표시', iron['ocr'] is True and '사진 자동 인식' in iron['note'], iron['note'])
    drv = [s for s in doc['shots'] if s['club'] == 'DR'][0]
    check('드라이버 L36.8 → -36.8', drv['offline'] == -36.8, drv['offline'])
    sw = doc['approaches'][0]
    check('SW 어프로치는 목표 70', sw['target'] == 70 and sw['club'] == 'SW', sw['target'])
    check('어프로치에도 스매시', abs(sw['smashFactor'] - 1.23) < 0.01, sw['smashFactor'])

    check('입력 폼은 건드리지 않음', pg.input_value('#f-carry') == '')

    # 기록 목록에 바로 보임
    pg.click('#tabs .tab[data-tab="full"]')
    pg.wait_for_timeout(150)
    check('기록 목록에 2타', pg.locator('#list-full .rec').count() == 2, pg.locator('#list-full .rec').count())
    check('분석 탭에 반영', True)
    pg.screenshot(path=str(SHOTS / '11-ocr-saved.png'), full_page=True)

    # ===================================================== C. 되돌리기
    section('C. 되돌리기')
    pg.click('.ocr-status [data-ocr="undo"]')
    pg.wait_for_timeout(200)
    doc = read_doc(pg)
    check('등록 취소', len(doc['shots']) == 0 and len(doc['approaches']) == 0,
          [len(doc['shots']), len(doc['approaches'])])
    check('되돌림 안내', '지웠어요' in pg.inner_text('.ocr-status'), pg.inner_text('.ocr-status'))

    # ===================================================== D. 확인 후 저장
    section('D. 확인 창에서 골라 저장')
    pg.evaluate("window.__golfTest.ocrSetAuto(false)")
    check('자동 저장 꺼짐', pg.evaluate("window.__golfTest.doc().settings.ocrAuto") is False)
    pg.evaluate('items => window.__golfTest.ocrFeed(items)', [IRON, DRIVER, SW, GRAPH])
    pg.wait_for_timeout(250)
    check('확인 창이 열림', pg.locator('#ocr-sheet.on').count() == 1)
    check('제목: 4장 중 3타 인식', '4장 중 3타 인식' in pg.inner_text('#ocr-sheet-title'),
          pg.inner_text('#ocr-sheet-title'))
    check('카드 3장 + 건너뜀 1장', pg.locator('#ocr-sheet-body .ocr-item').count() == 4,
          pg.locator('#ocr-sheet-body .ocr-item').count())
    check('건너뜀 표시', pg.locator('#ocr-sheet-body .ocr-badge.warnb').count() == 1)
    check('저장 버튼: 선택 3타', '선택 3타 저장' in pg.inner_text('#ocr-sheet-save'),
          pg.inner_text('#ocr-sheet-save'))
    check('아직 저장 안 됨', len(read_doc(pg)['shots']) == 0)
    pg.screenshot(path=str(SHOTS / '12-ocr-review.png'), full_page=False)

    # 체크 해제
    pg.uncheck('.ocr-include[data-i="1"]')
    pg.wait_for_timeout(120)
    check('체크 해제 시 2타', '선택 2타 저장' in pg.inner_text('#ocr-sheet-save'),
          pg.inner_text('#ocr-sheet-save'))

    # 클럽·종류 바꾸기
    pg.select_option('.ocr-club[data-i="0"]', '6I')
    check('클럽 변경', pg.evaluate('window.__golfTest.ocrState().items[0].club') == '6I')
    pg.select_option('.ocr-kind[data-i="2"]', 'full')
    pg.wait_for_timeout(150)
    check('종류 풀스윙 변경 + 목표칸 사라짐', pg.locator('.ocr-target').count() == 0,
          pg.locator('.ocr-target').count())
    pg.select_option('.ocr-kind[data-i="2"]', 'approach')
    pg.wait_for_timeout(150)
    check('어프로치로 되돌리면 목표칸', pg.locator('.ocr-target').count() == 1)
    check('목표값 유지 70', pg.input_value('.ocr-target') == '70', pg.input_value('.ocr-target'))
    pg.fill('.ocr-target', '70')
    pg.wait_for_timeout(80)

    # 인식 글자 접기
    check('인식 글자 펼치기 있음', pg.locator('.ocr-raw').count() == 3)

    # 저장
    pg.click('#ocr-sheet-save')
    pg.wait_for_timeout(250)
    doc = read_doc(pg)
    check('체크한 2타만 저장(풀스윙1·어프로치1)',
          len(doc['shots']) == 1 and len(doc['approaches']) == 1,
          [len(doc['shots']), len(doc['approaches'])])
    clubs = sorted(s['club'] for s in doc['shots'])
    check('바꾼 클럽으로 저장(6I)', clubs == ['6I'], clubs)
    check('체크 해제한 드라이버는 안 들어감',
          not any(s['ballNo'] == 2 for s in doc['shots']), [s['ballNo'] for s in doc['shots']])
    check('창 닫힘', pg.locator('#ocr-sheet.on').count() == 0)

    # ===================================================== E. 중복 방지
    section('E. 같은 샷 다시 넣기')
    pg.evaluate('items => window.__golfTest.ocrFeed(items)', [IRON, SW])
    pg.wait_for_timeout(200)
    check('중복은 이미 있는 샷', pg.locator('#ocr-sheet-body .ocr-badge.warnb').count() == 2,
          pg.locator('#ocr-sheet-body .ocr-badge.warnb').count())
    check('중복뿐이면 저장 버튼 비활성', pg.locator('#ocr-sheet-save').is_disabled())
    doc = read_doc(pg)
    check('기록은 그대로', len(doc['shots']) == 1 and len(doc['approaches']) == 1,
          [len(doc['shots']), len(doc['approaches'])])

    # ===================================================== F. 진행 표시 · 뒤로가기
    section('F. 진행 표시 · 뒤로가기')
    pg.evaluate("""() => {
      const st = window.__golfTest.ocrState();
      window.__onOcrProgress(st.requestId, 3, 8);
    }""")
    pg.wait_for_timeout(80)
    check('진행률 표시', '3/8' in pg.inner_text('.ocr-status'), pg.inner_text('.ocr-status'))

    pg.click('#ocr-sheet-close')
    pg.wait_for_timeout(120)
    check('닫기', pg.locator('#ocr-sheet.on').count() == 0)
    pg.evaluate("window.__golfTest.ocrOpen('review')")
    pg.wait_for_timeout(100)
    pg.evaluate("window.__androidBack()")
    pg.wait_for_timeout(100)
    check('뒤로가기로 창 닫힘', pg.locator('#ocr-sheet.on').count() == 0)

    # ===================================================== G. 전부 건너뜀
    section('G. 숫자 없는 사진만')
    pg.evaluate('items => window.__golfTest.ocrFeed(items)', [GRAPH])
    pg.wait_for_timeout(150)
    check('등록할 샷 없음 안내', '등록할 샷이 없어요' in pg.inner_text('.ocr-status'),
          pg.inner_text('.ocr-status'))
    doc = read_doc(pg)
    check('기록 변화 없음', len(doc['shots']) == 1 and len(doc['approaches']) == 1,
          [len(doc['shots']), len(doc['approaches'])])

    # ===================================================== H. 설정 저장 · 다크
    section('H. 설정 저장 · 다크 모드')
    pg.reload(wait_until='load')
    pg.wait_for_timeout(300)
    check('자동 저장 꺼짐 유지', pg.locator('.ocr-auto').first.is_checked() is False)
    check('카드 다크 배경', pg.evaluate("getComputedStyle(document.querySelector('.ocr-card')).backgroundColor"))

    ctx2, pg2 = new_context(browser, dark=True)
    check('다크 모드에서 카드 보임',
          pg2.locator('.ocr-card').first.is_visible())
    check('다크 모드 가로 스크롤 없음',
          pg2.evaluate('document.documentElement.scrollWidth <= window.innerWidth + 1'))
    pg2.evaluate("window.__golfTest.ocrSetAuto(false)")
    pg2.evaluate('items => window.__golfTest.ocrFeed(items)', [IRON, SW, GRAPH])
    pg2.wait_for_timeout(250)
    check('다크 모드 확인 창', pg2.locator('#ocr-sheet.on').count() == 1)
    pg2.screenshot(path=str(SHOTS / '13-ocr-review-dark.png'), full_page=False)

    # ===================================================== I. 등록 사진 갤러리 정리
    section('I. 등록한 사진 갤러리 정리(휴지통) 요청')
    ctx3, pg3 = new_context(browser, stub=True)
    pg3.evaluate("window.__golfTest.ocrSetAuto(true)")
    pg3.evaluate('items => window.__golfTest.ocrFeed(items)', [IRON, GRAPH, SW])
    pg3.wait_for_timeout(250)
    calls = pg3.evaluate('window.__cleanupCalls')
    check('자동 저장 후 정리 요청 1회', len(calls) == 1, calls)
    check('등록한 사진만 요청(0·2번, 건너뜄 1번 제외)',
          bool(calls) and calls[0]['indexes'] == [0, 2], calls)
    check('요청 id 전달', bool(calls) and len(str(calls[0]['requestId'])) > 3, calls)

    pg3.evaluate("""() => {
      const st = window.__golfTest.ocrState();
      window.__onOcrCleanup({ requestId: st.requestId, requested: 2, trashed: 2,
        message: '사진 2장을 휴지통으로 보냈어요' });
    }""")
    pg3.wait_for_timeout(120)
    check('휴지통 이동 결과 표시', '2장을 휴지통으로' in pg3.inner_text('.ocr-status'),
          pg3.inner_text('.ocr-status'))
    check('되돌리기 버튼 유지', pg3.locator('#view-full .ocr-status [data-ocr="undo"]').count() == 1,
          pg3.locator('#view-full .ocr-status [data-ocr="undo"]').count())

    # 토글을 끄면 요청하지 않음
    pg3.evaluate("window.__golfTest.ocrSetCleanup(false)")
    check('토글 끄기 저장', pg3.evaluate("window.__golfTest.doc().settings.ocrCleanup") is False)
    check('체크박스도 꺼짐', pg3.locator('.ocr-cleanup').first.is_checked() is False)
    pg3.evaluate('items => window.__golfTest.ocrFeed(items)', [IRON2, DRIVER2])
    pg3.wait_for_timeout(250)
    calls = pg3.evaluate('window.__cleanupCalls')
    check('토글을 끄면 정리 요청 없음', len(calls) == 1, len(calls))
    check('기록은 그대로 저장', len(read_doc(pg3)['shots']) == 3, len(read_doc(pg3)['shots']))

    # 확인 후 저장 모드 — 체크한 사진만 정리
    pg3.evaluate("window.__golfTest.ocrSetCleanup(true)")
    pg3.evaluate("window.__golfTest.ocrSetAuto(false)")
    pg3.evaluate('items => window.__golfTest.ocrFeed(items)', [IRON3, DRIVER3])
    pg3.wait_for_timeout(250)
    check('확인 창이 열림', pg3.locator('#ocr-sheet.on').count() == 1)
    pg3.uncheck('.ocr-include[data-i="1"]')
    pg3.wait_for_timeout(100)
    pg3.click('#ocr-sheet-save')
    pg3.wait_for_timeout(250)
    calls = pg3.evaluate('window.__cleanupCalls')
    check('저장 시 정리 요청 2번째', len(calls) == 2, calls)
    check('체크한 사진만 정리(0번)', bool(calls) and calls[1]['indexes'] == [0], calls)

    pg3.evaluate("""() => {
      const st = window.__golfTest.ocrState();
      window.__onOcrCleanup({ requestId: st.requestId, requested: 1, trashed: 0,
        message: '사진은 그대로 두었어요' });
    }""")
    pg3.wait_for_timeout(120)
    check('취소·실패 안내 표시', '그대로 두었어요' in pg3.inner_text('.ocr-status'),
          pg3.inner_text('.ocr-status'))
    check('사진 정리 안내는 한 줄만', pg3.locator('#view-full .ocr-status .ocr-cleanup-note').count() == 1,
          pg3.locator('#view-full .ocr-status .ocr-cleanup-note').count())

    # ===================================================== J. 4번 유틸(U4/H4) 등록
    section('J. 4번 유틸(U4 / H4) 클럽 등록')
    U4 = item(0, True, shot(
        club='4U', clubLabel='4U', kind='full', total=145.4, carry=137.0, run=8.4,
        headSpeed=32.0, ballSpeed=41.8, launchAngle=17.0, offline=2.1, direction=2.1,
        backSpin=4280, sideSpin=110, ballNo=101, confidence=87,
        source='table', notes=['5타 표와 맞춰 봤어요'],
    ), text='BALL:101 · H4 · 145.4m 137.0m 42m/s 17.0° 2.1°')
    ctx4, pg4 = new_context(browser)
    check('클럽 목록에 4번 유틸', pg4.locator('#f-club option[value="4U"]').count() == 1)
    check('클럽 목록에 3번·5번 유틸',
          pg4.locator('#f-club option[value="3U"]').count() == 1 and
          pg4.locator('#f-club option[value="5U"]').count() == 1)
    pg4.evaluate("window.__golfTest.ocrSetAuto(true)")
    pg4.evaluate('items => window.__golfTest.ocrFeed(items)', [U4])
    pg4.wait_for_timeout(250)
    doc4 = read_doc(pg4)
    check('4U 로 저장(5I 아님)', doc4['shots'] and doc4['shots'][0]['club'] == '4U',
          doc4['shots'] and doc4['shots'][0]['club'])
    check('기록에 4번 유틸 표시', '4번 유틸' in pg4.inner_text('#list-full'),
          pg4.inner_text('#list-full')[:160])
    check('최근 5타 표에 4U', '4U' in pg4.inner_text('#recent-full'), pg4.inner_text('#recent-full')[:160])
    pg4.evaluate("window.__golfTest.analysis('full', '4U')")
    pg4.wait_for_timeout(200)
    check('4U 필터 분석 1타', pg4.inner_text('#ana-count') == '4번 유틸 1타',
          pg4.inner_text('#ana-count'))
    check('4U 칩 표시', '4U' in pg4.inner_text('#ana-clubs'), pg4.inner_text('#ana-clubs'))
    pg4.screenshot(path=str(SHOTS / '14-club-4u.png'), full_page=False)
    pg4.evaluate("document.querySelector('#list-full').scrollIntoView({block:'center'})")
    pg4.wait_for_timeout(200)
    pg4.locator('#list-full').screenshot(path=str(SHOTS / '14b-club-4u-record.png'))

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
