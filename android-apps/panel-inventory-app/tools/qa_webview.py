#!/usr/bin/env python3
"""원판재고 관리 APK 내장 페이지 QA — WebView 환경을 흉내 내 브리지·엑셀 입출력·입력 검증을 확인한다.

앱은 페이지를 고치지 않고 세 개의 스크립트를 주입한다(WebBridgeScript.kt).
그 스크립트 원문을 Kotlin 파일에서 그대로 읽어 브라우저에 넣고, `PanelInventoryAndroid` 다리를
가짜로 세워 다음을 확인한다.

1. 페이지 로드 · 초기 14건
2. 엑셀 내보내기가 다리(`saveXlsx`)로 넘어오는지 · 파일이 9칸 형식으로 열리는지
3. 현장명 빈칸이 내보내기/불러오기에서 그대로 유지되는지
4. 등록 폼 필수 7칸 / 선택 2칸(현장명·비고) 검증
5. 뒤로가기 스크립트가 모달을 닫는지
6. v1.0.2 오류 구분 — 42501 권한 오류는 '오류'+GRANT 안내(토큰 갱신 없음),
   실제 401(JWT expired)은 토큰 갱신 1회 후 재시도(성공/실패 모두 확인)
7. 콘솔 오류 0건

실행: python3 tools/qa_webview.py [--index app/src/main/assets/www/index.html]
"""
import argparse
import base64
import json
import os
import http.server
import pathlib
import re
import socketserver
import sys
import threading

os.environ['LD_LIBRARY_PATH'] = '/workspace/tmp/sysroot/usr/lib/x86_64-linux-gnu:' + os.environ.get('LD_LIBRARY_PATH', '')

from playwright.sync_api import sync_playwright  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parents[1]
KOTLIN_BRIDGE = ROOT / 'app/src/main/java/com/panelinventory/app/core/WebBridgeScript.kt'

results = []


def check(name, ok, detail=''):
    results.append((name, bool(ok), detail))
    print(('PASS  ' if ok else 'FAIL  ') + name + ((' — ' + str(detail)) if detail else ''))


def raw_string(name: str) -> str:
    """Kotlin 의 `val NAME: String = \"\"\"...\"\"\".trimIndent()` 본문을 꺼낸다."""
    src = KOTLIN_BRIDGE.read_text()
    m = re.search(r'val ' + name + r': String = """(.*?)"""\.trimIndent\(\)', src, re.S)
    if not m:
        raise SystemExit(f'{name} 를 WebBridgeScript.kt 에서 찾지 못했습니다')
    text = m.group(1)
    text = text.replace("${'$'}", '$').replace('$BRIDGE_NAME', 'PanelInventoryAndroid')
    return text


def safe_area_js(px: int) -> str:
    src = KOTLIN_BRIDGE.read_text()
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
window.PanelInventoryAndroid = {
  version: function () { return '1.1.4'; },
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

    def log_message(self, fmt, *args):  # 조용히
        pass

    def guess_type(self, path):
        if path.endswith('.js'):
            return 'application/javascript'
        return super().guess_type(path)


def serve(directory: pathlib.Path):
    handler = lambda *a, **k: QuietHandler(*a, directory=str(directory), **k)  # noqa: E731
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    httpd = socketserver.ThreadingTCPServer(('127.0.0.1', 0), handler)   # 빈 포트를 골라 쓴다
    httpd.daemon_threads = True
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd


def write_import_xlsx(path: pathlib.Path):
    from openpyxl import Workbook
    wb = Workbook()
    ws = wb.active
    ws.title = '재고'
    ws.append(['날짜', '업체명', '현장명', '판업체명', '색상', '폭', '길이', '수량', '비고'])
    ws.append(['2026-12-08', '테스트상사', '', '테스트판넬', '화이트', 1200, 2400, 2, '현장명빈칸건'])
    ws.append(['2026-12-08', '테스트상사', '김천현장', '테스트판넬', '아이보리', 1000, 2000, 1, '현장명있음'])
    wb.save(path)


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
    import_xlsx = out_dir / '불러오기-테스트.xlsx'
    write_import_xlsx(import_xlsx)

    export_hook = raw_string('EXPORT_HOOK')
    back_js = raw_string('BACK_JS')
    safe_js = safe_area_js(48)
    assert 'PanelInventoryAndroid' in export_hook, export_hook[:200]

    httpd = serve(index.parent)
    port = httpd.server_address[1]
    console_errors = []
    page_errors = []

    with sync_playwright() as pw:
        browser = pw.chromium.launch()
        ctx = browser.new_context(
            viewport={'width': 390, 'height': 844},   # 갤럭시 S 계열 폰 폭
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
        page.wait_for_function('window.__PANEL_READY === true', timeout=15000)
        page.wait_for_selector('#list article.card', timeout=10000)

        # 1. 초기 데이터
        cards = page.eval_on_selector_all('#list article.card', 'els => els.length')
        check('초기 14건이 목록에 보인다', cards == 14, f'{cards}건')
        doc = page.evaluate("JSON.parse(localStorage.getItem('panel.inventory.doc.v1'))")
        empty_sites = [it for it in doc['items'] if not (it.get('site') or '').strip()]
        check('초기 데이터에 현장명 빈칸 3건이 있다', len(empty_sites) == 3, f'{len(empty_sites)}건')

        # 2. 주입 스크립트 — 엑셀 가로채기
        ok = page.evaluate(export_hook)
        check('내보내기 가로채기 스크립트가 설치된다', ok is True and page.evaluate('!!window.__panelNativeExportHook'))

        # 3. 하단 안전영역
        page.evaluate(safe_js)
        safe_b = page.evaluate("getComputedStyle(document.documentElement).getPropertyValue('--safe-b').trim()")
        fab_bottom = page.evaluate("getComputedStyle(document.querySelector('.fab')).bottom")
        check('--safe-b 가 앱이 준 48px 로 고정된다', safe_b == '48px', safe_b)
        # v1.0.6 간격 스케일(4·8·12·16) — .fab bottom 18px → 16px, + 안전영역 48px = 64px
        check('입고 버튼이 안전영역 위로 올라간다(16px + 48px)', fab_bottom.startswith('64'), fab_bottom)

        # 4. 엑셀 내보내기 → 다리 → 파일
        page.click('#btnMenu')
        page.wait_for_selector('[data-act="export"]')
        page.click('[data-act="export"]')
        page.wait_for_selector('#modal .choice label')
        page.locator('#modal .choice label').nth(1).click()   # 전체 목록
        assert page.evaluate("document.querySelector('input[name=scope][value=all]').checked")
        page.click('[data-act="doexport"]')
        page.wait_for_function('window.__saves.length === 1', timeout=10000)
        saved = page.evaluate('window.__saves[0]')
        name = saved['name']
        check('파일 이름이 원판재고_YYYYMMDD_HHmm.xlsx 형식', re.fullmatch(r'원판재고_\d{8}_\d{4}\.xlsx', name) is not None, name)

        xlsx_path = out_dir / name
        xlsx_path.write_bytes(base64.b64decode(saved['b64']))
        check('엑셀 파일 크기가 1KB 이상', xlsx_path.stat().st_size > 1024, f'{xlsx_path.stat().st_size} bytes')

        from openpyxl import load_workbook
        wb = load_workbook(xlsx_path)
        check('시트 이름이 재고', wb.sheetnames == ['재고'], wb.sheetnames)
        ws = wb['재고']
        rows = list(ws.iter_rows(values_only=True))
        header = list(rows[0])
        check('머리글 9칸이 웹앱과 같다',
              header == ['날짜', '업체명', '현장명', '판업체명', '색상', '폭', '길이', '수량', '비고'], header)
        check('내보낸 행이 14건', len(rows) - 1 == 14, f'{len(rows) - 1}건')

        by_note = {r[8]: r for r in rows[1:]}
        blank_site_rows = [r for r in rows[1:] if r[1] == '대한알미늄']
        check('현장명이 빈 원판은 현장명 칸이 빈칸으로 저장된다',
              len(blank_site_rows) == 3 and all((r[2] in (None, '')) for r in blank_site_rows),
              [r[2] for r in blank_site_rows])
        check('비고가 그대로 저장된다', '사이즈 체크 필요' in by_note, list(by_note)[:3])
        check('수량이 숫자로 저장된다', all(isinstance(r[7], (int, float)) for r in rows[1:]), rows[1][7])

        # 5. 엑셀 불러오기 (현장명 빈칸 유지)
        page.set_input_files('#fileInput', str(import_xlsx))
        page.wait_for_selector('[data-act="doimport"]', timeout=10000)
        preview = page.inner_text('#modal')
        check('불러오기 미리보기에 2건이 잡힌다', '2건 불러오기' in preview, preview.split('\n')[0:3])
        page.click('[data-act="doimport"]')
        page.wait_for_function("JSON.parse(localStorage.getItem('panel.inventory.doc.v1')).items.length === 16",
                               timeout=10000)
        doc = page.evaluate("JSON.parse(localStorage.getItem('panel.inventory.doc.v1'))")
        imported = [it for it in doc['items'] if it.get('note') == '현장명빈칸건']
        check('불러온 2건이 추가된다', len(doc['items']) == 16, f'{len(doc["items"])}건')
        check('불러오기에서도 현장명 빈칸이 유지된다',
              len(imported) == 1 and imported[0]['site'] == '', imported)

        # 6. 등록 폼 필수/선택 검증
        def fill_form(**values):
            page.click('#btnAdd')
            page.wait_for_selector('#itemForm')
            for field, value in values.items():
                page.fill(f'#itemForm [name="{field}"]', value)

        base = dict(vendor='테스트판넬', color='그레이', width='1200', length='2400', qty='1')
        fill_form(**base)                       # 업체명 비움
        check('업체명 칸이 required 로 표시된다',
              page.evaluate("document.querySelector('#itemForm [name=company]').required") is True)
        check('현장명 칸은 required 가 아니다',
              page.evaluate("document.querySelector('#itemForm [name=site]').required") is False)
        check('비고 칸은 required 가 아니다',
              page.evaluate("document.querySelector('#itemForm [name=note]').required") is False)
        page.click('#itemForm button[type="submit"]')
        page.wait_for_timeout(400)
        still_open = page.evaluate("!!document.querySelector('#itemForm')")
        count_now = page.evaluate("JSON.parse(localStorage.getItem('panel.inventory.doc.v1')).items.length")
        check('업체명을 비우면 등록되지 않는다', still_open and count_now == 16, f'open={still_open} items={count_now}')

        page.fill('#itemForm [name="company"]', '테스트상사')
        page.fill('#itemForm [name="site"]', '')     # 현장명은 비워 둔다
        page.fill('#itemForm [name="note"]', '현장명빈칸등록')
        page.click('#itemForm button[type="submit"]')
        page.wait_for_function("JSON.parse(localStorage.getItem('panel.inventory.doc.v1')).items.length === 17",
                               timeout=10000)
        doc = page.evaluate("JSON.parse(localStorage.getItem('panel.inventory.doc.v1'))")
        added = [it for it in doc['items'] if it.get('note') == '현장명빈칸등록']
        check('현장명을 비워도 등록된다', len(added) == 1 and added[0]['site'] == '', added)

        # 7. 뒤로가기 — 모달 먼저 닫기
        page.click('#btnMenu')
        page.wait_for_selector('[data-act="export"]')
        closed = page.evaluate(back_js)
        hidden = page.evaluate("document.getElementById('overlay').hidden")
        check('뒤로가기 스크립트가 열린 모달을 닫는다', closed is True and hidden is True, f'closed={closed} hidden={hidden}')
        quiet = page.evaluate(back_js)
        check('모달이 없으면 뒤로가기는 앱에 맡긴다', quiet is False, quiet)

        # 8. v1.0.2 — 서버 오류 구분(42501 권한 / 401 토큰 만료)
        SB = 'https://zzrgjdzybrjemkorrlmj.supabase.co'
        UID = '11111111-1111-1111-1111-111111111111'

        def get_state():
            return page.evaluate(
                "({status: __PANEL.Sync.status, err: __PANEL.Sync.err, perm: !!__PANEL.Sync.permErr,"
                "  label: document.getElementById('syncLabel').textContent})")

        def arm(auth=True):
            page.evaluate(
                "() => {"
                " __PANEL.Sync.busy = false; __PANEL.Sync.err = ''; __PANEL.Sync.permErr = false;"
                + (" __PANEL.S.auth = { access_token: 'old-token', refresh_token: 'old-refresh',"
                   "   expires_at: Date.now() + 3600 * 1000, user_id: '%s', email: 'qa@example.com' };" % UID
                   if auth else "")
                + " }")

        def run_pull():
            page.evaluate("async () => { await __PANEL.Sync.pull(); }")
            page.wait_for_timeout(200)

        refresh_calls = []
        rest_auths = []

        def session_body():
            return json.dumps({'access_token': 'fresh-token', 'refresh_token': 'fresh-refresh',
                               'token_type': 'bearer', 'expires_in': 3600,
                               'user': {'id': UID, 'email': 'qa@example.com'}})

        # 8-1. 42501 permission denied — 토큰 갱신 없이 '오류' + GRANT 안내
        def perm_handler(route):
            req = route.request
            if '/auth/v1/token' in req.url:
                refresh_calls.append(req.url)
                route.fulfill(status=200, content_type='application/json', body=session_body())
            else:
                rest_auths.append(req.headers.get('authorization', ''))
                route.fulfill(status=401, content_type='application/json', body=json.dumps({
                    'code': '42501',
                    'message': 'permission denied for table panel_inventory_state'}))

        arm()
        page.route(SB + '/**', perm_handler)
        run_pull()
        st = get_state()
        check('42501 은 로그인 필요가 아니라 오류로 표시된다', st['status'] == 'error' and st['label'] == '오류', st)
        check('42501 안내에 GRANT 문구가 나온다', 'GRANT' in (st['err'] or ''), st['err'])
        check('42501 안내에 로그인 만료 문구가 없다', '로그인이 만료' not in (st['err'] or ''), st['err'])
        check('42501 은 토큰 갱신을 시도하지 않는다', len(refresh_calls) == 0, f'refresh={len(refresh_calls)}')

        page.click('#btnSync')
        page.wait_for_selector('#modal .sync-info', timeout=5000)
        modal_text = page.inner_text('#modal')
        check('계정 창에 테이블 권한 설정 필요 안내가 보인다',
              '테이블 권한 설정 필요' in modal_text and 'GRANT' in modal_text,
              modal_text.replace('\n', ' ')[:120])
        page.evaluate(back_js)
        page.unroute(SB + '/**', perm_handler)

        # 8-2. 401 JWT expired — 갱신 1회 후 새 토큰으로 재시도해 동기화 성공
        doc = page.evaluate("JSON.parse(localStorage.getItem('panel.inventory.doc.v1'))")
        gets = []
        posts = []

        def refresh_ok_handler(route):
            req = route.request
            if '/auth/v1/token' in req.url:
                refresh_calls.append(req.url)
                route.fulfill(status=200, content_type='application/json', body=session_body())
            elif req.method == 'POST':
                posts.append(req.headers.get('authorization', ''))
                route.fulfill(status=201, content_type='application/json', body='')
            else:
                gets.append(req.headers.get('authorization', ''))
                if len(gets) == 1:
                    route.fulfill(status=401, content_type='application/json', body=json.dumps({
                        'code': 'PGRST301', 'message': 'JWT expired'}))
                else:
                    route.fulfill(status=200, content_type='application/json', body=json.dumps([{
                        'user_id': UID, 'data': doc, 'updated_at': '2026-12-08T06:00:00.000Z'}]))

        arm()
        refresh_calls.clear()
        rest_auths.clear()
        page.route(SB + '/**', refresh_ok_handler)
        run_pull()
        st = get_state()
        check('401(JWT expired)은 갱신 후 재시도해 동기화된다', st['status'] == 'synced', st)
        check('갱신은 refresh_token 으로 1회만 한다', len(refresh_calls) == 1, f'{len(refresh_calls)}회')
        check('재시도 요청은 새 토큰으로 나간다',
              gets[:2] == ['Bearer old-token', 'Bearer fresh-token'], gets[:2])
        check('갱신 뒤 오류 표시가 지워진다', not (st['err'] or ''), st['err'])
        page.unroute(SB + '/**', refresh_ok_handler)

        # 8-3. 갱신 후에도 401 — 재시도 1회로 끝내고 '로그인 필요'
        def refresh_fail_handler(route):
            req = route.request
            if '/auth/v1/token' in req.url:
                refresh_calls.append(req.url)
                route.fulfill(status=200, content_type='application/json', body=session_body())
            else:
                rest_auths.append(req.headers.get('authorization', ''))
                route.fulfill(status=401, content_type='application/json', body=json.dumps({
                    'code': 'PGRST301', 'message': 'JWT expired'}))

        arm()
        refresh_calls.clear()
        rest_auths.clear()
        page.route(SB + '/**', refresh_fail_handler)
        run_pull()
        st = get_state()
        check('갱신 뒤에도 401이면 로그인 필요로 표시된다', st['status'] == 'auth' and st['label'] == '로그인 필요', st)
        check('두 번 실패하면 다시 로그인 안내가 나온다', '로그인이 만료됐어요' in (st['err'] or ''), st['err'])
        check('갱신은 한 번만 시도한다(무한 재시도 없음)', len(refresh_calls) == 1, f'{len(refresh_calls)}회')
        page.unroute(SB + '/**', refresh_fail_handler)

        # ---------- 10. v1.0.4 — 검색(초성·규격) · 마지막 1장 · CSV · JSON 백업/복원 · 입력 검증 ----------
        # 앞선 검사로 바뀐 데이터를 버리고 초기 14건 상태에서 새 기능을 확인한다.
        page.evaluate("localStorage.clear()")
        page.reload(wait_until='load')
        page.wait_for_function('window.__PANEL_READY === true', timeout=15000)
        page.wait_for_selector('#list article.card', timeout=10000)
        # 새로고침하면 페이지가 다시 그려져 주입 스크립트가 사라진다 — 앱처럼 다시 넣는다.
        page.evaluate(export_hook)

        def card_count():
            return page.eval_on_selector_all('#list article.card', 'els => els.length')

        def doc_now():
            return page.evaluate("JSON.parse(localStorage.getItem('panel.inventory.doc.v1'))")

        def search(q):
            page.fill('#q', q)
            page.wait_for_timeout(320)

        base_doc = doc_now()
        n_dm = sum(1 for it in base_doc['items'] if it['vendor'] == '대명화성')
        search('ㄷㅁㅎㅅ')
        check('초성 검색(ㄷㅁㅎㅅ)으로 대명화성 원판을 찾는다', card_count() == n_dm, f'{card_count()} / {n_dm}건')

        n_dim = sum(1 for it in base_doc['items'] if it['width'] == 1250 and it['length'] == 4000)
        search('1250x4000')
        check('규격 검색(1250x4000)으로 맞는 원판만 보인다', card_count() == n_dim, f'{card_count()} / {n_dim}건')
        search('1250*4000')
        check('규격을 *(곱하기)로 써도 찾는다', card_count() == n_dim, f'{card_count()}건')

        search('')
        check('검색을 지우면 전체 목록으로 돌아온다', card_count() == len(base_doc['items']), f'{card_count()}건')

        # 마지막 1장(재고 부족) 배지·필터
        n_low = sum(1 for it in base_doc['items'] if it['status'] != 'done' and it['qty'] == 1)
        badges = page.eval_on_selector_all('#list .list-cards .low-badge', 'els => els.length')
        check('마지막 1장 배지가 1장 남은 원판 수와 같다', badges == n_low, f'{badges} / {n_low}건')
        page.click('#btnFilter')
        page.wait_for_selector('#fOnlyLow')
        page.evaluate("(() => { const c = document.getElementById('fOnlyLow'); c.checked = true; c.dispatchEvent(new Event('change')); })()")
        page.wait_for_timeout(200)
        check('마지막 1장 필터가 그 원판만 보여 준다', card_count() == n_low, f'{card_count()} / {n_low}건')
        page.evaluate("__PANEL.S.ui.onlyLow = false; __PANEL.S.ui.panelOpen = false; __PANEL.renderAll();")
        page.wait_for_timeout(150)
        check('요약줄에 마지막 1장 건수가 나온다', ('마지막 1장 ' + str(n_low) + '건') in page.inner_text('#stats'),
              page.inner_text('#stats').replace('\n', ' ')[:90])

        # CSV 내보내기
        page.click('#btnMenu')
        page.wait_for_selector('[data-act="export"]')
        page.click('[data-act="export"]')
        page.wait_for_selector('#modal .choice label')
        page.locator('#modal .choice label').nth(1).click()   # 전체 목록
        page.locator('#modal .choice label').nth(3).click()   # CSV
        page.click('[data-act="doexport"]')
        page.wait_for_function('window.__saves.length === 1', timeout=10000)
        saved = page.evaluate('window.__saves[0]')
        cname = saved['name']
        check('CSV 파일 이름이 원판재고_YYYYMMDD_HHmm.csv 형식',
              re.fullmatch(r'원판재고_\d{8}_\d{4}\.csv', cname) is not None, cname)
        csv_text = base64.b64decode(saved['b64']).decode('utf-8')
        lines = [l for l in csv_text.lstrip('\ufeff').split('\r\n') if l]
        check('CSV 맨 앞에 BOM 이 붙는다', csv_text.startswith('\ufeff'))
        check('CSV 머리글이 9칸과 같다',
              lines[0].split(',') == ['날짜', '업체명', '현장명', '판업체명', '색상', '폭', '길이', '수량', '비고'], lines[0])
        check('CSV 행 수가 전체 건수와 같다', len(lines) - 1 == len(base_doc['items']), f'{len(lines) - 1}건')
        csv_escape = page.evaluate("__PANEL.buildCsv([['a,b', 'c\"d', '줄\\n바꿈']])")
        check('CSV는 쉼표·따옴표·줄바꿈을 따옴표로 감싼다',
              '"a,b"' in csv_escape and '"c""d"' in csv_escape and '"줄\n바꿈"' in csv_escape, csv_escape[:60])

        # JSON 백업 — 배너 → 메뉴 → 백업 파일
        banner_hidden = page.evaluate("document.getElementById('backupBanner').hidden")
        btext = '' if banner_hidden else page.inner_text('#backupBanner')
        check('백업한 적이 없으면 목록 위에 백업 권유 배너가 뜬다',
              banner_hidden is False and '백업한 적이 없어요' in btext, btext.replace('\n', ' ')[:70])

        page.click('#btnMenu')
        page.wait_for_selector('[data-act="backup"]')
        check('메뉴에 백업·복원 항목이 있다', '백업 · 복원' in page.inner_text('#modal'))
        page.click('#modal [data-act="backup"]')
        page.wait_for_selector('#modal [data-act="jsonbackup"]')
        page.click('#modal [data-act="jsonbackup"]')
        page.wait_for_function('window.__saves.length === 2', timeout=10000)
        saved = page.evaluate('window.__saves[1]')
        jname = saved['name']
        check('JSON 백업 이름이 원판재고_백업_YYYYMMDD_HHmm.json 형식',
              re.fullmatch(r'원판재고_백업_\d{8}_\d{4}\.json', jname) is not None, jname)
        payload = json.loads(base64.b64decode(saved['b64']).decode('utf-8'))
        check('백업 파일에 앱 표시·건수·문서가 들어 있다',
              payload.get('app') == 'panel-inventory' and payload['counts']['items'] == len(base_doc['items'])
              and len(payload['doc']['items']) == len(base_doc['items']),
              f"app={payload.get('app')} items={payload['counts']['items']} doc={len(payload['doc']['items'])}")
        check('백업 파일이 원래 문서의 id 를 그대로 담는다',
              payload['doc']['items'][0]['id'] == base_doc['items'][0]['id'], payload['doc']['items'][0]['id'])

        # v1.1.2 — 파일을 조각(48KB)으로 나눠 받는다(한 번에 거대한 base64 문자열을 넘기지 않음)
        small_bytes = len(base64.b64decode(saved['b64']))
        check('작은 백업도 beginSave→appendSave→endSave 조각 경로로 넘어온다',
              saved.get('chunks', 0) >= 1 and not page.evaluate('Object.keys(window.__active).length'),
              f"{saved.get('chunks')}조각 · {small_bytes} bytes")

        page.evaluate("""() => {
          var d = __PANEL.S.doc;
          for (var i = 0; i < 400; i++) {
            d.items.push({id: 'big-' + i, date: '2026-12-01', company: '큰백업상사', site: '현장' + i,
              vendor: '판업체', color: '화이트', width: 1250, length: 5340, qty: 1,
              note: '큰 백업 조각 검증용 비고 ' + i, status: 'active',
              createdAt: '2026-12-01T00:00:00.000Z', updatedAt: '2026-12-01T00:00:00.000Z'});
          }
        }""")
        page.evaluate("__PANEL.doJsonBackup()")
        page.wait_for_function('window.__saves.length === 3', timeout=20000)
        big = page.evaluate('window.__saves[2]')
        big_raw = base64.b64decode(big['b64'])
        big_payload = json.loads(big_raw.decode('utf-8'))
        expected_chunks = (len(big_raw) + 48 * 1024 - 1) // (48 * 1024)
        check('큰 백업은 48KB 조각 여러 개로 나눠 보낸다',
              big['chunks'] > 1 and big['chunks'] == expected_chunks,
              f"{big['chunks']}조각 · {len(big_raw)} bytes")
        check('조각을 이어 붙인 백업이 원본 건수·내용과 같다',
              len(big_payload['doc']['items']) == len(base_doc['items']) + 400
              and big_payload['doc']['items'][-1]['id'] == 'big-399'
              and big_payload['doc']['items'][-1]['note'] == '큰 백업 조각 검증용 비고 399',
              f"{len(big_payload['doc']['items'])}건")

        # 조각 받기가 실패하면 cancelSave 로 정리하고 저장 완료(endSave)로 넘기지 않는다
        page.evaluate("window.__failChunkAt = 1; __PANEL.doJsonBackup()")
        page.wait_for_function('window.__cancelled.length === 1', timeout=10000)
        page.wait_for_timeout(200)
        check('조각 받기가 실패하면 cancelSave 로 정리하고 저장 완료로 넘기지 않는다',
              page.evaluate('window.__saves.length') == 3
              and page.evaluate('window.__cancelled.length') == 1,
              f"cancelled={page.evaluate('window.__cancelled.length')} saves={page.evaluate('window.__saves.length')}")
        page.evaluate("window.__failChunkAt = 0")
        # 큼지막하게 넣었던 항목을 되돌려 이후 검사(복원 등)에 영향이 없게 한다.
        page.evaluate("(() => { __PANEL.S.doc.items.splice(__PANEL.S.doc.items.length - 400, 400); })()")

        page.click('#modal [data-act="close"]')
        check('백업한 직후에는 배너가 사라진다',
              page.evaluate("document.getElementById('backupBanner').hidden") is True)

        # 복원 — 백업 파일 미리보기 → 되돌리기 → 합치기
        backup_file = out_dir / '복원-테스트.json'
        small_doc = {
            'v': 1,
            'items': [
                {'id': 'bk-1', 'date': '2026-12-01', 'company': '복원상사', 'site': '', 'vendor': '복원판넬',
                 'color': '블랙', 'width': 1200, 'length': 2400, 'qty': 3, 'note': '',
                 'status': 'active', 'createdAt': '2026-12-01T00:00:00.000Z', 'updatedAt': '2026-12-01T00:00:00.000Z'},
                {'id': 'bk-2', 'date': '2026-12-01', 'company': '복원상사', 'site': '복원현장', 'vendor': '복원판넬',
                 'color': '실버', 'width': 1000, 'length': 2000, 'qty': 1, 'note': '',
                 'status': 'active', 'createdAt': '2026-12-01T00:00:00.000Z', 'updatedAt': '2026-12-01T00:00:00.000Z'},
            ],
            'history': [{'id': 'bh-1', 'ts': '2026-12-01T00:00:00.000Z', 'type': 'in', 'itemId': 'bk-1',
                         'label': '입고', 'qty': 3, 'memo': '', 'data': None}],
            'deleted': {}, 'presets': [], 'presetDeleted': {},
            'meta': {'updatedAt': '2026-12-01T00:00:00.000Z'},
        }
        backup_file.write_text(json.dumps({
            'app': 'panel-inventory', 'kind': 'backup', 'v': 1,
            'exportedAt': '2026-12-10T02:00:00.000Z',
            'counts': {'items': 2}, 'doc': small_doc,
        }, ensure_ascii=False), encoding='utf-8')

        n_before = len(base_doc['items'])
        page.set_input_files('#jsonInput', str(backup_file))
        page.wait_for_selector('[data-act="dorestore"]', timeout=10000)
        pv = page.inner_text('#modal')
        flat = re.sub(r'\s+', ' ', pv)
        check('복원 미리보기에 백업 건수·시각·현재 건수가 보인다',
              '재고 2 건' in flat and '12.10' in flat and '지금 이 기기' in flat, flat[:120])
        page.click('[data-act="dorestore"]')
        page.wait_for_function("JSON.parse(localStorage.getItem('panel.inventory.doc.v1')).items.length === 2", timeout=10000)
        after = doc_now()
        check('복원하면 백업의 2건으로 바뀐다',
              len(after['items']) == 2 and after['items'][0]['id'] == 'bk-1', f"{len(after['items'])}건")
        check('복원 전 데이터가 자동 저장된다',
              page.evaluate("JSON.parse(localStorage.getItem('panel.inventory.snapshot.v1')).doc.items.length") == n_before)
        check('복원으로 사라진 원판은 삭제 표시가 남는다', len(after['deleted']) >= n_before - 2, f"{len(after['deleted'])}건")
        check('복원한 항목의 수정 시각이 지금으로 올라간다', after['items'][0]['updatedAt'] > '2026-12-10',
              after['items'][0]['updatedAt'])

        page.evaluate("__PANEL.restoreSnapshot()")
        page.wait_for_timeout(300)
        back = doc_now()
        check('복원을 되돌리면 원래 건수로 돌아온다', len(back['items']) == n_before, f"{len(back['items'])} / {n_before}건")

        page.evaluate("document.getElementById('jsonInput').value = ''")   # 같은 파일도 다시 고를 수 있게
        page.set_input_files('#jsonInput', str(backup_file))
        page.wait_for_selector('[data-act="dorestore"]', timeout=10000)
        page.locator('#modal .choice label').nth(1).click()   # 백업 내용만 더하기
        page.click('[data-act="dorestore"]')
        page.wait_for_timeout(400)
        merged = doc_now()
        check('합치기 복원은 기존 목록에 백업 항목을 더한다', len(merged['items']) == n_before + 2,
              f"{len(merged['items'])}건")

        # 입력 검증 — 음수·소수 수량 (브라우저 기본 검증을 건너뛰고 페이지 자체 검증을 본다)
        def toast_text():
            return page.inner_text('#toast') if page.evaluate("!document.getElementById('toast').hidden") else ''

        def open_form():
            page.click('#btnAdd')
            page.wait_for_selector('#itemForm')
            for k, v in (('date', '2026-12-17'), ('vendor', '검증판넬'), ('color', '그레이'),
                         ('width', '1200'), ('length', '2400'), ('company', '검증상사')):
                page.fill(f'#itemForm [name="{k}"]', v)

        def submit_qty(qty):
            page.evaluate("""(q) => {
  const f = document.querySelector('#itemForm');
  const el = f.querySelector('[name=qty]');
  el.value = q;
  f.dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }));
}""", qty)
            page.wait_for_timeout(200)
            return toast_text()

        n0 = len(doc_now()['items'])
        open_form()
        check('수량 칸은 1장 미만을 막는 min 을 가진다',
              page.evaluate("document.querySelector('#itemForm [name=qty]').min") == '1')
        msg = submit_qty('0')
        check('수량 0장은 등록되지 않고 안내가 뜬다', '정수' in msg and len(doc_now()['items']) == n0, msg)
        msg = submit_qty('1.5')
        check('수량 1.5장(소수)은 등록되지 않고 안내가 뜬다', '정수' in msg and len(doc_now()['items']) == n0, msg)
        msg = submit_qty('-2')
        check('수량 -2장(음수)은 등록되지 않고 안내가 뜬다', '정수' in msg and len(doc_now()['items']) == n0, msg)
        msg = submit_qty('10000')
        check('수량 10,000장(과다)은 등록되지 않고 안내가 뜬다', '9,999' in msg and len(doc_now()['items']) == n0, msg)
        page.click('#modal [data-act="close"]')

        # 출고 수량 소수 — 처리되지 않아야 한다
        qty_doc = doc_now()
        target = next(it for it in qty_doc['items'] if it['qty'] > 1 and it['status'] != 'done')
        page.evaluate("(id) => __PANEL.openShip(id)", target['id'])
        page.wait_for_selector('#shipQty')
        page.evaluate("""() => {
  document.getElementById('shipQty').value = '1.5';
  document.getElementById('shipForm').dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }));
}""")
        page.wait_for_timeout(250)
        after_ship = next(it for it in doc_now()['items'] if it['id'] == target['id'])
        check('출고 수량 1.5장(소수)은 처리되지 않는다', after_ship['qty'] == target['qty'], toast_text())
        page.evaluate("__PANEL.closeModal()")

        clamp = page.evaluate("__PANEL.normalizeDoc({items:[{id:'x', qty:-3, width:-5, length:-1}]}).items[0]")
        check('불러온 데이터의 음수 수량·규격은 0으로 다룬다',
              clamp['qty'] == 0 and clamp['width'] == 0 and clamp['length'] == 0, clamp)

        # 입출고 내역 — 종류·기간 칩과 검색
        page.click('#btnMenu')
        page.wait_for_selector('[data-act="history"]')
        page.click('[data-act="history"]')
        page.wait_for_selector('#histQ')
        check('사용 내역에 종류 8개·기간 4개 칩이 있다',
              page.eval_on_selector_all('[data-htype]', 'e => e.length') == 8
              and page.eval_on_selector_all('[data-hrange]', 'e => e.length') == 4)
        page.click('[data-htype="out"]')
        page.wait_for_timeout(200)
        check('출고 기록만 보기로 바꾸면 출고 기록이 없을 때 비어 있다고 알려 준다',
              '조건에 맞는 기록이 없어요' in page.inner_text('#histBody'), page.inner_text('#histCount'))
        page.click('[data-htype="all"]')
        page.wait_for_timeout(200)
        check('전체로 되돌리면 기록이 보인다', page.eval_on_selector_all('#histBody .tl', 'e => e.length') > 0)
        page.fill('#histQ', '초기')
        page.wait_for_timeout(250)
        check('내역 검색이 글자로 걸러 준다',
              page.eval_on_selector_all('#histBody .tl', 'e => e.length') > 0 and '초기' in page.inner_text('#histBody'))
        page.evaluate("__PANEL.closeModal()")

        # ---------- 11. v1.0.5 — 출고 비고(메인 카드·표·검색) · 출고 현황 바로가기 ----------
        # 앞선 검사로 바뀐 데이터를 버리고 초기 14건 상태에서 출고 비고 표시를 확인한다.
        page.evaluate("localStorage.clear()")
        page.reload(wait_until='load')
        page.wait_for_function('window.__PANEL_READY === true', timeout=15000)
        page.wait_for_selector('#list article.card', timeout=10000)
        page.evaluate(export_hook)

        OUT_MEMO_A = '외벽 2장 특이메모'
        OUT_MEMO_B = '샘플 제작 출고'

        # A. 비고가 비어 있는 원판(seed-7, 3장) — 1장 출고하며 비고 입력
        page.click('#list article.card[data-id="seed-7"]')
        page.wait_for_selector('[data-act="ship"]', timeout=5000)
        page.click('#modal [data-act="ship"]')
        page.wait_for_selector('#shipForm', timeout=5000)
        page.fill('#shipForm [name="qty"]', '1')
        page.fill('#shipForm [name="memo"]', OUT_MEMO_A)
        page.click('#shipForm button[type="submit"]')
        page.wait_for_function("JSON.parse(localStorage.getItem('panel.inventory.doc.v1')).items.find(i => i.id === 'seed-7').qty === 2", timeout=10000)

        doc_a = doc_now()
        out_hist = [h for h in doc_a['history'] if h.get('type') == 'out' and h.get('memo') == OUT_MEMO_A]
        check('출고 기록에 사용 비고가 저장된다', len(out_hist) == 1 and out_hist[0]['itemId'] == 'seed-7', out_hist[:1])

        card_a = page.eval_on_selector('#list article.card[data-id="seed-7"]', 'e => e.textContent')
        check('메인 카드 비고에 출고 비고가 보인다', ('출고: ' + OUT_MEMO_A) in card_a, card_a.strip().replace('\n', ' ')[:120])
        check('메인 카드에 출고 비고 전용 표시(.out-note)가 붙는다',
              page.eval_on_selector('#list article.card[data-id="seed-7"] .note.out-note', 'e => e.textContent') == ('출고: ' + OUT_MEMO_A))
        cell_a = page.eval_on_selector('#list tr[data-id="seed-7"] td.note-cell', 'e => e.textContent')
        check('표의 비고란에도 출고 비고가 보인다', ('출고: ' + OUT_MEMO_A) in cell_a, cell_a)
        check('표 비고란 제목(title)에 전체 비고가 들어간다',
              OUT_MEMO_A in (page.eval_on_selector('#list tr[data-id="seed-7"] td.note-cell span', 'e => e.getAttribute("title")') or ''))

        # 검색 — 출고 메모(글자·초성)로도 찾는다
        search('특이메모')
        check('출고 비고 글자 검색으로 그 원판을 찾는다',
              card_count() == 1 and page.eval_on_selector('#list article.card', 'e => e.getAttribute("data-id")') == 'seed-7',
              f'{card_count()}건')
        search('ㅇㅂ2ㅈㅌㅇㅁ')
        check('출고 비고를 초성으로도 찾는다',
              card_count() == 1 and page.eval_on_selector('#list article.card', 'e => e.getAttribute("data-id")') == 'seed-7',
              f'{card_count()}건')
        search('')

        # B. 기존 비고가 있는 원판(seed-3, '샘플제작 사용', 1장) — 0장이 되어도 '사용 완료 포함'에서 함께 보인다
        page.evaluate("__PANEL.openShip('seed-3')")
        page.wait_for_selector('#shipForm', timeout=5000)
        page.fill('#shipForm [name="memo"]', OUT_MEMO_B)
        page.click('#shipForm button[type="submit"]')
        page.wait_for_function("JSON.parse(localStorage.getItem('panel.inventory.doc.v1')).items.find(i => i.id === 'seed-3').qty === 0", timeout=10000)
        check('사용 완료된 원판은 기본 목록에서 숨는다',
              page.evaluate("!document.querySelector('#list article.card[data-id=\"seed-3\"]')") is True)
        page.evaluate("__PANEL.S.ui.includeDone = true; __PANEL.renderAll();")
        page.wait_for_timeout(200)
        card_b = page.eval_on_selector('#list article.card[data-id="seed-3"]', 'e => e.textContent')
        check('사용 완료 포함 카드에 기존 비고와 출고 비고가 함께 보인다',
              ('출고: ' + OUT_MEMO_B) in card_b and '샘플제작 사용' in card_b, card_b.strip().replace('\n', ' ')[:120])
        cell_b = page.eval_on_selector('#list tr[data-id="seed-3"] td.note-cell', 'e => e.textContent')
        check('표 비고란에도 기존 비고와 출고 비고가 함께 보인다',
              ('출고: ' + OUT_MEMO_B) in cell_b and '샘플제작 사용' in cell_b, cell_b)
        page.evaluate("__PANEL.S.ui.includeDone = false; __PANEL.renderAll();")
        page.wait_for_timeout(150)

        # 출고 현황 바로가기 — 메뉴를 거치지 않고 한 번에 출고 기록+비고
        check('상단 툴바에 출고 현황 버튼이 있다', page.inner_text('#btnOutHistory').strip() == '출고 현황')
        page.click('#btnOutHistory')
        page.wait_for_selector('#histBody .tl', timeout=5000)
        check('출고 현황 버튼이 출고 필터 상태로 사용 내역을 연다',
              page.inner_text('#modal .modal-head h2').strip() == '출고 현황'
              and page.eval_on_selector('[data-htype="out"]', 'e => e.classList.contains("on")') is True,
              page.inner_text('#modal .modal-head').replace('\n', ' ')[:80])
        out_rows = page.eval_on_selector_all('#histBody .tl', 'els => els.length')
        check('출고 현황에 출고 기록 2건만 보인다', out_rows == 2, f'{out_rows}건')
        memos = page.eval_on_selector_all('#histBody .tl.out .memo.out-memo',
                                          'els => els.map(e => ({txt: e.textContent.trim(), cls: e.className, fs: parseFloat(getComputedStyle(e).fontSize), w: e.getBoundingClientRect().width}))')
        check('출고 현황 각 건에 비고가 라벨과 함께 보인다',
              len(memos) == 2 and all(m['txt'].startswith('비고:') for m in memos)
              and any(OUT_MEMO_A in m['txt'] for m in memos) and any(OUT_MEMO_B in m['txt'] for m in memos),
              memos)
        check('출고 비고 글자가 작게 묻히지 않는다(13px 이상)',
              len(memos) == 2 and all('out-memo' in m['cls'] and m['fs'] >= 12.5 and m['w'] > 40 for m in memos),
              [(m['fs'], round(m['w'])) for m in memos])
        page.evaluate("__PANEL.closeModal()")

        # 메뉴의 사용 내역은 그대로 '전체'로 열린다
        page.click('#btnMenu')
        page.wait_for_selector('[data-act="history"]')
        page.click('[data-act="history"]')
        page.wait_for_selector('#histBody .tl', timeout=5000)
        check('메뉴의 사용 내역은 전체 필터로 열린다',
              page.inner_text('#modal .modal-head h2').strip() == '사용 내역'
              and page.eval_on_selector('[data-htype="all"]', 'e => e.classList.contains("on")') is True)
        page.evaluate("__PANEL.closeModal()")

        # 예전 저장분(프리셋 칸 없음) 호환
        legacy = {
            'v': 1,
            'items': [{'id': 'old-1', 'date': '2026-11-01', 'company': '옛상사', 'site': '', 'vendor': '옛판넬',
                       'color': '블랙', 'width': 1250, 'length': 3000, 'qty': 2, 'note': '',
                       'status': 'active', 'createdAt': '2026-11-01T00:00:00.000Z', 'updatedAt': '2026-11-01T00:00:00.000Z'}],
            'history': [], 'deleted': {}, 'meta': {'updatedAt': '2026-11-01T00:00:00.000Z'},
        }
        page.evaluate("(d) => localStorage.setItem('panel.inventory.doc.v1', JSON.stringify(d))", legacy)
        page.reload(wait_until='load')
        page.wait_for_function('window.__PANEL_READY === true', timeout=15000)
        page.evaluate(export_hook)
        page.wait_for_timeout(300)
        ld = doc_now()
        check('예전 저장분(프리셋 없음)도 그대로 열린다',
              len(ld['items']) == 1 and ld['items'][0]['vendor'] == '옛판넬', f"{len(ld['items'])}건")
        check('예전 저장분에 자주 쓰는 값이 자동으로 채워진다', len(ld.get('presets') or []) > 0,
              len(ld.get('presets') or []))
        check('화면 버전이 v1.0.7 로 보인다', page.inner_text('#verLabel').strip() == 'v1.0.7', page.inner_text('#verLabel'))

        # 배너 — 3일 뒤로 미루기
        page.evaluate("localStorage.removeItem('panel.inventory.backup.v1');"
                      " localStorage.removeItem('panel.inventory.notice.v1'); __PANEL.renderAll();")
        page.wait_for_timeout(150)
        check('백업 기록이 없으면 배너가 다시 뜬다',
              page.evaluate("document.getElementById('backupBanner').hidden") is False)
        page.click('[data-act="snooze-backup"]')
        page.wait_for_timeout(150)
        check('3일 뒤로 미루면 배너가 사라지고 기한이 저장된다',
              page.evaluate("document.getElementById('backupBanner').hidden") is True
              and page.evaluate("!!JSON.parse(localStorage.getItem('panel.inventory.notice.v1')).snoozeUntil"))

        # 9. 콘솔 오류
        browser.close()
    httpd.shutdown()

    ignore = ('favicon', 'net::ERR_', 'Failed to load resource', '401 (Unauthorized)')
    real_errors = [e for e in console_errors if not any(k in e for k in ignore)]
    check('콘솔 오류 0건', not real_errors, real_errors[:5])
    check('자바스크립트 예외 0건', not page_errors, page_errors[:5])

    passed = sum(1 for _, ok, _ in results if ok)
    lines = [f'원판재고 APK 내장 페이지 QA — {passed}/{len(results)} 통과',
             f'대상: {index}', '']
    lines += [f'[{"PASS" if ok else "FAIL"}] {name}' + (f' — {detail}' if detail else '') for name, ok, detail in results]
    report = pathlib.Path(args.report)
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text('\n'.join(lines) + '\n')
    print(f'\n{passed}/{len(results)} 통과 · {report}')
    return 0 if passed == len(results) else 1


if __name__ == '__main__':
    sys.exit(main())
