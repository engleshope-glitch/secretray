package com.submaterialinventory.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 페이지에 주입하는 스크립트 — 페이지를 고치지 않고 안드로이드 기능을 붙이는 부분.
 * 브리지 이름·가로채는 확장자·조각 전송·이스케이프가 조용히 깨지지 않게 지킨다.
 */
class WebBridgeScriptTest {

    @Test
    fun `다리 이름이 페이지 스크립트와 같다`() {
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("window.SubMaterialInventoryAndroid"))
        assertTrue(WebBridgeScript.BRIDGE_NAME == "SubMaterialInventoryAndroid")
    }

    @Test
    fun `파일을 조각내어 앱 다리로 넘긴다`() {
        val hook = WebBridgeScript.EXPORT_HOOK
        // 한 번에 거대한 문자열을 넘기던 saveXlsx 대신 beginSave → appendSave → endSave 를 쓴다.
        assertTrue(hook.contains("bridge.beginSave"))
        assertTrue(hook.contains("bridge.appendSave"))
        assertTrue(hook.contains("bridge.endSave"))
        assertTrue(hook.contains("bridge.cancelSave"))
        assertFalse(hook.contains("saveXlsx"))
        assertTrue(hook.contains("chunk = 48 * 1024"))
        // 조각마다 따로 base64 로 만든다(전체를 한 문자열로 만들지 않는다).
        assertTrue(hook.contains("toBase64(bytes, i, Math.min(i + chunk, bytes.length))"))
    }

    @Test
    fun `String_fromCharCode_apply 인자 수를 8KB 로 제한한다`() {
        val hook = WebBridgeScript.EXPORT_HOOK
        // 32KB(0x8000)를 한 번에 펼치면 엔진·기기에 따라 인자 수 제한에 걸릴 수 있다.
        assertTrue(hook.contains("step = 0x2000"))
        assertFalse(hook.contains("0x8000"))
    }

    @Test
    fun `조각이 실패하면 cancelSave 로 정리하고 더 보내지 않는다`() {
        val hook = WebBridgeScript.EXPORT_HOOK
        assertTrue(hook.contains("bridge.appendSave(token, part) === false"))
        assertTrue(hook.contains("bridge.cancelSave(token)"))
        // appendSave 가 false 를 돌려주면 return 으로 빠져나와 endSave 를 부르지 않는다.
        val failAt = hook.indexOf("=== false")
        val retAt = hook.indexOf("return;", failAt)
        val endAt = hook.indexOf("bridge.endSave(token);", failAt)
        assertTrue(failAt > 0 && retAt in (failAt + 1) until endAt)
    }

    @Test
    fun `Blob 주소를 기억해 두었다가 누를 때 바로 쓴다`() {
        val hook = WebBridgeScript.EXPORT_HOOK
        // 페이지는 2초 뒤 revokeObjectURL 로 주소를 지운다 — 그 전에 Blob 을 잡아 둔다.
        assertTrue(hook.contains("URL.createObjectURL = function"))
        assertTrue(hook.contains("URL.revokeObjectURL = function"))
        assertTrue(hook.contains("blobs[url] = obj"))
        assertTrue(hook.contains("blobs[href]"))
        assertTrue(hook.contains("delete blobs[url]"))
    }

    @Test
    fun `엑셀·csv·json 내려받기만 가로챈다`() {
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("download"))
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("blob:"))
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("xlsx|xls|csv|json"))
        // 그 밖의 내려받기는 원래 동작을 그대로 둔다.
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("origClick.apply(this, arguments)"))
    }

    @Test
    fun `가로채면 원래 누름을 부르지 않는다`() {
        val hook = WebBridgeScript.EXPORT_HOOK
        val intercept = hook.indexOf("blobs[href]")
        val fallback = hook.indexOf("origClick.apply")
        assertTrue(intercept in 1 until fallback)
        // 가로챈 가지에서 return 한 뒤에야 fallback 이 나온다.
        assertTrue(hook.substring(intercept, fallback).contains("return;"))
    }

    @Test
    fun `다리가 없으면 훅을 설치하지 않는다`() {
        val hook = WebBridgeScript.EXPORT_HOOK
        val check = hook.indexOf("if (!bridge || !bridge.beginSave")
        val flag = hook.indexOf("window.__subNativeExportHook = true")
        assertTrue(check in 1 until flag)
    }

    @Test
    fun `뒤로가기는 페이지의 모달 닫기를 먼저 부른다`() {
        assertTrue(WebBridgeScript.BACK_JS.contains("__SUB"))
        assertTrue(WebBridgeScript.BACK_JS.contains("isModalOpen"))
        assertTrue(WebBridgeScript.BACK_JS.contains("app.closeModal()"))
        assertTrue(WebBridgeScript.BACK_JS.contains("return true"))
        assertTrue(WebBridgeScript.BACK_JS.contains("return false"))
    }

    @Test
    fun `하단 안전영역은 페이지 변수 하나만 덮어쓴다`() {
        val js = WebBridgeScript.safeAreaJs(48)
        assertTrue(js.contains("--safe-b:48px !important"))
        assertTrue(js.contains("__subSafeB"))
        assertTrue(WebBridgeScript.safeAreaJs(0).contains("--safe-b:0px !important"))
    }

    @Test
    fun `저장 알림에는 이름과 위치가 들어간다`() {
        val js = WebBridgeScript.savedEventJs("부자재재고_20261219.xlsx", "다운로드/부자재재고_20261219.xlsx")
        assertTrue(js.contains("sub-material-native-saved"))
        assertTrue(js.contains("부자재재고_20261219.xlsx"))
        assertTrue(js.contains("다운로드/부자재재고_20261219.xlsx"))
    }

    @Test
    fun `따옴표가 있어도 스크립트가 깨지지 않는다`() {
        val js = WebBridgeScript.savedEventJs("it's \"x\".xlsx", "다운로드/it's \"x\".xlsx")
        assertFalse(js.contains("it's"))
        assertTrue(js.contains("it\\'s"))
    }

    @Test
    fun `이스케이프는 역슬래시와 줄바꿈을 막는다`() {
        assertTrue(WebBridgeScript.escape("a\\b").contains("a\\\\b"))
        assertFalse(WebBridgeScript.escape("a\nb").contains("\n"))
    }
}
