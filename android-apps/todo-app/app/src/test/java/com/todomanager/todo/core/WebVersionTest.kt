package com.todomanager.todo.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 설정 화면의 웹 버전 바로가기 — 주소가 브라우저로 열 수 있는 모양인지, 안내 문구가 비어 있지 않은지만 본다.
 * 실제 브라우저 열기·클립보드 복사는 기기에서 일어나므로 여기서는 확인하지 않고
 * `docs/테스트-결과.md` 의 수동 확인 항목으로 남긴다.
 */
class WebVersionTest {

    @Test
    fun `웹 버전 주소는 브라우저로 열 수 있는 https 주소다`() {
        assertTrue(WebVersion.isOpenableAddress())
        assertTrue(WebVersion.URL.startsWith("https://"))
        assertTrue(WebVersion.URL.endsWith("/"))
    }

    @Test
    fun `http 주소도 열 수 있다`() {
        assertTrue(WebVersion.isOpenableAddress("http://example.com/todo"))
    }

    @Test
    fun `스킴이 없거나 비어 있으면 열 수 없다`() {
        assertFalse(WebVersion.isOpenableAddress(""))
        assertFalse(WebVersion.isOpenableAddress("   "))
        assertFalse(WebVersion.isOpenableAddress("engleshope-glitch.github.io/secretray/"))
        assertFalse(WebVersion.isOpenableAddress("ftp://example.com"))
        assertFalse(WebVersion.isOpenableAddress("https://"))
    }

    @Test
    fun `안내 문구는 비어 있지 않다`() {
        assertTrue(WebVersion.COPIED_MESSAGE.isNotBlank())
        assertTrue(WebVersion.NO_BROWSER_MESSAGE.isNotBlank())
    }
}
