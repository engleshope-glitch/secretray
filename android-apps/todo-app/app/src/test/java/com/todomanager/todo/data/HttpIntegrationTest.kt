package com.todomanager.todo.data

import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoDocument
import com.todomanager.todo.core.TodoQuickAction
import com.todomanager.todo.core.TodoSync
import com.todomanager.todo.core.Todos
import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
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
 * 로컬에 Supabase 흉내 서버를 띄워 [UrlConnectionTransport] · [SupabaseApi] · [TodoSync] 를
 * 한 번에 돌린다(로그인 → 읽기 → 할 일만 갈아 끼워 쓰기).
 *
 * 두 번째 테스트는 **홈 화면 위젯의 체크박스 경로**를 그대로 흉내 낸다.
 * 원격 문서를 받아 [TodoQuickAction.complete] 로 완료하고 [TodoSync.buildUpload] 로 올린 뒤,
 * 서버가 받은 본문에서 그 할 일만 `done: true` 가 되고 다른 영역은 그대로인지 확인한다.
 */
class HttpIntegrationTest {

    private lateinit var server: TinyHttpServer

    private var loginRequests = 0
    private var uploadedBody: String? = null
    private var uploadedApiKey: String? = null
    private var uploadedAuth: String? = null
    private var forceStatus: Int? = null
    private var forceAuthStatus: Int? = null
    private var forceAuthBody: String = "{}"
    private var authRequest: TinyHttpServer.Request? = null

    private val remoteJson = """
        {
          "version": 1,
          "meta": {
            "createdAt": "2026-01-05T01:02:03.004Z",
            "updatedAt": "2026-12-01T10:00:00.000Z",
            "domains": {
              "events": "2026-12-01T10:00:00.000Z",
              "todos": "2026-11-30T09:00:00.000Z",
              "memos": "2026-11-29T12:00:00.000Z"
            }
          },
          "events": [ { "id": "ev_1", "date": "2026-12-03", "title": "현장 점검", "kind": "work" } ],
          "notes": { "free": "그대로 두어야 하는 값", "n": 1.50 },
          "todos": [
            { "id": "td_1", "text": "견적서 보내기", "kind": "work", "pinned": true, "done": false,
              "createdAt": "2026-11-05T00:00:00.000Z", "dueDate": "2026-12-04" },
            { "id": "td_2", "text": "주말에 장보기", "kind": "personal", "pinned": false, "done": false,
              "createdAt": "2026-11-06T00:00:00.000Z" }
          ]
        }
    """.trimIndent()

    @Before
    fun setUp() {
        server = TinyHttpServer { request ->
            when {
                request.path.startsWith("/auth/v1/token") -> {
                    loginRequests++
                    authRequest = request
                    forceAuthStatus?.let { return@TinyHttpServer TinyHttpServer.Reply(it, forceAuthBody) }
                    TinyHttpServer.Reply(
                        200,
                        """{"access_token":"at-1","token_type":"bearer","expires_in":3600,""" +
                            """"refresh_token":"rt-1","user":{"id":"user-1","email":"me@example.com"}}""",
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
    fun `로그인에서 위젯 완료 올리기까지 실제 HTTP 로 이어진다`() {
        val api = api()

        // 1) 로그인
        val session = runBlocking { api.signIn("me@example.com", "secret1") }
        assertEquals("user-1", session.userId)
        assertEquals("me@example.com", session.email)
        assertEquals(1, loginRequests)

        // 2) 원격 읽기
        val remote = runBlocking { api.fetchState(session) }
        assertNotNull(remote)
        assertEquals("2026-12-01T10:00:00.000Z", remote!!.updatedAt)
        val remoteDoc = remote.data!!
        assertEquals(2, Todos.fromDocument(remoteDoc).size)

        // 3) 위젯 체크박스가 하는 일 그대로 — 원격 문서의 td_1 을 완료로
        val stamp = "2026-12-02T09:00:00.000Z"
        val completed = TodoQuickAction.complete(remoteDoc, "td_1", stamp)
        assertNotNull(completed)
        assertTrue(completed!!.changed)
        assertEquals(TodoSync.Action.PUSH, TodoSync.decide(completed.doc, remoteDoc, dirty = true).action)

        val upload = TodoSync.buildUpload(completed.doc, remoteDoc, stamp, stamp)
        assertTrue(runBlocking { api.upload(session, upload, stamp) })
        assertEquals("test-key", uploadedApiKey)
        assertEquals("Bearer at-1", uploadedAuth)

        // 4) 서버가 받은 본문 검사 — 그 할 일만 완료, 나머지는 그대로
        val sent = Json.parseObjectOrNull(uploadedBody)!!
        assertEquals("user-1", sent.string("user_id"))
        assertEquals(stamp, sent.string("updated_at"))
        val sentData = sent.obj("data")!!

        assertEquals(Json.encode(remoteDoc["events"]!!), Json.encode(sentData["events"]!!))
        assertEquals(Json.encode(remoteDoc["notes"]!!), Json.encode(sentData["notes"]!!))
        assertEquals("1.50", (sentData.obj("notes")!!["n"] as JsonValue.Num).raw)

        val sentTodos = Todos.fromDocument(sentData)
        assertEquals(listOf("td_1", "td_2"), sentTodos.map { it.id })
        assertTrue(sentTodos.first { it.id == "td_1" }.done)
        assertEquals(false, sentTodos.first { it.id == "td_2" }.done)
        // 모르는 필드(dueDate)도 함께 올라간다.
        assertEquals("2026-12-04", sentTodos.first { it.id == "td_1" }.extras["dueDate"]?.let { (it as JsonValue.Str).value })

        val domains = sentData.obj("meta")!!.obj("domains")!!
        assertEquals(stamp, domains.string("todos"))
        assertEquals("2026-12-01T10:00:00.000Z", domains.string("events"))
        assertEquals("2026-11-29T12:00:00.000Z", domains.string("memos"))
    }

    @Test
    fun `이 기기에서 더한 할 일만 올리고 다른 영역은 바꾸지 않는다`() {
        val api = api()
        val session = runBlocking { api.signIn("me@example.com", "secret1") }
        val remoteDoc = runBlocking { api.fetchState(session) }!!.data!!

        val local = Todos.fromDocument(remoteDoc) + listOf(
            Todo(
                id = "td_new",
                text = "이 기기에서 적은 할 일",
                kind = Categories.PERSONAL,
                pinned = false,
                done = false,
                createdAt = "2026-12-02T09:00:00.000Z",
            ),
        )
        val stamp = "2026-12-02T09:00:00.000Z"
        val localDoc = TodoDocument.withTodos(remoteDoc, local, stamp)
        val upload = TodoSync.buildUpload(localDoc, remoteDoc, stamp, stamp)
        assertTrue(runBlocking { api.upload(session, upload, stamp) })

        val sentData = Json.parseObjectOrNull(uploadedBody)!!.obj("data")!!
        assertEquals(
            3,
            Todos.fromDocument(sentData).size,
        )
        assertTrue(TodoSync.changedOtherDomains(remoteDoc, sentData).isEmpty())
        assertEquals(Json.encode(remoteDoc["memos"] ?: JsonValue.Null), Json.encode(sentData["memos"] ?: JsonValue.Null))
    }

    @Test
    fun `로그인 요청 헤더와 서버 오류 본문을 실제 소켓에서 확인한다`() {
        forceAuthStatus = 400
        forceAuthBody = """{"code":400,"error":"invalid_grant","error_description":"Invalid login credentials"}"""
        try {
            runBlocking { api().signIn("me@example.com", "wrong") }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: SupabaseApi.ApiException) {
            assertEquals(400, e.code)
            assertEquals("이메일 또는 비밀번호가 맞지 않아요. 다시 확인해 주세요.", e.message)
        }
        val request = authRequest!!
        assertEquals("POST", request.method)
        assertEquals("/auth/v1/token?grant_type=password", request.path)
        assertEquals("test-key", request.headers["apikey"])
        assertEquals("application/json", request.headers["content-type"])
        assertEquals("me@example.com", Json.parseObjectOrNull(request.body)!!.string("email"))
    }

    @Test
    fun `만료된 토큰으로 읽으면 401 안내가 온다`() {
        val api = api()
        val session = runBlocking { api.signIn("me@example.com", "secret1") }
        forceStatus = 401
        try {
            runBlocking { api.fetchState(session) }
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
