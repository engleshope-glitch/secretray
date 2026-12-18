package com.calendarmanager.calendar.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 소켓을 여는 방법 — 테스트에서 가짜 서버(127.0.0.1)로 바꿔 끼운다.
 * 실제 앱은 [SecureSocketOpener] 를 쓴다.
 */
fun interface SocketOpener {
    fun open(host: String, port: Int, secure: Boolean, timeoutMs: Int): Socket
}

/** 기본 소켓 — `wss` 면 TLS(호스트 이름 검증 포함), `ws` 면 평문. */
object SecureSocketOpener : SocketOpener {
    override fun open(host: String, port: Int, secure: Boolean, timeoutMs: Int): Socket {
        val plain = Socket()
        plain.tcpNoDelay = true
        plain.connect(InetSocketAddress(host, port), timeoutMs)
        if (!secure) return plain
        return try {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(plain, host, port, true) as SSLSocket
            ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            ssl.startHandshake()
            ssl
        } catch (e: Exception) {
            runCatching { plain.close() }
            throw e
        }
    }
}

/**
 * 붙은 WebSocket 하나 — 텍스트 보내기, 프레임 읽기, 닫기.
 *
 * 읽기는 **블로킹**이다([read] 의 `timeoutMs` 만큼 기다렸다가 null). 하트비트를 보내야 하므로
 * 읽기 타임아웃을 짧게 잡고 그 사이사이 시계를 본다([RealtimeClient]).
 */
class RealtimeConnection(
    private val socket: Socket,
    private val input: InputStream,
    private val output: OutputStream,
    private val decoder: WsFrame.Decoder = WsFrame.Decoder(),
) : Closeable {

    private val writeLock = Any()

    fun send(text: String) = sendRaw(WsFrame.text(text))

    fun sendPong(payload: ByteArray) = sendRaw(WsFrame.pong(payload))

    private fun sendRaw(bytes: ByteArray) {
        synchronized(writeLock) {
            output.write(bytes)
            output.flush()
        }
    }

    /**
     * 프레임 하나. `timeoutMs` 안에 아무것도 안 오면 null.
     * 서버가 닫으면 [RealtimeException] — 부르는 쪽이 재연결한다.
     */
    fun read(timeoutMs: Int): WsFrame.Frame? {
        val chunk = ByteArray(8 * 1024)
        while (true) {
            decoder.next()?.let { return it }
            socket.soTimeout = timeoutMs
            val n = try {
                input.read(chunk)
            } catch (e: SocketTimeoutException) {
                return null
            } catch (e: Exception) {
                throw RealtimeException("실시간 연결이 끊겼어요", e)
            }
            if (n < 0) throw RealtimeException("실시간 연결이 끊겼어요")
            if (n == 0) continue
            decoder.feed(chunk, 0, n)
        }
    }

    override fun close() {
        runCatching { sendRaw(WsFrame.close()) }
        runCatching { socket.close() }
    }
}

/** 주소 하나로 WebSocket 을 열고 핸드셰이크까지 끝낸다. */
class RealtimeConnector(
    private val opener: SocketOpener = SecureSocketOpener,
    private val timeoutMs: Int = 15_000,
) {

    fun connect(url: String): RealtimeConnection {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            throw RealtimeException("실시간 주소가 올바르지 않아요", e)
        }
        val secure = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val host = uri.host ?: throw RealtimeException("실시간 주소에 호스트가 없어요")
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
        val target = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val hostHeader = if ((secure && port == 443) || (!secure && port == 80)) host else "$host:$port"

        val socket = try {
            opener.open(host, port, secure, timeoutMs)
        } catch (e: Exception) {
            throw RealtimeException("실시간 서버에 붙지 못했어요", e)
        }
        try {
            val key = WebSocketHandshake.newKey()
            val out = socket.getOutputStream()
            out.write(WebSocketHandshake.request(hostHeader, target, key).toByteArray(Charsets.US_ASCII))
            out.flush()
            val input = socket.getInputStream()
            val head = readHead(input)
            WebSocketHandshake.verify(head, key)
            return RealtimeConnection(socket, input, out)
        } catch (e: RealtimeException) {
            runCatching { socket.close() }
            throw e
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw RealtimeException("실시간 핸드셰이크에 실패했어요", e)
        }
    }

    /** `\r\n\r\n` 까지 머리말만 읽는다(8KiB 상한). */
    private fun readHead(input: InputStream): String {
        val out = java.io.ByteArrayOutputStream(1024)
        var matched = 0
        val tail = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        while (out.size() < 8 * 1024) {
            val b = input.read()
            if (b < 0) throw RealtimeException("실시간 서버가 응답 없이 끊었어요")
            out.write(b)
            matched = if (b.toByte() == tail[matched]) matched + 1 else if (b.toByte() == tail[0]) 1 else 0
            if (matched == 4) return out.toString(Charsets.UTF_8.name())
        }
        throw RealtimeException("실시간 응답 머리말이 너무 길어요")
    }
}

/**
 * Supabase Realtime 구독 하나 — 붙고, 구독하고, 하트비트를 보내고, 끊기면 지수 백오프로 다시 붙는다.
 *
 * 앱이 **포그라운드(로그인 상태)** 일 때만 돈다([run] 의 `shouldStop`). 받은 변경은
 * [onMessage] 로 넘기고, 연결 상태는 [onStatus] 로 알린다. 실제로 일정을 당기는 것은 부르는 쪽
 * ([CalendarRepository]) 이 한다 — 이 클래스는 "바뀌었다"만 전한다.
 */
class RealtimeClient(
    private val table: String,
    private val url: (accessToken: String) -> String,
    private val connector: (String) -> RealtimeConnection,
    private val onMessage: (RealtimeProtocol.Message) -> Unit,
    private val onStatus: (RealtimeState) -> Unit,
    private val heartbeatMs: Long = RealtimeProtocol.HEARTBEAT_MS,
    /** 읽기 타임아웃 — 이 간격마다 하트비트·중단 여부를 확인한다. */
    private val readTimeoutMs: Int = 1_000,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    /**
     * 중단될 때까지 계속 돈다. [credentials] 가 null 이면(로그아웃) 곧바로 끝난다.
     * 취소되면 [CancellationException] 이 그대로 올라간다.
     */
    suspend fun run(
        shouldStop: () -> Boolean,
        credentials: suspend () -> AuthSession?,
    ) {
        var attempt = 0
        while (!shouldStop()) {
            val session = credentials()
            if (session == null) {
                onStatus(RealtimeState(RealtimeStatus.OFF))
                return
            }
            onStatus(RealtimeState(RealtimeStatus.CONNECTING))
            val conn = try {
                connector(url(session.accessToken))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (shouldStop()) return
                attempt += 1
                onStatus(RealtimeState(RealtimeStatus.ERROR, messageOf(e)))
                sleep(RealtimeProtocol.backoffMillis(attempt))
                continue
            }

            val joined = try {
                sessionLoop(conn, session, shouldStop)
            } catch (e: CancellationException) {
                runCatching { conn.close() }
                throw e
            } catch (e: Exception) {
                // 끊김·서버 닫힘·프레임 오류는 모두 "다시 붙는다"로 처리한다.
                if (e is RealtimeException && e.message.isNullOrBlank().not()) lastError = e.message!!
                false
            } finally {
                runCatching { conn.close() }
            }
            if (shouldStop()) return
            attempt = if (joined) 1 else attempt + 1
            onStatus(RealtimeState(RealtimeStatus.ERROR, lastError))
            sleep(RealtimeProtocol.backoffMillis(attempt))
        }
    }

    /** 방금 세션에서 남긴 안내 문구(재연결 대기 중 화면에 보여 준다). */
    private var lastError: String = "실시간 연결이 끊겨 다시 붙는 중이에요"

    /** 붙은 연결 하나에서 구독이 끝날 때까지(끊김·실패) 돈다. 구독이 붙었으면 true. */
    private suspend fun sessionLoop(
        conn: RealtimeConnection,
        session: AuthSession,
        shouldStop: () -> Boolean,
    ): Boolean {
        var ref = 1L
        var joined = false
        conn.send(RealtimeProtocol.joinMessage(table, session.userId, session.accessToken, ref = ref.toString()))
        var lastBeat = now()
        val text = java.io.ByteArrayOutputStream()
        var pendingOpcode = -1

        while (!shouldStop()) {
            val frame = conn.read(readTimeoutMs)
            if (frame == null) {
                val t = now()
                if (t - lastBeat >= heartbeatMs) {
                    ref += 1
                    conn.send(RealtimeProtocol.heartbeatMessage(ref.toString()))
                    lastBeat = t
                }
                continue
            }
            when (frame.opcode) {
                WsFrame.PING -> conn.sendPong(frame.payload)
                WsFrame.PONG -> Unit
                WsFrame.CLOSE -> {
                    lastError = "실시간 연결이 서버에서 닫혔어요"
                    return joined
                }

                WsFrame.BINARY -> Unit
                else -> {
                    // 텍스트 프레임(조각이면 이어 붙인다)
                    if (frame.opcode == WsFrame.CONTINUATION && pendingOpcode < 0) continue
                    if (pendingOpcode < 0) pendingOpcode = frame.opcode
                    text.write(frame.payload)
                    if (!frame.fin) continue
                    val body = text.toString(Charsets.UTF_8.name())
                    text.reset()
                    pendingOpcode = -1
                    when (val msg = RealtimeProtocol.parse(body)) {
                        is RealtimeProtocol.Message.Joined -> {
                            joined = true
                            lastBeat = now()
                            onStatus(RealtimeState(RealtimeStatus.LIVE, liveSince = now()))
                            onMessage(msg)
                        }

                        is RealtimeProtocol.Message.JoinFailed -> {
                            lastError = msg.message.ifBlank { "실시간 구독을 열지 못했어요" }
                            return joined
                        }

                        is RealtimeProtocol.Message.Change -> onMessage(msg)
                        is RealtimeProtocol.Message.Other -> onMessage(msg)
                        null -> Unit
                    }
                }
            }
        }
        return joined
    }

    private fun messageOf(e: Exception): String =
        (e as? RealtimeException)?.message ?: "실시간 연결에 실패했어요(${e.javaClass.simpleName})"
}
