package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagePollerTest {

    private val api = AlertApi("https://abc.supabase.co", "sb_publishable_x")

    private class FakeHttp(
        private val responses: MutableList<HttpResponse?> = mutableListOf(),
    ) : HttpGet {
        val urls = mutableListOf<String>()
        val keys = mutableListOf<String>()

        fun then(response: HttpResponse?): FakeHttp {
            responses += response
            return this
        }

        override fun get(url: String, apiKey: String): HttpResponse {
            urls += url
            keys += apiKey
            return responses.removeFirstOrNull() ?: HttpResponse(0, null)
        }
    }

    @Test
    fun `접속 정보가 없으면 점검하지 않는다`() {
        val http = FakeHttp()
        val result = MessagePoller(http).poll(null, 10L)
        assertEquals(PollStatus.DISABLED, result.status)
        assertEquals(10L, result.cursor)
        assertTrue(http.urls.isEmpty())
    }

    @Test
    fun `첫 점검은 알리지 않고 시작점만 잡는다`() {
        val http = FakeHttp().then(HttpResponse(200, """[{"id":18}]"""))
        val result = MessagePoller(http).poll(api, 0L)
        assertEquals(PollStatus.BASELINE, result.status)
        assertEquals(18L, result.cursor)
        assertFalse(result.shouldNotify)
        assertEquals("https://abc.supabase.co/rest/v1/pickle_chat_messages?select=id&order=id.desc&limit=1", http.urls[0])
        assertEquals("sb_publishable_x", http.keys[0])
    }

    @Test
    fun `빈 테이블의 첫 점검은 번호 0`() {
        val http = FakeHttp().then(HttpResponse(200, "[]"))
        val result = MessagePoller(http).poll(api, 0L)
        assertEquals(PollStatus.BASELINE, result.status)
        assertEquals(0L, result.cursor)
    }

    @Test
    fun `새 글이 있으면 알린다`() {
        val http = FakeHttp().then(
            HttpResponse(200, """[{"id":19,"sender_name":"김진현","content":"확인 부탁해"}]"""),
        )
        val result = MessagePoller(http).poll(api, 18L)
        assertEquals(PollStatus.NEW, result.status)
        assertEquals(19L, result.cursor)
        assertTrue(result.shouldNotify)
        assertEquals(1, result.messages.size)
        assertTrue(http.urls[0].contains("id=gt.18"))
        assertTrue(http.urls[0].contains("select=id,sender_name,content"))
        assertTrue(http.urls[0].contains("order=id.asc"))
    }

    @Test
    fun `새 글이 없으면 조용히 넘어간다`() {
        val http = FakeHttp().then(HttpResponse(200, "[]"))
        val result = MessagePoller(http).poll(api, 18L)
        assertEquals(PollStatus.NO_NEW, result.status)
        assertEquals(18L, result.cursor)
        assertFalse(result.shouldNotify)
    }

    @Test
    fun `서버 오류면 번호를 그대로 두고 다음 주기에 다시 본다`() {
        val http = FakeHttp().then(HttpResponse(500, null))
        val result = MessagePoller(http).poll(api, 18L)
        assertEquals(PollStatus.FAILED, result.status)
        assertEquals(18L, result.cursor)
        assertFalse(result.shouldNotify)
    }

    @Test
    fun `네트워크가 끊겨도 번호를 잃지 않는다`() {
        val http = FakeHttp().then(HttpResponse(0, null))
        val result = MessagePoller(http).poll(api, 42L)
        assertEquals(PollStatus.FAILED, result.status)
        assertEquals(42L, result.cursor)
    }

    @Test
    fun `깨진 응답은 새 글로 보지 않는다`() {
        val http = FakeHttp().then(HttpResponse(200, "<html>"))
        val result = MessagePoller(http).poll(api, 5L)
        assertEquals(PollStatus.NO_NEW, result.status)
        assertEquals(5L, result.cursor)
    }

    @Test
    fun `여러 글이 오면 마지막 번호로 건너뛴다`() {
        val http = FakeHttp().then(
            HttpResponse(
                200,
                """[{"id":20,"sender_name":"방울","content":"가"},{"id":24,"sender_name":"서브피클","content":"나"}]""",
            ),
        )
        val result = MessagePoller(http).poll(api, 19L)
        assertEquals(PollStatus.NEW, result.status)
        assertEquals(24L, result.cursor)
        assertEquals(2, result.messages.size)
        assertEquals("서브피클: 나 · 외 1개", MessageAlert.body(result.messages))
    }

    @Test
    fun `주소 끝 슬래시가 있어도 주소가 겹치지 않는다`() {
        val http = FakeHttp().then(HttpResponse(200, "[]"))
        MessagePoller(http).poll(AlertApi("https://abc.supabase.co/", "k"), 3L)
        assertFalse(http.urls[0].contains(".co//rest"))
        assertTrue(http.urls[0].startsWith("https://abc.supabase.co/rest/v1/"))
    }
}
