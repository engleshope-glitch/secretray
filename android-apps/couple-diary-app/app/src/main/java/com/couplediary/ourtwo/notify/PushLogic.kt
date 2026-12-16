package com.couplediary.ourtwo.notify

/**
 * 상대방 업데이트 푸시(FCM)의 **판단과 문구** — 네트워크·안드로이드 없이 검증한다.
 *
 * 서버(Edge Function `send-fcm-push`)가 이미 발신 기기를 빼고 보내지만,
 * 앱은 한 번 더 확인한다(발신 기기로 잘못 왔거나, 알림을 꺼 둔 경우).
 */
object PushLogic {

    /** `fcm_tokens.app_id` — 나중에 다른 앱도 같은 표를 쓸 수 있게 나눈다. */
    const val APP_ID = "couple-diary"

    /** 알림 채널 id — 매니페스트의 default_notification_channel_id 와 같아야 한다. */
    const val CHANNEL_ID = "couple_updates"

    /** 알림 하나로 계속 덮어쓴다(같은 일로 여러 번 저장해도 상단에 하나만). */
    const val NOTIFICATION_ID = 7118
    const val NOTIFICATION_TAG = "couple_update"

    /** 알림을 눌러 들어왔을 때 붙는 extra. */
    const val EXTRA_FROM_PUSH = "from_couple_push"

    const val FALLBACK_TITLE = "💑 새 업데이트"

    data class Message(
        val title: String,
        val body: String,
        val deviceId: String,
        val summary: String,
        val tab: String,
        val type: String,
    )

    /**
     * 이 푸시를 알림으로 보여 줄까?
     *  - 알림을 꺼 두었으면 보여 주지 않는다
     *  - 발신 기기가 이 기기면(내가 저장한 것) 보여 주지 않는다
     */
    fun shouldShow(enabled: Boolean, fromDeviceId: String, myDeviceId: String): Boolean {
        if (!enabled) return false
        val from = fromDeviceId.trim()
        val mine = myDeviceId.trim()
        if (from.isNotEmpty() && mine.isNotEmpty() && from == mine) return false
        return true
    }

    /** FCM `data` 페이로드 → 알림 문구. 서버가 문구를 주면 그대로, 없으면 만들어 쓴다. */
    fun message(data: Map<String, String>): Message {
        val deviceId = data["device_id"].orEmpty().trim()
        val deviceName = data["device_name"].orEmpty().trim()
        val actor = data["actor"].orEmpty().trim()
        val summary = data["summary"].orEmpty().trim()
        val tab = data["tab"].orEmpty().trim()
        val type = data["type"].orEmpty().trim().ifEmpty { "couple_update" }

        val title = data["title"].orEmpty().trim().ifEmpty { titleOf(actor) }
        val body = data["body"].orEmpty().trim().ifEmpty { bodyOf(deviceName, summary) }
        return Message(title = title, body = body, deviceId = deviceId, summary = summary, tab = tab, type = type)
    }

    fun titleOf(actor: String): String {
        val who = actor.trim()
        return if (who.isEmpty()) FALLBACK_TITLE else "💑 $who · 새 업데이트"
    }

    fun bodyOf(deviceName: String, summary: String): String {
        val from = deviceName.trim().ifEmpty { "상대 기기" }
        val what = summary.trim()
        return if (what.isEmpty()) "$from 에서 기록을 바꿨어요" else "$from 에서 $what"
    }
}
