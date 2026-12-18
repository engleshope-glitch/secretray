package com.todomanager.todo.data

import com.todomanager.todo.core.RealtimeState
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * v1.0.19 — TodoRealtime 이 **진짜 로컬 WebSocket 서버**와 함께
 *  · 6번을 넘겨도 포기하지 않고 계속 다시 붙는지(횟수 한도 제거),
 *  · reconnectNow() 를 부르면 백오프를 기다리지 않고 곧바로 다시 붙는지,
 *  · 이미 붙어 있으면 reconnectNow() 가 중복 연결하지 않는지,
 *  · stop() 하면 다시 붙지 않는지
 * 를 확인한다.
 */
class TodoRealtimeTest {

    private val servers = CopyOnWriteArrayList<ServerSocket>()
    private val clients = CopyOnWriteArrayList<OkHttpClient>()

    @After
    fun tearDown() {
        for (c in clients) {
            runCatching { c.dispatcher.executorService.shutdown() }
            runCatching { c.connectionPool.evictAll() }
        }
        clients.clear()
        for (s in servers) runCatching { s.close() }
        servers.clear()
    }

    /** 연결마다 [handler] 를 새 스레드에서 부르는 작은 WebSocket 흉내 서버. */
    private inner class WsTestServer(private val handler: (Socket, Int) -> Unit) : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { servers.add(it) }
        val connections = AtomicInteger(0)
        @Volatile private var closed = false
        val port: Int get() = server.localPort

        private val acceptThread = Thread {
            while (!closed) {
                val socket = try {
                    server.accept()
                } catch (e: Exception) {
                    break
                }
                val index = connections.incrementAndGet()
                Thread {
                    runCatching { handler(socket, index) }
                    runCatching { socket.close() }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            closed = true
            runCatching { server.close() }
        }
    }

    private fun handshake(socket: Socket) {
        val input = socket.getInputStream()
        val head = readHead(input)
        val key = head.lineSequence()
            .firstOrNull { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
            ?.substringAfter(':')?.trim().orEmpty()
        assertTrue("Sec-WebSocket-Key 가 없다: $head", key.isNotEmpty())
        val accept = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII)),
        )
        val out = socket.getOutputStream()
        out.write(
            (
                "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII),
        )
        out.flush()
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

    private fun sendText(socket: Socket, text: String) {
        val payload = text.toByteArray(Charsets.UTF_8)
        val out = socket.getOutputStream()
        if (payload.size < 126) {
            out.write(byteArrayOf(0x81.toByte(), payload.size.toByte()))
        } else {
            out.write(
                byteArrayOf(
                    0x81.toByte(), 126.toByte(),
                    (payload.size shr 8).toByte(), (payload.size and 0xFF).toByte(),
                ),
            )
        }
        out.write(payload)
        out.flush()
    }

    private fun newClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
        .also { clients.add(it) }

    private fun newRealtime(
        port: Int,
        states: MutableList<RealtimeState>,
        backoffMs: (Int) -> Long,
        client: OkHttpClient,
    ) = TodoRealtime(
        baseUrl = "http://127.0.0.1:$port",
        apiKey = "sb_publishable_test",
        table = "secretary_state",
        tokenProvider = { "tok-1" },
        userIdProvider = { "user-1" },
        listener = object : TodoRealtime.Listener {
            override fun onChanged() {}
            override fun onState(state: RealtimeState) {
                states.add(state)
            }
        },
        backoffMs = backoffMs,
        client = client,
    )

    private fun await(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("조건이 ${timeoutMs}ms 안에 만족되지 않았다", condition())
    }

    @Test
    fun `끊겨도 6번을 넘겨 멈추지 않고 계속 다시 붙는다`() {
        val states = CopyOnWriteArrayList<RealtimeState>()
        val server = WsTestServer { socket, index ->
            handshake(socket)
            if (index <= 6) {
                // 처음 6번은 서버가 구독을 거부(publication 꺼짐)하는 경우
                sendText(
                    socket,
                    """{"event":"system","payload":{"status":"error","message":"Unable to subscribe to changes with given parameters."}}""",
                )
            }
            Thread.sleep(15)
            runCatching { socket.close() }
        }
        val client = newClient()
        val realtime = newRealtime(server.port, states, backoffMs = { 5L }, client = client)
        try {
            realtime.start()
            // 예전(v1.0.18)에는 6번 뒤에 포기해 연결이 7번에서 멈췄다 — 지금은 10번을 넘어 계속 붙는다.
            await { server.connections.get() >= 10 }
            assertTrue("10번 넘게 다시 붙어야 한다: ${server.connections.get()}", server.connections.get() >= 10)
            assertFalse("포기(OFF) 상태가 나오면 안 된다: $states", states.contains(RealtimeState.OFF))
            val last = states.last()
            assertTrue("마지막 상태는 재시도 중이어야 한다: $last", last == RealtimeState.RETRYING || last == RealtimeState.CONNECTING)
            assertTrue("재연결 중 상태가 기록돼야 한다: $states", states.contains(RealtimeState.RETRYING))
        } finally {
            realtime.shutdown()
            server.close()
        }
    }

    @Test
    fun `네트워크가 돌아오면 백오프를 기다리지 않고 곧바로 다시 붙는다`() {
        val states = CopyOnWriteArrayList<RealtimeState>()
        val server = WsTestServer { socket, index ->
            handshake(socket)
            if (index == 1) {
                Thread.sleep(15)
                runCatching { socket.close() }
            } else {
                // 두 번째 연결은 열어 둔다(테스트가 끝날 때 정리).
                Thread.sleep(3_000)
                runCatching { socket.close() }
            }
        }
        val client = newClient()
        // 기본 백오프라면 60초를 기다려야 하는 상황 — reconnectNow() 가 기다리지 않고 붙어야 한다.
        val realtime = newRealtime(server.port, states, backoffMs = { 60_000L }, client = client)
        try {
            realtime.start()
            await { server.connections.get() >= 1 && states.contains(RealtimeState.RETRYING) }
            val before = server.connections.get()
            assertFalse("아직 두 번째 연결은 없어야 한다", server.connections.get() > before)

            val started = System.currentTimeMillis()
            realtime.reconnectNow()
            await(timeoutMs = 3_000) { server.connections.get() >= before + 1 }
            val elapsed = System.currentTimeMillis() - started
            assertTrue("즉시 다시 붙어야 한다(걸린 시간 ${elapsed}ms)", elapsed < 2_000)
        } finally {
            realtime.shutdown()
            server.close()
        }
    }

    @Test
    fun `이미 붙어 있으면 reconnectNow 는 중복 연결하지 않는다`() {
        val states = CopyOnWriteArrayList<RealtimeState>()
        val server = WsTestServer { socket, _ ->
            handshake(socket)
            sendText(
                socket,
                """{"ref":"1","event":"phx_reply","payload":{"status":"ok","response":{}},"topic":"t"}""",
            )
            // 연결을 열어 둔 채 클라이언트가 닫을 때까지 기다린다.
            Thread.sleep(3_000)
            runCatching { socket.close() }
        }
        val client = newClient()
        val realtime = newRealtime(server.port, states, backoffMs = { 5L }, client = client)
        try {
            realtime.start()
            await { states.contains(RealtimeState.LIVE) }
            realtime.reconnectNow()
            Thread.sleep(250)
            assertEquals("이미 붙어 있으면 새 연결을 만들지 않는다", 1, server.connections.get())
        } finally {
            realtime.shutdown()
            server.close()
        }
    }

    @Test
    fun `stop 하면 다시 붙지 않는다`() {
        val states = CopyOnWriteArrayList<RealtimeState>()
        val server = WsTestServer { socket, _ ->
            handshake(socket)
            Thread.sleep(10)
            runCatching { socket.close() }
        }
        val client = newClient()
        val realtime = newRealtime(server.port, states, backoffMs = { 10L }, client = client)
        try {
            realtime.start()
            await { server.connections.get() >= 2 }
            realtime.stop()
            val afterStop = server.connections.get()
            Thread.sleep(250)
            assertEquals("stop 뒤에는 다시 붙지 않는다", afterStop, server.connections.get())
            assertEquals(RealtimeState.OFF, states.last())
        } finally {
            realtime.shutdown()
            server.close()
        }
    }
}
