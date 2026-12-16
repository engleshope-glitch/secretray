package com.couplediary.ourtwo

import com.couplediary.ourtwo.core.RestLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder

class RestLinkTest {

    @Test
    fun `승인 복귀 딥링크를 알아본다`() {
        assertTrue(RestLink.isOAuthReturn("couplediary://oauth/done"))
        assertTrue(RestLink.isOAuthReturn("couplediary://oauth"))
        assertFalse(RestLink.isOAuthReturn("couplediary://join#join=abc"))
        assertFalse(RestLink.isOAuthReturn(null))
    }

    @Test
    fun `옛 초대 딥링크는 승인 복귀가 아니다`() {
        val link = "couplediary://join#join=" + URLEncoder.encode("eyJ1IjoiaHR0cHM6Ly94In0", "UTF-8")
        assertTrue(RestLink.isOldJoinLink(link))
        assertFalse(RestLink.isOAuthReturn(link))
        assertTrue(RestLink.isOldJoinLink("couplediary://join"))
        assertFalse(RestLink.isOldJoinLink("couplediary://oauth/done"))
        assertFalse(RestLink.isOldJoinLink(null))
    }

    @Test
    fun `앱이 처리하는 딥링크는 승인 복귀 하나뿐이다`() {
        for (u in listOf("couplediary://oauth/done", "couplediary://oauth")) {
            assertTrue(u, RestLink.isOAuthReturn(u))
        }
        for (u in listOf(
            "couplediary://join#join=abc",
            "https://engleshope-glitch.github.io/couple-diary/#join=eyJjIjoiSzdNMlFQIn0",
            "https://appassets.androidplatform.net/index.html",
            null,
        )) {
            assertFalse(u.toString(), RestLink.isOAuthReturn(u))
        }
    }

    @Test
    fun `드라이브 썸네일 주소에서 파일 ID 를 꺼낸다`() {
        val url = "https://drive.google.com/thumbnail?id=FILE_A1&sz=w400"
        assertEquals("FILE_A1", RestLink.thumbFileId(url))
        assertTrue(RestLink.isThumbUrl(url))
        assertNull(RestLink.thumbFileId("https://drive.google.com/drive/folders/abc"))
        assertNull(RestLink.thumbFileId(null))
    }

    @Test
    fun `드라이브 원본 주소에서 파일 ID 를 꺼낸다`() {
        assertEquals(
            "FILE_B2",
            RestLink.mediaFileId("https://www.googleapis.com/drive/v3/files/FILE_B2?alt=media&supportsAllDrives=true"),
        )
        assertNull(RestLink.mediaFileId("https://www.googleapis.com/drive/v3/files"))
    }

    @Test
    fun `웹 버전 주소는 배포 주소`() {
        assertEquals("https://engleshope-glitch.github.io/couple-diary/", RestLink.WEB_URL)
    }
}
