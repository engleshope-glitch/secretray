package com.memomanager.memo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

/** v1.0.9 `⚙ 설정 → 웹 버전` 이 여는 주소와 안내 문구. */
class WebVersionTest {

    @Test
    fun `url opens the web memo app on github pages over https`() {
        val uri = URI(WebVersion.URL)
        assertEquals("https", uri.scheme)
        assertEquals("engleshope-glitch.github.io", uri.host)
        assertEquals("/secretray/", uri.path)
    }

    @Test
    fun `url is copy friendly`() {
        assertTrue(WebVersion.URL.startsWith("https://"))
        assertTrue(WebVersion.URL.endsWith("/"))
        assertFalse(WebVersion.URL.any { it.isWhitespace() })
        assertEquals(WebVersion.URL, WebVersion.URL.trim())
    }

    @Test
    fun `toast messages are ready to show`() {
        assertEquals("웹 버전 주소를 복사했어요", WebVersion.COPIED_MESSAGE)
        assertTrue(WebVersion.NO_BROWSER_MESSAGE.contains("주소 복사"))
    }
}
