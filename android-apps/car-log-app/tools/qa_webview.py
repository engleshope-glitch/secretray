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
9. 새 기능 — 월별 주행거리·연비 계산, 작년 같은 기간 비교, 전체 기록 CSV,
   주유 목록 월·찾기 필터, 연비 배지(누적 연비 기준), 백업 권유, 키보드 접근성
10. 콘솔 오류 0건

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
  version: function () { return '1.1.1'; }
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

# 월별 계산·작년 비교·CSV 를 한 번에 확인할 수 있는 고정 데이터(날짜·주행거리 고정).
SEED2 = """
(function () {
  var core = window.__carCore, app = window.__carlog;
  function fuel(id, date, odo, liters, price, station){
    return { id: id, vehicleId: 'v1', date: date, odometer: odo, liters: liters,
      pricePerL: price, amount: Math.round(liters * price), full: true,
      station: station, memo: '', createdAt: date + 'T09:00:00.000Z' };
  }
  var raw = {
    vehicles: [{ id: 'v1', name: '테스트차', model: '아반떼', fuelType: '가솔린',
      plate: '12가3456', odometer: 30000, memo: '', createdAt: '2025-11-01T00:00:00.000Z' }],
    activeVehicleId: 'v1',
    fuelLogs: [
      fuel('f1', '2025-11-20', 19000, 40, 1700, 'SK'),
      fuel('f2', '2025-12-05', 19500, 30, 1700, 'SK'),
      fuel('f3', '2026-01-10', 20000, 30, 1700, 'GS칼텍스 역삼'),
      fuel('f4', '2026-01-25', 20600, 40, 1700, 'SK'),
      fuel('f5', '2026-02-10', 21100, 25, 1700, 'HD현대오일뱅크'),
      fuel('f6', '2026-03-02', 21700, 30, 1700, 'SK')
    ],
    maintItems: [{ id: 'm1', vehicleId: 'v1', presetKey: 'engine-oil', icon: '🛢️', name: '엔진오일',
      intervalKm: 10000, intervalMonths: 12, startOdometer: 19000, startDate: '2025-11-20',
      memo: '', createdAt: '2025-11-20T09:00:00.000Z' }],
    maintLogs: [{ id: 'ml1', vehicleId: 'v1', itemId: 'm1', date: '2026-01-15', odometer: 20100,
      cost: 100000, shop: '카센터', memo: '', createdAt: '2026-01-15T09:00:00.000Z' }],
    otherCosts: [
      { id: 'o1', vehicleId: 'v1', date: '2025-10-01', category: '보험료', amount: 300000,
        memo: '', createdAt: '2025-10-01T09:00:00.000Z' },
      { id: 'o2', vehicleId: 'v1', date: '2025-12-20', category: '자동차세', amount: 150000,
        memo: '작년 같은 기간 밖', createdAt: '2025-12-20T09:00:00.000Z' },
      { id: 'o3', vehicleId: 'v1', date: '2026-01-20', category: '보험료', amount: 500000,
        memo: '', createdAt: '2026-01-20T09:00:00.000Z' }
    ],
    eventLinks: [],
    meta: { updatedAt: '2026-12-17T00:00:00.000Z', lastBackupAt: '2026-11-01' }
  };
  app.state.data = core.normalizeDomain(raw);
  app.state.view = 'summary';
  app.state.year = '2026';
  app.state.statsVehicleId = '';
  app.state.fuelMonth = '';
  app.state.fuelQuery = '';
  window.renderAll();
  return app.state.data.vehicles.length;
})()
"""

# 화면을 거치지 않고 계산 코어만 직접 확인한다(값은 SEED2 로 고정).
CORE2 = """
(function () {
  var c = window.__carCore, d = window.__carlog.state.data;
  var by = {};
  c.fuelMonthlyDetail(d.fuelLogs).forEach(function(x){ by[x.ym] = x; });
  return {
    jan: by['2026-01'], dec25: by['2025-12'], feb: by['2026-02'],
    yoy: c.yoySummary(d, { today: '2026-12-17' }),
    spre: [c.samePeriodLastYear('2026-03-01'), c.samePeriodLastYear('2024-02-29'),
           c.samePeriodLastYear('2027-01-01')],
    bands: [c.kplBand(15.7, 15.71), c.kplBand(16, 20), c.kplBand(12, 20),
            c.kplBand(20, 20), c.kplBand(0, 20)],
    rep: c.monthlyReport(d, { year: '2026' }).map(function(r){
      return { m: r.month, total: r.cost.total, dist: r.distance, kpl: r.kmPerL };
    }),
    csv: c.recordsCsv(d),
    age: c.backupAgeDays(d, '2026-12-17')
  };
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
        # 화면(통계의 작년 비교·백업 권유)이 오늘 날짜에 따라 달라지지 않도록 기준일을 고정한다
        # (아래 코어 검사들도 today='2026-12-17'을 쓴다).
        page.clock.install(time='2026-12-17T12:00:00+09:00')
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

        # 9) 새 기능 — 계산 코어 + 화면
        seeded = page.evaluate(SEED2)
        check('시험용 데이터가 들어간다(차량 1대·주유 6건·정비 1건·기타 3건)', seeded == 1, seeded)

        core = page.evaluate(CORE2)
        jan, dec25, feb = core['jan'], core['dec25'], core['feb']
        check('월별 주행거리는 구간 거리를 그 주유가 있는 달에 넣는다(1월 1,100km)',
              jan and jan['distance'] == 1100 and dec25['distance'] == 500 and feb['distance'] == 500,
              {'jan': jan and jan['distance'], 'dec': dec25['distance'], 'feb': feb['distance']})
        check('월별 평균 연비는 가득 주유 구간으로 계산한다(1월 15.7km/L)',
              jan and abs(jan['kmPerL'] - 1100 / 70) < 1e-6 and abs(dec25['kmPerL'] - 500 / 30) < 1e-6,
              {'jan': jan and jan['kmPerL'], 'dec': dec25['kmPerL']})
        check('월별 유류비 합계(1월 119,000원)', jan and jan['amount'] == 119000, jan and jan['amount'])
        check('작년 같은 날 — 3/1, 윤년 2/29, 1/1',
              core['spre'] == ['2025-03-01', '2023-02-28', '2026-01-01'], core['spre'])
        yoy = core['yoy']
        check('작년 같은 기간 합계는 같은 날짜까지만 더한다(작년 419,000 · 올해 812,500)',
              yoy['prev']['total'] == 419000 and yoy['prev']['other'] == 300000 and yoy['cur']['total'] == 812500,
              {'prev': yoy['prev'], 'cur': yoy['cur']})
        check('작년 대비 차액·증감률(＋393,500원)',
              yoy['diff'] == 393500 and yoy['pct'] is not None and abs(yoy['pct'] - 393500 / 419000 * 100) < 1e-6,
              {'diff': yoy['diff'], 'pct': yoy['pct']})
        check('연비 배지는 이 차 누적 연비 기준(정상·임박·낮음)',
              core['bands'] == ['ok', 'soon', 'due', 'ok', 'plain'], core['bands'])
        rep = {r['m']: r for r in core['rep']}
        check('monthlyReport — 12달·1월 합계 719,000원',
              len(core['rep']) == 12 and rep[1]['total'] == 719000 and rep[1]['dist'] == 1100, rep.get(1))
        csv_lines = core['csv'].lstrip('\ufeff').split('\r\n')
        check('전체 기록 CSV — 헤더 10칸',
              csv_lines[0] == '날짜,종류,차량,항목,주행거리(km),주유량(L),단가(원/L),금액(원),구간연비(km/L),메모',
              csv_lines[0])
        check('전체 기록 CSV — 10건·모든 줄 10칸·구간연비 숫자',
              len(csv_lines) == 11 and all(len(ln.split(',')) == 10 for ln in csv_lines[1:])
              and any(ln.startswith('2026-01-10,주유,테스트차,주유 · 가득,20000,30,1700,51000,16.67')
                      for ln in csv_lines[1:]),
              f'{len(csv_lines) - 1}건 / ' + (csv_lines[1] if len(csv_lines) > 1 else ''))
        check('백업 경과일 — 2026-11-01 은 46일 전', core['age'] == 46, core['age'])

        # 9b) 통계 화면 — 월별 막대·표(주행거리·연비)·작년 같은 기간
        page.evaluate("window.__carlog.state.view = 'stats'; window.__carlog.state.year = '2026'; window.renderAll();")
        page.wait_for_selector('#view-stats .chart', timeout=5000)
        bars = page.locator('#view-stats .chart .cbar')
        check('통계에 12달 막대가 그려진다', bars.count() == 12, bars.count())
        tallest = page.evaluate("""
          (function(){
            var hs = Array.from(document.querySelectorAll('#view-stats .chart .cstack'))
              .map(function(e){ return parseFloat(e.style.height); });
            return { max: Math.max.apply(null, hs), month: hs.indexOf(Math.max.apply(null, hs)) + 1 };
          })()
        """)
        check('막대 높이는 그 해 최대 달(1월)을 100%로 잡는다',
              tallest['max'] == 100 and tallest['month'] == 1, tallest)
        jan_row = page.evaluate("""
          (function(){
            var tr = Array.from(document.querySelectorAll('#view-stats table tbody tr'))
              .filter(function(r){ return r.cells[0].innerText.trim() === '1월'; })[0];
            return tr ? Array.from(tr.cells).map(function(c){ return c.innerText.trim(); }) : null;
          })()
        """)
        check('월별 표에 주행거리·연비 칸이 채워진다(1월 1,100km · 15.7)',
              bool(jan_row) and jan_row[5] == '1,100km' and jan_row[6] == '15.7', jan_row)
        yoy_card = page.inner_text('#view-stats')
        check('통계에 작년 같은 기간 카드(2025 vs 2026)가 있다',
              '작년 같은 기간' in yoy_card and '2025년' in yoy_card and '393,500' in yoy_card,
              [ln for ln in yoy_card.split('\n') if '작년' in ln][:2])

        # 9c) 요약 — 작년 같은 달 줄과 백업 권유
        page.evaluate("window.__carlog.state.view = 'summary'; window.renderAll();")
        page.wait_for_selector('#view-summary .notice', timeout=5000)
        summary_txt = page.inner_text('#view-summary')
        check('요약에 작년 같은 달 비교 줄이 있다', '작년 같은 달 대비' in summary_txt,
              [ln for ln in summary_txt.split('\n') if '작년' in ln][:1])
        check('요약에 백업 권유 카드(46일 전)가 뜨고 누르면 백업한다',
              '마지막 백업이 46일 전' in summary_txt, page.inner_text('#view-summary .notice'))
        before_saves = page.evaluate('window.__calls.saves.length')
        page.click('#view-summary .notice [data-act="backup-now"]')
        page.wait_for_timeout(600)
        check('백업을 누르면 파일이 넘어가고 권유 카드가 사라진다',
              page.evaluate('window.__calls.saves.length') == before_saves + 1
              and page.locator('#view-summary .notice').count() == 0
              and page.evaluate('window.__carlog.state.data.meta.lastBackupAt')
              == page.evaluate('todayKey()'),
              {'saves': page.evaluate('window.__calls.saves.length'), 'notice': page.locator('#view-summary .notice').count()})

        # 9d) 주유 목록 — 달 고르기·찾기·키보드
        page.evaluate("window.__carlog.state.view = 'fuel'; window.renderAll();")
        months = page.evaluate("Array.from(document.querySelectorAll('#fuelMonth option')).map(function(o){return o.textContent.trim();})")
        check('주유 목록에 달 고르기(전체 달 + 기록 있는 달)',
              months[0] == '전체 달' and '2026년 1월' in months and '2025년 11월' in months, months)
        page.select_option('#fuelMonth', '2026-01')
        page.wait_for_timeout(200)
        rows_jan = page.locator('#view-fuel .row.tap[data-type="fuel"]').count()
        check('달을 고르면 그 달 주유만 남는다(2026년 1월 2건)', rows_jan == 2, rows_jan)
        page.select_option('#fuelMonth', '')
        page.evaluate("""(function(){var i=document.getElementById('fuelSearch'); i.value='GS'; i.dispatchEvent(new Event('input'));})()""")
        page.wait_for_timeout(250)
        rows_gs = page.locator('#view-fuel .row.tap[data-type="fuel"]').count()
        check('찾기로 주유소를 거른다(GS 1건)', rows_gs == 1, rows_gs)
        check('찾기 결과가 없으면 조건 지우기 버튼이 나온다', page.evaluate("""
          (function(){
            var i = document.getElementById('fuelSearch');
            i.value = '없는가게'; i.dispatchEvent(new Event('input'));
            return !!document.querySelector('[data-act="clear-fuel-filter"]');
          })()
        """))
        page.click('[data-act="clear-fuel-filter"]')
        page.wait_for_timeout(200)
        check('조건 지우면 전체 6건이 다시 보인다',
              page.locator('#view-fuel .row.tap[data-type="fuel"]').count() == 6)
        row_attrs = page.evaluate("""
          (function(){
            var r = document.querySelector('#view-fuel .row.tap[data-type="fuel"]');
            return { role: r.getAttribute('role'), tab: r.getAttribute('tabindex') };
          })()
        """)
        check('목록 줄이 키보드 초점을 받는다(role=button·tabindex=0)',
              row_attrs['role'] == 'button' and row_attrs['tab'] == '0', row_attrs)
        page.evaluate("document.querySelector('#view-fuel .row.tap[data-type=\"fuel\"]').focus();")
        page.keyboard.press('Enter')
        page.wait_for_selector('#sheetTitle', timeout=5000)
        check('초점을 준 줄에서 Enter 로 기록이 열린다',
              page.inner_text('#sheetTitle').strip() == '주유 기록 수정', page.inner_text('#sheetTitle'))
        page.keyboard.press('Escape')
        check('본문 글자색 대비 — 보조 글자 rgb(99,110,126)',
              page.evaluate("getComputedStyle(document.querySelector('#view-fuel .stat .k')).color")
              == 'rgb(99, 110, 126)',
              page.evaluate("getComputedStyle(document.querySelector('#view-fuel .stat .k')).color"))

        # 9e) 주유 입력 — 최근 주유소 목록·단가 채우기·주행거리 경고
        page.click('[data-act="add-fuel"]')
        page.wait_for_selector('#f-station', timeout=5000)
        dl = page.evaluate("Array.from(document.querySelectorAll('#f-station-list option')).map(function(o){return o.value;})")
        check('주유소에 지난 주유소 목록이 붙는다', len(dl) == 3 and 'GS칼텍스 역삼' in dl, dl)
        last_txt = page.inner_text('#f-last')
        check('최근 주유 안내가 보인다(날짜·단가)', '최근 주유' in last_txt and '1,700원/L' in last_txt, last_txt)
        page.click('#f-uselast')
        check('단가 채우기를 누르면 최근 단가가 들어간다', page.input_value('#f-price') == '1700',
              page.input_value('#f-price'))
        page.fill('#f-odo', '15000')
        page.wait_for_timeout(150)
        calc = page.inner_text('#f-calc')
        check('기록보다 작은 주행거리는 경고를 띄운다', '보다 작아요' in calc, calc)
        page.keyboard.press('Escape')

        # 9f) 타이어 교환 프리셋 — 앞타이어·뒷타이어·전체교환을 따로 고를 수 있다
        page.evaluate("window.__carlog.state.view = 'maint'; window.renderAll();")
        page.click('[data-act="add-preset"]')
        page.wait_for_selector('#sheetBody [data-preset]', timeout=5000)
        tire_chips = page.evaluate("""
          (function(){
            var out = {};
            ['tire-front', 'tire-rear', 'tire-replace'].forEach(function(k){
              var b = document.querySelector('#sheetBody [data-preset="' + k + '"]');
              out[k] = b ? b.innerText.trim() : null;
            });
            return out;
          })()
        """)
        check('프리셋 목록에 앞타이어·뒷타이어·전체교환이 따로 있다',
              tire_chips['tire-front'] == '🛞 앞타이어 교환'
              and tire_chips['tire-rear'] == '🛞 뒷타이어 교환'
              and tire_chips['tire-replace'] == '🛞 타이어 전체교환', tire_chips)
        added = []
        for key, name in [('tire-front', '앞타이어 교환'), ('tire-rear', '뒷타이어 교환'),
                          ('tire-replace', '타이어 전체교환')]:
            page.click(f'#sheetBody [data-preset="{key}"]')
            page.wait_for_timeout(150)
            item = page.evaluate("""
              (function(k){
                var it = window.__carlog.state.data.maintItems.filter(function(m){ return m.presetKey === k; })[0];
                return it ? { name: it.name, icon: it.icon, km: it.intervalKm, months: it.intervalMonths } : null;
              })(""" + repr(key) + ")")
            added.append({'key': key, 'expected': name, 'item': item})
        check('세 프리셋을 넣으면 km 50000·60개월 주기로 등록된다',
              all(a['item'] and a['item']['name'] == a['expected'] and a['item']['icon'] == '🛞'
                  and a['item']['km'] == 50000 and a['item']['months'] == 60 for a in added), added)
        page.keyboard.press('Escape')

        # 10) 콘솔 오류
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
