package com.couplediary.ourtwo.widget

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import com.couplediary.ourtwo.core.json.Json
import com.couplediary.ourtwo.core.json.JsonValue
import java.util.UUID

/**
 * 위젯이 읽는 자료 한 벌.
 *
 * 위젯은 WebView 안의 localStorage 를 직접 볼 수 없으므로, 앱이 페이지에서 읽은
 * `couple_state` 사본(일정·분류·D-day·하트)을 여기에 둔다. 브리지가 밀어 주고
 * `↻` 는 서버에서 받아 이 사본을 새로 고친다. 즉 **위젯은 이 사본만 읽으면 된다.**
 */
/**
 * 웹앱 로그인 세션(`jinhyun.couple.auth.v1`) 사본 — 위젯의 `↻` 가 `couple_state` 를
 * 직접 받아 올 때 쓴다. 브리지가 로그인·갱신 때마다 밀어 준다.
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
     * 브리지가 보낸 사본을 저장한다. 내용이 같으면 아무 것도 하지 않고 false 를 돌려준다
     * (같은 내용으로 위젯을 다시 그리는 일을 줄인다).
     */
    fun saveSnapshot(json: String?): Boolean {
        val snapshot = WidgetSnapshot.parse(json) ?: return false
        return saveSnapshot(snapshot)
    }

    /**
     * 사본을 저장한다. 내용(일정·분류·D-day·하트·갱신 시각)이 같으면 쓰지 않고 false —
     * 브리지가 몇 초마다 같은 내용을 보내도 위젯을 다시 그리지 않게 한다.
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

    fun style(): WidgetStyle = WidgetStyle.parse(prefs.getString(KEY_STYLE, null))

    fun saveStyle(style: WidgetStyle) {
        prefs.edit().putString(KEY_STYLE, style.toJson()).apply()
    }

    /** D-day 위젯 전용 모양 — 월간 위젯의 모양과 따로 둔다(파스텔톤·표시할 D-day 포함). */
    fun ddayStyle(): DdayStyle = DdayStyle.parse(prefs.getString(KEY_DDAY_STYLE, null))

    fun saveDdayStyle(style: DdayStyle) {
        prefs.edit().putString(KEY_DDAY_STYLE, style.toJson()).apply()
    }

    /* ------------------------------------------------------ 위젯마다 기억 */

    /** 그 위젯이 보고 있는 달(`2026-12`). 기본은 이번 달. */
    fun month(appWidgetId: Int): String? = prefs.getString("month_$appWidgetId", null)

    @SuppressLint("ApplySharedPref")
    fun setMonth(appWidgetId: Int, year: Int, month: Int) {
        // 바로 이어서 다시 그리므로 apply() 가 아니라 commit() 으로 확정한다.
        prefs.edit().putString("month_$appWidgetId", WidgetDates.monthKey(year, month)).commit()
    }

    /** 그 위젯이 고른 분류 필터(`all` 또는 분류 키). */
    fun filter(appWidgetId: Int): String =
        prefs.getString("filter_$appWidgetId", null).orEmpty().ifEmpty { WidgetMonth.ALL }

    @SuppressLint("ApplySharedPref")
    fun setFilter(appWidgetId: Int, key: String) {
        prefs.edit().putString("filter_$appWidgetId", key).commit()
    }

    fun removeWidget(appWidgetId: Int) {
        prefs.edit()
            .remove("month_$appWidgetId")
            .remove("filter_$appWidgetId")
            .remove(ddayPickKey(appWidgetId))
            .apply()
    }

    /* ------------------------------------------- 위젯마다 고른 D-day (v1.1.19) */

    /**
     * 그 D-day 위젯이 보여 줄 D-day id — 위젯마다 따로 기억한다.
     * 아직 고른 적이 없으면 null 이고, 그때는 앱 ⚙ 설정의 `표시할 D-day`([DdayStyle.pick])를 따른다.
     *
     * v1.1.18 까지는 모든 D-day 위젯이 앱 설정의 [DdayStyle.pick] 하나를 같이 썼다.
     * v1.1.19 부터는 홈 화면에 D-day 위젯을 놓을 때 고른 값(또는 길게 눌러 설정에서 바꾼 값)을
     * 위젯 id 별로 저장해, 1×1 위젯과 4×2 위젯이 서로 다른 D-day 를 보여 줄 수 있다.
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

    /* ------------------------------------------------ 기기 ID · 이름 */

    /**
     * 이 기기의 고유 ID(v1.1.8) — 웹앱(WebView)과 **같은 값**을 쓴다.
     * 처음 한 번만 만들고 그 뒤로는 저장해 둔 값을 그대로 돌려준다.
     * `couple_state` 의 `lastUpdate.deviceId` 와 `fcm_tokens.device_id` 가 이 값이다.
     */
    fun deviceId(): String {
        val saved = prefs.getString(KEY_DEVICE_ID, null)
        if (!saved.isNullOrBlank()) return saved
        val id = "dev-" + UUID.randomUUID().toString().replace("-", "").take(12)
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    /** 기기 이름 — 알림 문구에 `SM-S938N 에서 …`처럼 보인다. */
    fun deviceName(): String {
        val saved = prefs.getString(KEY_DEVICE_NAME, null)
        if (!saved.isNullOrBlank()) return saved
        val model = runCatching { Build.MODEL.orEmpty().trim() }.getOrDefault("")
        val name = model.ifBlank { "Android 폰" }.take(24)
        prefs.edit().putString(KEY_DEVICE_NAME, name).apply()
        return name
    }

    /* ------------------------------------------- 상대방 업데이트 알림 */

    /** 알림 켜기/끄기 — 기본은 켜짐(권한은 앱이 따로 물어본다). */
    fun notifyEnabled(): Boolean = prefs.getBoolean(KEY_NOTIFY, true)

    fun setNotifyEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFY, on).apply()
    }

    fun fcmToken(): String = prefs.getString(KEY_FCM_TOKEN, "").orEmpty()

    fun saveFcmToken(token: String) {
        prefs.edit().putString(KEY_FCM_TOKEN, token).apply()
    }

    fun lastNotifiedAt(): String = prefs.getString(KEY_LAST_NOTIFIED_AT, "").orEmpty()

    fun lastNotifiedSummary(): String = prefs.getString(KEY_LAST_NOTIFIED_TEXT, "").orEmpty()

    /** 마지막으로 알림을 그린 시각·문구 — 설정 카드에 보여 준다. */
    fun markNotified(summary: String) {
        prefs.edit()
            .putString(KEY_LAST_NOTIFIED_AT, java.time.Instant.now().toString())
            .putString(KEY_LAST_NOTIFIED_TEXT, summary.take(80))
            .apply()
    }

    private fun isoNow(): String =
        java.time.Instant.now().toString().let { if (it.length > 24) it.substring(0, 23) + "Z" else it }

    companion object {
        const val PREFS = "couple_widget"
        private const val KEY_SNAPSHOT = "snapshot"
        private const val KEY_STYLE = "style"
        private const val KEY_DDAY_STYLE = "dday_style"
        /* dday_pick_<위젯 id> — 위젯마다 고른 D-day id (v1.1.19) */
        private const val KEY_SESSION = "session"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_NOTIFY = "notify_update"
        private const val KEY_FCM_TOKEN = "fcm_token"
        private const val KEY_LAST_NOTIFIED_AT = "last_notified_at"
        private const val KEY_LAST_NOTIFIED_TEXT = "last_notified_text"
    }
}
