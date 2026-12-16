package com.picklechat.app.push

import com.picklechat.app.core.AlertApi
import com.picklechat.app.core.HttpPost
import com.picklechat.app.core.HttpResponse
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FcmTokensTest {

    private val api = AlertApi("https://abc.supabase.co", "sb_publishable_x")

    private class FakePost(private val code: Int = 201) : HttpPost {
        val urls = mutableListOf<String>()
        val keys = mutableListOf<String>()
        val bodies = mutableListOf<String>()

        override fun post(url: String, apiKey: String, body: String): HttpResponse {
            urls += url
            keys += apiKey
            bodies += body
            return HttpResponse(code, null)
        }
    }

    @Test
    fun `토큰 표 upsert 주소를 만든다`() {
        assertEquals(
            "https://abc.supabase.co/rest/v1/pickle_chat_fcm_tokens?on_conflict=token",
            FcmTokens.upsertUrl("https://abc.supabase.co"),
        )
    }

    @Test
    fun `주소 끝 슬래시가 있어도 겹치지 않는다`() {
        assertEquals(
            "https://abc.supabase.co/rest/v1/pickle_chat_fcm_tokens?on_conflict=token",
            FcmTokens.upsertUrl("https://abc.supabase.co/"),
        )
        assertFalse(FcmTokens.upsertUrl("https://abc.supabase.co/").contains(".co//rest"))
    }

    @Test
    fun `본문에 토큰과 멤버와 플랫폼이 들어간다`() {
        val json = JSONObject(FcmTokens.upsertBody("tok-1", "sub_pickle"))
        assertEquals("tok-1", json.getString("token"))
        assertEquals("sub_pickle", json.getString("member_id"))
        assertEquals("android", json.getString("platform"))
    }

    @Test
    fun `멤버를 모르면 member_id 는 null 로 보낸다`() {
        val json = JSONObject(FcmTokens.upsertBody("tok-2", ""))
        assertTrue(json.isNull("member_id"))
        assertEquals("tok-2", json.getString("token"))
    }

    @Test
    fun `등록에 성공하면 true`() {
        val http = FakePost(201)
        val ok = FcmTokens.register(api, "tok-3", "bangul", http)
        assertTrue(ok)
        assertEquals(
            "https://abc.supabase.co/rest/v1/pickle_chat_fcm_tokens?on_conflict=token",
            http.urls[0],
        )
        assertEquals("sb_publishable_x", http.keys[0])
        assertEquals("bangul", JSONObject(http.bodies[0]).getString("member_id"))
    }

    @Test
    fun `서버가 거절하면 false`() {
        assertFalse(FcmTokens.register(api, "tok-4", "bangul", FakePost(401)))
        assertFalse(FcmTokens.register(api, "tok-5", "bangul", FakePost(0)))
    }

    @Test
    fun `토큰이나 접속 정보가 비면 요청하지 않는다`() {
        val http = FakePost()
        assertFalse(FcmTokens.register(api, "", "bangul", http))
        assertFalse(FcmTokens.register(AlertApi("", ""), "tok-6", "bangul", http))
        assertTrue(http.urls.isEmpty())
    }
}
