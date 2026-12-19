package com.picklechat.app.push

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.picklechat.app.alarm.AlertPrefs
import com.picklechat.app.alarm.MessageNotifier
import com.picklechat.app.core.PushPayload
import com.picklechat.app.core.ReadSyncPayload

/**
 * FCM 푸시를 받는 서비스 — 앱을 닫아 둔 사이 온 새 글을 몇 초 안에 알린다.
 *
 * 서버는 `notification` 없이 `data` 만 보낸다. 그래서
 * ① 내가 쓴 글은 알리지 않고, ② 이미 알린·이미 본 글은 건너뛰고,
 * ③ 앱을 보고 있는 동안은 화면에 이미 떠 있으니 알림을 띄우지 않는다.
 *
 * 알림은 평범한 한 줄 알림이다(상단 고정·진행 중 알림이 아니다). 누르면 단톡방이 열린다.
 *
 * v1.3.5 — `type = read_sync` 는 새 글이 아니라 "PC(웹앱)에서 이 번호까지 읽었다"는 신호다.
 * 이때는 알림을 띄우지 않고 기존 단톡방 알림을 바로 지운다.
 */
class PickleFirebaseMessagingService : FirebaseMessagingService() {

    /** 새 토큰이 발급되면(첫 설치·복원·갱신) 서버 표에 바로 올린다. */
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        try {
            PushSync(this).onNewToken(token)
        } catch (e: Exception) {
            Log.w(TAG, "새 FCM 토큰을 올리지 못했어요", e)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data

        // PC(웹앱)에서 읽음 → 폰에 떠 있는 단톡방 알림을 바로 지운다(새 알림은 띄우지 않음).
        if (ReadSyncPayload.isReadSync(data)) {
            handleReadSync(data)
            return
        }

        val push = PushPayload.parse(data) ?: return
        val prefs = AlertPrefs(this)

        // 이미 알린 글이거나 화면에서 이미 본 글(15분 확인이 먼저 잡은 경우)이면 조용히 넘어간다.
        val seen = maxOf(prefs.cursor, prefs.lastNotifiedId)
        if (PushPayload.isDuplicate(push, seen)) return

        prefs.lastNotifiedId = push.id
        prefs.cursor = maxOf(prefs.cursor, push.id)

        // 내가 쓴 글은 알리지 않는다.
        if (PushPayload.isSelf(push, prefs.sender)) return

        // 앱을 보고 있는 동안은 웹앱이 이미 화면에 붙였다.
        if (AppForeground.visible) return

        // 사용자가 알림을 껐거나 시스템 권한이 없으면 띄우지 않는다(다음에 다시 계산되지 않게 번호는 위에서 올렸다).
        if (!prefs.enabled) return

        MessageNotifier.notifyNew(this, listOf(PushPayload.toChatMessage(push)))
    }

    /**
     * 다른 기기(PC 웹앱)가 읽은 번호까지 기존 알림을 지운다.
     *
     * · 다른 멤버의 신호면 무시한다(기기에서 보내는 사람을 바꾼 경우).
     * · 커서를 읽은 번호까지 올려, 뒤늦게 도착한 그 이하 번호의 푸시가 다시 알림을 띄우지 않게 한다.
     * · 알림 취소에는 권한이 필요 없어서 알림을 꺼 둔 기기에서도 안전하다.
     */
    private fun handleReadSync(data: Map<String, String>) {
        val sync = ReadSyncPayload.parse(data) ?: return
        val prefs = AlertPrefs(this)
        if (!ReadSyncPayload.isForMember(sync, prefs.sender)) return
        prefs.cursor = ReadSyncPayload.nextCursor(prefs.cursor, sync)
        MessageNotifier.cancelAll(this)
    }

    private companion object {
        const val TAG = "PickleChatPush"
    }
}
