package com.carlog.app.alarm

import android.content.Context
import com.carlog.app.core.AlertSettings

/**
 * 알림에 필요한 값만 기기에 저장한다(클라우드에 올리지 않는다).
 *
 * - `snapshot` : 페이지가 마지막으로 넘겨 준 소모품 교체 시점 요약(줄 단위 문자열)
 * - 설정       : 켜기/끄기 · 알림 시각 · 임박 기준
 * - `notified` : 마지막으로 알림을 띄운 날(하루에 한 번만 울리게)
 * - `asked`    : 알림 권한을 물어봤는지(첫 실행 안내를 한 번만)
 */
class AlertPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var snapshotText: String
        get() = prefs.getString(KEY_SNAPSHOT, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_SNAPSHOT, value).apply()
        }

    var lastNotifiedDay: String
        get() = prefs.getString(KEY_NOTIFIED, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_NOTIFIED, value).apply()
        }

    var permissionAsked: Boolean
        get() = prefs.getBoolean(KEY_ASKED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ASKED, value).apply()
        }

    fun settings(): AlertSettings = AlertSettings.from(
        enabled = if (prefs.contains(KEY_ENABLED)) prefs.getBoolean(KEY_ENABLED, true) else null,
        hour = if (prefs.contains(KEY_HOUR)) prefs.getInt(KEY_HOUR, 9) else null,
        minute = if (prefs.contains(KEY_MINUTE)) prefs.getInt(KEY_MINUTE, 0) else null,
        modeKey = prefs.getString(KEY_MODE, null),
    )

    fun saveSettings(settings: AlertSettings) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putInt(KEY_HOUR, settings.hour)
            .putInt(KEY_MINUTE, settings.minute)
            .putString(KEY_MODE, settings.mode.key)
            .apply()
    }

    companion object {
        private const val FILE = "carlog.alerts"
        private const val KEY_SNAPSHOT = "snapshot"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_HOUR = "hour"
        private const val KEY_MINUTE = "minute"
        private const val KEY_MODE = "mode"
        private const val KEY_NOTIFIED = "notifiedDay"
        private const val KEY_ASKED = "permissionAsked"
    }
}
