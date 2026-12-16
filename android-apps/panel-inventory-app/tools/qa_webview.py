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
window.PanelInventoryAndroid = {
  version: function () { return '1.0.1'; },
  toast: function (m) { window.__toasts.push(String(m)); },
  saveXlsx: function (name, b64) { window.__saves.push({ name: String(name), b64: String(b64) }); }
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
        check('입고 버튼이 안전영역 위로 올라간다', fab_bottom.startswith('66'), fab_bottom)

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
