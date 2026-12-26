package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 이메일 로그인 — 주소·본문·응답 해석·오류 문구(네트워크 없이 검증). */
class WidgetAuthTest {

    @Test
    fun signInUrlIsPasswordGrant() {
        assertEquals(
            "https://ltksbnrgvqwjfqdrcmjf.supabase.co/auth/v1/token?grant_type=password",
            WidgetSyncLogic.signInUrl("https://ltksbnrgvqwjfqdrcmjf.supabase.co/"),
        )
        assertEquals(
            "https://x.supabase.co/auth/v1/token?grant_type=password",
            WidgetSyncLogic.signInUrl("https://x.supabase.co"),
        )
    }

    @Test
    fun passwordBodyTrimsEmailAndKeepsPassword() {
        val body = WidgetSyncLogic.passwordBody("  me@example.com ", "  pw 1 ")
        assertEquals("""{"email":"me@example.com","password":"  pw 1 "}""", body)
    }

    @Test
    fun passwordResponseBecomesSession() {
        val body = """
            {"access_token":"tok","token_type":"bearer","expires_in":3600,"expires_at":1798170000,
             "refresh_token":"ref","user":{"id":"uid-1","email":"me@example.com"}}
        """.trimIndent()
        val session = WidgetSyncLogic.sessionFromAuth(body, null)
        assertNotNull(session)
        assertEquals("tok", session!!.accessToken)
        assertEquals("ref", session.refreshToken)
        assertEquals("uid-1", session.userId)
        assertEquals("me@example.com", session.email)
        assertEquals(1798170000_000L, session.expiresAt)
    }

    @Test
    fun failedSignInHasNoSession() {
        assertNull(WidgetSyncLogic.sessionFromAuth("""{"error":"invalid_grant"}""", null))
        assertNull(WidgetSyncLogic.sessionFromAuth("not json", null))
    }

    @Test
    fun authErrorMatchesWebAppWording() {
        assertEquals(
            "이메일 또는 비밀번호가 맞지 않아요",
            WidgetSyncLogic.authError(400, """{"error":"invalid_grant","error_description":"Invalid login credentials"}"""),
        )
        assertEquals(
            "아직 이메일 인증이 안 됐어요. 메일함의 인증 링크를 먼저 눌러 주세요",
            WidgetSyncLogic.authError(400, """{"msg":"Email not confirmed"}"""),
        )
        assertTrue(WidgetSyncLogic.authError(429, "").contains("너무 잦아요"))
        assertTrue(WidgetSyncLogic.authError(500, """{"message":"boom"}""").contains("500"))
        assertEquals("인터넷 연결을 확인해 주세요", WidgetSyncLogic.authError(0, ""))
    }
}
