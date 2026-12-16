package com.carlog.app.core

/**
 * 앱이 페이지에 넣는 작은 JS 조각들.
 *
 * 페이지(`assets/www/index.html`)는 웹 버전과 **한 글자도 다르지 않게** 그대로 내장한다.
 * 그래서 안드로이드에만 필요한 동작은 페이지를 고치는 대신 여기 스크립트를 주입해 붙인다.
 *  1) JSON/CSV 내보내기(Blob + `a[download]`) → 앱 다리(`saveFile`)로 저장
 *  2) 뒤로가기 → 열린 시트 먼저 닫기
 *  3) 하단 안전영역(`--safe`) → 앱이 계산한 값으로 고정
 *  4) 소모품 교체 시점 요약 → 앱으로 넘겨 매일 알림 점검에 쓰게 함
 *  5) 설정 시트에 '알림' 칸 추가(켜기/끄기·시각·임박 기준은 앱 화면에서)
 */
object WebBridgeScript {

    /** JS 다리 이름 — 페이지 코드에는 없고, 이 스크립트만 쓴다. */
    const val BRIDGE_NAME = "CarLogAndroid"

    /** 저장이 끝났을 때 앱이 페이지에 알려 주는 이벤트 이름. */
    const val SAVED_EVENT = "carlog-native-saved"

    /**
     * 페이지의 내보내기(`a[download]` + `Blob`)를 앱 다리로 넘긴다.
     *
     * 페이지는 `URL.createObjectURL(blob)` 로 만든 주소를 단 `<a download="….json">` 을
     * 프로그램으로 누르고 1.5초 뒤 주소를 해제한다. WebView 는 이 내려받기를 처리하지 못하므로
     * 주소를 만드는 순간 Blob 을 기억해 두었다가, 그 링크를 누를 때 앱 다리로 넘긴다.
     * 데이터 파일(JSON/CSV)이 아닌 내려받기는 원래 동작을 그대로 둔다.
     */
    val EXPORT_HOOK: String = """
(function () {
  if (window.__carLogExportHook) return true;
  var bridge = window.$BRIDGE_NAME;
  if (!bridge || !bridge.saveFile) return false;
  window.__carLogExportHook = true;
  var blobs = {};
  var createUrl = URL.createObjectURL;
  URL.createObjectURL = function (obj) {
    var url = createUrl.call(URL, obj);
    try { if (obj && typeof obj.size === 'number') blobs[url] = obj; } catch (e) {}
    return url;
  };
  var revokeUrl = URL.revokeObjectURL;
  URL.revokeObjectURL = function (url) {
    try { delete blobs[url]; } catch (e) {}
    return revokeUrl.call(URL, url);
  };
  function send(blob, name) {
    blob.arrayBuffer().then(function (buf) {
      var bytes = new Uint8Array(buf), bin = '', chunk = 0x8000, i = 0;
      for (; i < bytes.length; i += chunk) {
        bin += String.fromCharCode.apply(null, bytes.subarray(i, Math.min(i + chunk, bytes.length)));
      }
      bridge.saveFile(name, blob.type || '', btoa(bin));
    }).catch(function (e) {
      try { bridge.toast('파일을 앱으로 넘기지 못했어요: ' + e); } catch (_) {}
    });
  }
  var proto = window.HTMLAnchorElement && window.HTMLAnchorElement.prototype;
  if (!proto || !proto.click) return false;
  var origClick = proto.click;
  proto.click = function () {
    try {
      var name = this.download, href = this.href || '';
      if (name && /\.(json|csv)${'$'}/i.test(name) && href.indexOf('blob:') === 0) {
        var blob = blobs[href];
        if (blob) { send(blob, name); return; }
        fetch(href).then(function (r) { return r.blob(); })
          .then(function (b) { send(b, name); })
          .catch(function (e) { try { bridge.toast('파일을 앱으로 넘기지 못했어요: ' + e); } catch (_) {} });
        return;
      }
    } catch (e) { /* 아래 원래 동작으로 */ }
    return origClick.apply(this, arguments);
  };
  return true;
})()
""".trimIndent()

    /**
     * 뒤로가기 — 페이지에 열린 시트(모달)가 있으면 닫고 `true`, 없으면 `false`.
     * 페이지는 시트를 `#backdrop.show` 로 띄우고 `closeSheet()` 로 닫는다.
     */
    val BACK_JS: String = """
(function () {
  try {
    var b = document.getElementById('backdrop');
    if (b && b.className && b.className.indexOf('show') >= 0 && typeof window.closeSheet === 'function') {
      window.closeSheet();
      return true;
    }
  } catch (e) {}
  return false;
})()
""".trimIndent()

    /**
     * 하단 안전영역(CSS px)을 페이지의 `--safe` 에 넣는다.
     *
     * 페이지는 `--safe: env(safe-area-inset-bottom, 0px)` 를 쓰는데, WebView 의 `env()` 값은
     * 기기마다 0 이거나 내비게이션 바 높이로 제각각이다. 앱이 계산한 값 하나로 고정해
     * 탭바·토스트가 내비게이션 바에 가리지도, 두 번 띄지도 않게 한다.
     */
    fun safeAreaJs(cssPx: Int): String {
        val v = maxOf(0, cssPx)
        return """
(function () {
  try {
    var st = document.getElementById('__carLogSafeB');
    if (!st) {
      st = document.createElement('style');
      st.id = '__carLogSafeB';
      (document.head || document.documentElement).appendChild(st);
    }
    st.textContent = ':root{--safe:${v}px !important}';
    return true;
  } catch (e) { return false; }
})()
""".trimIndent()
    }

    /**
     * 소모품 교체 시점 요약을 앱으로 넘긴다(`updateAlerts`).
     *
     * 화면이 그려질 때마다(= 데이터가 바뀔 때마다) 페이지의 `maintStatus()` 로 다음 교체
     * 시점을 계산해 줄 단위로 넘긴다. 앱은 이 값을 저장해 두었다가 앱이 닫혀 있어도 매일
     * 점검해 알림을 띄운다. 페이지의 `renderAll` 을 감싸 두므로 페이지 코드는 그대로다.
     */
    val ALERTS_HOOK: String = """
(function () {
  var bridge = window.$BRIDGE_NAME;
  if (!bridge || !bridge.updateAlerts) return false;
  if (window.__carLogAlertHook) { try { window.__carLogPushAlerts(); } catch (e) {} return true; }
  window.__carLogAlertHook = true;
  function clean(x) { return String(x == null ? '' : x).replace(/[\t\n\r]/g, ' ').trim(); }
  function num(x) {
    var n = Number(x);
    return (x == null || x === '' || !isFinite(n)) ? '' : String(Math.round(n));
  }
  window.__carLogPushAlerts = function () {
    try {
      var app = window.__carlog, core = window.__carCore;
      if (!app || !core || !app.state || !app.state.data) return false;
      var data = app.state.data;
      var vehicles = {};
      (data.vehicles || []).forEach(function (v) { if (v && v.id) vehicles[v.id] = v; });
      var logs = data.maintLogs || [];
      var lines = ['ts\t' + new Date().toISOString()];
      (data.maintItems || []).forEach(function (it) {
        if (!it || !it.id) return;
        var v = vehicles[it.vehicleId];
        if (!v) return;
        var st;
        try { st = core.maintStatus(it, logs, v); } catch (e) { return; }
        if (!st) return;
        lines.push(['i', clean(it.vehicleId), clean(v.name), clean(it.id), clean(it.name),
          clean(it.icon || '🔧'), num(st.nextKm), clean(st.nextDate || ''), num(v.odometer)].join('\t'));
      });
      bridge.updateAlerts(lines.join('\n'));
      return true;
    } catch (e) { return false; }
  };
  function pushSoon() {
    if (window.__carLogPushTimer) clearTimeout(window.__carLogPushTimer);
    window.__carLogPushTimer = setTimeout(function () {
      window.__carLogPushTimer = null;
      window.__carLogPushAlerts();
    }, 400);
  }
  window.__carLogAlertPushSoon = pushSoon;
  if (typeof window.renderAll === 'function') {
    var origRender = window.renderAll;
    window.renderAll = function () {
      var r = origRender.apply(this, arguments);
      try { pushSoon(); } catch (e) {}
      return r;
    };
  }
  document.addEventListener('visibilitychange', function () {
    if (document.visibilityState === 'visible') pushSoon();
  });
  window.addEventListener('pagehide', function () { try { window.__carLogPushAlerts(); } catch (e) {} });
  window.__carLogPushAlerts();
  return true;
})()
""".trimIndent()

    /**
     * 설정 시트에 '알림' 칸을 덧붙인다. 페이지의 `openSettings()` 를 감싸므로 페이지 코드는
     * 그대로이고, 값은 앱(`alertSummary()`)이 알려 준다. '설정' 을 누르면 앱 화면이 열린다.
     */
    val SETTINGS_HOOK: String = """
(function () {
  var bridge = window.$BRIDGE_NAME;
  if (!bridge || !bridge.openAlertSettings) return false;
  if (window.__carLogSettingsHook) return true;
  if (typeof window.openSettings !== 'function') return false;
  window.__carLogSettingsHook = true;
  function txt(s) { return (typeof window.esc === 'function') ? window.esc(s) : String(s == null ? '' : s); }
  function addRow() {
    var body = document.getElementById('sheetBody');
    if (!body || document.getElementById('__carLogAlertSec')) return;
    var summary = '';
    try { summary = bridge.alertSummary() || ''; } catch (e) { summary = ''; }
    var sec = document.createElement('div');
    sec.className = 'set-sec';
    sec.id = '__carLogAlertSec';
    sec.innerHTML = '<h4>알림</h4>' +
      '<div class="set-row"><div class="l"><div class="t">소모품 교체 알림</div>' +
      '<div class="d" id="__carLogAlertState">' + txt(summary) + '</div></div>' +
      '<button type="button" class="btn sm ghost" id="__carLogAlertBtn">설정</button></div>' +
      '<div class="set-row"><div class="l"><div class="d">앱을 열지 않아도 교체 시기와 임박한 소모품을 알림으로 알려 드려요.</div></div></div>';
    body.appendChild(sec);
    var btn = document.getElementById('__carLogAlertBtn');
    if (btn) btn.addEventListener('click', function () {
      try { bridge.openAlertSettings(); } catch (e) {}
    });
  }
  var origOpen = window.openSettings;
  window.openSettings = function () {
    var r = origOpen.apply(this, arguments);
    try { addRow(); } catch (e) {}
    return r;
  };
  return true;
})()
""".trimIndent()

    /** 알림 설정을 바꾼 뒤 설정 시트의 요약 줄만 새 값으로 고친다. */
    fun alertRowJs(summary: String): String {
        val s = escape(summary)
        return "(function(){try{var el=document.getElementById('__carLogAlertState');" +
            "if(el){el.textContent='$s';}return true;}catch(e){return false;}})()"
    }

    /** 알림을 눌러 앱이 열렸을 때 소모품 화면으로 이동한다. */
    val OPEN_MAINT_JS: String = """
(function () {
  try {
    var app = window.__carlog;
    if (!app || !app.state) return false;
    app.state.view = 'maint';
    if (typeof window.renderAll === 'function') window.renderAll();
    window.scrollTo({ top: 0 });
    return true;
  } catch (e) { return false; }
})()
""".trimIndent()

    /** 저장 성공을 페이지에 알린다(페이지가 듣고 있으면 토스트를 띄울 수 있게). */
    fun savedEventJs(name: String, where: String): String {
        val n = escape(name)
        val w = escape(where)
        return "(function(){try{document.dispatchEvent(new CustomEvent('$SAVED_EVENT'," +
            "{detail:{name:'$n',where:'$w'}}));return true;}catch(e){return false;}})()"
    }

    /** JS 문자열 리터럴 안에 넣을 수 있게 따옴표·역슬래시·줄바꿈을 막는다. */
    fun escape(text: String): String = text
        .replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace("\"", "\\\"")
        .replace("\n", " ")
        .replace("\r", " ")
}
