package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebBridgeScriptTest {

    @Test
    fun `다리 이름은 PickleChatAndroid`() {
        assertEquals("PickleChatAndroid", WebBridgeScript.BRIDGE_NAME)
    }

    @Test
    fun `문서 시작 스크립트는 fetch 를 감싸 supabase 주소만 받는다`() {
        val js = WebBridgeScript.DOC_START_JS
        assertTrue(js.contains("window.fetch"))
        assertTrue(js.contains("/rest/v1/"))
        assertTrue(js.contains(".supabase.co"))
        assertTrue(js.contains("apikey"))
        assertTrue(js.contains("PickleChatAndroid.onApi"))
        assertTrue(js.contains("__pcAppHook"))
    }

    @Test
    fun `내려받기 가로채기는 a download 만 건드린다`() {
        val js = WebBridgeScript.DOWNLOAD_HOOK
        assertTrue(js.contains("hasAttribute('download')"))
        assertTrue(js.contains("getAttribute('download')"))
        assertTrue(js.contains("PickleChatAndroid.saveFile"))
        assertTrue(js.contains("FileReader"))
        assertTrue(js.contains("preventDefault"))
    }

    @Test
    fun `대화 목록 맨 위 여부를 앱에 넘긴다`() {
        val js = WebBridgeScript.FEED_HOOK
        assertTrue(js.contains("getElementById('feed')"))
        assertTrue(js.contains("scrollTop"))
        assertTrue(js.contains("PickleChatAndroid.feedAtTop"))
        assertTrue(js.contains("__pcFeedHooked"))
    }

    @Test
    fun `알림 버튼은 연결 정보 시트에 하나만 붙는다`() {
        val js = WebBridgeScript.SETTINGS_HOOK
        assertTrue(js.contains("#m-info .info-act"))
        assertTrue(js.contains("pc-alert-btn"))
        assertTrue(js.contains("PickleChatAndroid.openAlertSettings"))
        assertTrue(js.contains("getElementById('pc-alert-btn')) return true"))
    }

    @Test
    fun `스냅숏은 페이지 상태에서 마지막 번호와 접속 정보를 읽는다`() {
        val js = WebBridgeScript.SNAPSHOT_JS
        assertTrue(js.contains("__pickleChat"))
        assertTrue(js.contains("st.msgs"))
        assertTrue(js.contains("st.cursor"))
        assertTrue(js.contains("__pcApi"))
        assertTrue(js.contains("PickleChatAndroid.updateSnapshot"))
    }

    @Test
    fun `뒤로가기는 열린 시트를 먼저 닫는다`() {
        val js = WebBridgeScript.BACK_JS
        assertTrue(js.contains(".modal:not([hidden])"))
        assertTrue(js.contains("[data-close]"))
        assertTrue(js.contains("close.click()"))
        assertTrue(js.contains("return false"))
    }

    @Test
    fun `화면 생존 핑은 피클채팅·피드가 있으면 ok 를 돌려준다`() {
        val js = WebBridgeScript.PING_JS
        assertTrue(js.contains("__pickleChat"))
        assertTrue(js.contains("feed-inner"))
        assertTrue(js.contains("visibilityState"))
        assertTrue(js.contains("return 'ok'"))
        assertTrue(js.contains("return 'stale'"))
    }

    @Test
    fun `안전영역은 --safe-b 로 넣고 위쪽 --safe-t 는 0으로 고정한다`() {
        val js = WebBridgeScript.safeAreaJs(48)
        assertTrue(js.contains("--safe-b"))
        assertTrue(js.contains("'48'"))
        assertTrue(js.contains("'px'"))
        assertTrue(js.contains("--safe-t"))
        assertTrue(js.contains("'0px'"))
        assertTrue(WebBridgeScript.safeAreaJs(0).contains("'0'"))
    }

    @Test
    fun `알림 버튼 글자는 스크립트에 안전하게 들어간다`() {
        val js = WebBridgeScript.alertRowJs("🔔 새 메시지 알림 · 켜짐")
        assertTrue(js.contains("pc-alert-btn"))
        assertTrue(js.contains("🔔 새 메시지 알림 · 켜짐"))
        // 따옴표·줄바꿈·꺾쇠는 이스케이프해 스크립트가 깨지지 않는다.
        assertEquals("\"a\\\\b\\\"c\\nd\\u003ce\\u003e\"", WebBridgeScript.jsString("a\\b\"c\nd<e>"))
        assertFalse(WebBridgeScript.jsString("x").contains("\n"))
    }
}
