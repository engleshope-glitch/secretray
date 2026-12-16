package com.memomanager.memo.data

import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoDocument
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.MemoSync
import com.memomanager.memo.core.Memos
import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.Closeable
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 진짜 HTTP 를 주고받는 끝까지의 검증.
 * 로컬에 Supabase 흉내 서버를 띄워 [UrlConnectionTransport] · [SupabaseApi] · [MemoSync] 를
 * 한 번에 돌린다(로그인 → 읽기 → 메모만 갈아 끼워 쓰기).
 */
class HttpIntegrationTest {

    private lateinit var server: TinyHttpServer

    private var loginRequests = 0
    private var loginStatus = 200
    private var loginBody: String? = null
    private var uploadedBody: String? = null
    private var uploadedApiKey: String? = null
    private var uploadedAuth: String? = null
    private var forceStatus: Int? = null

    private val remoteJson = """
        {
          "version": 1,
          "meta": {
            "createdAt": "2026-01-05T01:02:03.004Z",
            "updatedAt": "2026-12-01T10:00:00.000Z",
            "domains": { "events": "2026-12-01T10:00:00.000Z", "memos": "2026-11-29T12:00:00.000Z" }
          },
          "events": [ { "id": "ev_1", "date": "2026-12-03", "title": "현장 점검", "kind": "work" } ],
          "notes": { "free": "그대로 두어야 하는 값", "n": 1.50 },
          "memos": [ { "id": "mm_remote", "text": "원격 메모", "color": "sky", "kind": "personal",
                       "pinned": false, "createdAt": "2026-11-29T00:00:00.000Z",
                       "updatedAt": "2026-11-29T00:00:00.000Z" } ]
        }
    """.trimIndent()

    @Before
    fun setUp() {
        server = TinyHttpServer { request ->
            when {
                request.path.startsWith("/auth/v1/token") -> {
                    loginRequests++
                    TinyHttpServer.Reply(
                        loginStatus,
                        loginBody ?: ("""{"access_token":"at-1","token_type":"bearer","expires_in":3600,""" +
                            """"refresh_token":"rt-1","user":{"id":"user-1","email":"me@example.com"}}"""),
                    )
                }

                request.path.startsWith("/rest/v1/secretary_state") -> {
                    forceStatus?.let { return@TinyHttpServer TinyHttpServer.Reply(it, """{"message":"JWT expired"}""") }
                    when (request.method) {
                        "GET" -> TinyHttpServer.Reply(
                            200,
                            """[{"data":$remoteJson,"updated_at":"2026-12-01T10:00:00.000Z"}]""",
                        )

                        "POST" -> {
                            uploadedBody = request.body
                            uploadedApiKey = request.headers["apikey"]
                            uploadedAuth = request.headers["authorization"]
                            TinyHttpServer.Reply(201, "[]")
                        }

                        else -> TinyHttpServer.Reply(405, "{}")
                    }
                }

                else -> TinyHttpServer.Reply(404, "{}")
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `로그인에서 올리기까지 실제 HTTP 로 이어진다`() = runBlocking {
        val api = api()

        // 1) 로그인
        val session = api.signIn("me@example.com", "secret1")
        assertEquals("user-1", session.userId)
        assertEquals("me@example.com", session.email)
        assertEquals(1, loginRequests)

        // 2) 원격 읽기
        val remote = api.fetchState(session)
        assertNotNull(remote)
        assertEquals("2026-12-01T10:00:00.000Z", remote!!.updatedAt)
        val remoteDoc = remote.data!!
        assertEquals(1, Memos.fromDocument(remoteDoc).size)

        // 3) 이 기기에 새 메모를 더해 올리기
        val local = listOf(
            Memo.ofText(
                id = "mm_new",
                text = "이 기기에서 적은 메모",
                kind = MemoKinds.WORK,
                pinned = true,
                createdAt = "2026-12-02T09:00:00.000Z",
                updatedAt = "2026-12-02T09:00:00.000Z",
            ),
        )
        val stamp = "2026-12-02T09:00:00.000Z"
        val localDoc = MemoDocument.withMemos(remoteDoc, local, stamp)
        assertEquals(MemoSync.Action.PUSH, MemoSync.decide(localDoc, remoteDoc, dirty = true).action)

        val upload = MemoSync.buildUpload(localDoc, remoteDoc, stamp, stamp)
        assertTrue(api.upload(session, upload, stamp))
        assertEquals("test-key", uploadedApiKey)
        assertEquals("Bearer at-1", uploadedAuth)

        // 4) 서버가 받은 본문 검사 — 메모만 바뀌고 나머지는 그대로
        val sent = Json.parseObjectOrNull(uploadedBody)!!
        assertEquals("user-1", sent.string("user_id"))
        assertEquals(stamp, sent.string("updated_at"))
        val sentData = sent.obj("data")!!
        assertEquals(Json.encode(remoteDoc["events"]!!), Json.encode(sentData["events"]!!))
        assertEquals(Json.encode(remoteDoc["notes"]!!), Json.encode(sentData["notes"]!!))
        assertEquals("1.50", (sentData.obj("notes")!!["n"] as JsonValue.Num).raw)
        assertEquals(stamp, sentData.obj("meta")!!.obj("domains")!!.string("memos"))
        assertEquals(
            "2026-12-01T10:00:00.000Z",
            sentData.obj("meta")!!.obj("domains")!!.string("events"),
        )
        assertEquals(listOf("mm_new"), Memos.fromDocument(sentData).map { it.id })
    }

    @Test
    fun `로그인 실패 응답을 실제 소켓에서 안내 문구로 바꾼다`() = runBlocking {
        loginStatus = 400
        loginBody = """{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}"""
        val api = api()
        try {
            api.signIn("me@example.com", "wrong")
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertEquals(400, e.code)
            assertTrue(e.message!!.contains("이메일 또는 비밀번호"))
        }
        assertEquals(1, loginRequests)
    }

    @Test
    fun `로그인 응답이 로그인 본문이 아니면 크래시 없이 안내한다`() = runBlocking {
        loginStatus = 200
        loginBody = "<html>blocked</html>"
        val api = api()
        try {
            api.signIn("me@example.com", "secret1")
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertTrue(e.message!!.contains("읽지 못했"))
            assertEquals(200, e.code)
        }
    }

    @Test
    fun `만료된 토큰으로 읽으면 401 안내가 온다`() = runBlocking {
        val api = api()
        val session = api.signIn("me@example.com", "secret1")
        forceStatus = 401
        try {
            api.fetchState(session)
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertEquals(401, e.code)
            assertTrue(e.message!!.contains("로그인"))
        }
    }

    private fun api() = SupabaseApi(
        baseUrl = "http://127.0.0.1:${server.port}",
        apiKey = "test-key",
        transport = UrlConnectionTransport(connectTimeoutMs = 3000, readTimeoutMs = 3000),
    )

    /** 테스트용 아주 작은 HTTP/1.1 서버(연결 하나에 응답 하나, Connection: close). */
    private class TinyHttpServer(private val responder: (Request) -> Reply) : Closeable {

        data class Request(
            val method: String,
            val path: String,
            val headers: Map<String, String>,
            val body: String,
        )

        data class Reply(val status: Int, val body: String)

        val requests = CopyOnWriteArrayList<Request>()
        private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        private val thread = Thread(::loop, "tiny-http").apply { isDaemon = true; start() }

        val port: Int get() = socket.localPort

        fun start() = Unit

        private fun loop() {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { client -> handle(client) }
                } catch (e: Exception) {
                    if (socket.isClosed) return
                }
            }
        }

        private fun handle(client: Socket) {
            val input = client.getInputStream()
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = if (length > 0) readExactly(input, length) else ""
            val request = Request(parts[0], parts[1], headers, body)
            requests.add(request)

            val reply = responder(request)
            val bytes = reply.body.toByteArray(Charsets.UTF_8)
            val head = buildString {
                append("HTTP/1.1 ${reply.status} OK\r\n")
                append("Content-Type: application/json\r\n")
                append("Content-Length: ${bytes.size}\r\n")
                append("Connection: close\r\n\r\n")
            }
            client.getOutputStream().apply {
                write(head.toByteArray(Charsets.UTF_8))
                write(bytes)
                flush()
            }
        }

        private fun readLine(input: InputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b < 0) return if (sb.isEmpty()) null else sb.toString()
                if (b == '\n'.code) return sb.toString().trimEnd('\r')
                sb.append(b.toChar())
            }
        }

        private fun readExactly(input: InputStream, length: Int): String {
            val buffer = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(buffer, read, length - read)
                if (n < 0) break
                read += n
            }
            return String(buffer, 0, read, Charsets.UTF_8)
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }
}
