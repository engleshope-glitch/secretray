package com.picklechat.app.alarm

import android.content.Context
import com.picklechat.app.core.AlertApi
import com.picklechat.app.core.AlertSnapshot

/**
 * 새 메시지 알림 설정과 마지막으로 읽은 메시지 번호를 기기에 저장한다.
 *
 * 접속 정보(주소·공개 키)는 페이지가 알려 준 값을 그대로 적어 둔다.
 * 앱에 주소를 따로 적어 두지 않으므로 웹앱 설정이 바뀌어도 어긋나지 않는다.
 */
class AlertPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("pickle_alert", Context.MODE_PRIVATE)

    /** 새 메시지 알림을 켰는가. 기본은 꺼짐(첫 실행에서 한 번 여쭌다). */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    /** 서버에서 마지막으로 읽은 메시지 번호. 0 이면 아직 시작점을 못 잡았다. */
    var cursor: Long
        get() = prefs.getLong(KEY_CURSOR, 0L)
        set(value) = prefs.edit().putLong(KEY_CURSOR, value.coerceAtLeast(0L)).apply()

    /**
     * 지금 고른 발신자(멤버 id). FCM 토큰을 이 멤버에 묶고, 내 글은 알리지 않는 데 쓴다.
     * 페이지가 `SNAPSHOT_JS` 로 알려 주는 값을 그대로 적어 둔다.
     */
    var sender: String
        get() = prefs.getString(KEY_SENDER, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_SENDER, value.trim()).apply()

    /** 이 기기의 FCM 등록 토큰(마지막으로 서버에 올린 값). */
    var pushToken: String
        get() = prefs.getString(KEY_PUSH_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PUSH_TOKEN, value).apply()

    /** 서버에 올릴 때 함께 적은 멤버 id — 바뀌면 다시 올린다. */
    var pushMemberId: String
        get() = prefs.getString(KEY_PUSH_MEMBER, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PUSH_MEMBER, value).apply()

    /** 서버에 올릴 때 쓴 Supabase 주소 — 바뀌면 다시 올린다. */
    var pushApiUrl: String
        get() = prefs.getString(KEY_PUSH_API, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_PUSH_API, value).apply()

    /** 마지막으로 알린(또는 이미 본 것으로 처리한) 푸시 번호 — 중복 알림을 막는다. */
    var lastNotifiedId: Long
        get() = prefs.getLong(KEY_LAST_NOTIFIED, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_NOTIFIED, value.coerceAtLeast(0L)).apply()

    var apiUrl: String
        get() = prefs.getString(KEY_API_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_URL, value).apply()

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_KEY, value).apply()

    /** 첫 실행 알림 안내를 이미 보여 주었는가(한 번만 여쭌다). */
    var permissionAsked: Boolean
        get() = prefs.getBoolean(KEY_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_ASKED, value).apply()

    /** 알림 점검에 쓸 접속 정보(아직 페이지가 알려 주지 않았으면 null). */
    fun api(): AlertApi? {
        val url = apiUrl
        val key = apiKey
        if (url.isBlank() || key.isBlank()) return null
        return AlertSnapshot(cursor, "", url, key).api()
    }

    /**
     * 페이지가 넘겨 준 상태를 반영한다.
     *
     * - 메시지 번호는 **앞으로만** 간다(페이지가 마지막 300개만 보고 있어도 중복 알림이 없다).
     * - 발신자·접속 정보는 쓸 수 있는 값일 때만 바꾼다(빈 값으로 덮어쓰지 않는다).
     */
    fun recordSnapshot(snapshot: AlertSnapshot) {
        if (snapshot.cursor > cursor) cursor = snapshot.cursor
        val who = snapshot.sender.trim()
        if (who.isNotEmpty() && who != sender) sender = who
        if (snapshot.api() != null) {
            apiUrl = snapshot.apiUrl.trim().trimEnd('/')
            apiKey = snapshot.apiKey.trim()
        }
    }

    /** 연결 정보 시트의 버튼에 보여 줄 글자. */
    fun buttonLabel(): String =
        if (enabled) "🔔 새 메시지 알림 · 켜짐" else "🔔 새 메시지 알림 · 꺼짐"

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_CURSOR = "cursor"
        const val KEY_API_URL = "api_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_ASKED = "asked"
        const val KEY_SENDER = "sender"
        const val KEY_PUSH_TOKEN = "push_token"
        const val KEY_PUSH_MEMBER = "push_member"
        const val KEY_PUSH_API = "push_api"
        const val KEY_LAST_NOTIFIED = "last_notified_id"
    }
}
