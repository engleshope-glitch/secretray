package com.couplediary.ourtwo.notify

import android.util.Log
import com.couplediary.ourtwo.data.FcmRegistration
import com.couplediary.ourtwo.widget.CouplePrefs
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * 상대방 업데이트 FCM 푸시를 받는 서비스(v1.1.11).
 *
 * - 앱이 **켜져 있을 때**는 여기에서 직접 알림을 그린다.
 * - 앱이 **꺼져 있을 때**는 FCM 이 `notification` 페이로드로 시스템 알림을 그린다
 *   (매니페스트의 default_notification_channel_id = `couple_updates`).
 * - 어느 쪽이든 **발신 기기가 이 기기면 보여 주지 않고**, 알림을 꺼 두었으면 보여 주지 않는다.
 * - 새 토큰이 발급되면(재설치·복원) 저장하고 서버 표에 다시 올린다.
 */
class UpdateMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        if (token.isBlank()) return
        val prefs = CouplePrefs(this)
        prefs.saveFcmToken(token)
        FcmRegistration.registerAsync(this)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val prefs = CouplePrefs(this)
        try {
            val parsed = PushLogic.message(message.data)
            if (!PushLogic.shouldShow(prefs.notifyEnabled(), parsed.deviceId, prefs.deviceId())) {
                Log.i(TAG, "내 기기에서 올린 변경이거나 알림이 꺼져 있어 건너뜁니다")
                return
            }
            val shown = UpdatePush.show(this, parsed.title, parsed.body)
            if (shown) {
                prefs.markNotified(parsed.summary.ifEmpty { parsed.body })
            } else {
                Log.i(TAG, "알림 권한이 없어 상단 알림을 그리지 못했어요")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "푸시를 처리하지 못했어요", t)
        }
    }

    companion object {
        private const val TAG = "CouplePush"
    }
}
