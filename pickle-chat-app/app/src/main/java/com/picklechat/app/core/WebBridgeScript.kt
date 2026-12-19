package com.picklechat.app.core

/**
 * 단톡방 페이지에 넣는 앱 전용 스크립트 모음.
 *
 * 페이지(`index.html`)는 한 글자도 고치지 않는다. 안드로이드에만 필요한 것들을
 * 주입 스크립트로 덧붙인다.
 *
 * 1. [DOC_START_JS] — 페이지 스크립트보다 먼저 `fetch` 를 감싸, 페이지가 쓰는
 *    Supabase 주소와 공개 키를 알아낸다(알림 점검이 같은 주소를 쓴다).
 * 2. [DOWNLOAD_HOOK] — `a[download]`(SQL 파일 저장)를 가로채 파일 이름 그대로 앱에 넘긴다.
 * 3. [FEED_HOOK] — 대화 목록이 맨 위인지 알려 준다(당겨서 새로고침의 시작 조건).
 * 4. [SETTINGS_HOOK] — 연결 정보 시트에 '새 메시지 알림' 버튼을 덧붙인다.
 * 5. [SNAPSHOT_JS] — 마지막으로 읽은 메시지 번호와 Supabase 접속 정보를 앱에 넘긴다.
 * 6. [BACK_JS] — 뒤로가기 한 번에 열린 시트를 먼저 닫는다.
 * 7. [PING_JS] — 알림·백그라운드 복귀 시 웹 화면이 살아 있는지 확인한다(v1.3.6).
 */
object WebBridgeScript {

    /** 페이지가 부르는 앱 다리 이름. MainActivity 의 addJavascriptInterface 와 같아야 한다. */
    const val BRIDGE_NAME = "PickleChatAndroid"

    /** 알림 설정 버튼의 DOM id(주입 스크립트·검사 공용). */
    const val ALERT_BUTTON_ID = "pc-alert-btn"

    /** 페이지보다 먼저 실행: fetch 를 감싸 Supabase 주소·키를 기억한다. */
    const val DOC_START_JS = """
(function () {
  try {
    if (window.__pcAppHook) return;
    window.__pcAppHook = 1;
    var orig = window.fetch;
    if (typeof orig !== 'function') return;
    window.fetch = function (input, init) {
      try {
        var url = (typeof input === 'string') ? input : ((input && input.url) || '');
        var at = url.indexOf('/rest/v1/');
        if (at > 0) {
          var base = url.substring(0, at);
          var key = '';
          if (init && init.headers) {
            key = init.headers.apikey || init.headers['apikey'] || '';
          }
          if (base && key && base.indexOf('.supabase.co') > 0) {
            window.__pcApi = { url: base, key: key };
            if (window.PickleChatAndroid && PickleChatAndroid.onApi) {
              PickleChatAndroid.onApi(base, key);
            }
          }
        }
      } catch (e) { }
      return orig.apply(this, arguments);
    };
  } catch (e) { }
})();
"""

    /** `a[download]` 클릭을 가로채 파일 내용을 앱 다리로 넘긴다. */
    const val DOWNLOAD_HOOK = """
(function () {
  try {
    if (window.__pcDownloadHooked) return true;
    window.__pcDownloadHooked = true;
    document.addEventListener('click', function (ev) {
      try {
        var el = ev.target;
        while (el && el.tagName !== 'A') el = el.parentElement;
        if (!el || !el.hasAttribute('download')) return;
        var href = el.href || '';
        if (!href) return;
        ev.preventDefault();
        ev.stopPropagation();
        var name = el.getAttribute('download') || decodeURIComponent((href.split('/').pop() || 'download'));
        window.fetch(href).then(function (r) { return r.blob(); }).then(function (blob) {
          var reader = new FileReader();
          reader.onload = function () {
            var s = String(reader.result || '');
            var comma = s.indexOf(',');
            var b64 = comma >= 0 ? s.substring(comma + 1) : '';
            if (b64 && window.PickleChatAndroid && PickleChatAndroid.saveFile) {
              PickleChatAndroid.saveFile(name, blob.type || '', b64);
            }
          };
          reader.readAsDataURL(blob);
        }).catch(function () { });
      } catch (e) { }
    }, true);
    return true;
  } catch (e) { return false; }
})();
"""

    /** 대화 목록이 맨 위인지 앱에 알려 준다(당겨서 새로고침 조건). */
    const val FEED_HOOK = """
(function () {
  try {
    var feed = document.getElementById('feed');
    if (!feed) return false;
    if (window.__pcFeedHooked) return true;
    window.__pcFeedHooked = true;
    var last = null;
    var report = function () {
      var at = feed.scrollTop <= 4;
      if (at !== last) {
        last = at;
        if (window.PickleChatAndroid && PickleChatAndroid.feedAtTop) {
          PickleChatAndroid.feedAtTop(at);
        }
      }
    };
    feed.addEventListener('scroll', report, { passive: true });
    window.addEventListener('resize', report);
    report();
    return true;
  } catch (e) { return false; }
})();
"""

    /** 연결 정보 시트에 '새 메시지 알림' 버튼을 붙인다(여러 번 넣어도 하나만). */
    const val SETTINGS_HOOK = """
(function () {
  try {
    var act = document.querySelector('#m-info .info-act');
    if (!act) return false;
    if (document.getElementById('$ALERT_BUTTON_ID')) return true;
    var b = document.createElement('button');
    b.type = 'button';
    b.className = 'btn';
    b.id = '$ALERT_BUTTON_ID';
    b.setAttribute('data-testid', 'app-alert-settings');
    b.textContent = '새 메시지 알림';
    b.addEventListener('click', function () {
      if (window.PickleChatAndroid && PickleChatAndroid.openAlertSettings) {
        PickleChatAndroid.openAlertSettings();
      }
    });
    act.appendChild(b);
    return true;
  } catch (e) { return false; }
})();
"""

    /** 마지막으로 읽은 메시지 번호·접속 정보를 앱에 넘긴다(알림 점검의 시작점). */
    const val SNAPSHOT_JS = """
(function () {
  try {
    var p = window.__pickleChat;
    var st = (p && p.state) ? p.state : null;
    if (!st) return '';
    var msgs = st.msgs || [];
    var last = 0;
    for (var i = 0; i < msgs.length; i++) {
      var id = Number(msgs[i] && msgs[i].id) || 0;
      if (id > last) last = id;
    }
    var cursor = Math.max(Number(st.cursor) || 0, last);
    var api = window.__pcApi || null;
    var json = JSON.stringify({
      cursor: cursor,
      mode: String(st.mode || ''),
      sender: String(st.sender || ''),
      apiUrl: api ? String(api.url || '') : '',
      apiKey: api ? String(api.key || '') : ''
    });
    if (window.PickleChatAndroid && PickleChatAndroid.updateSnapshot) {
      PickleChatAndroid.updateSnapshot(json);
    }
    return json;
  } catch (e) { return ''; }
})();
"""

    /** 열린 시트가 있으면 하나 닫고 true. 없으면 false(그때 앱이 히스토리 뒤로·종료). */
    const val BACK_JS = """
(function () {
  try {
    var open = document.querySelectorAll('.modal:not([hidden])');
    if (!open.length) return false;
    var top = open[open.length - 1];
    var close = top.querySelector('[data-close]');
    if (close) { close.click(); return true; }
    return false;
  } catch (e) { return false; }
})();
"""

    /**
     * 웹 화면이 살아 있는지 확인한다(v1.3.6 — 알림·백그라운드 복귀 시 하얀 화면 방지).
     *
     * 렌더러 프로세스가 정리됐거나 페이지가 비어 있으면 `ok` 가 돌아오지 않거나 `stale` 이 된다.
     * 앱은 응답이 없거나 `ok` 가 아니면 WebView 를 다시 만든다. `hidden` 은 정상(화면만 숨김).
     */
    const val PING_JS = """
(function () {
  try {
    if (!window.__pickleChat) return 'stale';
    if (!document.getElementById('feed-inner')) return 'stale';
    if (document.visibilityState === 'hidden') return 'hidden';
    return 'ok';
  } catch (e) { return 'err'; }
})();
"""

    /**
     * 페이지의 안전영역(`--safe-b`·`--safe-t`)을 앱이 계산한 값으로 고정한다(위·아래 두 번 비우지 않게).
     * - `--safe-b`: 앱이 계산한 내비게이션 바 높이(키보드가 올라오면 0).
     * - `--safe-t`: 항상 0 — 상태 바·컷아웃은 앱이 WebView 위쪽 패딩으로 이미 내렸다.
     */
    fun safeAreaJs(bottomCss: Int): String = """
(function () {
  try {
    var r = document.documentElement;
    r.style.setProperty('--safe-b', '$bottomCss' + 'px');
    r.style.setProperty('--safe-t', '0px');
    return $bottomCss;
  } catch (e) { return -1; }
})();
"""

    /** 알림 설정 버튼 글자를 지금 설정으로 바꾼다. */
    fun alertRowJs(label: String): String = """
(function () {
  try {
    var b = document.getElementById('$ALERT_BUTTON_ID');
    if (!b) return false;
    b.textContent = ${jsString(label)};
    return true;
  } catch (e) { return false; }
})();
"""

    /** 자바스크립트 문자열 리터럴로 안전하게 감싼다(따옴표·줄바꿈·`</script>` 방지). */
    fun jsString(value: String): String {
        val out = StringBuilder("\"")
        value.forEach { c ->
            when (c) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '<' -> out.append("\\u003c")
                '>' -> out.append("\\u003e")
                '&' -> out.append("\\u0026")
                '\u2028' -> out.append("\\u2028")
                '\u2029' -> out.append("\\u2029")
                else -> out.append(c)
            }
        }
        out.append('"')
        return out.toString()
    }
}
