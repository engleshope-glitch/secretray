package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

/**
 * Supabase Realtime(피닉스 채널) 프로토콜의 **순수 부분** — v1.2.14.
 *
 * 일정수첩(웹)이 쓰는 `wss://{프로젝트}/realtime/v1/websocket` 중계를 그대로 따른다.
 * 이 파일에는 소켓·안드로이드 의존이 없어 JVM 단위 테스트로 전부 검증한다.
 *
 * 흐름
 *  1. WebSocket 핸드셰이크(`GET …/realtime/v1/websocket?apikey=…&vsn=1.0.0&access_token=…`)
 *  2. `phx_join` — 주제(`realtime:public:secretary_state:user_id=eq.{uid}`)와
 *     `postgres_changes` 필터(`user_id=eq.{uid}`)를 보낸다.
 *  3. 25초마다 `heartbeat`.
 *  4. 상대 기기가 올린 행이 바뀌면 `postgres_changes` 이벤트가 `record.user_id`·`record.updated_at` 과 함께 온다.
 */
object RealtimeProtocol {

    /** 일정수첩(웹)과 같은 프로토콜 판. */
    const val VSN = "1.0.0"

    /** Supabase Realtime WebSocket 경로. */
    const val PATH = "/realtime/v1/websocket"

    /** 하트비트 간격(웹 v1.12 와 같다). */
    const val HEARTBEAT_MS = 25_000L

    /** 재연결 첫 대기(웹과 같다) — 2.5초에서 두 배씩 늘려 30초에서 멈춘다. */
    const val FIRST_BACKOFF_MS = 2_500L

    /** 재연결 최대 대기. */
    const val MAX_BACKOFF_MS = 30_000L

    /** 한 프레임으로 받아들일 최대 크기(1MiB) — 넘으면 연결을 끊는다. */
    const val MAX_PAYLOAD = 1 shl 20

    /** 주제 이름 — 테이블·필터를 그대로 담는다. */
    fun topic(table: String, userId: String): String = "realtime:public:$table:user_id=eq.$userId"

    fun filter(userId: String): String = "user_id=eq.$userId"

    /**
     * `https://host` → `wss://host/realtime/v1/websocket?apikey=…&vsn=1.0.0&access_token=…`
     * (http 로 준 주소는 ws 로 바꾼다 — 테스트·사내 서버용)
     */
    fun socketUrl(baseUrl: String, apiKey: String, accessToken: String? = null): String {
        var base = baseUrl.trim().trimEnd('/')
        base = when {
            base.startsWith("https://", ignoreCase = true) -> "wss://" + base.substring(8)
            base.startsWith("http://", ignoreCase = true) -> "ws://" + base.substring(7)
            else -> base
        }
        val sb = StringBuilder(base)
        sb.append(PATH)
        sb.append("?apikey=").append(enc(apiKey))
        sb.append("&vsn=").append(VSN)
        if (!accessToken.isNullOrEmpty()) sb.append("&access_token=").append(enc(accessToken))
        return sb.toString()
    }

    /** `phx_join` — 이 계정의 이 테이블 행만 받는다. */
    fun joinMessage(table: String, userId: String, accessToken: String, ref: String = "1"): String {
        val change = JsonValue.Obj.of(
            "event" to JsonValue.Str("*"),
            "schema" to JsonValue.Str("public"),
            "table" to JsonValue.Str(table),
            "filter" to JsonValue.Str(filter(userId)),
        )
        val config = JsonValue.Obj.of("postgres_changes" to JsonValue.Arr().add(change))
        val payload = JsonValue.Obj.of(
            "access_token" to JsonValue.Str(accessToken),
            "config" to config,
        )
        return Json.encode(
            JsonValue.Obj.of(
                "topic" to JsonValue.Str(topic(table, userId)),
                "event" to JsonValue.Str("phx_join"),
                "payload" to payload,
                "ref" to JsonValue.Str(ref),
                "join_ref" to JsonValue.Str(ref),
            ),
        )
    }

    /** `heartbeat` — 피닉스 소켓이 살아 있는지 25초마다 알린다. */
    fun heartbeatMessage(ref: String): String = Json.encode(
        JsonValue.Obj.of(
            "topic" to JsonValue.Str("phoenix"),
            "event" to JsonValue.Str("heartbeat"),
            "payload" to JsonValue.Obj(),
            "ref" to JsonValue.Str(ref),
        ),
    )

    /** 서버가 보낸 한 통. */
    sealed class Message {
        /** `phx_reply{status:ok}` — 구독이 붙었다. */
        data class Joined(val topic: String) : Message()

        /** 구독 실패(`phx_reply{status:error}` · `system{status:error}` · `phx_error`). */
        data class JoinFailed(val topic: String, val message: String) : Message()

        /** 이 계정의 행이 바뀌었다. */
        data class Change(val userId: String, val updatedAt: String) : Message()

        /** 그 밖의 이벤트(하트비트 응답 등). */
        data class Other(val event: String) : Message()
    }

    /** 한 통을 읽는다. JSON 이 아니면 null. */
    fun parse(text: String): Message? {
        val obj = Json.parseObjectOrNull(text) ?: return null
        val event = obj.string("event").orEmpty()
        val payload = obj.obj("payload")
        val topic = obj.string("topic").orEmpty()
        return when (event) {
            "phx_reply" -> {
                if (payload?.string("status") == "ok") {
                    Message.Joined(topic)
                } else {
                    Message.JoinFailed(topic, payload?.string("message").orEmpty().ifEmpty { reasonOf(payload) })
                }
            }

            "phx_error" -> Message.JoinFailed(topic, "실시간 채널 오류")

            "system" -> {
                if (payload?.string("status") == "ok") {
                    Message.Other("system")
                } else {
                    Message.JoinFailed(
                        topic,
                        payload?.string("message").orEmpty().ifEmpty { "실시간 구독을 열지 못했어요" },
                    )
                }
            }

            "postgres_changes" -> {
                val record = payload?.obj("record") ?: payload?.obj("data")?.obj("record")
                val uid = record?.string("user_id").orEmpty()
                if (uid.isEmpty()) Message.Other("postgres_changes") else Message.Change(uid, record?.string("updated_at").orEmpty())
            }

            else -> Message.Other(event)
        }
    }

    /**
     * 이 알림으로 서버에서 당겨야 하는가 — v1.2.14.
     *
     * - 내 계정 행이 아니면 당기지 않는다(필터가 걸려 있지만 한 번 더 거른다).
     * - `updated_at` 이 마지막으로 맞춘 값과 같으면 **내가 올린 변경의 메아리**라 당기지 않는다(무한 고리 방지).
     * - 로그인 정보가 없으면 당기지 않는다.
     */
    fun shouldPull(
        changeUserId: String,
        updatedAt: String,
        myUserId: String,
        lastSyncedAt: String?,
    ): Boolean {
        if (myUserId.isEmpty()) return false
        if (changeUserId.isNotEmpty() && changeUserId != myUserId) return false
        val known = lastSyncedAt.orEmpty()
        if (updatedAt.isNotEmpty() && known.isNotEmpty() && updatedAt == known) return false
        return true
    }

    private fun reasonOf(payload: JsonValue.Obj?): String {
        val response = payload?.obj("response")
        return response?.string("reason").orEmpty()
            .ifEmpty { response?.string("message").orEmpty() }
            .ifEmpty { "실시간 구독을 열지 못했어요" }
    }

    /**
     * 재연결 대기 시간 — 2.5s, 5s, 10s, 20s, 30s, 30s… (지수 백오프, 30초 상한).
     * [attempt] 는 1부터(첫 실패).
     */    fun backoffMillis(attempt: Int): Long {
        if (attempt <= 0) return 0L
        var delay = FIRST_BACKOFF_MS
        var i = 1
        while (i < attempt) {
            delay *= 2
            if (delay >= MAX_BACKOFF_MS) return MAX_BACKOFF_MS
            i++
        }
        return minOf(delay, MAX_BACKOFF_MS)
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}

/**
 * WebSocket 프레임(RFC 6455) — 보내기와 받기.
 *
 * Supabase Realtime 은 **텍스트 프레임**만 쓰지만, 연결 유지용 `ping`/`pong`, `close`,
 * 그리고 큰 메시지의 조각(`continuation`)까지 다룬다.
 */
object WsFrame {

    const val CONTINUATION = 0x0
    const val TEXT = 0x1
    const val BINARY = 0x2
    const val CLOSE = 0x8
    const val PING = 0x9
    const val PONG = 0xA

    data class Frame(val fin: Boolean, val opcode: Int, val payload: ByteArray) {
        // data class + ByteArray 는 equals 가 참조 비교라 테스트에서 내용으로 비교하려고 직접 정의한다.
        override fun equals(other: Any?): Boolean =
            other is Frame && other.fin == fin && other.opcode == opcode && other.payload.contentEquals(payload)

        override fun hashCode(): Int = (fin.hashCode() * 31 + opcode) * 31 + payload.contentHashCode()
    }

    /** 클라이언트가 보내는 프레임은 **반드시 마스킹**한다(서버가 마스킹된 프레임만 받는다). */
    fun encode(opcode: Int, payload: ByteArray, mask: Boolean = true, fin: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 14)
        out.write((if (fin) 0x80 else 0x00) or (opcode and 0x0F))
        val maskBit = if (mask) 0x80 else 0x00
        val n = payload.size
        when {
            n < 126 -> out.write(maskBit or n)
            n < 65536 -> {
                out.write(maskBit or 126)
                out.write((n ushr 8) and 0xFF)
                out.write(n and 0xFF)
            }

            else -> {
                out.write(maskBit or 127)
                for (shift in intArrayOf(56, 48, 40, 32, 24, 16, 8, 0)) {
                    out.write(((n.toLong() ushr shift) and 0xFF).toInt())
                }
            }
        }
        if (mask) {
            val key = ByteArray(4) { (it * 37 + 11).toByte() }
            out.write(key)
            for (i in payload.indices) out.write((payload[i].toInt() xor key[i % 4].toInt()) and 0xFF)
        } else {
            out.write(payload)
        }
        return out.toByteArray()
    }

    fun text(text: String): ByteArray = encode(TEXT, text.toByteArray(Charsets.UTF_8))

    fun pong(payload: ByteArray): ByteArray = encode(PONG, payload)

    fun close(code: Int = 1000, reason: String = ""): ByteArray {
        val body = reason.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(2 + body.size)
        payload[0] = ((code ushr 8) and 0xFF).toByte()
        payload[1] = (code and 0xFF).toByte()
        body.copyInto(payload, 2)
        return encode(CLOSE, payload)
    }

    /**
     * 받은 바이트를 모아 **완전한 프레임만** 꺼낸다.
     * TCP 는 프레임 경계를 지켜 주지 않으므로 조각나 들어와도 이어 붙인다.
     */
    class Decoder(private val maxPayload: Int = RealtimeProtocol.MAX_PAYLOAD) {

        private val buffer = ByteArrayOutputStream(8 * 1024)
        private val ready = ArrayDeque<Frame>()

        /** [count] 바이트를 더한다. */
        fun feed(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size) {
            buffer.write(bytes, offset, count)
        }

        /** 모은 것에서 프레임 하나. 아직 모자라면 null. */
        fun next(): Frame? {
            if (ready.isNotEmpty()) return ready.removeFirst()
            var data = buffer.toByteArray()
            var pos = 0
            while (true) {
                val parsed = parseAt(data, pos) ?: break
                if (parsed.consumed <= 0) break // 안전장치(무한 고리 방지)
                ready.addLast(parsed.frame)
                pos += parsed.consumed
            }
            if (pos > 0) {
                buffer.reset()
                buffer.write(data, pos, data.size - pos)
            }
            return ready.removeFirstOrNull()
        }

        private class Parsed(val frame: Frame, val consumed: Int)

        private fun parseAt(data: ByteArray, start: Int): Parsed? {
            if (data.size - start < 2) return null
            val b0 = data[start].toInt() and 0xFF
            val b1 = data[start + 1].toInt() and 0xFF
            val fin = (b0 and 0x80) != 0
            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var length = (b1 and 0x7F).toLong()
            var pos = start + 2
            if (length == 126L) {
                if (data.size - pos < 2) return null
                length = (((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)).toLong()
                pos += 2
            } else if (length == 127L) {
                if (data.size - pos < 8) return null
                var v = 0L
                for (i in 0 until 8) v = (v shl 8) or (data[pos + i].toLong() and 0xFF)
                length = v
                pos += 8
            }
            if (length < 0 || length > maxPayload) throw RealtimeException("실시간 메시지가 너무 커요($length 바이트)")
            val maskKey = if (masked) {
                if (data.size - pos < 4) return null
                val key = data.copyOfRange(pos, pos + 4)
                pos += 4
                key
            } else {
                null
            }
            val n = length.toInt()
            if (data.size - pos < n) return null
            val payload = data.copyOfRange(pos, pos + n)
            pos += n
            if (maskKey != null) {
                for (i in payload.indices) payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
            return Parsed(Frame(fin, opcode, payload), pos - start)
        }
    }
}

/**
 * WebSocket 핸드셰이크(RFC 6455 §4) — 보낼 요청과 받은 응답의 확인.
 */
object WebSocketHandshake {

    private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    /** 무작위 `Sec-WebSocket-Key` 하나. */
    fun newKey(): String {
        val raw = ByteArray(16)
        java.util.Random().nextBytes(raw)
        return Base64.getEncoder().encodeToString(raw)
    }

    /** 서버가 돌려줘야 하는 `Sec-WebSocket-Accept` 값. */
    fun acceptFor(key: String): String {
        val sha1 = MessageDigest.getInstance("SHA-1")
        val digest = sha1.digest((key.trim() + GUID).toByteArray(Charsets.US_ASCII))
        return Base64.getEncoder().encodeToString(digest)
    }

    /** 보낼 요청 머리말. [host] 는 포트가 기본값이 아니면 `host:port`. */
    fun request(host: String, pathWithQuery: String, key: String): String = buildString {
        append("GET ").append(pathWithQuery).append(" HTTP/1.1\r\n")
        append("Host: ").append(host).append("\r\n")
        append("Upgrade: websocket\r\n")
        append("Connection: Upgrade\r\n")
        append("Sec-WebSocket-Key: ").append(key).append("\r\n")
        append("Sec-WebSocket-Version: 13\r\n")
        append("Sec-WebSocket-Protocol: phoenix\r\n")
        append("\r\n")
    }

    /**
     * 응답 머리말을 확인한다. 101 + `Upgrade: websocket` + 키가 맞는 `Sec-WebSocket-Accept` 여야 한다.
     * 아니면 [RealtimeException].
     */
    fun verify(head: String, key: String) {
        val lines = head.split("\r\n").filter { it.isNotEmpty() }
        val statusLine = lines.firstOrNull().orEmpty()
        val code = statusLine.split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        if (code != 101) throw RealtimeException("실시간 연결을 열지 못했어요(HTTP $code)")
        val headers = lines.drop(1).associate { line ->
            val idx = line.indexOf(':')
            if (idx < 0) line.trim().lowercase() to "" else
                line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
        }
        if (headers["upgrade"]?.lowercase()?.contains("websocket") != true) {
            throw RealtimeException("실시간 연결 응답이 올바르지 않아요(Upgrade 없음)")
        }
        val accept = headers["sec-websocket-accept"].orEmpty()
        if (accept.isNotEmpty() && accept != acceptFor(key)) {
            throw RealtimeException("실시간 연결 응답이 올바르지 않아요(키 불일치)")
        }
    }
}

/** 실시간 연결에서 생긴 문제. 화면에는 [message] 만 보여 준다. */
class RealtimeException(message: String, cause: Throwable? = null) : Exception(message, cause)
