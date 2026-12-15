package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadNameTest {

    @Test
    fun `보통 이름은 그대로`() {
        assertEquals("pickle-chat-schema.sql", DownloadName.sanitize("pickle-chat-schema.sql"))
        assertEquals("schema.sql", DownloadName.sanitize("  schema.sql  "))
    }

    @Test
    fun `경로 구분자와 위험한 문자는 밑줄로`() {
        assertEquals("a_b_c.txt", DownloadName.sanitize("a/b\\c.txt"))
        assertEquals("a_b.txt", DownloadName.sanitize("a:b.txt"))
        assertEquals("a_b.txt", DownloadName.sanitize("a|b.txt"))
    }

    @Test
    fun `점으로 시작하는 이름은 감춘 파일이 되지 않게`() {
        assertEquals("bashrc", DownloadName.sanitize(".bashrc"))
    }

    @Test
    fun `빈 값과 점 두 개는 쓸 수 없다`() {
        assertEquals("", DownloadName.sanitize(null))
        assertEquals("", DownloadName.sanitize("   "))
        assertEquals("", DownloadName.sanitize(".."))
    }

    @Test
    fun `후보 중 쓸 수 있는 첫 이름을 고른다`() {
        assertEquals("schema.sql", DownloadName.resolve(listOf(null, "", "schema.sql"), "download"))
        assertEquals("download", DownloadName.resolve(listOf(null, ""), "download"))
    }

    @Test
    fun `너무 긴 이름은 확장자를 남기고 줄인다`() {
        val long = "가".repeat(200) + ".sql"
        val name = DownloadName.sanitize(long)
        assertEquals(120, name.length)
        assertEquals(true, name.endsWith(".sql"))
    }
}
