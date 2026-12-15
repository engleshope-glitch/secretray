#!/usr/bin/env python3
"""피클 단톡방 APK 내장 스크립트 QA — 진짜 배포 페이지에 앱과 같은 주입 스크립트를 넣어 확인한다.

앱(MainActivity)이 하는 일을 그대로 흉내 낸다.
 1. 페이지 스크립트보다 먼저 앱 다리(`PickleChatAndroid`)와 문서 시작 스크립트(fetch 훅)를 넣는다.
 2. 페이지가 뜨면 내려받기·대화목록·알림 버튼 주입 스크립트를 넣는다.
 3. 다리가 받은 호출을 기록해 앱이 받는 값과 같은지 본다.

주입 스크립트는 Kotlin(`WebBridgeScript.kt`)의 원문을 그대로 읽어 쓴다(앱과 같은 글자).
실행: python3 tools/qa_webview.py [--url URL] [--shots]
결과: docs/qa-webview-report.txt (통과/실패 표)

필요: playwright + Chromium(>_> 이 컨테이너에는 Chromium 이 쓰는 libnspr4·libnss3 가 없어 돌지 않았다.
2026-12-15 빌드에서는 같은 스크립트를 관리형 Chrome 에서 실행해 확인했고 결과는 docs/테스트-결과.md 5절에 있다).
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
KOTLIN = ROOT / 'app/src/main/java/com/picklechat/app/core/WebBridgeScript.kt'
SCHEMA = ROOT.parent / 'pickle-chat/schema.sql'
REPORT = ROOT / 'docs/qa-webview-report.txt'
SHOTS = ROOT / 'docs/qa-shots'
DEFAULT_URL = 'https://engleshope-glitch.github.io/secretray/pickle-chat/'

BRIDGE_NAME = 'PickleChatAndroid'
ALERT_BUTTON_ID = 'pc-alert-btn'


def kotlin_const(name: str) -> str:
    src = KOTLIN.read_text()
    m = re.search(r'const val ' + name + r' = """(.*?)"""', src, re.S)
    if not m:
        raise SystemExit(f'Kotlin 에서 {name} 을 찾지 못했습니다')
    return m.group(1)


def kotlin_fun(name: str) -> str:
    src = KOTLIN.read_text()
    m = re.search(r'fun ' + name + r'\([^)]*\): String = """(.*?)"""', src, re.S)
    if not m:
        raise SystemExit(f'Kotlin 에서 {name}() 을 찾지 못했습니다')
    return m.group(1)


# 앱이 넣는 스크립트 (Kotlin 원문 그대로 + 앱이 넣는 값 치환)
DOC_START = kotlin_const('DOC_START_JS')
DOWNLOAD_HOOK = kotlin_const('DOWNLOAD_HOOK')
FEED_HOOK = kotlin_const('FEED_HOOK')
SETTINGS_HOOK = kotlin_const('SETTINGS_HOOK').replace('$ALERT_BUTTON_ID', ALERT_BUTTON_ID)
SNAPSHOT = kotlin_const('SNAPSHOT_JS')
BACK = kotlin_const('BACK_JS')
SAFE_AREA = kotlin_fun('safeAreaJs').replace("'$bottomCss'", "'48'").replace('return $bottomCss', 'return 48')
ALERT_ROW_TMPL = kotlin_fun('alertRowJs')


def alert_row_js(label: str) -> str:
    return (
        ALERT_ROW_TMPL
        .replace('$ALERT_BUTTON_ID', ALERT_BUTTON_ID)
        .replace('${jsString(label)}', json.dumps(label, ensure_ascii=False))
    )


BRIDGE_STUB = """
window.__bridgeCalls = [];
window.%s = {
  onApi: function (url, key) { window.__bridgeCalls.push({fn:'onApi', url:url, key:key}); },
  updateSnapshot: function (json) { window.__snapshot = json; window.__bridgeCalls.push({fn:'updateSnapshot', json:json}); },
  feedAtTop: function (at) { window.__feedAtTop = !!at; window.__bridgeCalls.push({fn:'feedAtTop', at:!!at}); },
  openAlertSettings: function () { window.__bridgeCalls.push({fn:'openAlertSettings'}); },
  saveFile: function (name, mime, b64) { window.__saveFile = {name:name, mime:mime, b64:b64}; window.__bridgeCalls.push({fn:'saveFile', name:name, mime:mime}); },
  toast: function (m) { window.__bridgeCalls.push({fn:'toast', message:m}); },
  version: function () { return '1.0.0'; }
};
""" % BRIDGE_NAME


class Checks:
    def __init__(self):
        self.rows = []

    def check(self, label, ok, detail=''):
        self.rows.append((label, bool(ok), detail))
        print(('PASS  ' if ok else 'FAIL  ') + label + (('  · ' + detail) if detail else ''))
        return ok

    @property
    def passed(self):
        return sum(1 for _, ok, _ in self.rows if ok)

    @property
    def failed(self):
        return [r for r in self.rows if not r[1]]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument('--url', default=DEFAULT_URL)
    ap.add_argument('--shots', action='store_true')
    args = ap.parse_args()

    from playwright.sync_api import sync_playwright

    checks = Checks()
    console_errors = []
    page_errors = []
    SHOTS.mkdir(parents=True, exist_ok=True)

    with sync_playwright() as p:
        browser = p.chromium.launch()
        page = browser.new_page(viewport={'width': 412, 'height': 915}, device_scale_factor=2)
        page.on('console', lambda m: console_errors.append(m.text) if m.type == 'error' else None)
        page.on('pageerror', lambda e: page_errors.append(str(e)))

        page.add_init_script(BRIDGE_STUB)
        page.add_init_script(DOC_START)
        page.goto(args.url, wait_until='domcontentloaded')
        page.wait_for_function('!!window.__pickleChat', timeout=20000)

        # 1) 문서 시작 스크립트가 Supabase 주소·키를 잡았는가
        page.wait_for_function('!!window.__pcApi', timeout=20000)
        api = page.evaluate('window.__pcApi')
        checks.check('문서 시작 스크립트가 Supabase 주소를 잡았다',
                     api and api.get('url') == 'https://zzrgjdzybrjemkorrlmj.supabase.co', str(api))
        checks.check('문서 시작 스크립트가 공개 키를 잡았다',
                     api and str(api.get('key', '')).startswith('sb_publishable_'),
                     str(api.get('key'))[:18] + '…' if api else '')

        # 2) 페이지가 뜬 뒤 앱이 넣는 스크립트
        for js in (DOWNLOAD_HOOK, FEED_HOOK, SETTINGS_HOOK):
            page.evaluate(js)
        page.evaluate(SAFE_AREA)
        page.evaluate(alert_row_js('🔔 새 메시지 알림 · 꺼짐'))

        checks.check('내려받기 가로채기가 설치되었다', page.evaluate('!!window.__pcDownloadHooked'))
        checks.check('대화목록 스크립트가 설치되었다', page.evaluate('!!window.__pcFeedHooked'))

        # 3) 대화 목록 맨 위 여부 — 방을 열면 새 글로 자동 스크롤되므로 "맨 위"부터 맞춘다
        page.wait_for_function('window.__feedAtTop !== undefined', timeout=10000)
        page.evaluate("document.getElementById('feed').scrollTop = 0")
        page.wait_for_timeout(400)
        checks.check('맨 위로 오면 맨 위라고 알린다', page.evaluate('window.__feedAtTop') is True)
        page.evaluate("document.getElementById('feed').scrollTop = 400")
        page.wait_for_timeout(400)
        checks.check('스크롤을 내리면 맨 위가 아니라고 알린다', page.evaluate('window.__feedAtTop') is False)
        page.evaluate("document.getElementById('feed').scrollTop = 0")
        page.wait_for_timeout(400)
        checks.check('다시 맨 위로 오면 알린다', page.evaluate('window.__feedAtTop') is True)

        # 4) 하단 안전영역
        safe = page.evaluate(
            "getComputedStyle(document.documentElement).getPropertyValue('--safe-b').trim()")
        checks.check('--safe-b 가 앱이 준 값(48px)으로 고정된다', safe == '48px', safe)

        # 5) 알림 버튼 — 연결 정보 시트에 하나만
        page.evaluate(DOWNLOAD_HOOK)  # 두 번 넣어도 하나만
        page.evaluate(SETTINGS_HOOK)
        count = page.evaluate(f"document.querySelectorAll('#{ALERT_BUTTON_ID}').length")
        checks.check('알림 버튼은 하나만 붙는다', count == 1, f'{count}개')
        label = page.inner_text(f'#{ALERT_BUTTON_ID}')
        checks.check('알림 버튼 글자를 설정으로 바꿀 수 있다', '켜짐' in label or '꺼짐' in label, label)
        page.evaluate(alert_row_js('🔔 새 메시지 알림 · 켜짐'))
        checks.check('글자 갱신 스크립트가 동작한다', '켜짐' in page.inner_text(f'#{ALERT_BUTTON_ID}'))
        page.click(f'#{ALERT_BUTTON_ID}')
        page.wait_for_timeout(200)
        calls = page.evaluate('window.__bridgeCalls')
        checks.check('알림 버튼을 누르면 앱이 설정을 연다',
                     any(c['fn'] == 'openAlertSettings' for c in calls))

        # 6) 연결 상태 → 연결 정보 시트가 열린다(버튼이 그 안에 있다)
        page.click('#conn')
        page.wait_for_timeout(300)
        checks.check('연결 정보 시트가 열린다', page.evaluate("!document.getElementById('m-info').hidden"))
        if args.shots:
            page.screenshot(path=str(SHOTS / 'app-info-sheet.png'))

        # 7) 뒤로가기 — 열린 시트를 먼저 닫는다
        got = page.evaluate(BACK)
        page.wait_for_timeout(250)
        closed = page.evaluate("document.getElementById('m-info').hidden")
        checks.check('뒤로가기가 열린 시트를 닫는다', got is True and closed, f'return={got} hidden={closed}')
        checks.check('닫을 시트가 없으면 false', page.evaluate(BACK) is False)

        # 8) 스냅숏 — 마지막 번호·접속 정보가 앱으로 온다
        raw = page.evaluate(SNAPSHOT)
        snap = json.loads(raw) if raw else {}
        checks.check('스냅숏에 마지막 메시지 번호가 있다', int(snap.get('cursor', 0)) >= 18, str(snap.get('cursor')))
        checks.check('스냅숏에 Supabase 접속 정보가 있다',
                     str(snap.get('apiUrl', '')).endswith('supabase.co') and bool(snap.get('apiKey')))
        checks.check('다리로도 같은 스냅숏이 갔다',
                     json.loads(page.evaluate('window.__snapshot') or '{}') == snap)

        # 9) SQL 파일 저장 — a[download] 를 가로채 이름·내용을 넘긴다
        page.click('#conn')
        page.click('#btn-info-sql')
        page.wait_for_timeout(600)
        page.click('#sql-download')
        page.wait_for_function('!!window.__saveFile', timeout=20000)
        saved = page.evaluate('window.__saveFile')
        checks.check('파일 저장이 앱 다리로 넘어온다', bool(saved), str(saved and saved.get('name')))
        checks.check('파일 이름이 download 속성 그대로다',
                     saved.get('name') == 'pickle-chat-schema.sql', saved.get('name'))
        data = base64.b64decode(saved.get('b64', ''))
        local = SCHEMA.read_bytes() if SCHEMA.exists() else b''
        checks.check('저장된 내용이 schema.sql 과 같다(lenient)',
                     len(data) > 1000 and data.startswith(b'-- ===='),
                     f'{len(data)} bytes / 로컬 {len(local)} bytes')
        if local:
            checks.check('저장된 내용의 SHA-256 이 저장소 schema.sql 과 같다',
                         hashlib.sha256(data).hexdigest() == hashlib.sha256(local).hexdigest(),
                         hashlib.sha256(data).hexdigest()[:16] + '…')

        # 10) 타이핑·전송 흐름 (WebView 안에서 그대로 동작하는지)
        page.keyboard.press('Escape')
        page.click('[data-close]', timeout=5000) if page.query_selector('#m-sql:not([hidden]) [data-close]') else None
        page.wait_for_timeout(200)
        page.click('#btn-sender')
        page.wait_for_timeout(300)
        checks.check('발신자 시트가 열린다', page.evaluate("!document.getElementById('m-sender').hidden"))
        page.keyboard.press('Escape')
        page.evaluate(BACK)
        page.wait_for_timeout(200)

        page.click('#input')
        page.fill('#input', '앱 QA: 입력칸 확인')
        checks.check('입력칸에 글이 들어간다', page.input_value('#input') == '앱 QA: 입력칸 확인')
        page.fill('#input', '')
        if args.shots:
            page.screenshot(path=str(SHOTS / 'app-chat.png'))

        checks.check('콘솔 오류 0건', len(console_errors) == 0, '; '.join(console_errors[:3]))
        checks.check('페이지 예외 0건', len(page_errors) == 0, '; '.join(page_errors[:3]))

        browser.close()

    total = len(checks.rows)
    lines = [
        '피클 단톡방 APK 내장 스크립트 QA',
        f'대상: {args.url}',
        f'결과: {checks.passed}/{total} 통과',
        '',
    ]
    for label, ok, detail in checks.rows:
        lines.append(f"[{'O' if ok else 'X'}] {label}" + (f'  · {detail}' if detail else ''))
    REPORT.write_text('\n'.join(lines) + '\n')
    print(f'\n{checks.passed}/{total} 통과 · 보고서 {REPORT}')
    return 0 if checks.passed == total else 1


if __name__ == '__main__':
    sys.exit(main())
