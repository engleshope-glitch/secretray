package com.couplediary.ourtwo

import com.couplediary.ourtwo.core.Saving
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavingTest {

    @Test
    fun `파일 이름에서 쓸 수 없는 글자를 지운다`() {
        assertEquals("겨울바다.jpg", Saving.sanitizeName("겨울바다.jpg", "photo"))
        assertEquals("a_b_c.jpg", Saving.sanitizeName("a/b:c.jpg", "photo"))
        assertEquals("photo", Saving.sanitizeName("   ", "photo"))
        assertEquals("photo", Saving.sanitizeName(null, "photo"))
        assertEquals("photo", Saving.sanitizeName("...", "photo"))
        assertTrue(Saving.sanitizeName("가".repeat(300), "photo").length <= 120)
    }

    @Test
    fun `확장자로 형식을 알아낸다`() {
        assertEquals("image/jpeg", Saving.mimeByName("a.JPG"))
        assertEquals("image/png", Saving.mimeByName("b.png"))
        assertEquals("application/json", Saving.mimeByName("우리둘-백업-2026-12-06.json"))
        assertEquals("text/csv", Saving.mimeByName("우리둘-사진목록-2026-12-17.CSV"))
        assertEquals("text/markdown", Saving.mimeByName("기록.md"))
        assertEquals("application/octet-stream", Saving.mimeByName("noext"))
        assertEquals("application/octet-stream", Saving.mimeByName(null))
    }

    @Test
    fun `사진은 Pictures 그 밖은 Download 로 보낸다`() {
        assertEquals(
            "Pictures/우리 둘",
            Saving.relativePath("image/jpeg", "Pictures", "Download"),
        )
        assertEquals(
            "Download/우리 둘",
            Saving.relativePath("application/json", "Pictures", "Download"),
        )
        assertEquals("Pictures/우리 둘", Saving.relativePath("video/mp4", "Pictures", "Download"))
        assertTrue(Saving.isImage("image/webp"))
        assertTrue(!Saving.isImage("application/json"))
    }

    @Test
    fun `data URL 을 바이트로 푼다`() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val encoded = java.util.Base64.getEncoder().encodeToString(bytes)
        val decoded = Saving.decodeDataUrl("data:image/png;base64," + encoded)
        assertTrue(decoded != null)
        assertEquals("image/png", decoded!!.first)
        assertEquals(4, decoded.second.size)
        assertEquals(3, decoded.second[2].toInt())
    }

    @Test
    fun `data URL 이 아니면 null`() {
        assertNull(Saving.decodeDataUrl(null))
        assertNull(Saving.decodeDataUrl(""))
        assertNull(Saving.decodeDataUrl("https://example.com/a.png"))
        assertNull(Saving.decodeDataUrl("data:image/png;base64,@@@"))
    }
}
