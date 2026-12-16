package com.picklechat.app.core

/**
 * FCM 데이터 메시지 한 건(푸시로 도착한 새 글).
 *
 * 서버(`notify-pickle-chat` Edge Function)는 `notification` 없이 `data` 만 보낸다.
 * 그래서 알림 문구 만들기·내 글 거르기·중복 제거를 모두 앱이 직접 한다.
 */
data class PushMessage(
    /** 서버 메시지 번호(`pickle_chat_messages.id`). */
    val id: Long,
    /** 보낸 멤버 id(예: `bangul`). */
    val memberId: String,
    /** 보낸 사람 이름(예: `방울`). */
    val sender: String,
    /** 본문. */
    val content: String,
    /** 답장 대상 메시지 번호(없으면 null). */
    val replyTo: Long?,
)

/**
 * FCM `data` 맵을 읽는 규칙.
 *
 * FCM 은 data 값을 **문자열로만** 보낼 수 있어서 숫자도 `"139"` 처럼 온다.
 * 순수 함수라 단위 테스트로 규칙을 고정해 둔다.
 */
object PushPayload {

    const val KEY_ID = "id"
    const val KEY_MEMBER_ID = "member_id"
    const val KEY_SENDER = "sender_name"
    const val KEY_CONTENT = "content"
    const val KEY_REPLY_TO = "reply_to"

    /**
     * data 맵을 읽는다. 번호가 없거나 0 이하이면 null(알릴 수 없는 푸시).
     * 알림 하나 때문에 서비스가 죽지 않도록 깨진 값은 조용히 넘긴다.
     */
    fun parse(data: Map<String, String>?): PushMessage? {
        if (data == null) return null
        val id = data[KEY_ID]?.trim()?.toLongOrNull() ?: return null
        if (id <= 0L) return null
        return PushMessage(
            id = id,
            memberId = data[KEY_MEMBER_ID].orEmpty().trim(),
            sender = data[KEY_SENDER].orEmpty().trim(),
            content = data[KEY_CONTENT].orEmpty(),
            replyTo = data[KEY_REPLY_TO]?.trim()?.takeIf { it.isNotEmpty() }?.toLongOrNull(),
        )
    }

    /** 내가 쓴 글인가 — 보낸 멤버가 지금 고른 발신자와 같으면 알리지 않는다. */
    fun isSelf(message: PushMessage, myMemberId: String?): Boolean {
        val me = myMemberId.orEmpty().trim()
        if (me.isEmpty()) return false
        return message.memberId == me
    }

    /**
     * 이미 알린(또는 화면에서 이미 본) 글인가.
     * 푸시가 늦게 도착하거나 같은 글이 두 번 올 때 알림이 겹치지 않게 한다.
     */
    fun isDuplicate(message: PushMessage, lastNotifiedId: Long): Boolean =
        message.id <= lastNotifiedId

    /** 알림 문구를 만들 때 쓰는 한 줄로 바꾼다. */
    fun toChatMessage(message: PushMessage): ChatMessage =
        ChatMessage(id = message.id, sender = message.sender, content = message.content)
}
