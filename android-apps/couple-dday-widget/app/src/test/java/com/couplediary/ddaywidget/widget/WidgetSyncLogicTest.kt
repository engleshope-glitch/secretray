package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 `↻` 의 네트워크 부분 중 화면 없이 검증할 수 있는 것 —
 * 주소·갱신 요청·세션 해석·"서버 값이 더 새로울 때만 덮어쓴다".
 */
class WidgetSyncLogicTest {

    @Test
    fun `읽기 주소는 웹앱과 같은 표와 조건을 쓴다`() {
        val url = WidgetSyncLogic.pullUrl(WidgetSync.SUPABASE_URL, WidgetSync.TABLE, "u-123")
        assertEquals(
            "https://ltksbnrgvqwjfqdrcmjf.supabase.co/rest/v1/couple_state" +
                "?user_id=eq.u-123&select=user_id,data,updated_at",
            url,
        )
        // 앞뒤 슬래시가 겹쳐도 한 번만.
        assertEquals(
            "https://x.supabase.co/rest/v1/couple_state?user_id=eq.u&select=user_id,data,updated_at",
            WidgetSyncLogic.pullUrl("https://x.supabase.co/", "couple_state", "u"),
        )
    }

    @Test
    fun `사용자 id 는 URL 인코딩한다`() {
        val url = WidgetSyncLogic.pullUrl("https://x", "couple_state", "a b&c")
        assertTrue(url.contains("user_id=eq.a+b%26c"))
    }

    @Test
    fun `갱신 요청 본문은 refresh_token 하나다`() {
        assertEquals("""{"refresh_token":"r-1"}""", WidgetSyncLogic.refreshBody("r-1"))
    }

    @Test
    fun `서버 값이 더 새로울 때만 덮어쓴다`() {
        assertTrue(
            WidgetSyncLogic.shouldApply("2026-12-06T10:20:00.000Z", "2026-12-06T10:00:00.000Z"),
        )
        assertFalse(
            WidgetSyncLogic.shouldApply("2026-12-06T10:00:00.000Z", "2026-12-06T10:20:00.000Z"),
        )
        assertFalse(
            WidgetSyncLogic.shouldApply("2026-12-06T10:00:00.000Z", "2026-12-06T10:00:00.000Z"),
        )
        // 이 기기에 사본이 없으면 서버 값을 받는다.
        assertTrue(WidgetSyncLogic.shouldApply("2026-12-06T10:00:00.000Z", ""))
        // 서버가 시각을 안 주면 덮어쓰지 않는다.
        assertFalse(WidgetSyncLogic.shouldApply("", "2026-12-06T10:00:00.000Z"))
    }

    @Test
    fun `토큰 갱신 응답을 세션으로 읽는다`() {
        val previous = SyncSession("old", "r-old", "u-1", 0L, "old@example.com")
        val next = WidgetSyncLogic.sessionFromAuth(
            """
            {"access_token":"new-token","refresh_token":"r-new","expires_in":3600,
             "user":{"id":"u-1","email":"me@example.com"}}
            """.trimIndent(),
            previous,
        )
        assertNotNull(next)
        assertEquals("new-token", next!!.accessToken)
        assertEquals("r-new", next.refreshToken)
        assertEquals("u-1", next.userId)
        assertEquals("me@example.com", next.email)
        assertTrue(next.expiresAt > System.currentTimeMillis())
    }

    @Test
    fun `응답에 refresh_token 이 없으면 이전 값을 지킨다`() {
        val previous = SyncSession("old", "r-old", "u-1", 0L, "old@example.com")
        val next = WidgetSyncLogic.sessionFromAuth("""{"access_token":"new"}""", previous)!!
        assertEquals("r-old", next.refreshToken)
        assertEquals("u-1", next.userId)
        assertEquals("old@example.com", next.email)
    }

    @Test
    fun `토큰이 없으면 세션을 만들지 않는다`() {
        assertNull(WidgetSyncLogic.sessionFromAuth("""{"refresh_token":"r"}""", null))
        assertNull(WidgetSyncLogic.sessionFromAuth("", null))
    }

    @Test
    fun `세션 유효성은 1분 여유를 둔다`() {
        val now = System.currentTimeMillis()
        assertFalse(SyncSession("t", "r", "u", now + 30_000, "").isValid(now))
        assertTrue(SyncSession("t", "r", "u", now + 120_000, "").isValid(now))
        assertFalse(SyncSession("", "r", "u", now + 120_000, "").isValid(now))
        assertFalse(SyncSession("t", "r", "", now + 120_000, "").isValid(now))
    }

    @Test
    fun `위젯은 웹앱과 같은 Supabase 주소를 쓴다`() {
        assertEquals("https://ltksbnrgvqwjfqdrcmjf.supabase.co", WidgetSync.SUPABASE_URL)
        assertEquals("couple_state", WidgetSync.TABLE)
        assertTrue(WidgetSync.API_KEY.startsWith("sb_publishable_"))
    }
}
