package com.calendarmanager.calendar.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.14 실시간(WebSocket) **프로토콜 순수 부분** 검증.
 *
 * - WebSocket 프레임 인코딩/디코딩(마스킹·길이·조각난 수신)
 * - 핸드셰이크 키(RFC 6455 예제 벡터)
 * - phoenix 메시지 만들기/읽기(phx_join · heartbeat · phx_reply · system · postgres_changes)
 * - 재연결 지수 백오프, 메아리 판단
 */
class RealtimeProtocolTest {

    // ---------------------------- WebSocket 프레임 ----------------------------

    @Test
    fun `텍스트 프레임은_마스킹되어_보내고_서버처럼_풀어_읽는다`() {
        val bytes = WsFrame.text("""{"event":"phx_join"}""")
        // 0x81 = FIN + TEXT, 0x80 비트 = 클라이언트 마스킹
        assertEquals(0x81, bytes[0].toInt() and 0xFF)
        assertTrue("클라이언트 프레임은 마스킹되어야 한다", (bytes[1].toInt() and 0x80) != 0)

        val decoder = WsFrame.Decoder()
        decoder.feed(bytes)
        val frame = decoder.next()!!
        assertEquals(WsFrame.TEXT, frame.opcode)
        assertTrue(frame.fin)
        assertEquals("""{"event":"phx_join"}""", String(frame.payload, Charsets.UTF_8))
    }

    @Test
    fun `서버_프레임은_마스킹이_없어도_읽는다`() {
        val payload = """{"event":"postgres_changes"}""".toByteArray(Charsets.UTF_8)
        val bytes = WsFrame.encode(WsFrame.TEXT, payload, mask = false)
        val decoder = WsFrame.Decoder()
        decoder.feed(bytes)
        assertEquals(payload.toList(), decoder.next()!!.payload.toList())
    }

    @Test
    fun `한_바이트씩_나눠_들어와도_프레임을_모아_읽는다`() {
        val payload = "x".repeat(300).toByteArray(Charsets.UTF_8) // 126~65535 길이 경로
        val bytes = WsFrame.encode(WsFrame.TEXT, payload, mask = false)
        val decoder = WsFrame.Decoder()
        var frame: WsFrame.Frame? = null
        for (b in bytes) {
            decoder.feed(byteArrayOf(b))
            frame = frame ?: decoder.next()
        }
        assertEquals(300, frame!!.payload.size)
        assertEquals(String(payload, Charsets.UTF_8), String(frame.payload, Charsets.UTF_8))
    }

    @Test
    fun `두_프레임이_한번에_들어와도_순서대로_꺼낸다`() {
        val a = WsFrame.encode(WsFrame.TEXT, "a".toByteArray(), mask = false)
        val b = WsFrame.encode(WsFrame.PING, "p".toByteArray(), mask = false)
        val decoder = WsFrame.Decoder()
        decoder.feed(a + b)
        assertEquals("a", String(decoder.next()!!.payload))
        assertEquals(WsFrame.PING, decoder.next()!!.opcode)
        assertNull(decoder.next())
    }

    @Test
    fun `close_프레임에는_코드가_들어간다`() {
        val bytes = WsFrame.close(1000)
        val decoder = WsFrame.Decoder()
        decoder.feed(bytes)
        val frame = decoder.next()!!
        assertEquals(WsFrame.CLOSE, frame.opcode)
        assertEquals(2, frame.payload.size)
        assertEquals(1000, ((frame.payload[0].toInt() and 0xFF) shl 8) or (frame.payload[1].toInt() and 0xFF))
    }

    @Test(expected = RealtimeException::class)
    fun `너무_큰_프레임은_연결을_끊을_수_있게_예외로_알린다`() {
        val decoder = WsFrame.Decoder(maxPayload = 16)
        val bytes = WsFrame.encode(WsFrame.TEXT, ByteArray(32), mask = false)
        decoder.feed(bytes)
        decoder.next()
    }

    // ---------------------------- 핸드셰이크 ----------------------------

    @Test
    fun `핸드셰이크_키는_RFC_예제와_같다`() {
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", WebSocketHandshake.acceptFor("dGhlIHNhbXBsZSBub25jZQ=="))
    }

    @Test
    fun `핸드셰이크_요청에는_필수_머리말이_있다`() {
        val req = WebSocketHandshake.request("example.com", "/realtime/v1/websocket?apikey=k", "abc")
        assertTrue(req.startsWith("GET /realtime/v1/websocket?apikey=k HTTP/1.1\r\n"))
        assertTrue(req.contains("Host: example.com\r\n"))
        assertTrue(req.contains("Upgrade: websocket\r\n"))
        assertTrue(req.contains("Sec-WebSocket-Key: abc\r\n"))
        assertTrue(req.contains("Sec-WebSocket-Version: 13\r\n"))
        assertTrue(req.endsWith("\r\n\r\n"))
    }

    @Test
    fun `101_응답이_아니면_예외`() {
        try {
            WebSocketHandshake.verify("HTTP/1.1 403 Forbidden\r\n\r\n", "abc")
            error("예외가 필요하다")
        } catch (e: RealtimeException) {
            assertTrue(e.message!!.contains("403"))
        }
    }

    @Test
    fun `받은_accept_키가_다르면_예외`() {
        val key = "abc"
        try {
            WebSocketHandshake.verify(
                "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nSec-WebSocket-Accept: wrong\r\n\r\n",
                key,
            )
            error("예외가 필요하다")
        } catch (e: RealtimeException) {
            assertTrue(e.message!!.contains("키"))
        }
    }

    @Test
    fun `올바른_101_응답은_통과한다`() {
        val key = WebSocketHandshake.newKey()
        WebSocketHandshake.verify(
            "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Accept: ${WebSocketHandshake.acceptFor(key)}\r\n\r\n",
            key,
        )
    }

    // ---------------------------- 주소·주제 ----------------------------

    @Test
    fun `https_주소는_wss_실시간_주소로_바뀐다`() {
        val url = RealtimeProtocol.socketUrl("https://zzrgjdzybrjemkorrlmj.supabase.co/", "sb_publishable_x", "at-1")
        assertEquals(
            "wss://zzrgjdzybrjemkorrlmj.supabase.co/realtime/v1/websocket?apikey=sb_publishable_x&vsn=1.0.0&access_token=at-1",
            url,
        )
    }

    @Test
    fun `액세스_토큰이_없으면_주소에_넣지_않는다`() {
        val url = RealtimeProtocol.socketUrl("http://127.0.0.1:8080", "k", null)
        assertEquals("ws://127.0.0.1:8080/realtime/v1/websocket?apikey=k&vsn=1.0.0", url)
    }

    @Test
    fun `토큰에_특수문자가_있으면_인코딩한다`() {
        val url = RealtimeProtocol.socketUrl("https://h", "k", "a b+c")
        assertTrue(url.contains("access_token=a+b%2Bc"))
    }

    @Test
    fun `주제와_필터는_계정_행만_가리킨다`() {
        assertEquals(
            "realtime:public:secretary_state:user_id=eq.user-1",
            RealtimeProtocol.topic("secretary_state", "user-1"),
        )
        assertEquals("user_id=eq.user-1", RealtimeProtocol.filter("user-1"))
    }

    // ---------------------------- 메시지 ----------------------------

    @Test
    fun `phx_join_에는_주제와_postgres_changes_필터가_들어간다`() {
        val text = RealtimeProtocol.joinMessage("secretary_state", "user-1", "at-1", ref = "7")
        val obj = com.calendarmanager.calendar.core.json.Json.parseObjectOrNull(text)!!
        assertEquals("phx_join", obj.string("event"))
        assertEquals("7", obj.string("ref"))
        assertEquals("7", obj.string("join_ref"))
        assertEquals("realtime:public:secretary_state:user_id=eq.user-1", obj.string("topic"))
        assertEquals("at-1", obj.obj("payload")!!.string("access_token"))
        val change = obj.obj("payload")!!.obj("config")!!.arr("postgres_changes")!!.items.first()
                as com.calendarmanager.calendar.core.json.JsonValue.Obj
        assertEquals("*", change.string("event"))
        assertEquals("public", change.string("schema"))
        assertEquals("secretary_state", change.string("table"))
        assertEquals("user_id=eq.user-1", change.string("filter"))
    }

    @Test
    fun `heartbeat_는_phoenix_주제로_보낸다`() {
        val obj = com.calendarmanager.calendar.core.json.Json.parseObjectOrNull(
            RealtimeProtocol.heartbeatMessage("3"),
        )!!
        assertEquals("phoenix", obj.string("topic"))
        assertEquals("heartbeat", obj.string("event"))
        assertEquals("3", obj.string("ref"))
    }

    @Test
    fun `phx_reply_ok_는_구독_성공`() {
        val msg = RealtimeProtocol.parse(
            """{"ref":"1","event":"phx_reply","payload":{"status":"ok","response":{}},"topic":"realtime:public:secretary_state:user_id=eq.u"}""",
        )
        assertTrue(msg is RealtimeProtocol.Message.Joined)
    }

    @Test
    fun `phx_reply_error_는_구독_실패_사유를_담는다`() {
        val msg = RealtimeProtocol.parse(
            """{"event":"phx_reply","payload":{"status":"error","response":{"reason":"unauthorized"}},"topic":"t"}""",
        )
        val failed = msg as RealtimeProtocol.Message.JoinFailed
        assertEquals("unauthorized", failed.message)
    }

    @Test
    fun `system_오류는_서버_설명을_그대로_담는다`() {
        val msg = RealtimeProtocol.parse(
            """{"event":"system","payload":{"status":"error","message":"Unable to subscribe to changes with given parameters."},"topic":"t"}""",
        )
        assertEquals(
            "Unable to subscribe to changes with given parameters.",
            (msg as RealtimeProtocol.Message.JoinFailed).message,
        )
    }

    @Test
    fun `postgres_changes_에서_user_id와_updated_at을_꺼낸다`() {
        val msg = RealtimeProtocol.parse(
            """{"event":"postgres_changes","payload":{"data":{"record":{"user_id":"user-1","updated_at":"2026-12-18T00:10:00.000Z"}}},"topic":"t"}""",
        )
        val change = msg as RealtimeProtocol.Message.Change
        assertEquals("user-1", change.userId)
        assertEquals("2026-12-18T00:10:00.000Z", change.updatedAt)
    }

    @Test
    fun `postgres_changes_에서_record가_바로_와도_읽는다`() {
        val msg = RealtimeProtocol.parse(
            """{"event":"postgres_changes","payload":{"record":{"user_id":"u2","updated_at":"t2"}}}""",
        )
        assertEquals("t2", (msg as RealtimeProtocol.Message.Change).updatedAt)
    }

    @Test
    fun `JSON이_아니면_null`() {
        assertNull(RealtimeProtocol.parse("not json"))
        assertNull(RealtimeProtocol.parse(""))
    }

    // ---------------------------- 재연결·메아리 ----------------------------

    @Test
    fun `재연결_대기는_2_5초에서_두배씩_30초에서_멈춘다`() {
        assertEquals(2_500L, RealtimeProtocol.backoffMillis(1))
        assertEquals(5_000L, RealtimeProtocol.backoffMillis(2))
        assertEquals(10_000L, RealtimeProtocol.backoffMillis(3))
        assertEquals(20_000L, RealtimeProtocol.backoffMillis(4))
        assertEquals(30_000L, RealtimeProtocol.backoffMillis(5))
        assertEquals(30_000L, RealtimeProtocol.backoffMillis(9))
        assertEquals(0L, RealtimeProtocol.backoffMillis(0))
    }

    @Test
    fun `내가_올린_변경의_메아리는_당기지_않는다`() {
        assertFalse(
            RealtimeProtocol.shouldPull(
                changeUserId = "user-1",
                updatedAt = "2026-12-18T00:10:00.000Z",
                myUserId = "user-1",
                lastSyncedAt = "2026-12-18T00:10:00.000Z",
            ),
        )
    }

    @Test
    fun `다른_기기가_올린_변경은_당긴다`() {
        assertTrue(
            RealtimeProtocol.shouldPull(
                changeUserId = "user-1",
                updatedAt = "2026-12-18T00:11:00.000Z",
                myUserId = "user-1",
                lastSyncedAt = "2026-12-18T00:10:00.000Z",
            ),
        )
    }

    @Test
    fun `다른_계정_행이거나_로그인_전이면_당기지_않는다`() {
        assertFalse(RealtimeProtocol.shouldPull("other", "t2", "user-1", "t1"))
        assertFalse(RealtimeProtocol.shouldPull("user-1", "t2", "", "t1"))
    }

    @Test
    fun `updated_at_을_모르면_당긴다`() {
        assertTrue(RealtimeProtocol.shouldPull("user-1", "", "user-1", "t1"))
    }
}
