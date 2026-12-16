package com.picklechat.app.widget

import com.picklechat.app.core.AlertApi
import com.picklechat.app.core.HttpGet
import com.picklechat.app.core.HttpResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯이 쓰는 사용량 읽기 — 상태 코드가 화면 문구로 어떻게 이어지는지 고정한다.
 * (표 없음 404 → "SQL 실행 대기 중", 권한 401·403, 인터넷 없음 code 0)
 */
class UsageFetcherTest {

    private val api = AlertApi("https://zzrgjdzybrjemkorrlmj.supabase.co", "sb_publishable_test")

    private class FakeHttpGet(private val response: HttpResponse, private val body: String? = null) : HttpGet {
        var lastUrl: String? = null
        var lastKey: String? = null
        override fun get(url: String, apiKey: String): HttpResponse {
            lastUrl = url
            lastKey = apiKey
            return response
        }
    }

    @Test
    fun `200 이면 네 줄을 읽어 OK`() {
        val json = """
            [{"member_id":"kim_pickle","member_name":"메인피클","usage_pct":65,"updated_by":"김진현","updated_at":"2026-12-16T09:20:00+00:00"},
             {"member_id":"bangul","member_name":"방울","usage_pct":88,"updated_by":"방울","updated_at":"2026-12-16T09:10:00+00:00"}]
        """.trimIndent()
        val http = FakeHttpGet(HttpResponse(200, json))
        val fetch = UsageFetcher(http).fetch(api, now = 1_000L)
        assertEquals(UsageStatus.OK, fetch.status)
        assertEquals(2, fetch.rows.size)
        assertEquals(1_000L, fetch.fetchedAt)
    }

    @Test
    fun `주소와 열 이름이 표와 맞다`() {
        val http = FakeHttpGet(HttpResponse(200, "[]"))
        UsageFetcher(http).fetch(api)
        assertEquals(
            "https://zzrgjdzybrjemkorrlmj.supabase.co/rest/v1/pickle_usage" +
                "?select=member_id,member_name,usage_pct,updated_by,updated_at",
            http.lastUrl,
        )
        assertEquals("sb_publishable_test", http.lastKey)
    }

    @Test
    fun `표가 아직 없으면 404 는 MISSING`() {
        val fetch = UsageFetcher(FakeHttpGet(HttpResponse(404, null))).fetch(api)
        assertEquals(UsageStatus.MISSING, fetch.status)
        assertTrue(fetch.rows.isEmpty())
    }

    @Test
    fun `권한이 막히면 401 과 403 은 AUTH`() {
        assertEquals(UsageStatus.AUTH, UsageFetcher(FakeHttpGet(HttpResponse(401, null))).fetch(api).status)
        assertEquals(UsageStatus.AUTH, UsageFetcher(FakeHttpGet(HttpResponse(403, null))).fetch(api).status)
    }

    @Test
    fun `인터넷이 없으면 code 0 은 OFFLINE`() {
        assertEquals(UsageStatus.OFFLINE, UsageFetcher(FakeHttpGet(HttpResponse(0, null))).fetch(api).status)
    }

    @Test
    fun `서버 오류는 FAILED`() {
        assertEquals(UsageStatus.FAILED, UsageFetcher(FakeHttpGet(HttpResponse(500, null))).fetch(api).status)
    }

    @Test
    fun `접속 정보가 없으면 부르지 않고 OFFLINE`() {
        val http = FakeHttpGet(HttpResponse(200, "[]"))
        val fetch = UsageFetcher(http).fetch(null)
        assertEquals(UsageStatus.OFFLINE, fetch.status)
        assertEquals(null, http.lastUrl)
    }

    @Test
    fun `깨진 본문이어도 200 이면 OK 이고 줄은 비어 있다`() {
        val fetch = UsageFetcher(FakeHttpGet(HttpResponse(200, "not json"))).fetch(api)
        assertEquals(UsageStatus.OK, fetch.status)
        assertTrue(fetch.rows.isEmpty())
    }
}
