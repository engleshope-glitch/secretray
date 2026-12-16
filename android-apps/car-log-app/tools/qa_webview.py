#!/usr/bin/env python3
"""차계부 APK 내장 페이지 QA — WebView 환경을 흉내 내 주입 스크립트와 파일 입출력을 확인한다.

앱은 페이지를 고치지 않고 다섯 개의 스크립트를 주입한다(WebBridgeScript.kt).
그 스크립트 원문을 Kotlin 파일에서 그대로 읽어 브라우저에 넣고, `CarLogAndroid` 다리를
가짜로 세워 다음을 확인한다.

1. 페이지 로드 · 차량/소모품 등록
2. 소모품 교체 시점 요약이 다리(`updateAlerts`)로 넘어오는지(줄 형식·값)
3. 설정 시트에 '알림' 칸이 붙고, '설정' 이 앱(`openAlertSettings`)을 부르는지
4. JSON 백업 내보내기가 다리(`saveFile`)로 넘어오고 내용이 차계부 데이터인지
5. 가계부 호환 CSV 내보내기(헤더·행)
6. JSON 복원 — 파일 선택기가 열리고, 복원 뒤 데이터가 바뀌는지
7. 뒤로가기 스크립트가 시트를 닫는지
8. 알림 탭 스크립트가 소모품 화면으로 이동하는지
9. 콘솔 오류 0건

실행: python3 tools/qa_webview.py
"""
import argparse
import base64
import http.server
import json
import os
import pathlib
import re
import socketserver
import sys
import threading

os.environ['LD_LIBRARY_PATH'] = '/workspace/tmp/sysroot/usr/lib/x86_64-linux-gnu:' + os.environ.get('LD_LIBRARY_PATH', '')

from playwright.sync_api import sync_playwright  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parents[1]
KOTLIN_BRIDGE = ROOT / 'app/src/main/java/com/carlog/app/core/WebBridgeScript.kt'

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
    body = m.group(1)
    # Kotlin 문자열 템플릿: $BRIDGE_NAME → CarLogAndroid, ${'$'} → $
    body = body.replace('$BRIDGE_NAME', 'CarLogAndroid')
    body = body.replace("${'$'}", '$')
    return body


def safe_area_js(css: int) -> str:
    src = KOTLIN_BRIDGE.read_text()
    m = re.search(r'fun safeAreaJs.*?return """(.*?)"""\.trimIndent\(\)', src, re.S)
    if not m:
        raise SystemExit('safeAreaJs 를 찾지 못했습니다')
    return m.group(1).replace("${'$'}", '$').replace('${v}', str(css))


STUB = """
window.__calls = { saves: [], alerts: [], toasts: [], opened: 0 };
window.CarLogAndroid = {
  saveFile: function (name, mime, b64) {
    window.__calls.saves.push({ name: String(name), mime: String(mime || ''), b64: String(b64) });
  },
  toast: function (m) { window.__calls.toasts.push(String(m)); },
  updateAlerts: function (text) { window.__calls.alerts.push(String(text)); },
  alertSummary: function () { return window.__alertSummary || '켜짐 · 매일 09:00 · 임박 포함 · 7일 / 500km'; },
  openAlertSettings: function () { window.__calls.opened += 1; },
  version: function () { return '1.0.1'; }
};
"""

SEED = """
(function () {
  var app = window.__carlog;
  app.addVehicleFromScript('아반떼', 19500);
  var d = app.state.data, v = d.vehicles[0];
  var now = new Date().toISOString();
  d.maintItems = [
    { id: 'm1', vehicleId: v.id, name: '엔진오일', icon: '🛢️', intervalKm: 10000, intervalMonths: 12,
      startOdometer: 10000, startDate: '2025-12-01', memo: '', createdAt: now },
    { id: 'm2', vehicleId: v.id, name: '에어컨 필터', icon: '❄️', intervalKm: 15000, intervalMonths: 12,
      startOdometer: 19500, startDate: '2026-12-10', memo: '', createdAt: now },
    { id: 'm3', vehicleId: v.id, name: '타이어 위치교환', icon: '🔄', intervalKm: 10000, intervalMonths: 12,
      startOdometer: 12000, startDate: '2026-06-01', memo: '', createdAt: now }
  ];
  d.fuelLogs = [
    { id: 'f1', vehicleId: v.id, date: '2026-12-10', amount: 60000, pricePerL: 1600, liters: 37.5,
      odometer: 19000, full: true, station: 'SK', memo: '', createdAt: now }
  ];
  d.otherCosts = [
    { id: 'o1', vehicleId: v.id, date: '2026-12-11', category: '보험료', amount: 500000,
      memo: '12월', createdAt: now }
  ];
  window.renderAll();
  return v.id;
})()
"""


class QuietHandler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, directory=None, **kwargs):
        super().__init__(*args, directory=directory, **kwargs)

    def log_message(self, fmt, *args):
        pass

    def guess_type(self, path):
        if path.endswith('.js'):
            return 'application/javascript'
        return super().guess_type(path)


def serve(directory: pathlib.Path):
    handler = lambda *a, **k: QuietHandler(*a, directory=str(directory), **k)  # noqa: E731
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    httpd = socketserver.ThreadingTCPServer(('127.0.0.1', 0), handler)
    httpd.daemon_threads = True
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd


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
    alerts_hook = raw_string('ALERTS_HOOK')
    settings_hook = raw_string('SETTINGS_HOOK')
    back_js = raw_string('BACK_JS')
    open_maint_js = raw_string('OPEN_MAINT_JS')
    safe_js = safe_area_js(48)
    assert 'CarLogAndroid' in export_hook, export_hook[:200]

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
        page.wait_for_function('window.__carlog && window.__carlog.state', timeout=15000)

        check('페이지가 열리고 차계부 코어가 준비된다',
              page.evaluate('!!(window.__carCore && window.__carCore.maintStatus)'))

        # 1) 주입 스크립트 설치
        check('내보내기 가로채기 스크립트가 설치된다', page.evaluate(export_hook) is True)
        check('알림 요약 스크립트가 설치된다', page.evaluate(alerts_hook) is True)
        check('설정 시트 스크립트가 설치된다', page.evaluate(settings_hook) is True)
        page.evaluate(safe_js)
        check('--safe 가 앱이 준 48px 로 고정된다',
              page.evaluate("getComputedStyle(document.documentElement).getPropertyValue('--safe').trim()") == '48px')

        # 2) 데이터 넣고 알림 요약이 올라오는지
        vehicle_id = page.evaluate(SEED)
        page.wait_for_function('window.__calls.alerts.length >= 1', timeout=10000)
        page.wait_for_timeout(700)
        snapshot = page.evaluate('window.__calls.alerts[window.__calls.alerts.length - 1]')
        lines = snapshot.split('\n')
        check('요약 첫 줄이 ts<TAB>시각 형식', re.fullmatch(r'ts\t\d{4}-\d{2}-\d{2}T[\d:.]+Z', lines[0]) is not None, lines[0])
        check('소모품 3줄이 넘어온다', len(lines) == 4, f'{len(lines) - 1}줄')
        engine = [ln for ln in lines if '\t엔진오일\t' in ln]
        check('엔진오일 줄에 이름·아이콘·다음km·다음날짜·현재km 가 들어 있다',
              bool(engine) and engine[0].split('\t')[1:] == [
                  vehicle_id, '아반떼', 'm1', '엔진오일', '🛢️', '20000', '2026-12-01', '19500'],
              engine[0] if engine else '없음')

        # Kotlin 쪽 판정과 같은 결과가 되는지 — 이 줄을 그대로 쓰는 코어 계산
        status = page.evaluate("""
          (function(){
            var d = window.__carlog.state.data, v = d.vehicles[0];
            var it = d.maintItems[0];
            var st = window.__carCore.maintStatus(it, d.maintLogs || [], v);
            return { km: st.remainKm, days: st.remainDays, status: st.status };
          })()
        """)
        check('웹앱도 엔진오일을 교체 필요로 본다', status['status'] == 'due', status)

        # 2b) 요약 카드 '주행거리 수정' 버튼 — 장식이 클릭을 가로막지 않는지 실제로 누른다
        hit = page.evaluate("""
          (function () {
            var b = document.querySelector('#view-summary .hero-odo button[data-act="edit-odo"]');
            if (!b) return { found: false };
            var r = b.getBoundingClientRect();
            var x = r.left + r.width / 2, y = r.top + r.height / 2;
            var top = document.elementFromPoint(x, y);
            return { found: true, tag: top ? top.tagName : null,
                     act: top && top.getAttribute ? top.getAttribute('data-act') : null };
          })()
        """)
        check('주행거리 수정 버튼 위 히트테스트 = 버튼(장식 가로막음 없음)',
              hit.get('found') and hit.get('act') == 'edit-odo', hit)
        page.locator('#view-summary .hero-odo button[data-act="edit-odo"]').click(timeout=5000)
        page.wait_for_selector('#d-odo', timeout=5000)
        check('주행거리 수정 시트가 열리고 현재 19,500km 를 보여 준다',
              page.input_value('#d-odo') == '19500', page.input_value('#d-odo'))
        page.fill('#d-odo', '20100')
        page.click('#sheetFoot [data-sheet="save"]')
        page.wait_for_timeout(500)
        hero_txt = page.inner_text('#view-summary .hero-odo')
        check('저장한 20,100km 가 요약 카드에 반영된다', '20,100' in hero_txt, hero_txt.replace('\n', ' | '))
        check('데이터 차량 주행거리도 20100',
              page.evaluate('window.__carlog.state.data.vehicles[0].odometer') == 20100,
              page.evaluate('window.__carlog.state.data.vehicles[0].odometer'))
        check('시트가 닫힌다', 'show' not in (page.get_attribute('#backdrop', 'class') or ''))
        check('수정 뒤 알림 요약이 다시 올라간다(새 주행거리 반영)',
              any('\t20100' in a for a in page.evaluate('window.__calls.alerts')),
              page.evaluate('window.__calls.alerts')[-1][:120] if page.evaluate('window.__calls.alerts') else '없음')

        # 3) 설정 시트의 알림 칸
        page.click('#settingsBtn')
        page.wait_for_selector('#__carLogAlertSec', timeout=5000)
        row_text = page.inner_text('#__carLogAlertState')
        check('설정 시트에 알림 칸이 붙는다', '매일 09:00' in row_text, row_text)
        page.click('#__carLogAlertBtn')
        check('‘설정’ 을 누르면 앱(openAlertSettings)을 부른다', page.evaluate('window.__calls.opened') == 1)

        # 4) JSON 백업 내보내기 → 다리
        page.click('[data-set="backup"]')
        page.wait_for_function('window.__calls.saves.length === 1', timeout=10000)
        saved = page.evaluate('window.__calls.saves[0]')
        check('백업 파일 이름이 차계부-백업-YYYY-MM-DD.json',
              re.fullmatch(r'차계부-백업-\d{4}-\d{2}-\d{2}\.json', saved['name']) is not None, saved['name'])
        raw = base64.b64decode(saved['b64'])
        payload = json.loads(raw.decode('utf-8'))
        check('백업 내용이 차계부 데이터(차량 1대·소모품 3개)',
              payload.get('app') == 'car-log' and len(payload['data']['vehicles']) == 1
              and len(payload['data']['maintItems']) == 3,
              f"{payload.get('app')} / 차량 {len(payload['data']['vehicles'])}")
        backup_path = out_dir / saved['name']
        backup_path.write_bytes(raw)

        # 5) 가계부 호환 CSV
        page.click('[data-set="ledger-csv"]')
        page.wait_for_function('window.__calls.saves.length === 2', timeout=10000)
        csv_saved = page.evaluate('window.__calls.saves[1]')
        csv_text = base64.b64decode(csv_saved['b64']).decode('utf-8')
        check('CSV 파일 이름·MIME', csv_saved['name'].endswith('.csv') and 'csv' in csv_saved['mime'],
              f"{csv_saved['name']} / {csv_saved['mime']}")
        check('CSV 첫 줄이 헤더(날짜,금액,분류,세부분류,내용,차량,출처)',
              csv_text.lstrip('\ufeff').split('\r\n')[0] == '날짜,금액,분류,세부분류,내용,차량,출처',
              csv_text.split('\r\n')[0])
        check('CSV 에 주유·보험료 행이 들어 있다',
              '주유' in csv_text and '보험료' in csv_text and '60000' in csv_text)

        # 6) 뒤로가기로 시트 닫기
        check('뒤로가기 스크립트가 열린 시트를 닫는다', page.evaluate(back_js) is True)
        page.wait_for_timeout(200)
        check('시트가 실제로 닫힌다',
              'show' not in (page.get_attribute('#backdrop', 'class') or ''))

        # 7) JSON 복원 — 파일 선택기 + 복원
        page.click('#settingsBtn')
        page.wait_for_selector('[data-set="restore"]')
        restore_file = out_dir / '복원-테스트.json'
        restore_file.write_text(json.dumps({
            'app': 'car-log', 'version': '1.0.0',
            'data': {'vehicles': [{'id': 'v9', 'name': '복원차', 'odometer': 5000}], 'fuelLogs': []},
        }, ensure_ascii=False), encoding='utf-8')
        with page.expect_file_chooser(timeout=8000) as fc_info:
            page.click('[data-set="restore"]')
        fc_info.value.set_files(str(restore_file))
        page.wait_for_selector('[data-sheet="ok"]', timeout=8000)
        check('복원 확인 창이 뜬다', page.inner_text('#sheetTitle').strip() == '백업 복원',
              page.inner_text('#sheetTitle'))
        page.click('[data-sheet="ok"]')
        page.wait_for_timeout(700)
        vehicles = page.evaluate('window.__carlog.state.data.vehicles.map(function(v){return v.name;})')
        check('복원 후 데이터가 파일 내용으로 바뀐다', vehicles == ['복원차'], vehicles)
        check('복원 뒤에도 알림 요약이 다시 올라간다', page.evaluate('window.__calls.alerts.length') >= 2,
              page.evaluate('window.__calls.alerts.length'))

        # 8) 알림 탭 → 소모품 화면
        page.evaluate("window.__carlog.state.view = 'summary'; window.renderAll();")
        check('알림 탭 스크립트가 소모품 화면으로 바꾼다', page.evaluate(open_maint_js) is True)
        page.wait_for_timeout(200)
        check('소모품 탭이 활성화된다',
              page.evaluate("window.__carlog.state.view") == 'maint'
              and page.evaluate("document.querySelector('#view-maint').classList.contains('active')"))

        # 9) 콘솔 오류
        sw_errors = [e for e in console_errors if 'ServiceWorker' in e or 'service worker' in e.lower()]
        real_errors = [e for e in console_errors if e not in sw_errors]
        check('콘솔 오류 0건', not real_errors, real_errors[:3])
        check('페이지 예외 0건', not page_errors, page_errors[:3])

        ctx.close()
        browser.close()

    httpd.shutdown()

    passed = sum(1 for _, ok, _ in results if ok)
    total = len(results)
    lines_out = [f'차계부 APK 내장 페이지 QA — {passed}/{total} 통과', '']
    lines_out += [('PASS  ' if ok else 'FAIL  ') + n + (('  — ' + str(d)) if d else '') for n, ok, d in results]
    pathlib.Path(args.report).write_text('\n'.join(lines_out) + '\n', encoding='utf-8')
    print(f'\n{passed}/{total} 통과 · 보고서 {args.report}')
    return 0 if passed == total else 1


if __name__ == '__main__':
    sys.exit(main())
