package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.18 실시간(WebSocket) 규격 — 웹 일정수첩 v1.38 과 같은 주소·채널·메시지를 쓰는지.
 *
 *   · 주소: `wss://…/realtime/v1/websocket?apikey=…&vsn=1.0.0&access_token=…`
 *   · 채널: `realtime:public:secretary_state:user_id=eq.{uid}` + postgres_changes 필터
 *   · 하트비트: `{ topic: phoenix, event: heartbeat }`
 *   · 재연결: 2.5s → 5s → 10s → 20s → 40s → 60s → 60s … (상한 60초, 횟수 제한 없음 — v1.0.19)
 *   · 서버 메시지 해석: 붙음(ok) · 거부(error) · 이 계정 줄 변경(INSERT/UPDATE/DELETE)
 */
class RealtimeProtocolTest {

    private val table = "secretary_state"
    private val uid = "11111111-2222-4333-8444-555555555555"

    // ------------------------------ 주소 · 채널 ------------------------------

    @Test
    fun `https 주소를 wss realtime 주소로 바꾼다`() {
        val url = RealtimeProtocol.websocketUrl("https://zzrgjdzybrjemkorrlmj.supabase.co", "key-1", "tok-2")
        assertEquals(
            "wss://zzrgjdzybrjemkorrlmj.supabase.co/realtime/v1/websocket?apikey=key-1&vsn=1.0.0&access_token=tok-2",
            url,
        )
    }

    @Test
    fun `끝 슬래시가 있어도 같은 주소이고 http 는 ws 로 바뀐다`() {
        assertEquals(
            "wss://p.supabase.co/realtime/v1/websocket?apikey=k&vsn=1.0.0&access_token=t",
            RealtimeProtocol.websocketUrl("https://p.supabase.co/", "k", "t"),
        )
        assertEquals(
            "ws://localhost:54321/realtime/v1/websocket?apikey=k&vsn=1.0.0&access_token=t",
            RealtimeProtocol.websocketUrl("http://localhost:54321", "k", "t"),
        )
    }

    @Test
    fun `채널 이름은 테이블과 user_id 필터를 담는다`() {
        assertEquals("realtime:public:secretary_state:user_id=eq.$uid", RealtimeProtocol.topic(table, uid))
    }

    @Test
    fun `참여 메시지는 phx_join 과 postgres_changes 설정을 담는다`() {
        val text = RealtimeProtocol.joinMessage(table, uid, "tok", "7")
        val obj = Json.parseObjectOrNull(text)!!
        assertEquals("realtime:public:secretary_state:user_id=eq.$uid", obj.string("topic"))
        assertEquals("phx_join", obj.string("event"))
        assertEquals("7", obj.string("ref"))
        assertEquals("7", obj.string("join_ref"))
        assertEquals("tok", obj.obj("payload")!!.string("access_token"))
        val changes = obj.obj("payload")!!.obj("config")!!.arr("postgres_changes")!!
        assertEquals(1, changes.size)
        val change = changes.items[0] as JsonValue.Obj
        assertEquals("*", change.string("event"))
        assertEquals("public", change.string("schema"))
        assertEquals(table, change.string("table"))
        assertEquals("user_id=eq.$uid", change.string("filter"))
    }

    @Test
    fun `하트비트는 phoenix 토픽으로 보낸다`() {
        val obj = Json.parseObjectOrNull(RealtimeProtocol.heartbeatMessage("9"))!!
        assertEquals("phoenix", obj.string("topic"))
        assertEquals("heartbeat", obj.string("event"))
        assertEquals("9", obj.string("ref"))
        assertEquals(0, obj.obj("payload")!!.size)
    }

    // ------------------------------ 재연결 ------------------------------

    @Test
    fun `백오프는 2_5초에서 두 배씩 늘어 60초에서 멈춘다`() {
        assertEquals(0L, RealtimeProtocol.backoffMs(0))
        assertEquals(2_500L, RealtimeProtocol.backoffMs(1))
        assertEquals(5_000L, RealtimeProtocol.backoffMs(2))
        assertEquals(10_000L, RealtimeProtocol.backoffMs(3))
        assertEquals(20_000L, RealtimeProtocol.backoffMs(4))
        assertEquals(40_000L, RealtimeProtocol.backoffMs(5))
        assertEquals(60_000L, RealtimeProtocol.backoffMs(6))
        assertEquals(60_000L, RealtimeProtocol.backoffMs(7))
        assertEquals(60_000L, RealtimeProtocol.backoffMs(20))
    }

    @Test
    fun `재연결 횟수 한도가 없다 - 아주 큰 시도 번호에도 60초 간격을 돌려준다`() {
        assertEquals(60_000L, RealtimeProtocol.backoffMs(100))
        assertEquals(60_000L, RealtimeProtocol.backoffMs(1_000_000))
        assertEquals(60_000L, RealtimeProtocol.BACKOFF_MAX_MS)
    }

    @Test
    fun `조용한 시간이 기준을 넘으면 다시 붙는다`() {
        assertTrue(RealtimeProtocol.shouldReconnect(1_000L, 1_000L + 66_000L))
        assertFalse(RealtimeProtocol.shouldReconnect(1_000L, 1_000L + 60_000L))
        // 아직 한 번도 못 받았으면(0) 판단하지 않는다 — 붙는 중일 수 있다
        assertFalse(RealtimeProtocol.shouldReconnect(0L, 999_999L))
    }

    // ------------------------------ 서버 메시지 해석 ------------------------------

    @Test
    fun `phx_reply ok 는 붙었다는 뜻`() {
        val text = """{"ref":"1","event":"phx_reply","payload":{"status":"ok","response":{}}}"""
        assertEquals(RealtimeProtocol.Message.Live, RealtimeProtocol.classify(text))
    }

    @Test
    fun `phx_reply error 는 거부 - 서버 응답을 이유로 남긴다`() {
        val text = """{"ref":"1","event":"phx_reply","payload":{"status":"error","response":{"reason":"nope"}}}"""
        val message = RealtimeProtocol.classify(text)
        assertTrue(message is RealtimeProtocol.Message.Rejected)
        assertTrue((message as RealtimeProtocol.Message.Rejected).reason.contains("nope"))
    }

    @Test
    fun `system ok 는 붙었다는 뜻`() {
        val text = """{"ref":null,"event":"system","payload":{"status":"ok","message":"Subscribed to PostgreSQL"}}"""
        assertEquals(RealtimeProtocol.Message.Live, RealtimeProtocol.classify(text))
    }

    @Test
    fun `system error 는 거부 - publication 이 꺼진 경우의 그 문구`() {
        val text = """{"ref":null,"event":"system","payload":{"status":"error","message":"Unable to subscribe to changes with given parameters"}}"""
        val message = RealtimeProtocol.classify(text)
        assertTrue(message is RealtimeProtocol.Message.Rejected)
        assertTrue((message as RealtimeProtocol.Message.Rejected).reason.contains("Unable to subscribe"))
    }

    @Test
    fun `postgres_changes INSERT 는 이 계정 줄의 변경`() {
        val text = """{"event":"postgres_changes","payload":{"eventType":"INSERT","schema":"public","table":"secretary_state","record":{"user_id":"$uid","updated_at":"2026-12-18T00:00:00.000Z"},"old_record":null}}"""
        val message = RealtimeProtocol.classify(text)
        assertTrue(message is RealtimeProtocol.Message.Changed)
        message as RealtimeProtocol.Message.Changed
        assertEquals("INSERT", message.eventType)
        assertEquals(uid, message.userId)
    }

    @Test
    fun `DELETE 는 record 가 비어 있고 old_record 에서 user_id 를 읽는다`() {
        val text = """{"event":"postgres_changes","payload":{"eventType":"DELETE","record":null,"old_record":{"user_id":"$uid"}}}"""
        val message = RealtimeProtocol.classify(text) as RealtimeProtocol.Message.Changed
        assertEquals("DELETE", message.eventType)
        assertEquals(uid, message.userId)
    }

    @Test
    fun `payload data 안에 record 가 들어 있는 모양도 읽는다`() {
        val text = """{"event":"postgres_changes","payload":{"data":{"type":"UPDATE","record":{"user_id":"$uid"}}}}"""
        val message = RealtimeProtocol.classify(text) as RealtimeProtocol.Message.Changed
        assertEquals("UPDATE", message.eventType)
        assertEquals(uid, message.userId)
    }

    @Test
    fun `모르는 메시지·깨진 문자열·빈 값은 아무것도 하지 않는다`() {
        assertEquals(RealtimeProtocol.Message.Other, RealtimeProtocol.classify("""{"event":"presence_state"}"""))
        assertEquals(RealtimeProtocol.Message.Other, RealtimeProtocol.classify("{not json"))
        assertEquals(RealtimeProtocol.Message.Other, RealtimeProtocol.classify(null))
        assertEquals(RealtimeProtocol.Message.Other, RealtimeProtocol.classify(""))
    }

    @Test
    fun `phx_error 는 거부로 읽어 다시 붙게 한다`() {
        val message = RealtimeProtocol.classify("""{"event":"phx_error","payload":{}}""")
        assertTrue(message is RealtimeProtocol.Message.Rejected)
    }

    // ------------------------------ 폴링 주기 · 상태 ------------------------------

    @Test
    fun `실시간이면 폴링은 30초, 아니면 15초`() {
        assertEquals(15_000L, SyncPolling.intervalMs(false))
        assertEquals(30_000L, SyncPolling.intervalMs(true))
        assertEquals(30_000L, SyncPolling.intervalMs(SyncPolling.isLive(RealtimeState.LIVE)))
        assertEquals(15_000L, SyncPolling.intervalMs(SyncPolling.isLive(RealtimeState.RETRYING)))
        assertEquals(15_000L, SyncPolling.intervalMs(SyncPolling.isLive(RealtimeState.OFF)))
    }

    @Test
    fun `상태 이름이 한국어로 보인다`() {
        assertEquals("실시간", RealtimeState.LIVE.label)
        assertEquals("실시간 연결 중", RealtimeState.CONNECTING.label)
        assertEquals("실시간 재연결 중", RealtimeState.RETRYING.label)
        assertEquals("폴링", RealtimeState.OFF.label)
    }

    @Test
    fun `하트비트 간격은 25초이고 조용함 기준은 그 두 배 남짓`() {
        assertEquals(25_000L, RealtimeProtocol.HEARTBEAT_MS)
        assertTrue(RealtimeProtocol.SILENCE_MS > RealtimeProtocol.HEARTBEAT_MS * 2)
        assertEquals(60_000L, RealtimeProtocol.BACKOFF_MAX_MS)
    }

    @Test
    fun `참여 메시지는 JSON 으로 다시 읽힌다`() {
        val text = RealtimeProtocol.joinMessage(table, uid, "tok", "1")
        val obj = Json.parse(text) as JsonValue.Obj
        assertNull(obj.string("없는키"))
        assertEquals("1", obj.string("join_ref"))
    }
}
