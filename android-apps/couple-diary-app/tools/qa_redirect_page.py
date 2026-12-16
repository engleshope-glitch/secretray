#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
승인 복귀 페이지(앱 안 로컬 서버가 내려 주는 HTML)를 실제 브라우저로 확인한다.

  · `#access_token=…` 처럼 해시로 돌아오면 페이지 스크립트가 해시를 `/token?f=…` 로 넘긴다
  · 오류 해시면 실패 문구를 보여 준다
  · 어느 쪽이든 "앱으로 돌아가기"(couplediary://oauth/done) 버튼이 있다

Kotlin 소스(LocalRedirectServer.kt)의 문자열을 그대로 꺼내 쓰므로, 앱에 들어가는 것과 같은 HTML/JS 를 검사한다.
  LD_LIBRARY_PATH=/workspace/.local/pwlibs/usr/lib/x86_64-linux-gnu python3 tools/qa_redirect_page.py
"""
import http.server
import os
import pathlib
import re
import socketserver
import threading
import time
import urllib.parse

from playwright.sync_api import sync_playwright

HERE = pathlib.Path(__file__).resolve().parent
APP = HERE.parent
SRC = APP / 'app' / 'src' / 'main' / 'java' / 'couplediary' / 'ourtwo' / 'core' / 'LocalRedirectServer.kt'
SRC = APP / 'app' / 'src' / 'main' / 'java' / 'com' / 'couplediary' / 'ourtwo' / 'core' / 'LocalRedirectServer.kt'
SHOTS = pathlib.Path(os.environ.get('QA_SHOTS') or (HERE / 'qa-out' / 'redirect'))
SHOTS.mkdir(parents=True, exist_ok=True)
results = []


def check(name, cond, detail=''):
    ok = bool(cond)
    results.append((name, ok, str(detail)[:200]))
    print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else ' · ' + str(detail)[:160]), flush=True)
    return ok


def kotlin_strings(text):
    page = re.search(r'fun page\(title: String, body: String, script: String = ""\): String = """(.*?)"""', text, re.S)
    script = re.search(r'private const val FORWARD_SCRIPT = """(.*?)"""', text, re.S)
    if not page or not script:
        raise SystemExit('LocalRedirectServer.kt 에서 문자열을 찾지 못했습니다')
    return page.group(1), script.group(1)


PAGE_TPL, FORWARD = kotlin_strings(SRC.read_text(encoding='utf-8'))
seen = {'token': None, 'page_hit': None}


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path == '/oauth2redirect':
            seen['page_hit'] = self.path
            body = (PAGE_TPL
                    .replace('${escape(title)}', 'Google 연결 확인 중')
                    .replace('${body}', '잠시만 기다려 주세요.')
                    .replace('${script}', FORWARD)).encode('utf-8')
            self.send_response(200)
            self.send_header('Content-Type', 'text/html; charset=utf-8')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if parsed.path == '/token':
            q = urllib.parse.parse_qs(parsed.query)
            seen['token'] = q.get('f', [''])[0]
            body = b'{"ok":true,"message":"Google\xec\x97\x90 \xec\x97\xb0\xea\xb2\xb0\xed\x96\x88\xec\x96\xb4\xec\x9a\x94"}'
            self.send_response(200)
            self.send_header('Content-Type', 'application/json; charset=utf-8')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        self.send_response(204)
        self.end_headers()


PORT = 8765
socketserver.TCPServer.allow_reuse_address = True
httpd = socketserver.ThreadingTCPServer(('127.0.0.1', PORT), Handler)
threading.Thread(target=httpd.serve_forever, daemon=True).start()
BASE = 'http://127.0.0.1:%d' % PORT

with sync_playwright() as p:
    browser = p.chromium.launch()
    ctx = browser.new_context(viewport={'width': 390, 'height': 780})
    pg = ctx.new_page()
    errors = []
    pg.on('pageerror', lambda e: errors.append(str(e)))

    pg.goto(BASE + '/oauth2redirect#access_token=TOK_PAGE_1&expires_in=3600&state=couple-abc',
            wait_until='networkidle')
    pg.wait_for_timeout(1200)
    check('복귀 페이지 · 해시를 /token 으로 전달',
          seen['token'] is not None and 'access_token=TOK_PAGE_1' in seen['token'], seen['token'])
    check('복귀 페이지 · state 함께 전달', seen['token'] and 'state=couple-abc' in seen['token'], seen['token'])
    body = pg.inner_text('body')
    check('복귀 페이지 · 연결 완료 문구', '연결했어요' in body, body[:120])
    check('복귀 페이지 · 앱으로 돌아가기 버튼', pg.locator('a.go').count() == 1)
    check('복귀 페이지 · 앱 딥링크', 'couplediary://oauth/done' in (pg.locator('a.go').get_attribute('href') or ''))
    check('복귀 페이지 · 스크립트 오류 없음', errors == [], errors[:2])
    pg.screenshot(path=str(SHOTS / '01-success.png'))

    # 오류 해시
    seen['token'] = None
    pg2 = ctx.new_page()
    pg2.goto(BASE + '/oauth2redirect#error=access_denied&state=couple-abc', wait_until='networkidle')
    pg2.wait_for_timeout(1000)
    check('오류 해시 · /token 으로 전달', seen['token'] and 'error=access_denied' in seen['token'], seen['token'])
    browser.close()

passed = sum(1 for _n, ok, _d in results if ok)
print('\n== %d/%d 통과' % (passed, len(results)))
raise SystemExit(0 if passed == len(results) else 1)
