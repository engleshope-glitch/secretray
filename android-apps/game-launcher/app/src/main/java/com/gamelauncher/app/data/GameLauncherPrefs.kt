package com.gamelauncher.app.data

import android.content.Context
import com.gamelauncher.app.core.game.DefaultGame
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.options.RotationMode
import com.gamelauncher.app.core.snapshot.SettingsSnapshot

/**
 * 앱 설정·즐겨찾기·실행 전 스냅샷을 한곳에 보관한다.
 * 값은 모두 즉시 저장(apply)되므로 앱을 껐다 켜도 유지된다.
 */
class GameLauncherPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var options: LaunchOptions
        get() = LaunchOptions(
            dndEnabled = prefs.getBoolean(KEY_DND, false),
            brightnessEnabled = prefs.getBoolean(KEY_BRIGHTNESS, true),
            brightnessPercent = prefs.getInt(KEY_BRIGHTNESS_PERCENT, LaunchOptions.DEFAULT_BRIGHTNESS),
            volumeEnabled = prefs.getBoolean(KEY_VOLUME, true),
            volumePercent = prefs.getInt(KEY_VOLUME_PERCENT, LaunchOptions.DEFAULT_VOLUME),
            rotationEnabled = prefs.getBoolean(KEY_ROTATION, true),
            rotationMode = RotationMode.fromName(prefs.getString(KEY_ROTATION_MODE, null)),
            cleanBackgroundEnabled = prefs.getBoolean(KEY_CLEAN, false),
            restoreAfterGame = prefs.getBoolean(KEY_RESTORE, true),
        ).normalized()
        set(value) {
            val safe = value.normalized()
            prefs.edit()
                .putBoolean(KEY_DND, safe.dndEnabled)
                .putBoolean(KEY_BRIGHTNESS, safe.brightnessEnabled)
                .putInt(KEY_BRIGHTNESS_PERCENT, safe.brightnessPercent)
                .putBoolean(KEY_VOLUME, safe.volumeEnabled)
                .putInt(KEY_VOLUME_PERCENT, safe.volumePercent)
                .putBoolean(KEY_ROTATION, safe.rotationEnabled)
                .putString(KEY_ROTATION_MODE, safe.rotationMode.name)
                .putBoolean(KEY_CLEAN, safe.cleanBackgroundEnabled)
                .putBoolean(KEY_RESTORE, safe.restoreAfterGame)
                .apply()
        }

    var targetPackage: String
        get() = prefs.getString(KEY_TARGET_PACKAGE, DefaultGame.PACKAGE) ?: DefaultGame.PACKAGE
        set(value) {
            prefs.edit().putString(KEY_TARGET_PACKAGE, value).apply()
        }

    var targetLabel: String
        get() = prefs.getString(KEY_TARGET_LABEL, DefaultGame.LABEL) ?: DefaultGame.LABEL
        set(value) {
            prefs.edit().putString(KEY_TARGET_LABEL, value).apply()
        }

    var favorites: Set<String>
        get() = prefs.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()
        set(value) {
            prefs.edit().putStringSet(KEY_FAVORITES, value).apply()
        }

    var excludedPackages: Set<String>
        get() = prefs.getStringSet(KEY_EXCLUDED, emptySet()) ?: emptySet()
        set(value) {
            prefs.edit().putStringSet(KEY_EXCLUDED, value).apply()
        }

    var sessionActive: Boolean
        get() = prefs.getBoolean(KEY_SESSION_ACTIVE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SESSION_ACTIVE, value).apply()
        }

    var lastLaunchMillis: Long
        get() = prefs.getLong(KEY_LAST_LAUNCH, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_LAUNCH, value).apply()
        }

    /** 실행 직전 스냅샷. 없으면 null. */
    var snapshot: SettingsSnapshot?
        get() {
            val map = SettingsSnapshot.KEYS.associateWith { key -> prefs.getString(key, null) }
            return SettingsSnapshot.fromPrefsMap(map)
        }
        set(value) {
            val editor = prefs.edit()
            if (value == null) {
                SettingsSnapshot.KEYS.forEach { editor.remove(it) }
            } else {
                value.toPrefsMap().forEach { (key, stored) -> editor.putString(key, stored) }
            }
            editor.apply()
        }

    private companion object {
        const val PREFS_NAME = "game_launcher_prefs"
        const val KEY_DND = "opt_dnd"
        const val KEY_BRIGHTNESS = "opt_brightness"
        const val KEY_BRIGHTNESS_PERCENT = "opt_brightness_percent"
        const val KEY_VOLUME = "opt_volume"
        const val KEY_VOLUME_PERCENT = "opt_volume_percent"
        const val KEY_ROTATION = "opt_rotation"
        const val KEY_ROTATION_MODE = "opt_rotation_mode"
        const val KEY_CLEAN = "opt_clean"
        const val KEY_RESTORE = "opt_restore"
        const val KEY_TARGET_PACKAGE = "target_package"
        const val KEY_TARGET_LABEL = "target_label"
        const val KEY_FAVORITES = "favorites"
        const val KEY_EXCLUDED = "excluded_packages"
        const val KEY_SESSION_ACTIVE = "session_active"
        const val KEY_LAST_LAUNCH = "last_launch"
    }
}
