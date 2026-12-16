package com.carlog.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 앱이 페이지에 넣는 스크립트의 뼈대 확인 — 다리 이름, 가로채는 대상, 페이지 함수 이름이
 * 서로 어긋나지 않는지(페이지를 고치지 않고 붙이는 부분이라 이름이 곧 계약이다).
 */
class WebBridgeScriptTest {

    @Test
    fun bridgeNameIsStable() {
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("window.${WebBridgeScript.BRIDGE_NAME}"))
        assertTrue(WebBridgeScript.ALERTS_HOOK.contains("window.${WebBridgeScript.BRIDGE_NAME}"))
        assertTrue(WebBridgeScript.SETTINGS_HOOK.contains("window.${WebBridgeScript.BRIDGE_NAME}"))
    }

    @Test
    fun exportHookGrabsJsonAndCsvBlobsOnly() {
        val js = WebBridgeScript.EXPORT_HOOK
        assertTrue(js.contains("bridge.saveFile"))
        assertTrue(js.contains("/\\.(json|csv)\$/i"))
        assertTrue(js.contains("URL.createObjectURL"))
        assertTrue(js.contains("arrayBuffer"))
    }

    @Test
    fun alertsHookUsesPageCoreAndRenderHook() {
        val js = WebBridgeScript.ALERTS_HOOK
        assertTrue(js.contains("window.__carlog"))
        assertTrue(js.contains("window.__carCore"))
        assertTrue(js.contains("core.maintStatus"))
        assertTrue(js.contains("bridge.updateAlerts"))
        assertTrue(js.contains("window.renderAll"))
        assertTrue(js.contains("'ts\\t'"))
    }

    @Test
    fun settingsHookWrapsOpenSettings() {
        val js = WebBridgeScript.SETTINGS_HOOK
        assertTrue(js.contains("window.openSettings"))
        assertTrue(js.contains("bridge.openAlertSettings"))
        assertTrue(js.contains("bridge.alertSummary"))
        assertTrue(js.contains("__carLogAlertSec"))
    }

    @Test
    fun backScriptClosesOpenSheet() {
        assertTrue(WebBridgeScript.BACK_JS.contains("backdrop"))
        assertTrue(WebBridgeScript.BACK_JS.contains("closeSheet"))
    }

    @Test
    fun openMaintScriptSwitchesView() {
        assertTrue(WebBridgeScript.OPEN_MAINT_JS.contains("'maint'"))
        assertTrue(WebBridgeScript.OPEN_MAINT_JS.contains("renderAll"))
    }

    @Test
    fun safeAreaUsesPageVariable() {
        assertTrue(WebBridgeScript.safeAreaJs(24).contains("--safe:24px"))
        assertTrue(WebBridgeScript.safeAreaJs(-5).contains("--safe:0px"))
    }

    @Test
    fun alertRowTextIsEscaped() {
        val js = WebBridgeScript.alertRowJs("켜짐 · 매일 09:00 · it's \"ok\"")
        assertTrue(js.contains("it\\'s"))
        assertTrue(js.contains("__carLogAlertState"))
    }

    @Test
    fun escapeStripsQuotesAndNewlines() {
        assertFalse(WebBridgeScript.escape("a'b\nc").contains("\n"))
        assertTrue(WebBridgeScript.escape("a'b").contains("\\'"))
    }
}
