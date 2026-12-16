package com.picklechat.app.push

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.picklechat.app.alarm.AlertPrefs
import com.picklechat.app.core.HttpPost
import java.util.concurrent.TimeUnit

/**
 * 이 기기의 FCM 토큰과 지금 고른 멤버 id 를 서버 표(`pickle_chat_fcm_tokens`)에 맞춘다.
 *
 * - 앱을 열 때·멤버를 바꿀 때·토큰이 새로 발급될 때 부른다.
 * - 이미 올린 값과 같으면 아무것도 하지 않는다(네트워크·배터리 절약).
 * - Firebase 설정이 없는 빌드(google-services.json 없이 만든 APK)에서는 조용히 넘어간다.
 *
 * 네트워크를 쓰므로 **메인 스레드에서 부르지 않는다**([syncBlocking]).
 */
class PushSync(context: Context, private val http: HttpPost = HttpUrlPost()) {

    private val appContext = context.applicationContext
    private val prefs = AlertPrefs(appContext)

    /** 토큰을 조회해 서버에 맞춘다. 백그라운드 스레드에서 부른다. */
    fun syncBlocking() {
        val token = currentToken() ?: return
        register(token, http)
    }

    /** FCM 이 새 토큰을 알려 줬을 때(이미 백그라운드 스레드). */
    fun onNewToken(token: String) {
        if (token.isBlank()) return
        register(token, http)
    }

    /** 지금 토큰을 읽는다(없거나 Firebase 미설정이면 null). */
    private fun currentToken(): String? {
        if (!FcmSetup.isReady(appContext)) return null
        return try {
            val task = FirebaseMessaging.getInstance().token
            Tasks.await(task, 8, TimeUnit.SECONDS)?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(TAG, "FCM 토큰을 읽지 못했어요", e)
            null
        }
    }

    private fun register(token: String, http: HttpPost) {
        val api = prefs.api()
        if (api == null) {
            // 아직 단톡방을 한 번도 열지 않아 접속 정보가 없다 — 토큰만 기억해 두고 다음에 올린다.
            prefs.pushToken = token
            return
        }
        val member = prefs.sender
        val unchanged = prefs.pushToken == token &&
            prefs.pushMemberId == member &&
            prefs.pushApiUrl == api.url
        if (unchanged) return

        if (FcmTokens.register(api, token, member, http)) {
            prefs.pushToken = token
            prefs.pushMemberId = member
            prefs.pushApiUrl = api.url
            Log.i(TAG, "FCM 토큰을 서버에 등록했어요 (member=${member.ifEmpty { "없음" }})")
        } else {
            // 다음 기회(앱 열기·멤버 변경)에 다시 시도한다 — 저장값을 바꾸지 않는다.
            Log.w(TAG, "FCM 토큰 등록에 실패했어요(다음에 다시 시도)")
        }
    }

    companion object {
        private const val TAG = "PickleChatPush"
    }
}
