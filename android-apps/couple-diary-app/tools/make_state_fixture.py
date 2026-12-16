#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
앱에 들어간 웹앱(v1.1.4)에서 **진짜 저장본**을 덤프해 시험 fixture 로 남긴다.

`app/src/test/resources/sample-couple-state-v114.json` 은 단위 테스트
(`WidgetRealStateTest`)가 "웹앱이 실제로 저장하는 모양"을 읽는지 확인하는 자료다.
손으로 만든 JSON 이 아니라, 웹앱을 Chromium 에서 열어
`JSON.stringify(App.state())` 로 받은 결과를 그대로 저장한다.

v1.1.4 에서 새로 생긴 모양을 넣어 둔다.
  · `settings.children` = ['하준', '서연']  → 사람 목록에 k1·k2
  · 일정/할일/메모/사진 담당이 **배열**(여러 명)인 항목과 **문자열**(한 명, 옛 모양)인 항목

  python3 tools/make_state_fixture.py
"""
import json
import pathlib
import socketserver
import threading
import time
import http.server

HERE = pathlib.Path(__file__).resolve().parent
APP = HERE.parent
WWW = APP / 'app' / 'src' / 'main' / 'assets' / 'www'
OLD = APP / 'app' / 'src' / 'test' / 'resources' / 'sample-couple-state.json'
OUT = APP / 'app' / 'src' / 'test' / 'resources' / 'sample-couple-state-v114.json'
PORT = 8961


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=str(WWW), **kw)

    def log_message(self, *a):
        pass


def main():
    seed = json.loads(OLD.read_text(encoding='utf-8'))
    # v1.1.4 — 아이들 설정과 여러 명 담당.
    seed['settings']['children'] = ['하준', '서연']
    seed['people'] = [
        {'key': 'a', 'label': '진현', 'emoji': '', 'color': ''},
        {'key': 'b', 'label': '자기', 'emoji': '', 'color': ''},
        {'key': 'together', 'label': '함께', 'emoji': '', 'color': ''},
        {'key': 'kids', 'label': '아이들', 'emoji': '', 'color': ''},
    ]
    # 한 명(문자열)과 여러 명(배열)을 섞는다 — 두 모양이 함께 저장되는지 본다.
    for i, ev in enumerate(seed.get('events', [])):
        if i == 1:
            ev['who'] = ['b', 'k1']
        elif i == 3:
            ev['who'] = ['a', 'b', 'k2']
    for i, td in enumerate(seed.get('todos', [])):
        if i == 0:
            td['who'] = ['a', 'k2']
    for i, note in enumerate(seed.get('notes', [])):
        if i == 0:
            note['who'] = ['k1', 'kids']
    for i, ph in enumerate(seed.get('photos', [])):
        if i == 0:
            ph['by'] = ['b', 'k1']
    for i, rv in enumerate(seed.get('reviews', [])):
        if i == 0:
            rv['author'] = ['b']

    socketserver.TCPServer.allow_reuse_address = True
    httpd = socketserver.ThreadingTCPServer(('127.0.0.1', PORT), Handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    time.sleep(0.6)

    from playwright.sync_api import sync_playwright

    with sync_playwright() as pw:
        browser = pw.chromium.launch(args=['--no-sandbox'])
        page = browser.new_page(viewport={'width': 390, 'height': 844})
        page.goto('http://127.0.0.1:%d/' % PORT, wait_until='load')
        page.evaluate(
            """(raw) => {
              window.localStorage.clear();
              window.localStorage.setItem('jinhyun.couple.v1', raw);
            }""",
            json.dumps(seed, ensure_ascii=False),
        )
        page.reload(wait_until='load')
        page.wait_for_timeout(1200)
        state = page.evaluate("() => JSON.stringify(window.App.state())")
        kids = page.evaluate("() => JSON.stringify(window.App.state().settings.children)")
        who = page.evaluate(
            "() => JSON.stringify(window.App.state().events.map(e => e.who))"
        )
        browser.close()

    httpd.shutdown()
    OUT.write_text(state, encoding='utf-8')
    print('wrote', OUT, len(state), 'bytes')
    print('children:', kids)
    print('event who:', who)


if __name__ == '__main__':
    main()
