package com.couplediary.ddaywidget.widget

import android.annotation.SuppressLint
import android.content.Context
import com.couplediary.ddaywidget.core.json.Json
import com.couplediary.ddaywidget.core.json.JsonValue

/**
 * 위젯이 읽는 자료 한 벌 — 앱 저장소(`SharedPreferences` "couple_widget").
 *
 * 위젯은 WebView 가 없으므로, 이 앱이 서버(`couple_state`)에서 받아 둔
 * `couple_state` 사본(일정·분류·D-day·하트)과 로그인 세션 사본을 여기에 둔다.
 * `↻`(`WidgetSync.pull`)가 서버에서 받아 이 사본을 새로 고치고, 위젯은 이 사본만 읽으면 된다.
 *
 * 기존 우리 둘 앱(`com.couplediary.ourtwo`)의 `CouplePrefs` 에서 위젯·로그인에 쓰지 않는
 * FCM 알림·기기 ID·월간 위젯 기억을 덜어낸 것이다. 저장 키·형식은 그대로라 사본 JSON 은 서로 같다.
 */
/**
 * 웹앱 로그인 세션(`jinhyun.couple.auth.v1`) 사본 — 위젯의 `↻` 가 `couple_state` 를
 * 직접 받아 올 때 쓴다. 로그인 화면(`LoginActivity`)이 이메일 로그인 직후 저장한다.
 */
data class SyncSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val expiresAt: Long,
    val email: String,
) {
    fun isValid(now: Long = System.currentTimeMillis()): Boolean =
        accessToken.isNotEmpty() && userId.isNotEmpty() && expiresAt > now + 60_000
}

class CouplePrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /* ------------------------------------------------------------ 사본 */

    fun snapshotJson(): String? = prefs.getString(KEY_SNAPSHOT, null)

    fun snapshot(): WidgetSnapshot? = WidgetSnapshot.parse(snapshotJson())

    /**
     * 사본을 저장한다. 내용(일정·분류·D-day·하트·갱신 시각)이 같으면 쓰지 않고 false —
     * 같은 내용으로 위젯을 다시 그리지 않게 한다.
     */
    fun saveSnapshot(snapshot: WidgetSnapshot): Boolean {
        val previous = snapshot()
        if (previous != null &&
            previous.copy(savedAt = "") == snapshot.copy(savedAt = "")
        ) {
            return false
        }
        val text = snapshot.copy(savedAt = isoNow()).toJson()
        prefs.edit().putString(KEY_SNAPSHOT, text).apply()
        return true
    }

    /* ------------------------------------------------------------ 모양 */

    /** D-day 위젯 전용 모양 — 파스텔톤·투명도·글자 크기·테마·글자색·표시할 D-day. */
    fun ddayStyle(): DdayStyle = DdayStyle.parse(prefs.getString(KEY_DDAY_STYLE, null))

    fun saveDdayStyle(style: DdayStyle) {
        prefs.edit().putString(KEY_DDAY_STYLE, style.toJson()).apply()
    }

    /* ------------------------------------------- 위젯마다 고른 D-day */

    /**
     * 그 D-day 위젯이 보여 줄 D-day id — 위젯마다 따로 기억한다.
     * 아직 고른 적이 없으면 null 이고, 그때는 [DdayStyle.pick] 을 따른다.
     */
    fun ddayPick(appWidgetId: Int): String? {
        val key = ddayPickKey(appWidgetId)
        if (!prefs.contains(key)) return null
        return prefs.getString(key, "").orEmpty()
    }

    /** 그 위젯이 고른 D-day id 를 저장한다(빈 문자열이면 `핀 고정·가까운 순` 자동). */
    @SuppressLint("ApplySharedPref")
    fun setDdayPick(appWidgetId: Int, id: String) {
        // 저장하자마자 위젯을 다시 그리므로 commit() 으로 확정한다.
        prefs.edit().putString(ddayPickKey(appWidgetId), id.trim().take(40)).commit()
    }

    /** 위젯이 홈 화면에서 지워졌을 때 그 위젯의 D-day 기억을 함께 지운다. */
    fun removeDdayPick(appWidgetId: Int) {
        prefs.edit().remove(ddayPickKey(appWidgetId)).apply()
    }

    private fun ddayPickKey(appWidgetId: Int): String = "dday_pick_$appWidgetId"

    /* ------------------------------------------- `↻` 서버 동기화용 세션 */

    fun session(): SyncSession? {
        val text = prefs.getString(KEY_SESSION, null) ?: return null
        val root = Json.parseObjectOrNull(text) ?: return null
        fun str(k: String) = (root[k] as? JsonValue.Str)?.value.orEmpty()
        val token = str("access_token")
        val userId = str("user_id")
        if (token.isEmpty() || userId.isEmpty()) return null
        val exp = (root["expires_at"] as? JsonValue.Num)?.double?.toLong() ?: 0L
        return SyncSession(
            accessToken = token,
            refreshToken = str("refresh_token"),
            userId = userId,
            expiresAt = exp,
            email = str("email"),
        )
    }

    fun saveSession(session: SyncSession?) {
        if (session == null) {
            prefs.edit().remove(KEY_SESSION).apply()
            return
        }
        val json = Json.encode(
            JsonValue.Obj.of(
                "access_token" to JsonValue.of(session.accessToken),
                "refresh_token" to JsonValue.of(session.refreshToken),
                "user_id" to JsonValue.of(session.userId),
                "expires_at" to JsonValue.of(session.expiresAt),
                "email" to JsonValue.of(session.email),
            ),
        )
        prefs.edit().putString(KEY_SESSION, json).apply()
    }

    /* ------------------------------------------------ 로그인 화면 기억 */

    /** 마지막으로 로그인한 이메일 — 로그인 칸에 미리 채워 둔다. */
    fun lastEmail(): String = prefs.getString(KEY_LAST_EMAIL, "").orEmpty()

    fun saveLastEmail(email: String) {
        prefs.edit().putString(KEY_LAST_EMAIL, email.trim().take(120)).apply()
    }

    private fun isoNow(): String =
        java.time.Instant.now().toString().let { if (it.length > 24) it.substring(0, 23) + "Z" else it }

    companion object {
        const val PREFS = "couple_widget"
        private const val KEY_SNAPSHOT = "snapshot"
        private const val KEY_DDAY_STYLE = "dday_style"
        private const val KEY_SESSION = "session"
        private const val KEY_LAST_EMAIL = "last_email"
    }
}
