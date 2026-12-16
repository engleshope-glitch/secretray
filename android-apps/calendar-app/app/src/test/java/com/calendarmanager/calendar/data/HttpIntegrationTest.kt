package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.EventDocument
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.EventSync
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.Gcal
import com.calendarmanager.calendar.core.TestDocs
import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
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
 *
 * 로컬에 Supabase·gcal-token·구글 캘린더 흉내 서버를 띄우고 실제 소켓으로
 * [UrlConnectionTransport] 를 지나 요청·응답을 확인한다.
 */
class HttpIntegrationTest {

    private lateinit var server: TinyHttpServer

    private var uploadedBody: String? = null
    private var uploadedHeaders: Map<String, String> = emptyMap()
    private var gcalRequestBody: JsonValue.Obj? = null
    private var gcalRequestHeaders: Map<String, String> = emptyMap()
    private var googleRequests = CopyOnWriteArrayList<TinyHttpServer.Request>()
    private var forceGcalTokenStatus = 0
    private var forceGoogleStatus = 0

    private val remoteJson = TestDocs.REMOTE_JSON

    @Before
    fun setUp() {
        server = TinyHttpServer { request ->
            when {
                request.path.startsWith("/auth/v1/token") -> TinyHttpServer.Reply(
                    200,
                    """{"access_token":"at-1","token_type":"bearer","expires_in":3600,""" +
                        """"refresh_token":"rt-1","user":{"id":"user-1","email":"me@example.com"}}""",
                )

                request.path.startsWith("/rest/v1/secretary_state") -> when (request.method) {
                    "GET" -> TinyHttpServer.Reply(
                        200,
                        """[{"data":$remoteJson,"updated_at":"2026-12-01T10:00:00.000Z"}]""",
                    )

                    "POST" -> {
                        uploadedBody = request.body
                        uploadedHeaders = request.headers
                        TinyHttpServer.Reply(201, "[]")
                    }

                    else -> TinyHttpServer.Reply(405, "{}")
                }

                request.path.startsWith("/functions/v1/gcal-token") -> {
                    gcalRequestBody = Json.parseObjectOrNull(request.body)
                    gcalRequestHeaders = request.headers
                    if (forceGcalTokenStatus != 0) {
                        TinyHttpServer.Reply(forceGcalTokenStatus, """{"error":"not_found"}""")
                    } else {
                        when (gcalRequestBody?.string("action")) {
                            "status" -> TinyHttpServer.Reply(
                                200,
                                """{"ok":true,"connected":true,"email":"me@example.com","updated_at":"2026-11-01T00:00:00.000Z"}""",
                            )

                            "refresh" -> TinyHttpServer.Reply(
                                200,
                                """{"ok":true,"access_token":"ya29.test","expires_in":3600,"email":"me@example.com"}""",
                            )

                            "exchange" -> TinyHttpServer.Reply(
                                200,
                                """{"ok":true,"access_token":"ya29.exchange","expires_in":3600,"email":"me@example.com","refresh_saved":true}""",
                            )

                            "disconnect" -> TinyHttpServer.Reply(200, """{"ok":true,"deleted":true,"revoked":true}""")
                            else -> TinyHttpServer.Reply(400, """{"error":"unknown_action"}""")
                        }
                    }
                }

                request.path.startsWith("/calendar/v3/") -> {
                    googleRequests.add(request)
                    if (forceGoogleStatus != 0) {
                        TinyHttpServer.Reply(
                            forceGoogleStatus,
                            """{"error":{"code":403,"message":"Rate Limit Exceeded","errors":[{"reason":"rateLimitExceeded"}]}}""",
                        )
                    } else {
                        when (request.method) {
                            "GET" -> TinyHttpServer.Reply(
                                200,
                                """{"items":[
                                   {"id":"g_1","summary":"현장 점검","start":{"date":"2026-12-03"},
                                    "end":{"date":"2026-12-04"},
                                    "extendedProperties":{"private":{"kind":"work","secretaryId":"ev_1"}},
                                    "updated":"2026-11-20T05:00:00.000Z"},
                                   {"id":"g_b","summary":"생일","eventType":"birthday",
                                    "start":{"date":"2026-12-05"},"end":{"date":"2026-12-06"},
                                    "updated":"2026-11-20T05:00:00.000Z"}
                                 ]}""",
                            )

                            "POST" -> TinyHttpServer.Reply(
                                200,
                                """{"id":"g_new","updated":"2026-12-02T00:00:00.000Z"}""",
                            )

                            "PATCH" -> TinyHttpServer.Reply(
                                200,
                                """{"id":"g_1","updated":"2026-12-02T00:00:00.000Z"}""",
                            )

                            "DELETE" -> if (request.path.endsWith("/gone")) {
                                TinyHttpServer.Reply(404, """{"error":{"code":404,"message":"Not Found"}}""")
                            } else {
                                TinyHttpServer.Reply(204, "")
                            }

                            else -> TinyHttpServer.Reply(405, "{}")
                        }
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

    private fun supabase() = SupabaseApi(
        baseUrl = "http://127.0.0.1:${server.port}",
        apiKey = "test-key",
        transport = UrlConnectionTransport(connectTimeoutMs = 3000, readTimeoutMs = 3000),
    )

    private fun tokenApi() = GcalTokenApi(
        baseUrl = "http://127.0.0.1:${server.port}",
        apiKey = "test-key",
        transport = UrlConnectionTransport(connectTimeoutMs = 3000, readTimeoutMs = 3000),
    )

    private fun googleApi() = GoogleCalendarApi(
        baseUrl = "http://127.0.0.1:${server.port}/calendar/v3",
        tokenUrl = "http://127.0.0.1:${server.port}/token",
        transport = UrlConnectionTransport(connectTimeoutMs = 3000, readTimeoutMs = 3000),
    )

    @Test
    fun `로그인에서 일정만 바꿔 올리기까지 실제 HTTP 로 이어진다`() {
        val api = supabase()
        val session = runBlocking { api.signIn("me@example.com", "secret1") }
        assertEquals("user-1", session.userId)

        val remote = runBlocking { api.fetchState(session) }!!
        val remoteDoc = remote.data!!
        assertEquals(2, Events.fromDocument(remoteDoc).size)

        // 이 기기에서 기념일 일정을 하나 더한다
        val local = Events.fromDocument(remoteDoc) + TestDocs.event(
            id = "ev_new",
            date = "2026-12-25",
            title = "성탄절",
            kind = EventKind.ANNIVERSARY,
        )
        val stamp = "2026-12-02T09:00:00.000Z"
        val localDoc = EventDocument.withEvents(remoteDoc, local, stamp)
        val upload = EventSync.buildUpload(localDoc, remoteDoc, stamp, stamp)
        assertTrue(runBlocking { api.upload(session, upload, stamp) })

        assertEquals("test-key", uploadedHeaders["apikey"])
        assertEquals("Bearer at-1", uploadedHeaders["authorization"])
        val sent = Json.parseObjectOrNull(uploadedBody)!!
        assertEquals("user-1", sent.string("user_id"))
        val sentData = sent.obj("data")!!

        // 일정만 바뀌고 다른 영역·숫자 표기는 그대로
        assertEquals(3, Events.fromDocument(sentData).size)
        assertEquals(Json.encode(remoteDoc["todos"]!!), Json.encode(sentData["todos"]!!))
        assertEquals(Json.encode(remoteDoc["notes"]!!), Json.encode(sentData["notes"]!!))
        assertEquals("1.50", (sentData.obj("notes")!!["n"] as JsonValue.Num).raw)
        assertEquals(Json.encode(remoteDoc["settings"]!!), Json.encode(sentData["settings"]!!))
        assertTrue(EventSync.changedOtherDomains(remoteDoc, sentData).isEmpty())
        assertEquals(stamp, sentData.obj("meta")!!.obj("domains")!!.string("events"))
    }

    @Test
    fun `gcal-token 상태와 갱신 교환을 실제 소켓으로 확인한다`() {
        val session = runBlocking { supabase().signIn("me@example.com", "secret1") }
        val tokenApi = tokenApi()

        val status = runBlocking { tokenApi.status(session.accessToken) }
        assertTrue(status.connected)
        assertEquals("me@example.com", status.email)
        assertEquals("status", gcalRequestBody!!.string("action"))
        assertEquals("test-key", gcalRequestHeaders["apikey"])
        assertEquals("Bearer at-1", gcalRequestHeaders["authorization"])
        assertEquals("application/json", gcalRequestHeaders["content-type"])

        val token = runBlocking { tokenApi.refresh(session.accessToken) }
        assertEquals("ya29.test", token.accessToken)
        assertEquals(3600L, token.expiresIn)
        assertEquals("refresh", gcalRequestBody!!.string("action"))

        val exchanged = runBlocking {
            tokenApi.exchange("4/code", "http://127.0.0.1:8765/oauth2redirect", session.accessToken)
        }
        assertEquals("ya29.exchange", exchanged.accessToken)
        val body = gcalRequestBody!!
        assertEquals("exchange", body.string("action"))
        assertEquals("4/code", body.string("code"))
        assertEquals("http://127.0.0.1:8765/oauth2redirect", body.string("redirect_uri"))
    }

    @Test
    fun `gcal-token 이 없으면 배포 안내로 바꾼다`() {
        forceGcalTokenStatus = 404
        val session = runBlocking { supabase().signIn("me@example.com", "secret1") }
        try {
            runBlocking { tokenApi().refresh(session.accessToken) }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: GcalTokenApi.GcalServerException) {
            assertEquals("fn-missing", e.code)
            assertTrue(e.message!!.contains("gcal-token"))
        }
    }

    @Test
    fun `구글 일정 목록을 읽고 올리고 고치고 지운다`() {
        val api = googleApi()
        val win = Gcal.window("2026-12-02")
        val page = runBlocking { api.list("ya29.test", win.timeMin, win.timeMax) }
        assertEquals(2, page.items.size)
        val listRequest = googleRequests.last()
        assertTrue(listRequest.path.contains("/calendars/primary/events"))
        assertTrue(listRequest.path.contains("singleEvents=true"))
        assertTrue(listRequest.path.contains("timeMin="))
        assertEquals("Bearer ya29.test", listRequest.headers["authorization"])

        val parsed = Gcal.parseRemote(page.items[1])!!
        assertEquals("birthday", parsed.eventType)

        val body = Gcal.body(
            TestDocs.event(
                id = "ev_m",
                date = "2026-12-02",
                title = "주간 회의",
                rrule = "FREQ=WEEKLY;BYDAY=WE;COUNT=6",
            ),
        )
        val inserted = runBlocking { api.insert("ya29.test", body) }
        assertEquals("g_new", inserted.string("id"))
        val sentBody = Json.parseObjectOrNull(googleRequests.last().body)!!
        assertEquals(listOf("RRULE:FREQ=WEEKLY;BYDAY=WE;COUNT=6"), sentBody.arr("recurrence")!!.items.map { (it as JsonValue.Str).value })
        assertEquals("ev_m", sentBody.obj("extendedProperties")!!.obj("private")!!.string("secretaryId"))

        val patched = runBlocking { api.patch("ya29.test", "g_1", body) }
        assertEquals("g_1", patched.string("id"))
        assertEquals("PATCH", googleRequests.last().method)
        assertTrue(googleRequests.last().path.endsWith("/events/g_1"))

        assertTrue(runBlocking { api.delete("ya29.test", "gone") })
        assertTrue(runBlocking { api.delete("ya29.test", "g_2") })
    }

    @Test
    fun `구글 요청 한도 오류는 사유와 함께 안내된다`() {
        forceGoogleStatus = 403
        val api = googleApi()
        val win = Gcal.window("2026-12-02")
        try {
            runBlocking { api.list("ya29.test", win.timeMin, win.timeMax) }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: GoogleCalendarApi.GcalHttpException) {
            assertEquals(403, e.status)
            assertTrue(e.message!!.contains("한도"))
            assertTrue(e.message!!.contains("Rate Limit Exceeded"))
        }
    }

    @Test
    fun `구글 토큰 갱신 실패는 다시 연결 안내가 된다`() {
        // 이 서버의 /token 은 404 이므로 invalid_client 가 아니라 오류 응답으로 처리된다
        try {
            runBlocking { googleApi().refreshDeviceToken("cid", "rt") }
            org.junit.Assert.fail("예외가 나야 합니다")
        } catch (e: GoogleCalendarApi.GcalTokenError) {
            assertNotNull(e.message)
        }
    }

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
