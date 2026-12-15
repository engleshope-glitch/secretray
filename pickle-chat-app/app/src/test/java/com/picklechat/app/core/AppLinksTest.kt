package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLinksTest {

    @Test
    fun `앱 주소는 앱 안에서 연다`() {
        assertTrue(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/pickle-chat/"))
        assertTrue(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/pickle-chat"))
        assertTrue(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/pickle-chat/index.html"))
        assertTrue(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/pickle-chat/schema.sql?x=1"))
        assertTrue(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/pickle-chat/icons/icon.svg#top"))
    }

    @Test
    fun `시작 주소는 단톡방 경로다`() {
        assertEquals("https://engleshope-glitch.github.io/secretray/pickle-chat/", AppLinks.START_URL)
        assertTrue(AppLinks.staysInside(AppLinks.START_URL))
    }

    @Test
    fun `접두사만 같은 다른 폴더는 앱 밖이다`() {
        assertFalse(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/pickle-chat-old/"))
        assertFalse(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/pickle-chat2/"))
        assertFalse(AppLinks.staysInside("https://engleshope-glitch.github.io/secretray/other/"))
        assertFalse(AppLinks.staysInside("https://engleshope-glitch.github.io/"))
    }

    @Test
    fun `다른 호스트·http·앱 스킴은 앱 밖이다`() {
        assertFalse(AppLinks.staysInside("https://example.com/secretray/pickle-chat/"))
        assertFalse(AppLinks.staysInside("http://engleshope-glitch.github.io/secretray/pickle-chat/"))
        assertFalse(AppLinks.staysInside("mailto:someone@example.com"))
        assertFalse(AppLinks.staysInside("tel:01012345678"))
        assertFalse(AppLinks.staysInside("about:blank"))
        assertFalse(AppLinks.staysInside(""))
        assertFalse(AppLinks.staysInside(null))
    }

    @Test
    fun `같은 호스트인지 구분한다`() {
        assertTrue(AppLinks.isSameHost("https://engleshope-glitch.github.io/other/page"))
        assertFalse(AppLinks.isSameHost("https://github.com/engleshope-glitch/secretray"))
        assertFalse(AppLinks.isSameHost(null))
    }

    @Test
    fun `파일 이름은 경로의 마지막 조각`() {
        assertEquals("schema.sql", AppLinks.fileNameFrom("https://engleshope-glitch.github.io/secretray/pickle-chat/schema.sql"))
        assertEquals("icon.svg", AppLinks.fileNameFrom("https://engleshope-glitch.github.io/a/b/icon.svg?x=1"))
        assertNull(AppLinks.fileNameFrom("https://engleshope-glitch.github.io/secretray/pickle-chat/"))
        assertNull(AppLinks.fileNameFrom(null))
    }

    @Test
    fun `포트가 붙어도 호스트를 읽는다`() {
        assertTrue(AppLinks.staysInside("https://engleshope-glitch.github.io:443/secretray/pickle-chat/"))
        assertFalse(AppLinks.staysInside("https://engleshope-glitch.github.io:8443/secretray/pickle-chat/"))
    }

    @Test
    fun `대소문자와 앞뒤 공백을 견딘다`() {
        assertTrue(AppLinks.staysInside("  HTTPS://Engleshope-Glitch.GitHub.io/secretray/pickle-chat/  "))
    }
}
