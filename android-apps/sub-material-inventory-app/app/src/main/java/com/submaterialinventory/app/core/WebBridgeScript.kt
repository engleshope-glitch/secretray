package com.submaterialinventory.app.core

/**
 * 앱이 페이지에 넣는 작은 JS 조각들.
 *
 * 페이지(`assets/www/index.html`)는 웹 버전과 **한 글자도 다르지 않게** 그대로 내장한다.
 * 그래서 안드로이드에만 필요한 동작은 페이지를 고치는 대신 여기 스크립트를 주입해 붙인다.
 */
object WebBridgeScript {

    /** JS 다리 이름 — 페이지 코드에는 없고, 이 스크립트만 쓴다. */
    const val BRIDGE_NAME = "SubMaterialInventoryAndroid"

    /** 저장이 끝났을 때 앱이 페이지에 알려 주는 이벤트 이름. */
    const val SAVED_EVENT = "sub-material-native-saved"

    /**
     * 페이지의 내보내기·백업(`a[download]` + `Blob`)을 앱 다리로 넘긴다.
     *
     * 페이지는 `URL.createObjectURL(blob)` 로 만든 주소를 단 `<a download="....xlsx|.csv|.json">` 를
     * 프로그램으로 누른다. WebView 는 이 내려받기를 처리하지 못하므로, 그 누름만 가로채
     * blob 을 읽어 **조각내어** 앱 다리로 넘긴다:
     *   beginSave(name) → appendSave(token, base64조각)* → endSave(token)
     * v1.1.1까지는 파일 전체를 base64 문자열 하나로 `saveXlsx(name, base64)` 에 넘겼는데,
     * 백업 JSON이 커지면 문자열이 여러 번 통째로 복사되어(이진 문자열 + base64 + JNI + Java 힙)
     * 메모리 부족으로 앱/렌더러가 종료될 수 있었다. 조각(48KB)마다 base64를 따로 만들어 보내면
     * 한 번에 들고 있는 메모리가 조각 크기로 묶인다.
     *
     * - 조각마다 `String.fromCharCode.apply` 인자 수를 8KB(0x2000)로 제한한다
     *   (한 번에 32KB를 펼치면 WebView 엔진·기기에 따라 인자 수 제한에 걸릴 수 있다).
     * - `URL.createObjectURL` 로 만든 Blob 을 기억해 두었다가 그 링크를 누를 때 바로 쓴다.
     *   (페이지는 2초 뒤 `revokeObjectURL` 로 주소를 지우므로, 큰 백업에서 `fetch` 가 늦어지면
     *   주소가 먼저 사라질 수 있었다.)
     * - 엑셀·CSV·JSON 백업(.json)이 아닌 내려받기는 원래 동작을 그대로 둔다.
     */
    val EXPORT_HOOK: String = """
(function () {
  if (window.__subNativeExportHook) return true;
  var bridge = window.$BRIDGE_NAME;
  if (!bridge || !bridge.beginSave || !bridge.appendSave || !bridge.endSave) return false;
  window.__subNativeExportHook = true;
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
  function toBase64(bytes, start, end) {
    var s = '', i = start, step = 0x2000;
    for (; i < end; i += step) {
      s += String.fromCharCode.apply(null, bytes.subarray(i, Math.min(i + step, end)));
    }
    return btoa(s);
  }
  function send(blob, name) {
    var token = '';
    try { token = String(bridge.beginSave(name) || ''); } catch (e) { token = ''; }
    if (!token) return;
    var alive = true;
    blob.arrayBuffer().then(function (buf) {
      var bytes = new Uint8Array(buf), chunk = 48 * 1024, i = 0;
      for (; i < bytes.length; i += chunk) {
        var part = toBase64(bytes, i, Math.min(i + chunk, bytes.length));
        if (bridge.appendSave(token, part) === false) {
          alive = false;
          try { bridge.cancelSave(token); } catch (_) {}
          return;
        }
      }
      bridge.endSave(token);
    }).catch(function (e) {
      if (alive) { try { bridge.cancelSave(token); } catch (_) {} }
      try { bridge.toast('파일을 앱으로 넘기지 못했어요: ' + e); } catch (_) {}
    });
  }
  var proto = window.HTMLAnchorElement && window.HTMLAnchorElement.prototype;
  if (!proto || !proto.click) return false;
  var origClick = proto.click;
  proto.click = function () {
    try {
      var name = this.download, href = this.href || '';
      if (name && /\.(xlsx|xls|csv|json)${'$'}/i.test(name) && href.indexOf('blob:') === 0) {
        var blob = blobs[href];
        if (blob) { send(blob, name); return; }
        fetch(href).then(function (r) { return r.blob(); }).then(function (b) { send(b, name); })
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
     * 뒤로가기 — 페이지에 열린 모달·바텀시트가 있으면 닫고 `true`, 없으면 `false`.
     * 페이지는 열어 둔 객체를 `window.__SUB` 로 내보내고 그 안에 `isModalOpen()` · `closeModal()` 이 있다.
     */
    val BACK_JS: String = """
(function () {
  try {
    var app = window.__SUB;
    if (app && app.isModalOpen && app.isModalOpen()) { app.closeModal(); return true; }
  } catch (e) {}
  return false;
})()
""".trimIndent()

    /**
     * 하단 안전영역(CSS px)을 페이지의 `--safe-b` 에 넣는다.
     *
     * 페이지는 `--safe-b: env(safe-area-inset-bottom, 0px)` 를 쓰는데, WebView 의 `env()` 값은
     * 기기마다 0 이거나 내비게이션 바 높이로 제각각이다. 앱이 계산한 값 하나로 고정해
     * FAB·모달·토스트가 내비게이션 바에 가리지도, 두 번 띄지도 않게 한다.
     */
    fun safeAreaJs(cssPx: Int): String {
        val v = maxOf(0, cssPx)
        return """
(function () {
  try {
    var st = document.getElementById('__subSafeB');
    if (!st) {
      st = document.createElement('style');
      st.id = '__subSafeB';
      (document.head || document.documentElement).appendChild(st);
    }
    st.textContent = ':root{--safe-b:${v}px !important}';
    return true;
  } catch (e) { return false; }
})()
""".trimIndent()
    }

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
