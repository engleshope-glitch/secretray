#!/usr/bin/env python3
"""부자재 재고관리 APK 내장 페이지 QA — WebView 환경을 흉내 내 브리지·CSV/JSON 내보내기·입출고·복원을 확인한다.

앱은 페이지를 고치지 않고 세 개의 스크립트를 주입한다(WebBridgeScript.kt).
그 스크립트 원문을 Kotlin 파일에서 그대로 읽어 브라우저에 넣고, `SubMaterialInventoryAndroid` 다리를
가짜로 세워 다음을 확인한다.

1. 페이지 로드 · 빈 상태 · 버전 표시(v1.0.0)
2. 내보내기 가로채기 스크립트 설치 · 하단 안전영역(--safe-b 48px)
3. 품목 등록 · 입고 · 출고 · 실사조정 → 재고 자동 반영 · 부족/품절 표시
4. 재고 CSV · 입출고 기록 CSV → 48KB 조각 전송 → 파일 내용 확인
5. JSON 백업 → 조각 전송 → 복원(파일 선택) · 큰 백업의 다중 조각 전송
6. 기록 삭제 → 재고 복원
7. 뒤로가기 스크립트(BACK_JS)가 모달을 닫는다
8. Supabase 오류 구분 — 42501 권한 오류는 '오류'+GRANT 안내(토큰 갱신 없음),
   실제 401(JWT expired)은 토큰 갱신 1회 후 재시도(성공 확인)
9. 콘솔 오류 0건 · 페이지 예외 0건

실행: python3 tools/qa_webview.py [--index app/src/main/assets/www/index.html]
"""
import argparse
import base64
import functools
import http.server
import json
import os
import pathlib
import re
import socketserver
import sys
import threading
import time

os.environ['LD_LIBRARY_PATH'] = '/workspace/tmp/sysroot/usr/lib/x86_64-linux-gnu:' + os.environ.get('LD_LIBRARY_PATH', '')

from playwright.sync_api import sync_playwright  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parents[1]
KOTLIN_BRIDGE = ROOT / 'app/src/main/java/com/submaterialinventory/app/core/WebBridgeScript.kt'
RESULTS = []


def check(name, ok, detail=''):
    RESULTS.append((name, bool(ok), detail))
    print(('PASS  ' if ok else 'FAIL  ') + name + ((' — ' + str(detail)) if detail else ''))


def raw_string(name: str) -> str:
    """Kotlin 의 `val NAME: String = \"\"\"...\"\"\".trimIndent()` 본문을 꺼낸다."""
    src = KOTLIN_BRIDGE.read_text(encoding='utf-8')
    m = re.search(r'val ' + name + r': String = """(.*?)"""\.trimIndent\(\)', src, re.S)
    if not m:
        raise SystemExit(f'{name} 를 WebBridgeScript.kt 에서 찾지 못했습니다')
    text = m.group(1)
    text = text.replace("${'$'}", '$').replace('$BRIDGE_NAME', 'SubMaterialInventoryAndroid')
    return text


def safe_area_js(px: int) -> str:
    src = KOTLIN_BRIDGE.read_text(encoding='utf-8')
    start = src.index('fun safeAreaJs')
    ret = src.index('return """', start)
    end = src.index('""".trimIndent()', ret)
    body = src[ret + len('return """'):end]
    return body.replace('${v}', str(px))


STUB = """
window.__saves = [];
window.__toasts = [];
window.__cancelled = [];
window.__active = {};
window.__chunkSeq = 0;
window.__failChunkAt = 0;
window.SubMaterialInventoryAndroid = {
  version: function () { return '1.0.0'; },
  toast: function (m) { window.__toasts.push(String(m)); },
  beginSave: function (name) {
    window.__chunkSeq += 1;
    var id = 'tok-' + window.__chunkSeq;
    window.__active[id] = { name: String(name), parts: [] };
    return id;
  },
  appendSave: function (id, b64) {
    var s = window.__active[id];
    if (!s) return false;
    if (window.__failChunkAt && s.parts.length + 1 >= window.__failChunkAt) return false;
    s.parts.push(String(b64));
    return true;
  },
  endSave: function (id) {
    var s = window.__active[id];
    if (!s) return;
    delete window.__active[id];
    window.__saves.push({ name: s.name, b64: s.parts.join(''), chunks: s.parts.length });
  },
  cancelSave: function (id) {
    delete window.__active[id];
    window.__cancelled.push(String(id));
  }
};
"""


class QuietHandler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, directory=None, **kwargs):
        super().__init__(*args, directory=directory, **kwargs)

    def log_message(self, fmt, *args):
        pass

    def guess_type(self, path):
        if path.endswith('.js'):
            return 'application/javascript'
        if path.endswith('.webmanifest'):
            return 'application/manifest+json'
        return super().guess_type(path)


def serve(directory: pathlib.Path):
    handler = functools.partial(QuietHandler, directory=str(directory))
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    httpd = socketserver.ThreadingTCPServer(('127.0.0.1', 0), handler)
    httpd.daemon_threads = True
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd


def wait_for(page, expr, timeout=8000):
    end = time.time() + timeout / 1000.0
    while time.time() < end:
        try:
            if page.evaluate(expr):
                return True
        except Exception:
            pass
        time.sleep(0.08)
    return False


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument('--index', default=str(ROOT / 'app/src/main/assets/www/index.html'))
    ap.add_argument('--report', default=str(ROOT / 'docs/qa-webview-report.txt'))
    args = ap.parse_args()

    index = pathlib.Path(args.index)
    if not index.exists():
        raise SystemExit(f'index 없음: {index}')

    out_dir = ROOT / 'tmp/qa'
    out_dir.mkdir(parents=True, exist_ok=True)

    export_hook = raw_string('EXPORT_HOOK')
    back_js = raw_string('BACK_JS')
    safe_js = safe_area_js(48)
    assert 'SubMaterialInventoryAndroid' in export_hook, export_hook[:200]

    httpd = serve(index.parent)
    port = httpd.server_address[1]
    console_errors = []
    page_errors = []
    expected_console = []

    with sync_playwright() as pw:
        browser = pw.chromium.launch()
        ctx = browser.new_context(
            viewport={'width': 390, 'height': 844},
            device_scale_factor=2.625,
            is_mobile=True,
            has_touch=True,
            locale='ko-KR',
        )
        page = ctx.new_page()
        page.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
        page.on('pageerror', lambda e: page_errors.append(str(e)))
        page.add_init_script(STUB)
        page.goto(f'http://127.0.0.1:{port}/index.html', wait_until='load')
        page.wait_for_function('window.__SUB_READY === true', timeout=15000)

        # 1. 첫 화면
        check('내장 페이지 로드 · 준비 완료', page.evaluate('window.__SUB_READY === true'))
        check('화면 버전 v1.0.0', page.inner_text('#verLabel').strip() == 'v1.0.0' and 'v1.0.0' in page.title(), page.title())
        check('빈 상태 안내', '아직 등록된 품목이 없어요' in page.inner_text('#list'))
        check('하단 다리 이름 · 버전', page.evaluate("window.SubMaterialInventoryAndroid.version() === '1.0.0'"))

        # 2. 주입 스크립트
        ok = page.evaluate(export_hook)
        check('내보내기 가로채기 스크립트가 설치된다', ok is True and page.evaluate('!!window.__subNativeExportHook'), ok)
        page.evaluate(safe_js)
        safe_b = page.evaluate("getComputedStyle(document.documentElement).getPropertyValue('--safe-b').trim()")
        fab_bottom = page.evaluate("getComputedStyle(document.querySelector('.fab')).bottom")
        check('--safe-b 가 앱이 준 48px 로 고정된다', safe_b == '48px', safe_b)
        check('품목 버튼이 안전영역 위로 올라간다(16px + 48px)', fab_bottom.startswith('64'), fab_bottom)

        # 3. 품목 등록
        def add_item(name, category, spec, unit, safety, location='', note=''):
            page.click('#btnAdd')
            page.wait_for_selector('#itemForm')
            page.fill('[data-testid="item-name"]', name)
            page.fill('[data-testid="item-category"]', category)
            page.fill('[data-testid="item-spec"]', spec)
            page.fill('[data-testid="item-unit"]', unit)
            page.fill('[data-testid="item-safety"]', safety)
            if location:
                page.fill('[data-testid="item-location"]', location)
            if note:
                page.fill('[data-testid="item-note"]', note)
            page.click('[data-testid="item-save"]')
            page.wait_for_selector('#itemForm', state='detached')

        add_item('육각 너트 M8', '볼트/너트', 'M8 × 20mm', '개', '20', 'A-1 선반', '2층 배관 고정용')
        add_item('실리콘 실란트', '실리콘', '300ml 화이트', '개', '5', 'B-2')
        add_item('절연 테이프', '테이프', '20mm × 10m', '롤', '0', 'C-1')
        page.wait_for_function("document.querySelectorAll('#list .only-mobile .card').length === 3", timeout=5000)
        doc = page.evaluate("JSON.parse(localStorage.getItem('sub-material-inventory.db.v1'))")
        check('품목 3개가 저장된다', len(doc['items']) == 3 and doc['items'][0]['name'] == '육각 너트 M8', [i['name'] for i in doc['items']])
        check('안전재고·보관위치·비고가 그대로 저장된다',
              doc['items'][0]['safetyStock'] == 20 and doc['items'][0]['location'] == 'A-1 선반' and doc['items'][0]['note'] == '2층 배관 고정용')

        # 품명 필수 검증
        page.click('#btnAdd')
        page.wait_for_selector('#itemForm')
        page.click('[data-testid="item-save"]')
        check('품명 없이 저장하면 막고 안내한다',
              '품명을 입력' in page.inner_text('[data-testid="item-error"]') and page.evaluate("!!document.querySelector('#itemForm')"))
        page.locator('#modal .x-btn').click()

        # 4. 입출고 — 빠른 버튼(입고) · 상세(출고/실사조정)
        def quick_tx(name, which, qty, **extra):
            page.locator('#list .only-mobile .card', has_text=name).first.locator(f'[data-testid="quick-{which}"]').click()
            page.wait_for_selector('#txForm')
            page.fill('[data-testid="tx-qty"]', str(qty))
            for k, v in extra.items():
                page.fill(f'[data-testid="tx-{k}"]', v)
            page.click('[data-testid="tx-save"]')
            page.wait_for_selector('#txForm', state='detached')

        def detail_tx(name, kind, qty, **extra):
            page.locator('#list .only-mobile .card', has_text=name).first.locator('.name').click()
            page.wait_for_selector('.stock-hero')
            btn = {'in': 'detail-in', 'out': 'detail-out', 'adjust': 'detail-adjust'}[kind]
            page.click(f'[data-testid="{btn}"]')
            page.wait_for_selector('#txForm')
            page.fill('[data-testid="tx-qty"]', str(qty))
            for k, v in extra.items():
                page.fill(f'[data-testid="tx-{k}"]', v)
            page.click('[data-testid="tx-save"]')
            page.wait_for_selector('#txForm', state='detached')
            page.wait_for_selector('.stock-hero')
            stock = page.inner_text('[data-testid="detail-stock"]')
            page.locator('#modal .x-btn').click()
            page.wait_for_timeout(80)
            return stock

        quick_tx('육각 너트 M8', 'in', 50, partner='대한철물', site='김천현장', person='박기사', note='1월분 입고')
        check('빠른 입고 50 → 재고 50', wait_for(page, "(() => { const c = [...document.querySelectorAll('#list .only-mobile .card')].find(x => x.textContent.includes('육각 너트 M8')); return !!c && c.querySelector('.stock').textContent.indexOf('50') === 0; })()"))
        s = detail_tx('육각 너트 M8', 'out', 35, partner='김천현장', site='김천현장', person='박기사', note='2층 배관 고정용')
        check('출고 35 → 재고 15 · 부족 표시', s.startswith('15') and page.locator('#list .only-mobile .card', has_text='육각 너트 M8').locator('.state.low').count() == 1, s)
        # 실사조정 15 → 18 (+3): 상세에서 실사조정 폼을 열면 15가 채워진다
        page.locator('#list .only-mobile .card', has_text='육각 너트 M8').first.locator('.name').click()
        page.wait_for_selector('.stock-hero')
        page.click('[data-testid="detail-adjust"]')
        page.wait_for_selector('#txForm')
        pref = page.input_value('[data-testid="tx-qty"]')
        check('실사조정 실사 수량에 현재고 15가 채워진다', pref == '15', pref)
        page.fill('[data-testid="tx-qty"]', '18')
        page.fill('[data-testid="tx-note"]', '월말 실사')
        page.click('[data-testid="tx-save"]')
        page.wait_for_selector('#txForm', state='detached')
        page.wait_for_selector('.stock-hero')
        s = page.inner_text('[data-testid="detail-stock"]')
        check('실사조정 15→18 (+3)', s.startswith('18'), s)
        page.locator('#modal .x-btn').click()
        detail_tx('실리콘 실란트', 'in', 10, partner='대한철물')
        detail_tx('절연 테이프', 'in', 3, partner='대한철물')
        doc = page.evaluate("JSON.parse(localStorage.getItem('sub-material-inventory.db.v1'))")
        check('입출고 기록 5건 저장', len(doc['transactions']) == 5, len(doc['transactions']))
        adj = [t for t in doc['transactions'] if t['type'] == 'adjust']
        check('실사조정은 조정 수량(+3)과 실사 수량(18)을 함께 저장', len(adj) == 1 and adj[0]['qty'] == 3 and adj[0]['counted'] == 18, adj)
        page.wait_for_function("document.querySelector('#tabHistN').textContent === '5'", timeout=3000)
        check('기록 탭 5건 · 총 재고 31', page.inner_text('#tabHistN') == '5'
              and page.inner_text('[data-testid="kpi-stock"] .k-v').strip() == '31', page.inner_text('[data-testid="kpi-stock"] .k-v'))

        # 5. 재고 CSV 내보내기 → 다리 → 파일
        page.click('#btnMenu')
        page.wait_for_selector('[data-testid="menu-csv-stock"]')
        page.click('[data-testid="menu-csv-stock"]')
        ok = wait_for(page, 'window.__saves.length === 1')
        saved = page.evaluate('window.__saves[0]')
        check('재고 CSV 가 다리로 조각 전송된다', ok and saved['name'].startswith('부자재재고_') and saved['chunks'] >= 1, saved.get('name'))
        check('재고 CSV 파일명 형식', re.fullmatch(r'부자재재고_\d{8}_\d{4}\.csv', saved['name']) is not None, saved['name'])
        csv_bytes = base64.b64decode(saved['b64'])
        check('CSV 는 UTF-8 BOM 으로 시작한다', csv_bytes.startswith(b'\xef\xbb\xbf'))
        csv_text = csv_bytes.decode('utf-8-sig')
        lines = [l for l in csv_text.replace('\r\n', '\n').split('\n') if l]
        check('재고 CSV 머리글 9칸', lines[0] == '품명,분류,규격,단위,현재고,안전재고,상태,보관위치,비고', lines[0])
        check('재고 CSV 3행 · 너트 18개 부족', len(lines) == 4 and '육각 너트 M8,볼트/너트,M8 × 20mm,개,18,20,부족,A-1 선반,2층 배관 고정용' in lines,
              lines[1:4])
        (out_dir / saved['name']).write_bytes(csv_bytes)
        page.locator('#modal .x-btn').click()

        # 6. 기록 CSV
        page.click('#btnMenu')
        page.wait_for_selector('[data-testid="menu-csv-history"]')
        page.click('[data-testid="menu-csv-history"]')
        ok = wait_for(page, 'window.__saves.length === 2')
        saved2 = page.evaluate('window.__saves[1]')
        check('기록 CSV 파일명 형식', ok and re.fullmatch(r'부자재_입출고기록_\d{8}_\d{4}\.csv', saved2['name']) is not None, saved2['name'])
        hist_text = base64.b64decode(saved2['b64']).decode('utf-8-sig')
        hlines = [l for l in hist_text.replace('\r\n', '\n').split('\n') if l]
        check('기록 CSV 머리글 11칸 · 5행', hlines[0] == '날짜,구분,품명,규격,단위,수량,실사수량,거래처,현장,담당자,비고' and len(hlines) == 6, hlines[0])
        check('기록 CSV — 출고 -35 · 실사 3/실사 18', any('출고,육각 너트 M8' in l and ',-35,' in l and '2층 배관 고정용' in l for l in hlines)
              and any('실사조정,육각 너트 M8' in l and ',3,18,' in l for l in hlines), hlines[1:4])
        page.locator('#modal .x-btn').click()

        # 7. JSON 백업 → 복원
        page.click('#btnMenu')
        page.wait_for_selector('[data-testid="menu-json-backup"]')
        page.click('[data-testid="menu-json-backup"]')
        ok = wait_for(page, 'window.__saves.length === 3')
        saved3 = page.evaluate('window.__saves[2]')
        check('JSON 백업 파일명 형식', ok and re.fullmatch(r'부자재재고_백업_\d{8}_\d{4}\.json', saved3['name']) is not None, saved3['name'])
        backup_path = out_dir / saved3['name']
        backup_path.write_bytes(base64.b64decode(saved3['b64']))
        payload = json.loads(backup_path.read_text(encoding='utf-8'))
        check('JSON 백업 내용 — app · 품목 3 · 기록 5', payload.get('app') == 'sub-material-inventory' and payload.get('kind') == 'backup'
              and len(payload['doc']['items']) == 3 and len(payload['doc']['transactions']) == 5, payload.get('counts'))
        page.locator('#modal .x-btn').click()

        # 큰 백업 → 여러 조각(48KB)으로 전송되는지
        page.evaluate("""() => {
          const now = __SUB.nowISO();
          for (let i = 1; i <= 260; i++) {
            __SUB.S.doc.items.push(__SUB.normalizeItem({ id: 'bulk-' + i, name: '대량 품목 ' + i,
              category: '소모품', spec: 'M' + i, unit: '개', safetyStock: 5, location: 'Z-' + (i % 20),
              note: '대량 백업 조각 확인용 메모 '.repeat(6) + i, createdAt: now, updatedAt: now }));
          }
          __SUB.commit();
        }""")
        page.click('#btnMenu')
        page.wait_for_selector('[data-testid="menu-json-backup"]')
        page.click('[data-testid="menu-json-backup"]')
        ok = wait_for(page, 'window.__saves.length === 4', 15000)
        saved4 = page.evaluate('window.__saves[3]')
        big = base64.b64decode(saved4['b64'])
        big_doc = json.loads(big.decode('utf-8'))
        check('큰 백업(260품목 추가)이 여러 조각으로 전송된다', ok and saved4['chunks'] >= 2 and len(big) > 48 * 1024,
              f"chunks={saved4['chunks']} bytes={len(big)}")
        check('조각을 이어 붙인 내용이 그대로다', len(big_doc['doc']['items']) == 263 and big_doc['doc']['items'][-1]['name'] == '대량 품목 260')
        page.locator('#modal .x-btn').click()

        # 작은 백업 파일로 복원
        page.set_input_files('#jsonInput', str(backup_path))
        page.wait_for_selector('[data-testid="dorestore"]', timeout=6000)
        page.click('[data-testid="dorestore"]')
        ok = wait_for(page, "JSON.parse(localStorage.getItem('sub-material-inventory.db.v1')).items.length === 3", 6000)
        check('백업 파일에서 복원 → 품목 3 · 기록 5', ok and page.evaluate("JSON.parse(localStorage.getItem('sub-material-inventory.db.v1')).transactions.length === 5"))
        doc = page.evaluate("JSON.parse(localStorage.getItem('sub-material-inventory.db.v1'))")
        check('복원 후 너트 재고 18 유지', page.evaluate("__SUB.stockOf(__SUB.S.doc.items.find(i => i.name === '육각 너트 M8').id)") == 18)

        # 8. 기록 삭제 → 재고 복원 (출고 35 삭제 → 너트 53)
        page.click('#tabHistory')
        page.wait_for_timeout(200)
        page.locator('#hList .only-mobile .card', has_text='−35').first.locator('.name').click()
        page.wait_for_selector('[data-testid="tx-delete"]')
        page.click('[data-testid="tx-delete"]')
        page.wait_for_selector('[data-testid="tx-del-confirm"]')
        check('기록 삭제 확인 — 복원 후 재고 53', page.inner_text('[data-testid="tx-del-after"]').strip().startswith('53'),
              page.inner_text('[data-testid="tx-del-after"]'))
        page.click('[data-testid="tx-del-confirm"]')
        page.wait_for_timeout(250)
        after_del = page.evaluate("__SUB.stockOf(__SUB.S.doc.items.find(i => i.name === '육각 너트 M8').id)")
        check('기록 삭제 → 재고 53 복원 · 기록 4건', after_del == 53 and page.inner_text('#tabHistN') == '4', (after_del, page.inner_text('#tabHistN')))
        page.click('#tabStock')
        page.wait_for_timeout(150)

        # 9. 뒤로가기 — 모달 먼저 닫기
        page.click('#btnMenu')
        page.wait_for_selector('.menu-list')
        closed = page.evaluate(back_js)
        hidden = page.evaluate("document.getElementById('overlay').hidden")
        check('뒤로가기 스크립트가 열린 모달을 닫는다', closed is True and hidden is True, f'closed={closed} hidden={hidden}')
        quiet = page.evaluate(back_js)
        check('모달이 없으면 뒤로가기는 앱에 맡긴다', quiet is False, quiet)

        # 10. Supabase 오류 구분 — 42501 권한 / 401 토큰 만료
        SB = 'https://zzrgjdzybrjemkorrlmj.supabase.co'
        UID = '11111111-1111-1111-1111-111111111111'

        def arm(auth=True):
            page.evaluate("""(auth) => {
              const C = __SUB.cloud;
              C.busy = false; C.err = ''; C.permErr = false; C.tableMissing = false; C.dirty = false;
              C.nextPollAt = Date.now() + 60000;
              if (auth) {
                C.auth = { access_token: 'old-token', refresh_token: 'old-refresh', expires_at: Date.now() + 3600 * 1000, user_id: '%s', email: 'qa@example.com' };
                __SUB.S.auth = C.auth;
              } else { C.auth = null; __SUB.S.auth = null; }
            }""" % UID, auth)

        def run_pull():
            page.evaluate("() => { __SUB.cloud.nextPollAt = Date.now() + 60000; __SUB.cloud.pull({ silent: true }); }")
            end = time.time() + 4
            while time.time() < end:
                if not page.evaluate('__SUB.cloud.busy'):
                    break
                time.sleep(0.05)
            page.wait_for_timeout(120)

        refresh_calls = []
        rest_auths = []

        def session_body():
            return json.dumps({'access_token': 'fresh-token', 'refresh_token': 'fresh-refresh',
                               'token_type': 'bearer', 'expires_in': 3600,
                               'user': {'id': UID, 'email': 'qa@example.com'}})

        # 10-1. 42501 permission denied — 토큰 갱신 없이 '오류' + GRANT 안내
        def perm_handler(route):
            req = route.request
            if '/auth/v1/token' in req.url:
                refresh_calls.append(req.url)
                route.fulfill(status=200, content_type='application/json', body=session_body())
            else:
                rest_auths.append(req.headers.get('authorization', ''))
                route.fulfill(status=401, content_type='application/json', body=json.dumps({
                    'code': '42501', 'message': 'permission denied for table sub_material_inventory_state'}))

        arm()
        page.route(SB + '/**', perm_handler)
        run_pull()
        st = page.evaluate("({err: __SUB.cloud.err, perm: !!__SUB.cloud.permErr, refresh: 0})")
        check('42501 은 권한 오류로 구분하고 GRANT 를 안내한다', st['perm'] and 'GRANT' in st['err'], st['err'])
        check('42501 에서는 토큰을 갱신하지 않는다', len(refresh_calls) == 0, refresh_calls)
        expected_console.extend(console_errors); console_errors.clear()
        page.unroute(SB + '/**')

        # 10-2. 401 JWT expired — 토큰 갱신 1회 후 재시도 성공
        refresh_calls.clear(); rest_auths.clear()

        def jwt_handler(route):
            req = route.request
            if '/auth/v1/token' in req.url:
                refresh_calls.append(req.url)
                route.fulfill(status=200, content_type='application/json', body=session_body())
                return
            authz = req.headers.get('authorization', '')
            rest_auths.append(authz)
            if authz == 'Bearer old-token':
                route.fulfill(status=401, content_type='application/json', body=json.dumps({'message': 'JWT expired'}))
                return
            if req.method == 'GET':
                route.fulfill(status=200, content_type='application/json', body='[]')
            else:
                route.fulfill(status=201, content_type='application/json', body='[]')

        arm()
        page.route(SB + '/**', jwt_handler)
        run_pull()
        st = page.evaluate("({err: __SUB.cloud.err, busy: __SUB.cloud.busy, auth: __SUB.cloud.auth && __SUB.cloud.auth.access_token})")
        check('401 JWT expired 는 토큰을 1회 갱신하고 다시 시도한다', len(refresh_calls) == 1 and st['auth'] == 'fresh-token', (len(refresh_calls), st['auth']))
        check('갱신한 토큰으로 재시도해 동기화가 끝난다', 'Bearer fresh-token' in rest_auths and st['err'] == '', (rest_auths, st['err']))
        expected_console.extend(console_errors); console_errors.clear()
        page.unroute(SB + '/**')
        arm(False)
        page.evaluate("() => { __SUB.cloud.paint(); }")

        # 11. 오류 0건
        check('콘솔 오류 0건 (의도한 401 모의 응답 제외)', len(console_errors) == 0, console_errors[:5])
        check('페이지 예외 0건', len(page_errors) == 0, page_errors[:5])

        browser.close()

    httpd.shutdown()

    passed = sum(1 for _, ok, _ in RESULTS if ok)
    lines = []
    lines.append('부자재 재고관리 APK 내장 페이지 QA — %d / %d PASS' % (passed, len(RESULTS)))
    lines.append('실행: %s' % time.strftime('%Y-%m-%d %H:%M:%S'))
    lines.append('대상: %s' % index)
    lines.append('의도한 모의 401 응답으로 발생한 콘솔 오류 %d건은 제외함' % len(expected_console))
    lines.append('')
    for name, ok, detail in RESULTS:
        lines.append(('PASS  ' if ok else 'FAIL  ') + name + ((' — ' + str(detail)) if detail else ''))
    report = pathlib.Path(args.report)
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text('\n'.join(lines) + '\n', encoding='utf-8')
    print('\n==== %d / %d PASS ====' % (passed, len(RESULTS)))
    fails = [(n, d) for n, ok, d in RESULTS if not ok]
    for n, d in fails:
        print(' - FAIL:', n, '—', d)
    return 0 if passed == len(RESULTS) else 1


if __name__ == '__main__':
    sys.exit(main())
