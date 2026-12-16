#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
웹앱 v1.0.1+ OAuth 복귀 동작 검사 (Chromium).

  1) #access_token=… 으로 돌아오면 토큰을 저장하고 📸 사진 탭으로 복귀 + "Google에 연결했어요"
  2) #error=…  이면 이유만 알려 주고 토큰은 저장하지 않는다
  3) #join=… 초대 해시는 OAuth 복귀와 섞이지 않는다
  4) 앱을 열 때 승인 화면으로 자동 이동하지 않는다
  5) 모바일(현재 탭 리디렉션) 폴백: 승인 화면 URL 파라미터 + 돌아온 해시 처리 + 복귀 표시 소비
  6) 팝업이 막힌 데스크톱도 같은 탭 리디렉션으로 이어 간다

  LD_LIBRARY_PATH=/workspace/.local/pwlibs/usr/lib/x86_64-linux-gnu python3 tools/qa_oauth_return.py
"""
import base64
import http.server
import json
import os
import pathlib
import socketserver
import threading
import time
import urllib.parse
import urllib.request

from playwright.sync_api import sync_playwright

HERE = pathlib.Path(__file__).resolve().parent
APP = HERE.parent
ROOT = pathlib.Path(os.environ.get('QA_ROOT') or (APP / 'app' / 'src' / 'main' / 'assets' / 'www'))
SHOTS = pathlib.Path(os.environ.get('QA_SHOTS') or (HERE / 'qa-out' / 'oauth'))
SHOTS.mkdir(parents=True, exist_ok=True)

PORT = 8960 + (os.getpid() % 30)
BASE = 'http://127.0.0.1:%d/' % PORT
CID = '1035873579295-r59plmgjokvp48kdruqh8a7lnkckb58h.apps.googleusercontent.com'
MOBILE_UA = ('Mozilla/5.0 (Linux; Android 15; SM-S938N) AppleWebKit/537.36 '
             '(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36')
results = []


def check(name, cond, detail=''):
    ok = bool(cond)
    results.append((name, ok, str(detail)[:200]))
    print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else ' · ' + str(detail)[:160]), flush=True)
    return ok


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=str(ROOT), **kw)

    def log_message(self, *a):
        pass


socketserver.TCPServer.allow_reuse_address = True
httpd = socketserver.ThreadingTCPServer(('127.0.0.1', PORT), Handler)
threading.Thread(target=httpd.serve_forever, daemon=True).start()
for _ in range(20):
    try:
        urllib.request.urlopen(BASE, timeout=4).read()
        break
    except Exception:
        time.sleep(0.4)


def load(pg, hash_part=''):
    """주소만 바꾸면 다시 읽지 않으므로, 빈 페이지를 거쳐 완전히 새로 연다(구글에서 돌아온 상황과 같다)."""
    pg.goto('about:blank')
    pg.goto(BASE + hash_part, wait_until='networkidle')
    pg.wait_for_timeout(450)


def fresh(pg):
    try:
        pg.evaluate("""async () => {
          try {
            const rs = await navigator.serviceWorker.getRegistrations();
            for (const r of rs) await r.unregister();
            const ks = await caches.keys(); for (const k of ks) await caches.delete(k);
          } catch (e) {}
          try { localStorage.clear(); sessionStorage.clear(); } catch (e) {}
        }""")
    except Exception:
        pass


def toast_text(pg):
    try:
        return pg.evaluate("() => { const t = document.getElementById('toast'); return t ? (t.textContent || '') : ''; }")
    except Exception:
        return ''


def token_in_storage(pg):
    try:
        return pg.evaluate("() => { const raw = sessionStorage.getItem('couple.google.token.v1'); return raw ? JSON.parse(raw) : null; }")
    except Exception:
        return None


def active_tab(pg):
    try:
        return pg.evaluate("() => { const v = document.querySelector('.view.active'); return v ? v.getAttribute('data-view') : ''; }")
    except Exception:
        return ''


def settings_open(pg):
    try:
        return pg.evaluate("() => { const s = document.getElementById('settingsSheet'); return !!s && !s.hidden; }")
    except Exception:
        return False


def main():
    with sync_playwright() as p:
        browser = p.chromium.launch()

        # ---------------------------------------------------------------- 1) 해시 복귀
        ctx = browser.new_context(viewport={'width': 390, 'height': 844}, user_agent=MOBILE_UA)
        pg = ctx.new_page()
        pg.goto(BASE, wait_until='networkidle')
        fresh(pg)
        load(pg)                      # 앱을 한 번 써서 '첫 실행' 안내가 끼어들지 않게
        load(pg, '#access_token=TOK_RET_1&expires_in=3600&token_type=Bearer&state=couple-abc')
        tok = token_in_storage(pg)
        check('해시 복귀 · 토큰 저장', tok and tok.get('value') == 'TOK_RET_1', tok)
        check('해시 복귀 · 주소창 해시 제거', pg.evaluate("() => location.hash") == '', pg.evaluate("() => location.href"))
        check('해시 복귀 · 📸 사진 탭', active_tab(pg) == 'photos', active_tab(pg))
        check('해시 복귀 · 연결 안내', 'Google에 연결했어요' in toast_text(pg), toast_text(pg))
        check('해시 복귀 · Drive 연결됨', pg.evaluate("() => Drive.status().connected") is True)
        pg.screenshot(path=str(SHOTS / '01-hash-return.png'))

        # ---------------------------------------------------------------- 2) 오류 해시
        pg.evaluate("() => { try { Drive.clearToken(); } catch (e) {} }")
        load(pg, '#error=access_denied&state=couple-abc')
        check('오류 해시 · 토큰 없음', token_in_storage(pg) is None)
        check('오류 해시 · 이유 안내', '취소' in toast_text(pg), toast_text(pg))
        check('오류 해시 · 해시 제거', pg.evaluate("() => location.hash") == '')

        # ---------------------------------------------------------------- 3) 옛 초대 해시
        pg.evaluate("() => { try { Drive.clearToken(); } catch (e) {} }")
        payload = base64.b64encode(
            urllib.parse.quote(json.dumps({'u': 'https://demo.supabase.co', 'k': 'anon-key', 'c': 'K7M2QP'}),
                               safe='').encode()).decode()
        load(pg, '#join=' + payload)
        check('옛 초대 해시 · 설정에 방 ID 가 생기지 않음',
              pg.evaluate("() => { const s = App.state().settings; return !s || typeof s.supabase === 'undefined'; }"),
              pg.evaluate("() => JSON.stringify((App.state().settings || {}).supabase || null)"))
        check('옛 초대 해시 · 설정 열리지 않음', not settings_open(pg))
        check('옛 초대 해시 · 토큰 저장 안 함', token_in_storage(pg) is None)

        # ---------------------------------------------------------------- 4) 자동 승인 금지
        navigated = {'google': False}

        def watch(route):
            navigated['google'] = True
            route.fulfill(status=200, content_type='text/html', body='<html><body>google</body></html>')

        pg.route('https://accounts.google.com/**', watch)
        pg.evaluate("() => { try { Drive.clearToken(); } catch (e) {} }")
        load(pg)
        pg.wait_for_timeout(500)
        check('앱 실행 시 승인 화면 자동 이동 없음', not navigated['google'])
        check('앱 실행 시 연결 안 됨', pg.evaluate("() => Drive.status().connected") is False)

        # ---------------------------------------------------------------- 5) 현재 탭 리디렉션
        pg.click('[data-act="open-settings"]')
        pg.wait_for_timeout(300)
        seen = {}

        def capture(route):
            seen['url'] = route.request.url
            route.fulfill(status=200, content_type='text/html', body='<html><body>google</body></html>')

        pg.route('https://accounts.google.com/**', capture)
        pg.click('[data-act="google-connect"]')
        pg.wait_for_timeout(900)
        url = seen.get('url', '')
        check('리디렉션 · 승인 화면으로 이동', url.startswith('https://accounts.google.com/o/oauth2/v2/auth'), url[:80])
        q = urllib.parse.parse_qs(urllib.parse.urlparse(url).query)
        check('리디렉션 · 기본 클라이언트 ID', q.get('client_id', [''])[0] == CID, q.get('client_id'))
        check('리디렉션 · response_type=token', q.get('response_type', [''])[0] == 'token')
        check('리디렉션 · Drive 범위', q.get('scope', [''])[0] == 'https://www.googleapis.com/auth/drive')
        check('리디렉션 · 돌아올 주소', q.get('redirect_uri', [''])[0].startswith(BASE), q.get('redirect_uri'))

        # 구글이 되돌려 보낸 상황
        load(pg, '#access_token=TOK_RET_2&expires_in=3600&state=couple-abc')
        tok = token_in_storage(pg)
        check('리디렉션 복귀 · 토큰 저장', tok and tok.get('value') == 'TOK_RET_2', tok)
        check('리디렉션 복귀 · 📸 사진 탭', active_tab(pg) == 'photos', active_tab(pg))
        check('리디렉션 복귀 · 연결 안내', 'Google에 연결했어요' in toast_text(pg), toast_text(pg))
        check('리디렉션 복귀 · 복귀 표시 소비',
              pg.evaluate("() => sessionStorage.getItem('couple.google.pending')") is None)
        pg.screenshot(path=str(SHOTS / '02-redirect-return.png'))

        # ---------------------------------------------------------------- 6) 팝업 차단 데스크톱
        ctx2 = browser.new_context(viewport={'width': 1200, 'height': 900})
        pg2 = ctx2.new_page()
        pg2.goto(BASE, wait_until='networkidle')
        fresh(pg2)
        load(pg2)
        pg2.evaluate("() => { window.open = function () { return null; }; }")   # 팝업 차단 흉내
        seen2 = {}
        pg2.route('https://accounts.google.com/**',
                  lambda route: (seen2.__setitem__('url', route.request.url),
                                 route.fulfill(status=200, content_type='text/html', body='<html></html>')))
        try:
            pg2.evaluate("() => { try { Drive.connect('%s', {}); } catch (e) {} }" % CID)
        except Exception:
            pass                     # 같은 탭으로 이동하므로 실행 문맥이 사라진다(정상)
        pg2.wait_for_timeout(900)
        check('팝업 차단 · 같은 탭 리디렉션',
              seen2.get('url', '').startswith('https://accounts.google.com/o/oauth2/v2/auth'),
              seen2.get('url', '')[:80])
        load(pg2, '#access_token=TOK_RET_3&expires_in=3600')
        tok2 = pg2.evaluate("() => { const r = sessionStorage.getItem('couple.google.token.v1'); return r ? JSON.parse(r) : null; }")
        check('팝업 차단 복귀 · 토큰 저장', tok2 and tok2.get('value') == 'TOK_RET_3', tok2)
        check('팝업 차단 복귀 · 사진 탭', active_tab(pg2) == 'photos', active_tab(pg2))

        browser.close()

    passed = sum(1 for _n, ok, _d in results if ok)
    total = len(results)
    print('\n== %d/%d 통과' % (passed, total))
    for name, ok, detail in results:
        if not ok:
            print(' - 실패:', name, detail)
    return 0 if passed == total else 1


if __name__ == '__main__':
    raise SystemExit(main())
