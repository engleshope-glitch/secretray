package com.todomanager.todo.data

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SupabaseApiTest {

    private val base = "https://example.supabase.co"
    private val key = "test-publishable-key"

    private fun api(transport: HttpTransport = FakeTransport { SupabaseApi.HttpResponse(200, "{}") }) =
        SupabaseApi(baseUrl = base, apiKey = key, transport = transport, nowMillis = { 1_000_000L })

    class FakeTransport(
        private val handler: (SupabaseApi.HttpRequest) -> SupabaseApi.HttpResponse,
    ) : HttpTransport {
        val requests = ArrayList<SupabaseApi.HttpRequest>()
        override fun execute(request: SupabaseApi.HttpRequest): SupabaseApi.HttpResponse {
            requests.add(request)
            return handler(request)
        }
    }

    // ------------------------------ 요청 모양 ------------------------------

    @Test
    fun `로그인 요청은 웹과 같은 주소와 헤더를 쓴다`() {
        val req = api().signInRequest("  kim@example.com ", "secret1")
        assertEquals("POST", req.method)
        assertEquals("$base/auth/v1/token?grant_type=password", req.url)
        assertEquals(key, req.headers["apikey"])
        assertEquals("application/json", req.headers["Content-Type"])
        assertNull(req.headers["Authorization"])
        val body = Json.parseObjectOrNull(req.body)!!
        assertEquals("kim@example.com", body.string("email"))
        assertEquals("secret1", body.string("password"))
    }

    @Test
    fun `토큰 갱신 요청`() {
        val req = api().refreshRequest("refresh-abc")
        assertEquals("POST", req.method)
        assertEquals("$base/auth/v1/token?grant_type=refresh_token", req.url)
        assertEquals("refresh-abc", Json.parseObjectOrNull(req.body)!!.string("refresh_token"))
    }

    @Test
    fun `읽기 요청은 user_id 로 한 줄만 고른다`() {
        val req = api().pullRequest("user-1", "access-1")
        assertEquals("GET", req.method)
        assertEquals("$base/rest/v1/secretary_state?user_id=eq.user-1&select=data,updated_at", req.url)
        assertEquals(key, req.headers["apikey"])
        assertEquals("Bearer access-1", req.headers["Authorization"])
        assertEquals("application/json", req.headers["Accept"])
        assertNull(req.body)
    }

    @Test
    fun `쓰기 요청은 업서트 헤더와 본문을 쓴다`() {
        val data = Json.parseObjectOrNull("""{"todos":[],"events":[{"id":"ev_1"}]}""")!!
        val req = api().upsertRequest("user-1", "access-1", data, "2026-12-02T09:00:00.000Z")
        assertEquals("POST", req.method)
        assertEquals("$base/rest/v1/secretary_state?on_conflict=user_id", req.url)
        assertEquals("resolution=merge-duplicates,return=representation", req.headers["Prefer"])
        assertEquals("Bearer access-1", req.headers["Authorization"])
        val body = Json.parseObjectOrNull(req.body)!!
        assertEquals("user-1", body.string("user_id"))
        assertEquals("2026-12-02T09:00:00.000Z", body.string("updated_at"))
        assertEquals(Json.encode(data), Json.encode(body.obj("data")!!))
    }

    // ------------------------------ 응답 해석 ------------------------------

    @Test
    fun `로그인 응답에서 세션을 만든다`() {
        val body = """
            {"access_token":"at","token_type":"bearer","expires_in":3600,
             "refresh_token":"rt","user":{"id":"user-1","email":"kim@example.com"}}
        """.trimIndent()
        val session = AuthSession.fromAuthResponse(body, null, nowMillis = 1_000_000L)!!
        assertEquals("at", session.accessToken)
        assertEquals("rt", session.refreshToken)
        assertEquals("user-1", session.userId)
        assertEquals("kim@example.com", session.email)
        assertEquals(1_000_000L + 3_600_000L, session.expiresAt)
        assertFalse(session.needsRefresh(nowMillis = 1_000_000L))
        assertTrue(session.needsRefresh(nowMillis = 1_000_000L + 3_600_000L))
    }

    @Test
    fun `갱신 응답에 refresh token 이 없으면 이전 것을 지킨다`() {
        val previous = AuthSession(
            accessToken = "old", refreshToken = "rt", userId = "user-1",
            email = "kim@example.com", expiresAt = 1L,
        )
        val session = AuthSession.fromAuthResponse(
            """{"access_token":"new","expires_in":3600,"user":{"id":"user-1","email":"kim@example.com"}}""",
            previous,
            nowMillis = 5_000L,
        )!!
        assertEquals("new", session.accessToken)
        assertEquals("rt", session.refreshToken)
    }

    @Test
    fun `세션은 저장 모양을 왕복해도 같다`() {
        val session = AuthSession(
            accessToken = "at", refreshToken = "rt", userId = "user-1",
            email = "kim@example.com", expiresAt = 123L,
            lastSyncedAt = "2026-12-02T09:00:00.000Z", lastSyncedLocalAt = "2026-12-02T09:00:01.000Z",
        )
        assertEquals(session, AuthSession.fromJson(session.toJson()))
        assertNull(AuthSession.fromJson(Json.parseObjectOrNull("""{"user_id":"x"}""")))
    }

    @Test
    fun `읽기 응답에서 문서와 시각을 꺼낸다`() {
        val transport = FakeTransport {
            SupabaseApi.HttpResponse(
                200,
                """[{"data":{"todos":[{"id":"mm_1","text":"한 줄"}],"events":[]},"updated_at":"2026-12-02T09:00:00.000Z"}]""",
            )
        }
        val remote = runBlocking { api(transport).fetchState(session()) }!!
        assertEquals("2026-12-02T09:00:00.000Z", remote.updatedAt)
        assertEquals(1, remote.data!!.arr("todos")!!.size)
    }

    @Test
    fun `읽기 응답이 빈 배열이면 null`() {
        val transport = FakeTransport { SupabaseApi.HttpResponse(200, "[]") }
        assertNull(runBlocking { api(transport).fetchState(session()) })
    }

    @Test
    fun `서버 오류는 안내 문구를 담은 예외로 바꾼다`() {
        val transport = FakeTransport {
            SupabaseApi.HttpResponse(400, """{"error":"invalid_grant","error_description":"Invalid login credentials"}""")
        }
        try {
            runBlocking { api(transport).signIn("kim@example.com", "wrong") }
            fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.message!!.contains("이메일 또는 비밀번호"))
            assertFalse(e.offline)
        }
    }

    @Test
    fun `네트워크 오류는 오프라인 안내로 바꾼다`() {
        val transport = FakeTransport { throw java.io.IOException("no network") }
        try {
            runBlocking { api(transport).fetchState(session()) }
            fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.offline)
            assertEquals(SupabaseApi.OFFLINE_MESSAGE, e.message)
        }
    }

    @Test
    fun `만료된 세션은 먼저 갱신한다`() {
        val transport = FakeTransport { request ->
            if (request.url.contains("grant_type=refresh_token")) {
                SupabaseApi.HttpResponse(
                    200,
                    """{"access_token":"fresh","expires_in":3600,"refresh_token":"rt2","user":{"id":"user-1","email":"kim@example.com"}}""",
                )
            } else {
                SupabaseApi.HttpResponse(200, "[]")
            }
        }
        val expired = session().copy(expiresAt = 0L)
        val fresh = runBlocking { api(transport).ensureFresh(expired) }
        assertEquals("fresh", fresh.accessToken)
        assertEquals("rt2", fresh.refreshToken)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun `아직 유효한 세션은 그대로 쓴다`() {
        val transport = FakeTransport { SupabaseApi.HttpResponse(200, "[]") }
        val valid = session().copy(expiresAt = 9_000_000L)
        assertEquals(valid, runBlocking { api(transport).ensureFresh(valid) })
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `안내 문구 표`() {
        assertEquals(
            "메일 발송 한도에 걸렸어요. 잠시 뒤 다시 시도해 주세요.",
            SupabaseApi.friendlyMessage(429, null, false),
        )
        assertTrue(SupabaseApi.friendlyMessage(400, """{"msg":"Email not confirmed"}""", false).contains("확인"))
        assertTrue(SupabaseApi.friendlyMessage(400, """{"msg":"Signups not allowed"}""", false).contains("새 가입"))
        assertTrue(SupabaseApi.friendlyMessage(422, """{"msg":"User already registered"}""", false).contains("이미 가입"))
        assertTrue(SupabaseApi.friendlyMessage(401, null, false).contains("로그인"))
        assertTrue(SupabaseApi.friendlyMessage(500, null, false).contains("code 500"))
        assertEquals(SupabaseApi.OFFLINE_MESSAGE, SupabaseApi.friendlyMessage(0, null, true))
    }

    @Test
    fun `문서 업로드는 성공하면 true`() {
        val transport = FakeTransport { SupabaseApi.HttpResponse(201, "[]") }
        val data = Json.parseObjectOrNull("""{"todos":[]}""")!!
        assertTrue(runBlocking { api(transport).upload(session(), data, "2026-12-02T09:00:00.000Z") })
        assertEquals(1, transport.requests.size)
        assertNotNull(transport.requests[0].body)
    }

    @Test
    fun `가입 요청은 signup 주소로 보낸다`() {
        val req = api().signUpRequest(" new@example.com ", "secret1")
        assertEquals("POST", req.method)
        assertEquals("$base/auth/v1/signup", req.url)
        assertEquals(key, req.headers["apikey"])
        assertEquals("application/json", req.headers["Content-Type"])
        val body = Json.parseObjectOrNull(req.body)!!
        assertEquals("new@example.com", body.string("email"))
        assertEquals("secret1", body.string("password"))
    }

    @Test
    fun `바로 로그인되는 가입은 세션을 돌려준다`() {
        val transport = FakeTransport {
            SupabaseApi.HttpResponse(
                200,
                """{"access_token":"at","expires_in":3600,"refresh_token":"rt","user":{"id":"user-9","email":"new@example.com"}}""",
            )
        }
        val result = runBlocking { api(transport).signUp("new@example.com", "secret1") }
        assertTrue(result is SupabaseApi.SignUpResult.SignedIn)
        assertEquals("user-9", (result as SupabaseApi.SignUpResult.SignedIn).session.userId)
    }

    @Test
    fun `메일 확인이 필요한 가입은 확인 안내를 돌려준다`() {
        val transport = FakeTransport {
            SupabaseApi.HttpResponse(200, """{"id":"user-9","email":"new@example.com","confirmation_sent_at":"2026-12-02T00:00:00Z"}""")
        }
        val result = runBlocking { api(transport).signUp("new@example.com", "secret1") }
        assertTrue(result is SupabaseApi.SignUpResult.NeedsConfirmation)
        assertEquals("new@example.com", (result as SupabaseApi.SignUpResult.NeedsConfirmation).email)
    }

    @Test
    fun `가입 비밀번호는 6자 이상이어야 한다`() {
        val transport = FakeTransport { SupabaseApi.HttpResponse(200, "{}") }
        try {
            runBlocking { api(transport).signUp("new@example.com", "12345") }
            fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.message!!.contains("6자"))
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `이미 가입된 이메일은 안내 문구로 알려 준다`() {
        val transport = FakeTransport {
            SupabaseApi.HttpResponse(422, """{"code":422,"msg":"User already registered"}""")
        }
        try {
            runBlocking { api(transport).signUp("new@example.com", "secret1") }
            fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.message!!.contains("이미 가입"))
        }
    }

    @Test
    fun `네트워크 호출은 메인 스레드가 아니라 지정한 IO 디스패처에서 돈다`() {
        // 실기기에서 로그인을 눌렀을 때 NetworkOnMainThreadException 이 나지 않는지 확인한다.
        val callerThread = Thread.currentThread().name
        val ranOn = java.util.concurrent.atomic.AtomicReference<String>()
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "test-io-thread").apply { isDaemon = true }
        }
        try {
            val transport = FakeTransport {
                ranOn.set(Thread.currentThread().name)
                SupabaseApi.HttpResponse(200, "[]")
            }
            val api = SupabaseApi(
                baseUrl = base,
                apiKey = key,
                transport = transport,
                nowMillis = { 1_000_000L },
                io = executor.asCoroutineDispatcher(),
            )
            runBlocking { api.fetchState(session()) }
            assertTrue(ranOn.get()!!.startsWith("test-io-thread"))
            assertNotEquals(callerThread, ranOn.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `로그인 오류는 서버의 error_description 을 읽어 안내한다`() {
        val transport = FakeTransport {
            SupabaseApi.HttpResponse(
                400,
                """{"code":400,"error_code":"invalid_credentials","error":"invalid_grant","error_description":"Invalid login credentials"}""",
            )
        }
        try {
            runBlocking { api(transport).signIn("kim@example.com", "wrong") }
            fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertEquals("이메일 또는 비밀번호가 맞지 않아요. 다시 확인해 주세요.", e.message)
            assertEquals(400, e.code)
        }
    }

    @Test
    fun `가입 오류는 msg 와 message 필드도 읽는다`() {
        assertEquals(
            "이미 가입된 이메일이에요. 로그인해 주세요.",
            SupabaseApi.friendlyMessage(422, """{"code":422,"msg":"User already registered"}""", false, "가입"),
        )
        assertTrue(
            SupabaseApi.friendlyMessage(400, """{"message":"Email not confirmed"}""", false, "로그인").contains("확인"),
        )
        assertTrue(
            SupabaseApi.friendlyMessage(400, """{"message":"Signups not allowed for this instance"}""", false, "가입").contains("새 가입"),
        )
    }

    @Test
    fun `모르는 서버 오류도 원인을 숨기지 않고 보여 준다`() {
        val message = SupabaseApi.friendlyMessage(
            500,
            """{"code":500,"message":"Database error saving new user"}""",
            false,
            "가입",
        )
        assertTrue(message.contains("code 500"))
        assertTrue(message.contains("Database error saving new user"))

        // 본문이 JSON 이 아니어도 기존처럼 코드 안내를 남긴다.
        assertTrue(SupabaseApi.friendlyMessage(500, "oops", false).contains("code 500"))
        assertNull(SupabaseApi.serverMessage(null))
        assertNull(SupabaseApi.serverMessage("not json"))
    }

    @Test
    fun `네트워크 예외는 크래시 없이 구체적 안내로 바뀐다`() {
        fun messageOf(e: Throwable): String = (e as SupabaseApi.ApiException).message!!

        val timeout = runCatching {
            runBlocking { api(FakeTransport { throw java.net.SocketTimeoutException("timeout") }).fetchState(session()) }
        }.exceptionOrNull()!!
        assertTrue(messageOf(timeout).contains("응답이 늦어요"))
        assertTrue((timeout as SupabaseApi.ApiException).offline)

        val noHost = runCatching {
            runBlocking { api(FakeTransport { throw java.net.UnknownHostException("nope") }).fetchState(session()) }
        }.exceptionOrNull()!!
        assertTrue(messageOf(noHost).contains("주소를 찾지 못했어요"))

        val tls = runCatching {
            runBlocking { api(FakeTransport { throw javax.net.ssl.SSLHandshakeException("bad") }).fetchState(session()) }
        }.exceptionOrNull()!!
        assertTrue(messageOf(tls).contains("보안 연결"))

        val io = runCatching {
            runBlocking { api(FakeTransport { throw java.io.IOException("broken pipe") }).fetchState(session()) }
        }.exceptionOrNull()!!
        assertEquals(SupabaseApi.OFFLINE_MESSAGE, messageOf(io))

        // 네트워크가 아닌 예상 밖 예외도 문구로 바꿔 앱을 죽이지 않는다.
        val runtime = runCatching {
            runBlocking { api(FakeTransport { throw IllegalStateException("boom") }).fetchState(session()) }
        }.exceptionOrNull()!!
        assertTrue(messageOf(runtime).contains("요청을 보내지 못했어요"))
        assertTrue(messageOf(runtime).contains("IllegalStateException"))
    }

    @Test
    fun `응답이 JSON 이 아니거나 비어 있어도 안내 문구로 끝난다`() {
        val badLogin = runCatching {
            runBlocking { api(FakeTransport { SupabaseApi.HttpResponse(200, "not json") }).signIn("kim@example.com", "secret1") }
        }.exceptionOrNull() as SupabaseApi.ApiException
        assertTrue(badLogin.message!!.contains("로그인 응답을 읽지 못했어요"))

        val serverError = runCatching {
            runBlocking { api(FakeTransport { SupabaseApi.HttpResponse(500, "oops") }).fetchState(session()) }
        }.exceptionOrNull() as SupabaseApi.ApiException
        assertEquals(500, serverError.code)
        assertTrue(serverError.message!!.contains("code 500"))
    }

    private fun session() = AuthSession(
        accessToken = "at", refreshToken = "rt", userId = "user-1",
        email = "kim@example.com", expiresAt = 9_000_000L,
    )

    @Suppress("unused")
    private fun json(text: String): JsonValue = Json.parse(text)
}
