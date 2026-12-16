package com.couplediary.ourtwo.data

import android.content.Context

/** 구글 액세스 토큰 한 벌. 만료 20초 전부터는 쓸 수 없는 것으로 본다(웹앱과 같은 기준). */
data class DriveToken(val value: String, val expiresAt: Long, val scope: String) {
    fun isValid(now: Long = System.currentTimeMillis()): Boolean =
        value.isNotEmpty() && expiresAt > now + 20_000

    fun remainingMinutes(now: Long = System.currentTimeMillis()): Long =
        ((expiresAt - now) / 60_000).coerceAtLeast(0)
}

/**
 * 구글 연결 상태를 기기에 보관한다(앱 전용 저장소).
 * 웹앱은 sessionStorage 에만 두어 앱을 다시 켜면 사라지지만, 앱은 여기에 남겨 두고
 * 페이지가 열릴 때 조용히 다시 넣어 준다(자동 로그인 창은 띄우지 않는다).
 */
class TokenStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(token: DriveToken?) {
        val editor = prefs.edit()
        if (token == null || token.value.isEmpty()) {
            editor.remove(KEY_VALUE).remove(KEY_EXP).remove(KEY_SCOPE)
        } else {
            editor.putString(KEY_VALUE, token.value)
                .putLong(KEY_EXP, token.expiresAt)
                .putString(KEY_SCOPE, token.scope)
        }
        editor.apply()
    }

    fun load(): DriveToken? {
        val value = prefs.getString(KEY_VALUE, "").orEmpty()
        if (value.isEmpty()) return null
        return DriveToken(
            value = value,
            expiresAt = prefs.getLong(KEY_EXP, 0L),
            scope = prefs.getString(KEY_SCOPE, "").orEmpty(),
        )
    }

    fun clear() = save(null)

    companion object {
        const val PREFS = "couple_diary_app"
        private const val KEY_VALUE = "google_access_token"
        private const val KEY_EXP = "google_access_expires_at"
        private const val KEY_SCOPE = "google_scope"
    }
}
