package com.panelinventory.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 페이지에 주입하는 스크립트 — 페이지를 고치지 않고 안드로이드 기능을 붙이는 부분.
 * 브리지 이름·가로채는 확장자·이스케이프가 조용히 깨지지 않게 지킨다.
 */
class WebBridgeScriptTest {

    @Test
    fun `다리 이름이 페이지 스크립트와 같다`() {
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("window.PanelInventoryAndroid"))
        assertTrue(WebBridgeScript.EXPORT_HOOK.contains("saveXlsx"))
        assertTrue(WebBridgeScript.BRIDGE_NAME == "PanelInventoryAndroid")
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
        val intercept = hook.indexOf("fetch(href)")
        val fallback = hook.indexOf("origClick.apply")
        assertTrue(intercept in 1 until fallback)
        // 가로챈 가지에서 return 한 뒤에야 fallback 이 나온다.
        assertTrue(hook.substring(intercept, fallback).contains("return;"))
    }

    @Test
    fun `뒤로가기는 페이지의 모달 닫기를 먼저 부른다`() {
        assertTrue(WebBridgeScript.BACK_JS.contains("__PANEL"))
        assertTrue(WebBridgeScript.BACK_JS.contains("isModalOpen"))
        assertTrue(WebBridgeScript.BACK_JS.contains("app.closeModal()"))
        assertTrue(WebBridgeScript.BACK_JS.contains("return true"))
        assertTrue(WebBridgeScript.BACK_JS.contains("return false"))
    }

    @Test
    fun `하단 안전영역은 페이지 변수 하나만 덮어쓴다`() {
        val js = WebBridgeScript.safeAreaJs(48)
        assertTrue(js.contains("--safe-b:48px !important"))
        assertTrue(js.contains("__panelSafeB"))
        assertTrue(WebBridgeScript.safeAreaJs(0).contains("--safe-b:0px !important"))
    }

    @Test
    fun `저장 알림에는 이름과 위치가 들어간다`() {
        val js = WebBridgeScript.savedEventJs("원판재고_20261208.xlsx", "다운로드/원판재고_20261208.xlsx")
        assertTrue(js.contains("panel-native-saved"))
        assertTrue(js.contains("원판재고_20261208.xlsx"))
        assertTrue(js.contains("다운로드/원판재고_20261208.xlsx"))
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
