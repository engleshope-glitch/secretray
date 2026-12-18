package com.calendarmanager.calendar.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * v1.2.14 실시간 클라이언트가 **진짜 소켓**으로 Supabase Realtime 흉내 서버와
 * 핸드셰이크 → `phx_join` → `postgres_changes` 순서를 지나가는지 확인한다.
 *
 * 서버는 `WsFrame` 과 다른 방향(평문 프레임)으로 답하고, 클라이언트가 보낸 프레임은
 * [WsFrame.Decoder] 로 풀어(마스킹 해제) 안을 확인한다.
 *
 * 주의: 서버 코루틴이 `accept()` 에서 멈춰 있으면 테스트가 끝나지 않으므로,
 * 각 테스트는 끝날 때 `server.close()` 로 듣기 소켓을 닫아 준다.
 */
class RealtimeClientTest {

    private val servers = CopyOnWriteArrayList<ServerSocket>()

    @After
    fun tearDown() {
        for (s in servers) runCatching { s.close() }
        servers.clear()
    }

    private fun newServer(): ServerSocket {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 8_000
        servers.add(server)
        return server
    }

    private fun session(userId: String = "user-1") = AuthSession(
        accessToken = "at-1",
        refreshToken = "rt-1",
        userId = userId,
        email = "me@example.com",
        expiresAt = Long.MAX_VALUE,
    )

    /** 핸드셰이크를 받아 101 로 답한다. 받은 머리말을 돌려준다. */
    private fun handshake(socket: Socket): String {
        val input = socket.getInputStream()
        val head = readHead(input)
        val key = head.split("\r\n")
            .firstOrNull { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
            ?.substringAfter(':')?.trim().orEmpty()
        assertTrue("Sec-WebSocket-Key 가 없다: $head", key.isNotEmpty())
        val out = socket.getOutputStream()
        out.write(
            (
                "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: ${WebSocketHandshake.acceptFor(key)}\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII),
        )
        out.flush()
        return head
    }

    private fun readHead(input: InputStream): String {
        val out = ByteArrayOutputStream()
        var matched = 0
        val tail = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        while (out.size() < 8192) {
            val b = input.read()
            if (b < 0) break
            out.write(b)
            matched = if (b.toByte() == tail[matched]) matched + 1 else if (b.toByte() == tail[0]) 1 else 0
            if (matched == 4) break
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** 클라이언트가 보낸 다음 텍스트 프레임 본문(마스킹 풀어서). */
    private fun nextClientText(socket: Socket, decoder: WsFrame.Decoder, timeoutMs: Int): String? {
        socket.soTimeout = timeoutMs
        val buf = ByteArray(4096)
        while (true) {
            decoder.next()?.let { return String(it.payload, Charsets.UTF_8) }
            val n = try {
                socket.getInputStream().read(buf)
            } catch (e: java.net.SocketTimeoutException) {
                return null
            }
            if (n < 0) return null
            decoder.feed(buf, 0, n)
        }
    }

    private fun sendText(socket: Socket, text: String) {
        val out = socket.getOutputStream()
        out.write(WsFrame.encode(WsFrame.TEXT, text.toByteArray(Charsets.UTF_8), mask = false))
        out.flush()
    }

    private fun replyOk() =
        """{"ref":"1","event":"phx_reply","payload":{"status":"ok","response":{}},"topic":"t"}"""

    private fun change(updatedAt: String) =
        """{"event":"postgres_changes","payload":{"data":{"record":{"user_id":"user-1","updated_at":"$updatedAt"}}},"topic":"t"}"""

    // ------------------------------------------------------------------ 테스트

    @Test
    fun `구독하면_다른_기기의_변경을_받는다`() = runBlocking {
        val server = newServer()
        val statuses = CopyOnWriteArrayList<RealtimeStatus>()
        val changes = CopyOnWriteArrayList<String>()
        val joinSeen = CopyOnWriteArrayList<String>()
        var requestLine = ""

        val serverJob = launch(Dispatchers.IO) {
            runCatching {
                server.accept().use { socket ->
                    val head = handshake(socket)
                    requestLine = head.lineSequence().first()
                    val decoder = WsFrame.Decoder()
                    nextClientText(socket, decoder, 5_000)?.let { joinSeen.add(it) }
                    sendText(socket, replyOk())
                    sendText(socket, change("2026-12-18T00:10:00.000Z"))
                    delay(2_000)
                }
            }
        }

        val client = RealtimeClient(
            table = "secretary_state",
            url = { token ->
                "ws://${server.inetAddress.hostAddress}:${server.localPort}/realtime/v1/websocket" +
                    "?apikey=sb_publishable_test&vsn=1.0.0&access_token=$token"
            },
            connector = { url -> RealtimeConnector().connect(url) },
            onMessage = { message -> if (message is RealtimeProtocol.Message.Change) changes.add(message.updatedAt) },
            onStatus = { state -> statuses.add(state.status) },
            readTimeoutMs = 100,
            heartbeatMs = 60_000,
        )
        val job = launch(Dispatchers.IO) {
            client.run(shouldStop = { changes.isNotEmpty() }, credentials = { session() })
        }
        try {
            withTimeout(10_000) { while (changes.isEmpty()) delay(20) }
        } finally {
            job.cancel()
            serverJob.cancel()
            server.close()
        }

        assertEquals("2026-12-18T00:10:00.000Z", changes.first())
        assertTrue("구독 성공(LIVE) 상태가 있어야 한다: $statuses", statuses.contains(RealtimeStatus.LIVE))
        assertTrue(
            "실시간 주소로 붙어야 한다: $requestLine",
            requestLine.startsWith("GET /realtime/v1/websocket?apikey=sb_publishable_test&vsn=1.0.0&access_token=at-1"),
        )
        val join = joinSeen.first()
        assertTrue(join, join.contains("\"phx_join\""))
        assertTrue(join, join.contains("realtime:public:secretary_state:user_id=eq.user-1"))
        assertTrue(join, join.contains("\"filter\":\"user_id=eq.user-1\""))
        assertTrue(join, join.contains("\"access_token\":\"at-1\""))
    }

    @Test
    fun `구독이_거부되면_사유를_상태로_알리고_재연결한다`() = runBlocking {
        val server = newServer()
        val states = CopyOnWriteArrayList<RealtimeState>()
        val sleeps = CopyOnWriteArrayList<Long>()

        val serverJob = launch(Dispatchers.IO) {
            runCatching {
                server.accept().use { socket ->
                    handshake(socket)
                    nextClientText(socket, WsFrame.Decoder(), 5_000)
                    sendText(
                        socket,
                        """{"event":"system","payload":{"status":"error","message":"Unable to subscribe to changes with given parameters."},"topic":"t"}""",
                    )
                    delay(3_000)
                }
            }
        }

        val client = RealtimeClient(
            table = "secretary_state",
            url = { "ws://${server.inetAddress.hostAddress}:${server.localPort}/realtime/v1/websocket?apikey=k" },
            connector = { url -> RealtimeConnector().connect(url) },
            onMessage = { },
            onStatus = { state -> states.add(state) },
            readTimeoutMs = 100,
            heartbeatMs = 60_000,
            // 재연결 간격만 확인한다 — 실제로 기다리지 않는다(테스트 시간 절약).
            sleep = { ms -> sleeps.add(ms) },
        )
        val job = launch(Dispatchers.IO) {
            client.run(shouldStop = { sleeps.size >= 1 }, credentials = { session() })
        }
        try {
            withTimeout(10_000) { while (sleeps.isEmpty()) delay(20) }
        } finally {
            job.cancel()
            serverJob.cancel()
            server.close()
        }

        val error = states.last { it.status == RealtimeStatus.ERROR }
        assertTrue(error.message, error.message.contains("Unable to subscribe"))
        assertEquals(2_500L, sleeps.first())
    }

    @Test
    fun `서버가_닫으면_지수_백오프로_다시_붙는다`() = runBlocking {
        val server = newServer()
        val sleeps = CopyOnWriteArrayList<Long>()

        // 붙자마자 닫는 서버 — 재연결 간격만 본다(최대 10번 받는다).
        val serverJob = launch(Dispatchers.IO) {
            repeat(20) {
                val socket = try {
                    server.accept()
                } catch (e: Exception) {
                    return@launch
                }
                runCatching {
                    handshake(socket)
                    socket.close()
                }
            }
        }

        val client = RealtimeClient(
            table = "secretary_state",
            url = { "ws://${server.inetAddress.hostAddress}:${server.localPort}/realtime/v1/websocket?apikey=k" },
            connector = { url -> RealtimeConnector().connect(url) },
            onMessage = { },
            onStatus = { },
            readTimeoutMs = 100,
            heartbeatMs = 60_000,
            // 재연결 간격만 확인한다 — 실제로 기다리지 않는다(테스트 시간 절약).
            sleep = { ms -> sleeps.add(ms) },
        )
        val job = launch(Dispatchers.IO) {
            client.run(shouldStop = { sleeps.size >= 4 }, credentials = { session() })
        }
        try {
            withTimeout(30_000) { while (sleeps.size < 4) delay(20) }
        } finally {
            job.cancel()
            serverJob.cancel()
            server.close()
        }

        assertEquals(listOf(2_500L, 5_000L, 10_000L, 20_000L), sleeps.toList())
    }

    @Test
    fun `로그인_전이면_연결하지_않는다`() = runBlocking {
        var connected = false
        val client = RealtimeClient(
            table = "secretary_state",
            url = { "ws://127.0.0.1:1/x" },
            connector = {
                connected = true
                throw RealtimeException("부르면 안 된다")
            },
            onMessage = { },
            onStatus = { },
        )
        client.run(shouldStop = { false }, credentials = { null })
        assertTrue("로그인 전에는 연결하지 않는다", !connected)
    }
}
