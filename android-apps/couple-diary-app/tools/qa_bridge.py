#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Android 브리지(assets/android/bridge.js) 검사 (Chromium).

앱에서는 MainActivity 가 페이지 로드 뒤 bridge.js 를 주입한다. 여기서도 똑같이 한다:
  ① window.CoupleAndroid 스텁을 미리 심고(자바 인터페이스는 페이지보다 먼저 존재)
  ② 페이지가 뜬 다음 bridge.js 를 넣는다.

  python3 tools/qa_bridge.py
"""
import base64
import http.server
import json
import os
import pathlib
import socketserver
import threading
import time
import urllib.request

from playwright.sync_api import sync_playwright

HERE = pathlib.Path(__file__).resolve().parent
APP = HERE.parent
ASSETS = pathlib.Path(os.environ.get('QA_ROOT') or (APP / 'app' / 'src' / 'main' / 'assets'))
ROOT = ASSETS / 'www'
BRIDGE = ASSETS / 'android' / 'bridge.js'
SHOTS = pathlib.Path(os.environ.get('QA_SHOTS') or (HERE / 'qa-out' / 'bridge'))
SHOTS.mkdir(parents=True, exist_ok=True)

PORT = 8990 + (os.getpid() % 30)
BASE = 'http://127.0.0.1:%d/' % PORT
CID = '1035873579295-r59plmgjokvp48kdruqh8a7lnkckb58h.apps.googleusercontent.com'
MOBILE_UA = ('Mozilla/5.0 (Linux; Android 15; SM-S938N) AppleWebKit/537.36 '
             '(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36')
results = []

# 1×1 투명 PNG — v1.1.5 의 Bearer 썸네일 요청을 200 으로 돌려준다(아래 pg.route 참고).
PNG_1PX = base64.b64decode(
    'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=='
)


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

# 자바 인터페이스 흉내 — 부른 순서와 인자를 기록한다.
STUB = """
window.__coupleCalls = [];
window.CoupleAndroid = (function () {
  var log = window.__coupleCalls;
  function rec(name) { return function () { log.push([name].concat(Array.prototype.slice.call(arguments))); }; }
  return {
    appVersion: function () { return '1.1.4'; },
    webUrl: function () { return 'https://engleshope-glitch.github.io/couple-diary/'; },
    redirectUri: function () { return 'http://127.0.0.1:8765/oauth2redirect'; },
    startGoogleAuth: rec('startGoogleAuth'),
    downloadDriveFile: rec('downloadDriveFile'),
    saveDataUrl: rec('saveDataUrl'),
    openWebVersion: rec('openWebVersion'),
    copyWebLink: rec('copyWebLink'),
    copyRedirectUri: rec('copyRedirectUri'),
    toast: rec('toast'),
    tokenJson: function () { return ''; },
    pushWidgetState: rec('pushWidgetState'),
    pushWidgetAuth: rec('pushWidgetAuth'),
    widgetStyle: function () {
      return window.__widgetStyleJson ||
        '{"transparency":100,"font":"normal","theme":"system","textColor":"auto"}';
    },
    setWidgetStyle: function (json) {
      log.push(['setWidgetStyle', json]);
      window.__widgetStyleJson = json;
      return json;
    },
    ddayWidgetStyle: function () {
      return window.__ddayStyleJson ||
        '{"transparency":100,"font":"normal","theme":"system","textColor":"auto","pastel":true,"pick":""}';
    },
    setDdayWidgetStyle: function (json) {
      log.push(['setDdayWidgetStyle', json]);
      window.__ddayStyleJson = json;
      return json;
    }
  };
})();
window.__setToken = function (json) { window.CoupleDroid && window.CoupleDroid.onAuth(json); };
"""


def calls(pg):
    return pg.evaluate("() => window.__coupleCalls || []")


def names(pg):
    return [c[0] for c in calls(pg)]


def toast_text(pg):
    try:
        return pg.evaluate("() => { const t = document.getElementById('toast'); return t ? (t.textContent || '') : ''; }")
    except Exception:
        return ''


def open_settings(pg):
    hidden = pg.evaluate("() => { const s = document.getElementById('settingsSheet'); return !s || s.hidden; }")
    if hidden:
        pg.click('[data-act="open-settings"]')
        pg.wait_for_timeout(300)


def main():
    with sync_playwright() as p:
        browser = p.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
        ctx = browser.new_context(viewport={'width': 390, 'height': 844}, user_agent=MOBILE_UA)
        ctx.add_init_script(STUB)
        pg = ctx.new_page()
        # v1.1.5 는 사진 썸네일을 `Authorization: Bearer` 로 실제 Google 에서 받는다.
        # 가짜 토큰으로 그대로 두면 401 이 와 웹앱이 토큰을 정리하므로(정상 동작),
        # 여기서는 1×1 그림을 돌려주어 다운로드 위임 같은 브리지 동작만 본다.
        pg.route('https://www.googleapis.com/**',
                 lambda r: r.fulfill(status=200, content_type='image/png', body=PNG_1PX))
        pg.route('https://lh3.googleusercontent.com/**',
                 lambda r: r.fulfill(status=200, content_type='image/png', body=PNG_1PX))
        pg.goto(BASE, wait_until='networkidle')
        pg.evaluate("() => { try { localStorage.clear(); sessionStorage.clear(); } catch (e) {} }")
        pg.reload(wait_until='networkidle')

        # 페이지 로드 뒤 주입(앱과 같은 순서)
        pg.add_script_tag(path=str(BRIDGE))
        pg.wait_for_timeout(300)

        check('브리지 설치', pg.evaluate("() => window.__coupleBridgeReady === true"))
        # 자동으로 Google 승인 창을 열지 않는다(위젯 자료 밀기는 네이티브 호출이 맞다).
        check('로드 시 자동 로그인 없음', 'startGoogleAuth' not in names(pg), names(pg))
        check('로드 시 위젯 자료를 민다', 'pushWidgetState' in names(pg), names(pg))
        check('Drive.connect 교체', pg.evaluate("() => String(Drive.connect).indexOf('startGoogleAuth') >= 0"))
        check('뒤로 가기 훅', pg.evaluate("() => typeof window.__handleCoupleBack === 'function'"))

        # ---- Google 연결: 팝업 대신 네이티브
        open_settings(pg)
        pg.click('[data-act="google-connect"]')
        pg.wait_for_timeout(500)
        cs = calls(pg)
        auth_calls = [c for c in cs if c[0] == 'startGoogleAuth']
        check('Google 연결 · 네이티브로 위임', len(auth_calls) == 1, cs)
        check('Google 연결 · 클라이언트 ID 전달', auth_calls and auth_calls[0][1] == CID, auth_calls)
        check('Google 연결 · Drive 범위 전달',
              auth_calls and auth_calls[0][2] == 'https://www.googleapis.com/auth/drive', auth_calls)
        check('Google 연결 · 페이지 이동 없음', pg.evaluate("() => location.host") == '127.0.0.1:%d' % PORT,
              pg.evaluate("() => location.href"))

        # ---- 네이티브가 토큰을 돌려준 경우
        token = json.dumps({'value': 'TOK_NATIVE_1', 'exp': int(time.time() * 1000) + 3600 * 1000,
                            'scope': 'https://www.googleapis.com/auth/drive'})
        pg.evaluate("(t) => window.CoupleDroid.onAuth(JSON.stringify({ok: true, token: t}))", json.loads(token))
        pg.wait_for_timeout(500)
        stored = pg.evaluate("() => { const r = sessionStorage.getItem('couple.google.token.v1'); return r ? JSON.parse(r) : null; }")
        check('토큰 주입 · sessionStorage 저장', stored and stored.get('value') == 'TOK_NATIVE_1', stored)
        check('토큰 주입 · Drive 연결됨', pg.evaluate("() => Drive.status().connected") is True)
        check('토큰 주입 · 📸 사진 탭', pg.evaluate("() => document.querySelector('.view.active').getAttribute('data-view')") == 'photos')
        check('토큰 주입 · 설정 시트 닫힘', pg.evaluate("() => document.getElementById('settingsSheet').hidden") is True)
        check('토큰 주입 · 연결 안내', 'Google에 연결했어요' in toast_text(pg), toast_text(pg))
        pg.screenshot(path=str(SHOTS / '01-token-photos.png'))

        # ---- 실패 결과 (대기 중인 요청이 없을 때 → 네이티브 안내)
        pg.evaluate("() => { window.__coupleCalls.length = 0; }")
        pg.evaluate("() => window.CoupleDroid.onAuth(JSON.stringify({ok: false, error: 'Google 연결을 취소했어요'}))")
        pg.wait_for_timeout(300)
        errors = [c for c in calls(pg) if c[0] == 'toast']
        check('실패 결과 · 네이티브 안내', errors and '취소' in str(errors[0][1]), errors)

        # ---- 실패 결과 (버튼으로 시작한 요청 → 웹 안내)
        pg.evaluate("() => { window.__coupleCalls.length = 0; }")
        pg.evaluate("() => { window.__authResult = null; Drive.connect('%s', {}).then(() => { window.__authResult = 'ok'; }, e => { window.__authResult = e.message; }); }" % CID)
        pg.wait_for_timeout(200)
        pg.evaluate("() => window.CoupleDroid.onAuth(JSON.stringify({ok: false, error: 'Google 연결을 취소했어요'}))")
        pg.wait_for_timeout(400)
        check('실패 결과 · 요청 거절', pg.evaluate("() => window.__authResult") == 'Google 연결을 취소했어요',
              pg.evaluate("() => window.__authResult"))

        # ---- 버튼으로 시작한 요청이 실패하면 웹이 이유를 보여 준다
        pg.evaluate("() => { const t = document.getElementById('toast'); t.className = 'toast'; t.textContent = ''; }")
        open_settings(pg)
        pg.click('[data-act="google-connect"]')
        pg.wait_for_timeout(300)
        pg.evaluate("() => window.CoupleDroid.onAuth(JSON.stringify({ok: false, error: 'Google 연결을 취소했어요'}))")
        pg.wait_for_timeout(400)
        check('실패 결과 · 웹 안내', '취소' in toast_text(pg), toast_text(pg))
        pg.evaluate("() => { try { App._actions['close-settings'](); } catch (e) {} }")
        pg.wait_for_timeout(250)

        # ---- 조용한 복원
        pg.evaluate("() => { document.getElementById('toast').className = 'toast'; document.getElementById('toast').textContent = ''; }")
        pg.evaluate("(t) => window.CoupleDroid.onToken(JSON.stringify({token: t}))", json.loads(token))
        pg.wait_for_timeout(300)
        check('조용한 복원 · 토큰 유지', pg.evaluate("() => Drive.status().connected") is True)
        check('조용한 복원 · 화면 이동 없음', toast_text(pg) == '', toast_text(pg))

        # ---- 사진 다운로드
        pg.evaluate("""() => {
          const now = new Date().toISOString();
          App.test.setPhotos([{ id: 'p1', fileId: 'FILE_1', name: '겨울바다.jpg', mime: 'image/jpeg',
            size: 1000, w: 800, h: 600, desc: '', by: 'a', takenAt: '', createdAt: now, updatedAt: now }]);
        }""")
        pg.wait_for_timeout(300)
        pg.evaluate("() => App.test.openLightbox('p1')")
        pg.wait_for_timeout(300)
        check('라이트박스 열림', pg.evaluate("() => document.getElementById('lightbox').hidden === false"))
        pg.click('[data-act="lb-download"]')
        pg.wait_for_timeout(300)
        dl = [c for c in calls(pg) if c[0] == 'downloadDriveFile']
        check('사진 저장 · 네이티브로 위임', dl and dl[0][1] == 'FILE_1' and dl[0][2] == '겨울바다.jpg', dl)

        # ---- 뒤로 가기: 라이트박스 → 검색 → 모달 → 설정
        check('뒤로 가기 · 라이트박스 닫힘', pg.evaluate("() => window.__handleCoupleBack()") is True)
        check('뒤로 가기 · 라이트박스 상태', pg.evaluate("() => document.getElementById('lightbox').hidden") is True)
        pg.click('[data-act="open-search"]')
        pg.wait_for_timeout(250)
        check('뒤로 가기 · 검색 닫힘', pg.evaluate("() => window.__handleCoupleBack()") is True)
        check('뒤로 가기 · 검색 상태', pg.evaluate("() => document.getElementById('searchSheet').hidden") is True)
        pg.evaluate("() => App.openEventModal({ date: '2026-12-10' })")
        pg.wait_for_timeout(250)
        check('뒤로 가기 · 모달 닫힘', pg.evaluate("() => window.__handleCoupleBack()") is True)
        check('뒤로 가기 · 모달 상태', pg.evaluate("() => document.getElementById('modal').hidden") is True)
        pg.click('[data-act="open-settings"]')
        pg.wait_for_timeout(250)
        check('뒤로 가기 · 설정 닫힘', pg.evaluate("() => window.__handleCoupleBack()") is True)
        check('뒤로 가기 · 설정 상태', pg.evaluate("() => document.getElementById('settingsSheet').hidden") is True)
        check('뒤로 가기 · 닫을 것이 없으면 false', pg.evaluate("() => window.__handleCoupleBack()") is False)

        # ---- JSON 내보내기 → 네이티브 저장
        open_settings(pg)
        pg.click('[data-act="export"]')
        pg.wait_for_timeout(900)
        sv = [c for c in calls(pg) if c[0] == 'saveDataUrl']
        check('JSON 내보내기 · 네이티브 저장', len(sv) == 1, names(pg))
        check('JSON 내보내기 · 파일 이름', sv and sv[0][1].startswith('우리둘-백업-') and sv[0][1].endswith('.json'), sv)
        check('JSON 내보내기 · data URL', sv and str(sv[0][3]).startswith('data:'), (sv[0][3][:40] if sv else ''))

        # ---- 설정 카드: 웹 버전
        open_settings(pg)
        card = pg.locator('#coupleAppCard')
        check('설정 · 앱 정보 카드', card.count() == 1)
        check('설정 · 웹 버전 버튼', pg.locator('[data-couple-act="web-open"]').count() == 1)
        check('설정 · 리디렉션 주소 버튼', pg.locator('[data-couple-act="redirect-copy"]').count() == 1)
        check('설정 · v1.1.4 표시', 'v1.1.4' in card.inner_text(), card.inner_text()[:120])
        pg.screenshot(path=str(SHOTS / '02-settings-card.png'))
        pg.click('[data-couple-act="web-open"]')
        pg.wait_for_timeout(300)
        check('설정 · 웹 버전 열기 호출', 'openWebVersion' in names(pg), names(pg))
        pg.click('[data-couple-act="redirect-copy"]')
        pg.wait_for_timeout(250)
        check('설정 · 리디렉션 복사 호출', 'copyRedirectUri' in names(pg), names(pg))

        # ---- v1.1.2: 동기화 카드는 이메일 로그인만 남아 있고, 브리지 주입과 충돌하지 않는다
        open_settings(pg)
        check('v1.1.2 · 로그인 폼', pg.locator('#syncLoginForm').count() == 1)
        check('v1.1.2 · 이메일 칸', pg.locator('#syncEmail').count() == 1)
        check('v1.1.2 · 비밀번호 칸', pg.locator('#syncPassword').count() == 1)
        check('v1.1.2 · 로그인/회원가입 버튼',
              pg.locator('#syncLoginForm button[type="submit"]').count() == 1
              and pg.locator('[data-act="sync-signup"]').count() == 1)
        check('v1.1.2 · URL/anon 키 입력 없음',
              pg.locator('#setSupabaseUrl, #setSupabaseKey, [data-act="sync-connect"]').count() == 0)
        check('v1.1.2 · 앱 정보 카드 공존', pg.locator('#coupleAppCard').count() == 1)
        pg.screenshot(path=str(SHOTS / '03-sync-login-card.png'))


        # ---- 홈 화면 월간 위젯: 자료 밀기
        pg.evaluate("() => { window.__coupleCalls.length = 0; }")
        pg.evaluate("""() => {
          App.test.addEvent({ date: '2026-12-10', end: '', time: '19:30', title: '위젯 확인', cat: 'date', who: 'together', memo: '' });
        }""")
        pg.wait_for_timeout(700)
        pushes = [c for c in calls(pg) if c[0] == 'pushWidgetState']
        check('위젯 · 저장하면 자료를 민다', len(pushes) >= 1, names(pg))
        payload = json.loads(pushes[-1][1]) if pushes else {}
        check('위젯 · 일정이 담긴다',
              any(e.get('title') == '위젯 확인' for e in payload.get('events', [])),
              str(payload.get('events'))[:160])
        check('위젯 · 분류·D-day·하트도 담긴다',
              set(['cats', 'events', 'ddays', 'hearts']) <= set(payload.keys()), list(payload.keys()))
        check('위젯 · D-day 📌 고정을 담는다',
              any(d.get('pinned') is True for d in payload.get('ddays', [])),
              str(payload.get('ddays'))[:200])
        check('위젯 · 사진/메모 본문은 안 보낸다',
              'photos' not in payload and 'notes' not in payload, list(payload.keys()))
        check('위젯 · 갱신 시각을 담는다', bool(payload.get('updatedAt')), payload.get('updatedAt'))

        # ---- v1.1.4: 여러 명 담당(배열)·아이들 설정이 있어도 위젯 사본은 그대로
        pg.evaluate("() => { window.__coupleCalls.length = 0; }")
        pg.evaluate("""() => {
          App.test.addEvent({ date: '2026-12-11', end: '', time: '', title: '아이들과 함께', cat: 'kids', who: ['b', 'kids'], memo: '' });
        }""")
        pg.wait_for_timeout(700)
        pushes = [c for c in calls(pg) if c[0] == 'pushWidgetState']
        payload = json.loads(pushes[-1][1]) if pushes else {}
        multi = [e for e in payload.get('events', []) if e.get('title') == '아이들과 함께']
        check('v1.1.4 · 여러 명 담당(배열) 일정도 위젯 사본에 담긴다', len(multi) == 1, str(payload.get('events'))[:200])
        check('v1.1.4 · 담당(who)·아이 설정은 위젯 사본에 넣지 않는다',
              multi and 'who' not in multi[0] and 'settings' not in payload and 'people' not in payload,
              str(multi)[:160])

        # 로그인 세션 사본 — 위젯 `↻` 가 서버를 읽을 때 쓴다.
        pg.evaluate("""() => localStorage.setItem('jinhyun.couple.auth.v1', JSON.stringify({
          access_token: 'AT', refresh_token: 'RT', user_id: 'USER-1',
          expires_at: Date.now() + 3600000, email: 'me@example.com' }))""")
        pg.wait_for_timeout(400)
        auths = [c for c in calls(pg) if c[0] == 'pushWidgetAuth']
        check('위젯 · 로그인 세션을 민다', len(auths) >= 1, names(pg))
        if auths:
            session = json.loads(auths[-1][1])
            check('위젯 · 세션 내용', session.get('user_id') == 'USER-1'
                  and session.get('access_token') == 'AT' and session.get('refresh_token') == 'RT', session)

        # ---- 위젯 모양 설정 카드
        pg.evaluate("() => { try { App._actions['close-settings'](); } catch (e) {} }")
        pg.wait_for_timeout(200)
        open_settings(pg)
        pg.wait_for_timeout(400)
        card = pg.locator('#coupleWidgetCard')
        check('위젯 · 설정 카드', card.count() == 1)
        check('위젯 · 투명도 0/50/100', pg.locator('[data-couple-act="widget-style"][data-key="transparency"]').count() == 3)
        check('위젯 · 글자 크기 4단계', pg.locator('[data-couple-act="widget-style"][data-key="font"]').count() == 4)
        check('위젯 · 테마 3종', pg.locator('[data-couple-act="widget-style"][data-key="theme"]').count() == 3)
        check('위젯 · 글자색 3종', pg.locator('[data-couple-act="widget-style"][data-key="textColor"]').count() == 3)
        pg.screenshot(path=str(SHOTS / '04-widget-style-card.png'))
        pg.click('[data-couple-act="widget-style"][data-key="transparency"][data-value="0"]')
        pg.wait_for_timeout(300)
        sets = [c for c in calls(pg) if c[0] == 'setWidgetStyle']
        check('위젯 · 모양 저장 호출', len(sets) == 1, names(pg))
        if sets:
            applied = json.loads(sets[-1][1])
            check('위젯 · 투명도 0 적용', applied.get('transparency') == 0, applied)
            check('위젯 · 나머지 값 유지',
                  applied.get('font') == 'normal' and applied.get('theme') == 'system', applied)
        pg.click('[data-couple-act="widget-style"][data-key="font"][data-value="large"]')
        pg.wait_for_timeout(250)
        pg.click('[data-couple-act="widget-style"][data-key="theme"][data-value="dark"]')
        pg.wait_for_timeout(250)
        applied = json.loads([c for c in calls(pg) if c[0] == 'setWidgetStyle'][-1][1])
        check('위젯 · 여러 값 함께 적용',
              applied.get('transparency') == 0 and applied.get('font') == 'large'
              and applied.get('theme') == 'dark', applied)
        check('위젯 · 설정 카드가 하나만(반복 안 함)', pg.locator('#coupleWidgetCard').count() == 1)
        pg.screenshot(path=str(SHOTS / '05-widget-style-dark.png'))

        # ---- D-day 위젯 설정 카드 (v1.1.3)
        pg.evaluate("() => { try { App._actions['close-settings'](); } catch (e) {} }")
        pg.wait_for_timeout(200)
        open_settings(pg)
        pg.wait_for_timeout(500)
        dcard = pg.locator('#coupleDdayCard')
        check('D-day 위젯 · 설정 카드', dcard.count() == 1)
        check('D-day 위젯 · 월간 카드와 함께', pg.locator('#coupleWidgetCard').count() == 1)
        picks = pg.locator('[data-couple-act="dday-pick"]')
        check('D-day 위젯 · 자동 + D-day 칩', picks.count() >= 2, picks.count())
        check('D-day 위젯 · 파스텔 2종',
              pg.locator('[data-couple-act="dday-style"][data-key="pastel"]').count() == 2)
        check('D-day 위젯 · 투명도 3',
              pg.locator('[data-couple-act="dday-style"][data-key="transparency"]').count() == 3)
        check('D-day 위젯 · 글자 크기 4',
              pg.locator('[data-couple-act="dday-style"][data-key="font"]').count() == 4)
        check('D-day 위젯 · 테마 3',
              pg.locator('[data-couple-act="dday-style"][data-key="theme"]').count() == 3)
        check('D-day 위젯 · 글자색 3',
              pg.locator('[data-couple-act="dday-style"][data-key="textColor"]').count() == 3)
        pg.screenshot(path=str(SHOTS / '06-dday-widget-card.png'))

        # 자동 → 특정 D-day 고정
        first_id = picks.nth(1).get_attribute('data-value')
        picks.nth(1).click()
        pg.wait_for_timeout(350)
        dsets = [c for c in calls(pg) if c[0] == 'setDdayWidgetStyle']
        check('D-day 위젯 · D-day 고정 호출', len(dsets) == 1, names(pg))
        if dsets:
            applied = json.loads(dsets[-1][1])
            check('D-day 위젯 · 고른 id 저장', applied.get('pick') == first_id, applied)
            check('D-day 위젯 · 나머지 값 유지',
                  applied.get('transparency') == 100 and applied.get('pastel') is True, applied)
        check('D-day 위젯 · 고정 표시',
              pg.locator('[data-couple-act="dday-pick"][data-value="%s"]' % first_id)
              .get_attribute('style').find('font-weight') >= 0)

        # 파스텔 끄기 → 심플
        pg.click('[data-couple-act="dday-style"][data-key="pastel"][data-value="false"]')
        pg.wait_for_timeout(300)
        applied = json.loads([c for c in calls(pg) if c[0] == 'setDdayWidgetStyle'][-1][1])
        check('D-day 위젯 · 파스텔 끄기', applied.get('pastel') is False, applied)
        check('D-day 위젯 · 고른 D-day 유지', applied.get('pick') == first_id, applied)

        # 투명도 50
        pg.click('[data-couple-act="dday-style"][data-key="transparency"][data-value="50"]')
        pg.wait_for_timeout(300)
        applied = json.loads([c for c in calls(pg) if c[0] == 'setDdayWidgetStyle'][-1][1])
        check('D-day 위젯 · 투명도 50', applied.get('transparency') == 50, applied)
        check('D-day 위젯 · 파스텔 끔 유지', applied.get('pastel') is False, applied)

        # 자동으로 되돌리기
        pg.locator('[data-couple-act="dday-pick"][data-value=""]').click()
        pg.wait_for_timeout(300)
        applied = json.loads([c for c in calls(pg) if c[0] == 'setDdayWidgetStyle'][-1][1])
        check('D-day 위젯 · 자동으로 되돌리기', applied.get('pick') == '', applied)
        check('D-day 위젯 · 카드가 하나만(반복 안 함)', pg.locator('#coupleDdayCard').count() == 1)
        pg.screenshot(path=str(SHOTS / '07-dday-widget-simple.png'))

        # ---- 위젯에서 온 요청: 날짜 칸 / `+` / 연월
        pg.evaluate("() => { try { App._actions['close-settings'](); } catch (e) {} }")
        pg.wait_for_timeout(250)
        pg.evaluate("() => App.setTab('todos')")
        pg.evaluate("""() => window.CoupleDroid.onWidgetRequest(JSON.stringify({ type: 'day', date: '2026-12-10' }))""")
        pg.wait_for_timeout(500)
        check('위젯 요청 · 그 날짜 선택', pg.evaluate("() => App.ui.selected") == '2026-12-10',
              pg.evaluate("() => App.ui.selected"))
        check('위젯 요청 · 일정 탭으로',
              pg.evaluate("() => document.querySelector('.view.active').getAttribute('data-view')") == 'calendar')
        check('위젯 요청 · 모달은 열지 않는다', pg.evaluate("() => document.getElementById('modal').hidden") is True)

        pg.evaluate("""() => window.CoupleDroid.onWidgetRequest(JSON.stringify({ type: 'add', date: '2026-12-11' }))""")
        pg.wait_for_timeout(500)
        check('위젯 요청 · 새 일정 시트', pg.evaluate("() => document.getElementById('modal').hidden") is False)
        check('위젯 요청 · 그 날짜로 시작',
              pg.evaluate("() => (document.getElementById('fDate') || {}).value") == '2026-12-11',
              pg.evaluate("() => (document.getElementById('fDate') || {}).value"))
        pg.evaluate("() => { try { App._actions['close-modal'](); } catch (e) {} }")
        pg.wait_for_timeout(250)

        pg.evaluate("() => App.setTab('todos')")
        pg.evaluate("""() => window.CoupleDroid.onWidgetRequest(JSON.stringify({ type: 'calendar' }))""")
        pg.wait_for_timeout(400)
        check('위젯 요청 · 연월은 일정 탭',
              pg.evaluate("() => document.querySelector('.view.active').getAttribute('data-view')") == 'calendar')
        check('위젯 요청 뒤에도 브리지 살아 있음', pg.evaluate("() => window.__coupleBridgeReady === true"))

        # ---- D-day 위젯에서 온 요청 — 앱 위 `우리의 D-DAY` 자리로
        pg.evaluate("""() => {
          window.__scrolled = null;
          Element.prototype.scrollIntoView = function () { window.__scrolled = String(this.className || ''); };
        }""")
        pg.evaluate("() => App.setTab('todos')")
        pg.evaluate("""() => window.CoupleDroid.onWidgetRequest(JSON.stringify({ type: 'dday' }))""")
        pg.wait_for_timeout(400)
        check('D-day 위젯 요청 · 일정 탭',
              pg.evaluate("() => document.querySelector('.view.active').getAttribute('data-view')") == 'calendar')
        check('D-day 위젯 요청 · D-DAY 자리로 스크롤',
              'dday-wrap' in str(pg.evaluate("() => window.__scrolled")),
              pg.evaluate("() => window.__scrolled"))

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
