#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
우리 둘 앱 v1.1.12 — WebView 브리지 · Google 연결(Authorization Code Flow) 점검
  python3 -u tools/qa_bridge_v112.py
필요: playwright(python), Chromium

앱이 하는 일을 그대로 흉내 낸다:
  · 웹앱(assets/www/index.html)을 https 처럼 띄우고 assets/android/bridge.js 를 주입
  · window.CoupleAndroid.startGoogleAuthUrl(url, state) 가 불리면 그 주소를 기록만 해 둔다(실기기에서는 기본 브라우저가 열린다)
  · 실제 앱처럼 CoupleDroid.onAuthCode({ok, query:'?code=…&state=…', redirectUri}) 로 결과를 돌려준다
확인하는 것:
  · 브리지가 넘긴 주소가 Code Flow(response_type=code · offline · consent · PKCE)이고 redirect_uri 가 127.0.0.1:8765 인지
  · code 를 웹앱이 Edge Function 으로 교환하는지(앱은 client_secret 을 모른다)
  · 교환 뒤 CoupleAndroid.saveDriveToken 으로 앱 저장소에 토큰을 넘기는지
  · state 가 다르면 거절하는지
"""

import json, os, pathlib, socketserver, threading, time, urllib.parse, urllib.request, uuid
import http.server

APP = pathlib.Path(__file__).resolve().parents[1]
WWW = APP / 'app/src/main/assets/www'
BRIDGE = APP / 'app/src/main/assets/android/bridge.js'
PORT = 9060 + (os.getpid() % 30)
BASE = f'http://127.0.0.1:{PORT}/'

results, console_errors = [], []


def check(name, cond, detail=''):
    ok = bool(cond)
    results.append((name, ok, str(detail)[:200]))
    print(('PASS ' if ok else 'FAIL ') + name + ((' · ' + str(detail)[:150]) if detail and not ok else ''), flush=True)
    return ok


def section(t):
    print('\n== ' + t, flush=True)


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=str(WWW), **kw)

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
        time.sleep(0.5)

CORS = {
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Methods': 'GET, POST, PATCH, DELETE, PUT, OPTIONS',
    'Access-Control-Allow-Headers': 'authorization, apikey, content-type, prefer',
}


def fulfill(route, status=200, body='', ct='application/json'):
    route.fulfill(status=status, content_type=ct, headers=dict(CORS), body=body)


class Backend:
    def __init__(self):
        self.users, self.tokens, self.refresh = {}, {}, {}
        self.seq = 0
        self.row = None
        self.calls = []

    def issue(self, uid, email):
        self.seq += 1
        at, rt = 'AT_%d' % self.seq, 'RT_%d' % self.seq
        self.tokens[at] = uid
        self.refresh[rt] = uid
        return {'access_token': at, 'refresh_token': rt, 'token_type': 'bearer', 'expires_in': 3600,
                'user': {'id': uid, 'email': email}}

    def handle(self, route, request):
        u = urllib.parse.urlparse(request.url)
        q = urllib.parse.parse_qs(u.query)
        if request.method == 'OPTIONS':
            fulfill(route, 204)
            return
        body = {}
        if request.post_data:
            try:
                body = json.loads(request.post_data)
            except Exception:
                body = {}
        if u.path == '/auth/v1/signup':
            email = str(body.get('email') or '').lower()
            uid = str(uuid.uuid4())
            self.users[email] = {'id': uid, 'pw': str(body.get('password') or '')}
            fulfill(route, 200, json.dumps(self.issue(uid, email)))
            return
        if u.path == '/auth/v1/token':
            grant = (q.get('grant_type') or [''])[0]
            if grant == 'password':
                email = str(body.get('email') or '').lower()
                rec = self.users.get(email)
                if not rec or rec['pw'] != str(body.get('password') or ''):
                    fulfill(route, 400, json.dumps({'code': 'invalid_credentials', 'msg': 'bad'}))
                    return
                fulfill(route, 200, json.dumps(self.issue(rec['id'], email)))
                return
            if grant == 'refresh_token':
                uid = self.refresh.get(str(body.get('refresh_token') or ''))
                if not uid:
                    fulfill(route, 401, '{}')
                    return
                email = next((e for e, r in self.users.items() if r['id'] == uid), '')
                fulfill(route, 200, json.dumps(self.issue(uid, email)))
                return
            fulfill(route, 400, '{}')
            return
        if u.path == '/auth/v1/user':
            auth = request.headers.get('authorization') or ''
            uid = self.tokens.get(auth[7:].strip()) if auth.lower().startswith('bearer ') else None
            if not uid:
                fulfill(route, 401, '{}')
                return
            email = next((e for e, r in self.users.items() if r['id'] == uid), '')
            fulfill(route, 200, json.dumps({'id': uid, 'email': email}))
            return
        if u.path == '/rest/v1/couple_state':
            auth = request.headers.get('authorization') or ''
            uid = self.tokens.get(auth[7:].strip()) if auth.lower().startswith('bearer ') else None
            if not uid:
                fulfill(route, 401, '{}')
                return
            if request.method == 'GET':
                fulfill(route, 200, '[]')
                return
            fulfill(route, 200, json.dumps([{'user_id': uid, 'data': body.get('data') or {}, 'updated_at': '2026-12-12T05:00:00+00:00'}]))
            return
        if u.path == '/functions/v1/google-drive-oauth':
            action = str(body.get('action') or 'status')
            auth = request.headers.get('authorization') or ''
            uid = self.tokens.get(auth[7:].strip()) if auth.lower().startswith('bearer ') else None
            self.calls.append({'action': action, 'body': body, 'uid': uid})
            if not uid:
                fulfill(route, 401, json.dumps({'ok': False, 'error': 'unauthorized'}))
                return
            if action == 'status':
                fulfill(route, 200, json.dumps({'ok': True, 'connected': bool(self.row), 'email': (self.row or {}).get('email', ''),
                                                'auto_refresh': True}))
                return
            if action == 'exchange':
                self.row = {'email': 'both@gmail.com', 'token': 'GAT_app_1'}
                fulfill(route, 200, json.dumps({'ok': True, 'access_token': 'GAT_app_1', 'expires_in': 3600,
                                                'expires_at': int(time.time() * 1000) + 3600000,
                                                'email': 'both@gmail.com', 'auto_refresh': True}))
                return
            if action == 'refresh':
                fulfill(route, 200, json.dumps({'ok': True, 'access_token': 'GAT_app_2', 'expires_in': 3600,
                                                'expires_at': int(time.time() * 1000) + 3600000,
                                                'email': 'both@gmail.com', 'auto_refresh': True}))
                return
            fulfill(route, 200, json.dumps({'ok': True}))
            return
        fulfill(route, 404, '{}')


INIT = """
(() => {
  window.__native = { authUrl: null, state: '', tokens: [], pending: null };
  window.CoupleAndroid = {
    appVersion: () => '1.1.12',
    webUrl: () => 'https://engleshope-glitch.github.io/couple-diary/',
    redirectUri: () => 'http://127.0.0.1:8765/oauth2redirect',
    deviceId: () => 'dev-native0001',
    deviceName: () => 'SM-S938N',
    notifyState: () => JSON.stringify({ enabled: false, permission: 'unknown' }),
    setUpdateNotify: () => JSON.stringify({ enabled: false, permission: 'unknown' }),
    requestNotifyPermission: () => {},
    startGoogleAuthUrl: (url, state) => {
      window.__native.authUrl = String(url || '');
      window.__native.state = String(state || '');
    },
    startGoogleAuth: () => { window.__native.legacy = true; },
    saveDriveToken: (json) => { try { window.__native.tokens.push(JSON.parse(json)); } catch (e) {} }
  };
  class FakeWS {
    constructor(u) { this.url = u; this.readyState = 1; setTimeout(() => this.onopen && this.onopen(), 20); }
    send(raw) { let m = null; try { m = JSON.parse(raw); } catch (e) {}
      if (m && m.event === 'phx_join') setTimeout(() => this.onmessage && this.onmessage({ data: JSON.stringify({ event: 'phx_reply', payload: { status: 'ok' } }) }), 30); }
    close() { this.readyState = 3; this.onclose && this.onclose(); }
  }
  window.WebSocket = FakeWS;
})();
"""

from playwright.sync_api import sync_playwright


def launch(p):
    for args in (['--disable-gpu', '--disable-dev-shm-usage', '--single-process', '--no-zygote',
                  '--js-flags=--max-old-space-size=96'],
                 ['--disable-gpu', '--disable-dev-shm-usage']):
        try:
            return p.chromium.launch(args=args)
        except Exception:
            time.sleep(2)
    raise RuntimeError('Chromium 을 실행하지 못했어요')


backend = Backend()
with sync_playwright() as p:
    b = launch(p)
    ctx = b.new_context(viewport={'width': 390, 'height': 844}, is_mobile=True, has_touch=True, device_scale_factor=2)
    ctx.add_init_script(INIT)
    ctx.route('https://ltksbnrgvqwjfqdrcmjf.supabase.co/**',
              lambda route, req: backend.handle(route, req))
    pg = ctx.new_page()
    pg.set_default_timeout(12000)
    pg.on('console', lambda m: console_errors.append((m.type, m.text)) if m.type == 'error' else None)
    pg.on('pageerror', lambda e: console_errors.append(('pageerror', str(e))))
    try:
        pg.goto(BASE, wait_until='networkidle')
        pg.evaluate("""async () => {
          try { const rs = await navigator.serviceWorker.getRegistrations(); for (const r of rs) await r.unregister(); } catch (e) {}
          try { localStorage.clear(); sessionStorage.clear(); } catch (e) {}
        }""")
        pg.goto(BASE, wait_until='networkidle')
        pg.add_script_tag(path=str(BRIDGE))
        pg.wait_for_timeout(400)

        section('앱 v1.1.12 · 브리지 기본')
        check('브리지가 붙었다', pg.evaluate('() => !!window.__coupleBridgeReady'))
        check('앱 버전 1.1.12', pg.evaluate("() => CoupleAndroid.appVersion()") == '1.1.12')
        check('부팅 오류 없음', not [e for e in console_errors if e[0] == 'pageerror'], console_errors[:2])

        pg.evaluate("""async () => {
          await Sync.signUp('both@gmail.com', 'secret1');
        }""")
        pg.wait_for_timeout(800)

        section('앱 v1.1.12 · Google 연결은 Code Flow 로 넘긴다')
        pg.locator('[data-act="tab"][data-tab="photos"]:visible').first.click()
        pg.wait_for_timeout(300)
        pg.click('#photoConnectBtn')
        pg.wait_for_timeout(900)
        url = pg.evaluate('() => window.__native.authUrl || ""')
        check('앱이 승인 주소를 받았다', url.startswith('https://accounts.google.com/'), url[:60])
        q = urllib.parse.parse_qs(urllib.parse.urlparse(url).query) if url else {}
        check('response_type=code', (q.get('response_type') or [''])[0] == 'code', q.get('response_type'))
        check('access_type=offline', (q.get('access_type') or [''])[0] == 'offline')
        check('prompt=consent', (q.get('prompt') or [''])[0] == 'consent')
        check('PKCE S256', (q.get('code_challenge_method') or [''])[0] == 'S256')
        check('redirect_uri = 앱 로컬 서버',
              (q.get('redirect_uri') or [''])[0] == 'http://127.0.0.1:8765/oauth2redirect',
              q.get('redirect_uri'))
        state = (q.get('state') or [''])[0]
        check('state 가 네이티브에도 넘어갔다', pg.evaluate('() => window.__native.state') == state, state)

        section('앱 v1.1.12 · 돌아온 code 를 서버로 교환')
        query = '?code=APP_CODE_1&scope=drive&state=' + urllib.parse.quote(state)
        pg.evaluate("""(q) => {
          window.CoupleDroid.onAuthCode(JSON.stringify({
            ok: true, mode: 'code', query: q, redirectUri: 'http://127.0.0.1:8765/oauth2redirect'
          }));
        }""", query)
        pg.wait_for_timeout(1200)
        ex = [c for c in backend.calls if c['action'] == 'exchange']
        check('교환 요청이 갔다', len(ex) == 1, len(ex))
        check('앱의 redirect_uri 로 교환', bool(ex and ex[-1]['body'].get('redirect_uri') == 'http://127.0.0.1:8765/oauth2redirect'),
              ex[-1]['body'].get('redirect_uri') if ex else '')
        check('code_verifier 를 보냈다', bool(ex and ex[-1]['body'].get('code_verifier')))
        st = pg.evaluate('() => Drive.status()')
        check('연결됨(자동 갱신)', st.get('connected') is True and st.get('server') is True, st)
        toks = pg.evaluate('() => window.__native.tokens')
        check('앱 저장소로 토큰을 넘겼다', bool(toks) and toks[-1].get('value', '').startswith('GAT_'), toks)
        check('앱에는 refresh token 을 넘기지 않는다', all('refresh' not in json.dumps(t) for t in toks), toks)

        section('앱 v1.1.12 · state 가 다르면 거절')
        pg.evaluate("""async () => {
          Drive.clearToken();
          Drive.disconnect();
        }""")
        pg.wait_for_timeout(500)
        pg.evaluate("""() => {
          window.__native.authUrl = '';
          window.__reject = '';
          Drive.connect(CoupleCore.DEFAULT_GOOGLE_CLIENT_ID, { scope: CoupleCore.GOOGLE_SCOPE })
            .catch(function (e) { window.__reject = String((e && e.message) || e); });
        }""")
        pg.wait_for_timeout(700)
        pg.evaluate("""() => {
          window.CoupleDroid.onAuthCode(JSON.stringify({ ok: true, mode: 'code',
            query: '?code=APP_CODE_2&state=NOT_THE_SAME', redirectUri: 'http://127.0.0.1:8765/oauth2redirect' }));
        }""")
        pg.wait_for_timeout(800)
        reject = pg.evaluate("() => window.__reject || ''")
        st2 = pg.evaluate('() => Drive.status()')
        check('state 가 다르면 연결되지 않는다', st2.get('connected') is not True, st2)
        check('이유를 알려 준다', '올바르지' in str(reject), reject)

        section('회귀')
        check('콘솔 pageerror 없음', not [e for e in console_errors if e[0] == 'pageerror'], console_errors[-3:])
        check('웹앱 v1.1.9 를 담고 있다', pg.evaluate('() => CoupleCore.APP_VERSION') == '1.1.9')
    finally:
        b.close()

passed = sum(1 for _n, ok, _d in results if ok)
total = len(results)
print(f'\n{passed}/{total} passed, {total - passed} failed')
line = [f'{n} {"OK" if ok else "FAIL"}' for n, ok, _d in results]
pathlib.Path(APP / 'docs' / 'qa-bridge-v112.txt').write_text('\n'.join(line) + f'\n\n{passed}/{total}\n', encoding='utf-8')
