package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.data.GcalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.6 — 내장 기본 구글 OAuth 클라이언트 ID.
 *
 * 지인분들이 설정에서 클라이언트 ID 를 입력·저장하지 않고 `구글 캘린더 연결` 버튼만 눌러 연동되도록,
 * 저장값이 비어 있으면 기본값을 쓰고 사용자가 직접 넣은 값은 그대로 존중한다.
 */
class GcalClientIdTest {

    private val custom = "777123456789-abcdefghijklmnop.apps.googleusercontent.com"

    @Test
    fun `기본 클라이언트 ID 는 구글 형식이고 요청받은 값 그대로다`() {
        assertEquals(
            "1035873579295-r59plmgjokvp48kdruqh8a7lnkckb58h.apps.googleusercontent.com",
            GcalClientId.DEFAULT,
        )
        assertTrue(GcalClientId.isValid(GcalClientId.DEFAULT))
        assertTrue(GcalClientId.DEFAULT.endsWith(".apps.googleusercontent.com"))
    }

    @Test
    fun `저장값이 비어 있으면 기본 클라이언트 ID 를 쓴다`() {
        assertEquals(GcalClientId.DEFAULT, GcalClientId.effective(null))
        assertEquals(GcalClientId.DEFAULT, GcalClientId.effective(""))
        assertEquals(GcalClientId.DEFAULT, GcalClientId.effective("   "))
        // 설정을 저장한 적 없는 초기 상태(빈 값)도 바로 연결할 수 있다.
        assertEquals(GcalClientId.DEFAULT, GcalClientId.effective(GcalSettings().clientId))
    }

    @Test
    fun `직접 넣은 클라이언트 ID 는 그대로 쓴다`() {
        assertEquals(custom, GcalClientId.effective(custom))
        assertEquals(custom, GcalClientId.effective("  $custom  "))
        assertTrue(GcalClientId.isCustom(custom))
        assertFalse(GcalClientId.isCustom(""))
        assertFalse(GcalClientId.isCustom(null))
        // 기본값을 그대로 저장해 둔 경우는 “직접 지정” 이 아니다.
        assertFalse(GcalClientId.isCustom(GcalClientId.DEFAULT))
    }

    @Test
    fun `모양이 틀린 값은 기본값으로 돌아가 연결이 막히지 않는다`() {
        for (broken in listOf("abc", "123456789-abc", "123456789-abc.apps.example.com", " ", "가나다라")) {
            assertEquals("'$broken'", GcalClientId.DEFAULT, GcalClientId.effective(broken))
            assertFalse("'$broken'", GcalClientId.isValid(broken))
        }
    }

    @Test
    fun `연결에 쓰는 클라이언트 ID 는 항상 구글 형식이다`() {
        val samples = listOf(null, "", "  ", custom, GcalClientId.DEFAULT, "broken")
        for (stored in samples) {
            val used = GcalClientId.effective(stored)
            assertTrue("'$stored' → $used", GcalClientId.isValid(used))
        }
    }
}
