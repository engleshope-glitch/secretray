package com.picklechat.app.core

/**
 * FCM `data` 로 오는 **읽음 동기화**(`type = read_sync`) 신호 한 건.
 *
 * PC(웹앱)에서 메시지를 읽으면 웹앱이 Supabase Edge Function(`notify-pickle-chat`)에
 * `{ type: "read_sync", member_id, last_read_id }` 를 보내고, 서버가 그 멤버의 기기 토큰들에
 * `notification` 블록 없는 data 전용 푸시로 내려보낸다.
 *
 * 앱은 이 신호를 받으면 새 알림을 띄우지 않고 **이미 떠 있는 단톡방 알림을 바로 지운다**.
 * 순수 함수라 단위 테스트로 규칙을 고정해 둔다.
 */
data class ReadSync(
    /** 읽은 멤버 id(예: `kimjinhyun`). 비어 있으면 모든 기기에 해당. */
    val memberId: String,
    /** 이 번호까지 읽었다는 메시지 id(`pickle_chat_messages.id`). */
    val lastReadId: Long,
)

object ReadSyncPayload {

    const val TYPE = "read_sync"
    const val KEY_TYPE = "type"
    const val KEY_MEMBER_ID = "member_id"
    const val KEY_LAST_READ_ID = "last_read_id"

    /** 이 FCM data 가 읽음 동기화 신호인가. */
    fun isReadSync(data: Map<String, String>?): Boolean =
        data?.get(KEY_TYPE)?.trim()?.lowercase() == TYPE

    /**
     * data 맵을 [ReadSync] 로 읽는다.
     * `last_read_id` 가 없거나 0 이하·숫자가 아니면 null(처리할 수 없는 신호).
     */
    fun parse(data: Map<String, String>?): ReadSync? {
        if (!isReadSync(data)) return null
        val id = data?.get(KEY_LAST_READ_ID)?.trim()?.toLongOrNull() ?: return null
        if (id <= 0L) return null
        return ReadSync(
            memberId = data?.get(KEY_MEMBER_ID).orEmpty().trim(),
            lastReadId = id,
        )
    }

    /**
     * 이 기기가 지금 고른 멤버의 읽음 신호인가.
     * 둘 다 값이 있을 때만 비교하고, 한쪽이 비어 있으면 버리지 않는다
     * (토큰은 이미 서버에서 그 멤버로 걸러 보냈으므로 적용하는 편이 안전하다).
     */
    fun isForMember(sync: ReadSync, myMemberId: String?): Boolean {
        val me = myMemberId.orEmpty().trim()
        if (me.isEmpty() || sync.memberId.isEmpty()) return true
        return sync.memberId == me
    }

    /**
     * 다른 기기에서 읽은 번호까지 기기의 커서를 앞으로 당긴다.
     * 뒤늦게 도착한 그 이하 번호의 새 글 푸시가 다시 알림을 띄우지 않게 한다.
     */
    fun nextCursor(current: Long, sync: ReadSync): Long =
        if (sync.lastReadId > current) sync.lastReadId else current
}
