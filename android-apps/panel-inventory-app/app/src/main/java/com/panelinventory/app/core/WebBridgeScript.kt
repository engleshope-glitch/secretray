package com.panelinventory.app.core

/**
 * 앱이 페이지에 넣는 작은 JS 조각들.
 *
 * 페이지(`assets/www/index.html`)는 웹 버전과 **한 글자도 다르지 않게** 그대로 내장한다.
 * 그래서 안드로이드에만 필요한 동작은 페이지를 고치는 대신 여기 스크립트를 주입해 붙인다.
 */
object WebBridgeScript {

    /** JS 다리 이름 — 페이지 코드에는 없고, 이 스크립트만 쓴다. */
    const val BRIDGE_NAME = "PanelInventoryAndroid"

    /** 저장이 끝났을 때 앱이 페이지에 알려 주는 이벤트 이름. */
    const val SAVED_EVENT = "panel-native-saved"

    /**
     * 페이지의 엑셀 내보내기(`a[download]` + `Blob`)를 앱 다리로 넘긴다.
     *
     * 페이지는 `URL.createObjectURL(blob)` 로 만든 주소를 단 `<a download="....xlsx">` 를
     * 프로그램으로 누른다. WebView 는 이 내려받기를 처리하지 못하므로, 그 누름만 가로채
     * blob 을 읽어 base64 로 [BRIDGE_NAME].saveXlsx(name, base64) 로 넘긴다.
     * 엑셀·CSV·JSON 백업(.json)이 아닌 내려받기는 원래 동작을 그대로 둔다.
     */
    val EXPORT_HOOK: String = """
(function () {
  if (window.__panelNativeExportHook) return true;
  window.__panelNativeExportHook = true;
  var bridge = window.$BRIDGE_NAME;
  if (!bridge || !bridge.saveXlsx) return false;
  var proto = window.HTMLAnchorElement && window.HTMLAnchorElement.prototype;
  if (!proto || !proto.click) return false;
  var origClick = proto.click;
  proto.click = function () {
    try {
      var name = this.download, href = this.href;
      if (name && /\.(xlsx|xls|csv|json)${'$'}/i.test(name) && href && href.indexOf('blob:') === 0) {
        fetch(href).then(function (r) { return r.arrayBuffer(); }).then(function (buf) {
          var bytes = new Uint8Array(buf), bin = '', i = 0, chunk = 0x8000;
          for (; i < bytes.length; i += chunk) {
            bin += String.fromCharCode.apply(null, bytes.subarray(i, Math.min(i + chunk, bytes.length)));
          }
          bridge.saveXlsx(name, btoa(bin));
        }).catch(function (e) {
          try { bridge.toast('파일을 앱으로 넘기지 못했어요: ' + e); } catch (_) {}
        });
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
     * 페이지는 열어 둔 객체를 `window.__PANEL` 로 내보내고 그 안에 `isModalOpen()` · `closeModal()` 이 있다.
     */
    val BACK_JS: String = """
(function () {
  try {
    var app = window.__PANEL;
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
    var st = document.getElementById('__panelSafeB');
    if (!st) {
      st = document.createElement('style');
      st.id = '__panelSafeB';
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
