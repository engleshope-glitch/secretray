package com.picklechat.app.core

/**
 * 상태 바 알림을 지울 때가 되었는지 판단하는 규칙.
 *
 * 앱은 두 번호를 기기에 적어 둔다.
 * - `cursor` — 화면이 마지막으로 받아 온 글 번호([AlertSnapshot.cursor])
 * - `notifiedId` — 마지막으로 알림으로 알린 글 번호([com.picklechat.app.alarm.AlertPrefs.lastNotifiedId])
 *
 * 화면이 알린 글까지 따라잡았으면 그 알림은 **이미 확인한 내용**이므로 상태 바에서 지운다.
 * 반대로 아직 못 받아 온 글이 남아 있으면 알림을 그대로 둔다(지우면 새 글을 놓친다).
 *
 * 순수 함수라 단위 테스트로 규칙을 고정해 둔다.
 */
object ReadReceipt {

    /** 알린 글이 있고([notifiedId] > 0) 화면이 그 글까지 받아 왔는가. */
    fun covers(cursor: Long, notifiedId: Long): Boolean =
        notifiedId > 0L && cursor >= notifiedId
}
