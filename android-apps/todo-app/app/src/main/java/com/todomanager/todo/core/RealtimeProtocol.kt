package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import java.net.URLEncoder

/**
 * Supabase Realtime(**WebSocket**) 규격 — 안드로이드에 기대지 않는 순수 함수(v1.0.18).
 *
 * 웹 일정수첩 v1.38 과 **같은 방식**으로 붙는다.
 *  - `wss://{project}.supabase.co/realtime/v1/websocket?apikey=…&vsn=1.0.0&access_token=…`
 *  - 붙으면 Phoenix 채널 `realtime:public:secretary_state:user_id=eq.{uid}` 에 `phx_join` 을 보낸다.
 *    payload.config.postgres_changes = [{ event: `*`, schema: `public`, table, filter: `user_id=eq.{uid}` }]
 *  - 25초마다 `{ topic: phoenix, event: heartbeat }` 를 보낸다(서버가 살아 있는지).
 *  - `postgres_changes` 가 오면 그 계정 줄이 바뀐 것이므로 **즉시 pull** 한다.
 *  - 끊기면 2.5s → 5s → 10s → 20s → 40s → 60s → 60s … 로 **횟수 제한 없이** 다시 붙어 본다(상한 60초).
 *  - 네트워크가 돌아오면(ConnectivityManager 콜백) 백오프를 기다리지 않고 즉시 다시 붙는다.
 *
 * 서버 쪽(Supabase 대시보드 → Database → Publications)의 `supabase_realtime` 에 이 테이블이
 * 들어 있지 않으면 붙은 직후 `system` 오류가 온다. 그때는 [Message.Rejected] 로 읽고
 * 백오프를 두며 계속 다시 시도한다 — 그동안에도 15초 폴링이 그대로 동작한다.
 *
 * 여기에는 화면·소켓·타이머가 없다. 규격(문자열·시각 계산·메시지 해석)만 두어 단위 테스트한다.
 */
object RealtimeProtocol {

    /** 하트비트 간격. 서버가 이 간격의 답을 주므로 "살아 있음"의 기준이 된다. */
    const val HEARTBEAT_MS = 25_000L

    /** 이만큼 조용하면 죽은 연결로 본다(하트비트 두 번 반가량). */
    const val SILENCE_MS = 65_000L

    const val BACKOFF_BASE_MS = 2_500L

    /** 재연결 간격 상한 — 이보다 오래는 기다리지 않는다(횟수 제한은 없다). */
    const val BACKOFF_MAX_MS = 60_000L

    /** `https://…` → `wss://…` 로 바꾸고 realtime websocket 주소를 만든다. */
    fun websocketUrl(baseUrl: String, apiKey: String, accessToken: String): String {
        val base = baseUrl.trim().trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        return "$base/realtime/v1/websocket?apikey=${enc(apiKey)}&vsn=1.0.0&access_token=${enc(accessToken)}"
    }

    /** 이 계정 줄만 받는 채널 이름. */
    fun topic(table: String, userId: String): String = "realtime:public:$table:user_id=eq.$userId"

    /** 붙은 직후 보내는 채널 참여 메시지. */
    fun joinMessage(table: String, userId: String, accessToken: String, ref: String): String {
        val change = JsonValue.Obj.of(
            "event" to JsonValue.Str("*"),
            "schema" to JsonValue.Str("public"),
            "table" to JsonValue.Str(table),
            "filter" to JsonValue.Str("user_id=eq.$userId"),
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

    /** 25초마다 보내는 하트비트. */
    fun heartbeatMessage(ref: String): String = Json.encode(
        JsonValue.Obj.of(
            "topic" to JsonValue.Str("phoenix"),
            "event" to JsonValue.Str("heartbeat"),
            "payload" to JsonValue.Obj(),
            "ref" to JsonValue.Str(ref),
        ),
    )

    /** n번째 재연결까지 기다릴 시간 — 2.5s · 5s · 10s · 20s · 40s · 60s · 60s … (상한 60초, 횟수 제한 없음). */
    fun backoffMs(attempt: Int): Long {
        if (attempt <= 0) return 0L
        var wait = BACKOFF_BASE_MS
        var i = 1
        while (i < attempt && wait < BACKOFF_MAX_MS) {
            wait *= 2
            i++
        }
        return if (wait > BACKOFF_MAX_MS) BACKOFF_MAX_MS else wait
    }

    /** 마지막 수신 이후 너무 오래 조용하면 죽은 연결 — 다시 붙는다. */
    fun shouldReconnect(lastInboundMs: Long, nowMs: Long, silenceMs: Long = SILENCE_MS): Boolean =
        lastInboundMs > 0 && nowMs - lastInboundMs > silenceMs

    /** 서버가 보낸 한 줄을 뜻으로 바꾼 것. */
    sealed class Message {
        /** 채널이 붙었다(`phx_reply` ok 또는 `system` ok). */
        object Live : Message()

        /** 서버가 거부했다(publication 꺼짐·권한 없음·연결 오류 등) — 다시 붙어 본다. */
        data class Rejected(val reason: String) : Message()

        /** 이 계정 줄이 바뀌었다(`INSERT`·`UPDATE`·`DELETE`) — 즉시 pull. */
        data class Changed(val eventType: String, val userId: String?) : Message()

        /** 하트비트 답·모르는 메시지 — 아무것도 하지 않는다. */
        object Other : Message()
    }

    /**
     * 서버 메시지 한 줄을 해석한다.
     *
     * [Message.Changed] 의 `userId` 는 서버가 준 값이라, 이 기기의 계정과 다르면 부르는 쪽이 버린다
     * (RLS 로 이미 걸러지지만 방어적으로 확인한다). `DELETE` 는 `record` 가 비어 있고
     * `old_record` 에만 값이 있으므로 둘 다 본다.
     */
    fun classify(text: String?): Message {
        val obj = Json.parseObjectOrNull(text) ?: return Message.Other
        return when (obj.string("event")) {
            "phx_reply" -> {
                val payload = obj.obj("payload")
                when (payload?.string("status")) {
                    "ok" -> Message.Live
                    "error" -> Message.Rejected(reasonOf(payload))
                    else -> Message.Other
                }
            }

            "system" -> {
                val payload = obj.obj("payload")
                when (payload?.string("status")) {
                    "ok" -> Message.Live
                    "error" -> Message.Rejected(payload.string("message").orEmpty())
                    else -> Message.Other
                }
            }

            "phx_error" -> Message.Rejected("phx_error")

            "postgres_changes" -> {
                val payload = obj.obj("payload")
                val data = payload?.obj("data")
                val record = payload?.obj("record") ?: data?.obj("record")
                val old = payload?.obj("old_record") ?: data?.obj("old_record")
                val userId = record?.string("user_id") ?: old?.string("user_id")
                val type = payload?.string("eventType") ?: payload?.string("type")
                    ?: data?.string("eventType") ?: data?.string("type") ?: ""
                Message.Changed(type, userId)
            }

            else -> Message.Other
        }
    }

    private fun reasonOf(payload: JsonValue.Obj?): String {
        payload ?: return ""
        payload.obj("response")?.let { return Json.encode(it) }
        return payload.string("message").orEmpty()
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
