package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.Executors

class SupabaseApiTest {

    private val captured = ArrayList<SupabaseApi.HttpRequest>()
    private var reply: SupabaseApi.HttpResponse = SupabaseApi.HttpResponse(200, "{}")
    private var failure: Exception? = null

    private fun api(dispatcher: kotlinx.coroutines.CoroutineDispatcher? = null): SupabaseApi {
        val transport = HttpTransport { request ->
            captured.add(request)
            failure?.let { throw it }
            reply
        }
        return if (dispatcher == null) {
            SupabaseApi(baseUrl = "https://example.test", apiKey = "key-1", transport = transport)
        } else {
            SupabaseApi(baseUrl = "https://example.test", apiKey = "key-1", transport = transport, io = dispatcher)
        }
    }

    @Test
    fun `로그인 요청은 웹과 같은 주소 헤더 본문을 쓴다`() {
        reply = SupabaseApi.HttpResponse(
            200,
            """{"access_token":"at","refresh_token":"rt","expires_in":3600,
               "user":{"id":"u1","email":"me@example.com"}}""",
        )
        val session = runBlocking { api().signIn(" me@example.com ", "secret1") }
        val request = captured.single()
        assertEquals("POST", request.method)
        assertEquals("https://example.test/auth/v1/token?grant_type=password", request.url)
        assertEquals("key-1", request.headers["apikey"])
        assertEquals("application/json", request.headers["Content-Type"])
        assertNull(request.headers["Authorization"])
        val body = Json.parseObjectOrNull(request.body)!!
        assertEquals("me@example.com", body.string("email"))
        assertEquals("secret1", body.string("password"))
        assertEquals("u1", session.userId)
        assertEquals("rt", session.refreshToken)
    }

    @Test
    fun `읽기와 쓰기는 user_id 조건과 인증 헤더를 쓴다`() {
        val api = api()
        val session = AuthSession("at", "rt", "u1", "me@example.com", Long.MAX_VALUE)
        reply = SupabaseApi.HttpResponse(200, "[]")
        runBlocking { api.fetchState(session) }
        val get = captured.last()
        assertTrue(get.url.contains("/rest/v1/secretary_state?user_id=eq.u1"))
        assertEquals("Bearer at", get.headers["Authorization"])

        reply = SupabaseApi.HttpResponse(201, "[]")
        runBlocking {
            api.upload(session, JsonValue.Obj.of("events" to JsonValue.Arr()), "2026-12-02T00:00:00.000Z")
        }
        val post = captured.last()
        assertTrue(post.url.contains("on_conflict=user_id"))
        assertEquals("resolution=merge-duplicates,return=representation", post.headers["Prefer"])
        val body = Json.parseObjectOrNull(post.body)!!
        assertEquals("u1", body.string("user_id"))
        assertEquals("2026-12-02T00:00:00.000Z", body.string("updated_at"))
    }

    @Test
    fun `원격 문서의 문자열 data 도 읽는다`() {
        reply = SupabaseApi.HttpResponse(
            200,
            """[{"data":"{\"events\":[{\"id\":\"ev_1\",\"date\":\"2026-12-02\",\"title\":\"일정\"}]}",
                "updated_at":"2026-12-01T00:00:00.000Z"}]""",
        )
        val session = AuthSession("at", "rt", "u1", "me@example.com", Long.MAX_VALUE)
        val remote = runBlocking { api().fetchState(session) }
        assertNotNull(remote)
        assertEquals("2026-12-01T00:00:00.000Z", remote!!.updatedAt)
        assertEquals(1, remote.data!!.arr("events")!!.size)
    }

    @Test
    fun `서버 오류는 원인을 숨기지 않고 한국어로 보여 준다`() {
        reply = SupabaseApi.HttpResponse(
            400,
            """{"code":400,"error":"invalid_grant","error_description":"Invalid login credentials"}""",
        )
        try {
            runBlocking { api().signIn("me@example.com", "wrong") }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertEquals(400, e.code)
            assertEquals("이메일 또는 비밀번호가 맞지 않아요. 다시 확인해 주세요.", e.message)
        }
    }

    @Test
    fun `모르는 서버 오류도 code 와 서버 문구를 남긴다`() {
        val message = SupabaseApi.friendlyMessage(
            422,
            """{"message":"Unprocessable payload: weird"}""",
            offline = false,
            action = "저장",
        )
        assertTrue(message.contains("저장에 실패했어요(code 422)"))
        assertTrue(message.contains("weird"))
    }

    @Test
    fun `네트워크 예외는 앱을 죽이지 않고 안내 문구가 된다`() {
        failure = IOException("boom")
        try {
            runBlocking { api().signIn("me@example.com", "secret1") }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.offline)
            assertEquals(SupabaseApi.OFFLINE_MESSAGE, e.message)
        }

        failure = SocketTimeoutException("slow")
        try {
            runBlocking { api().fetchState(AuthSession("at", "rt", "u1", "me", Long.MAX_VALUE)) }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.message!!.contains("응답이 늦어요"))
        }

        failure = UnknownHostException("no host")
        try {
            runBlocking { api().fetchState(AuthSession("at", "rt", "u1", "me", Long.MAX_VALUE)) }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.message!!.contains("서버 주소를 찾지 못했어요"))
        }
    }

    @Test
    fun `네트워크는 IO 스레드에서 실행된다`() {
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-io") }
        val threads = ArrayList<String>()
        val transport = HttpTransport { request ->
            threads.add(Thread.currentThread().name)
            SupabaseApi.HttpResponse(
                200,
                """{"access_token":"at","refresh_token":"rt","expires_in":3600,"user":{"id":"u1","email":"m"}}""",
            )
        }
        val api = SupabaseApi(
            baseUrl = "https://example.test",
            apiKey = "k",
            transport = transport,
            io = executor.asCoroutineDispatcher(),
        )
        runBlocking { api.signIn("me@example.com", "secret1") }
        assertTrue(threads.single().startsWith("test-io"))
        executor.shutdown()
    }

    @Test
    fun `만료가 가까우면 토큰을 미리 갱신한다`() {
        val now = 1_000_000L
        val session = AuthSession("at", "rt", "u1", "me", now + 30_000)
        assertTrue(session.needsRefresh(now))
        assertFalse(session.copy(expiresAt = now + 600_000).needsRefresh(now))

        reply = SupabaseApi.HttpResponse(
            200,
            """{"access_token":"at2","refresh_token":"rt2","expires_in":3600,"user":{"id":"u1","email":"me@example.com"}}""",
        )
        val fresh = runBlocking { api().ensureFresh(session) }
        assertEquals("at2", fresh.accessToken)
        assertEquals("rt2", fresh.refreshToken)
        assertEquals("https://example.test/auth/v1/token?grant_type=refresh_token", captured.last().url)
    }

    @Test
    fun `가입은 바로 로그인되거나 확인 메일을 기다린다`() {
        reply = SupabaseApi.HttpResponse(
            200,
            """{"access_token":"at","refresh_token":"rt","expires_in":3600,"user":{"id":"u1","email":"me@example.com"}}""",
        )
        val signedIn = runBlocking { api().signUp("me@example.com", "secret1") }
        assertTrue(signedIn is SupabaseApi.SignUpResult.SignedIn)

        reply = SupabaseApi.HttpResponse(200, """{"id":"u1","email":"me@example.com"}""")
        val needs = runBlocking { api().signUp("me@example.com", "secret1") }
        assertTrue(needs is SupabaseApi.SignUpResult.NeedsConfirmation)
    }

    @Test
    fun `세션은 저장하고 다시 읽어도 같다`() {
        val session = AuthSession(
            accessToken = "at",
            refreshToken = "rt",
            userId = "u1",
            email = "me@example.com",
            expiresAt = 1234L,
            lastSyncedAt = "2026-12-01T00:00:00.000Z",
            lastSyncedLocalAt = "2026-12-02T00:00:00.000Z",
        )
        val restored = AuthSession.fromJson(Json.parseObjectOrNull(Json.encode(session.toJson())))
        assertEquals(session, restored)
        assertNull(AuthSession.fromJson(null))
        assertNull(AuthSession.fromJson(JsonValue.Obj.of("access_token" to JsonValue.Str(""))))
    }
}
