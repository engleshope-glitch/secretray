package com.gamelauncher.app.data

import android.content.Context
import com.gamelauncher.app.core.game.DefaultGame
import com.gamelauncher.app.core.options.DndMode
import com.gamelauncher.app.core.options.FrameLimit
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.options.PerformanceMode
import com.gamelauncher.app.core.options.ResolutionMode
import com.gamelauncher.app.core.options.RotationMode
import com.gamelauncher.app.core.profile.GameProfile
import com.gamelauncher.app.core.profile.ProfileCodec
import com.gamelauncher.app.core.snapshot.SettingsSnapshot

/**
 * 앱 설정·게임별 프로필·즐겨찾기·실행 전 스냅샷을 한곳에 보관한다.
 * 값은 모두 즉시 저장(apply)되므로 앱을 껐다 켜도 유지된다.
 *
 * v1.0.1 — 옵션 1세트·대상 게임 1개 구조에서 **게임별 프로필 목록**으로 바꿨다.
 *  - [profiles]: 등록한 게임마다 하나씩, 각자 자기 [LaunchOptions] 를 가진다.
 *  - [activePackage]: 지금 화면에 보이고 원터치 실행·위젯이 실행할 게임.
 *  - 예전(v1.0.0) 저장값(`opt_*`, `target_package`, `target_label`)이 있으면 자동으로 프로필 1개로 읽어 준다.
 */
class GameLauncherPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ 게임 프로필

    /** 등록한 게임 프로필 전체. 항상 1개 이상을 돌려준다. */
    fun profiles(): List<GameProfile> {
        val raw = prefs.getString(KEY_PROFILES, null)
        if (raw != null) {
            val decoded = ProfileCodec.decode(raw)
            if (decoded.profiles.isNotEmpty()) return decoded.profiles
        }
        return listOf(legacyProfile())
    }

    /** 지금 선택된(활성) 게임 패키지. 저장 값이 목록에 없으면 첫 프로필로 돌아간다. */
    val activePackage: String
        get() {
            val list = profiles()
            val stored = prefs.getString(KEY_ACTIVE_PACKAGE, null)
            return list.firstOrNull { it.packageName == stored }?.packageName ?: list.first().packageName
        }

    /** 지금 선택된 게임의 프로필. */
    fun activeProfile(): GameProfile {
        val list = profiles()
        val active = activePackage
        return list.firstOrNull { it.packageName == active } ?: list.first()
    }

    private fun save(profiles: List<GameProfile>, activePackage: String) {
        val safe = profiles.map { it.normalized() }
            .filter { it.packageName.isNotEmpty() }
            .distinctBy { it.packageName }
        val chosen = safe.firstOrNull { it.packageName == activePackage }?.packageName
            ?: safe.firstOrNull()?.packageName
            ?: DefaultGame.PACKAGE
        prefs.edit()
            .putString(KEY_PROFILES, ProfileCodec.encode(safe, chosen))
            .putString(KEY_ACTIVE_PACKAGE, chosen)
            .apply()
    }

    /** 프로필 추가 또는 같은 패키지의 프로필 교체. */
    fun upsertProfile(profile: GameProfile) {
        val safe = profile.normalized()
        if (safe.packageName.isEmpty()) return
        val list = profiles().toMutableList()
        val index = list.indexOfFirst { it.packageName == safe.packageName }
        if (index >= 0) list[index] = safe else list += safe
        save(list, activePackage)
    }

    /** 활성 게임을 바꾼다. 목록에 없는 패키지는 무시한다. */
    fun setActive(packageName: String) {
        val list = profiles()
        if (list.none { it.packageName == packageName }) return
        save(list, packageName)
    }

    /** 프로필 하나를 지운다. 마지막 하나는 지우지 않는다. 지웠으면 true. */
    fun removeProfile(packageName: String): Boolean {
        val list = profiles()
        if (list.size <= 1) return false
        val remaining = list.filterNot { it.packageName == packageName }
        if (remaining.size == list.size) return false
        val nextActive = if (activePackage == packageName) remaining.first().packageName else activePackage
        save(remaining, nextActive)
        return true
    }

    /** 활성 프로필의 옵션을 바꾼다. */
    fun updateActiveOptions(transform: (LaunchOptions) -> LaunchOptions) {
        val list = profiles()
        val active = activePackage
        val updated = list.map { profile ->
            if (profile.packageName == active) {
                profile.copy(options = transform(profile.options).normalized())
            } else {
                profile
            }
        }
        save(updated, active)
    }

    /** 활성 프로필의 이름을 바꾼다. */
    fun renameActiveProfile(name: String) {
        val list = profiles()
        val active = activePackage
        val updated = list.map { profile ->
            if (profile.packageName == active) profile.copy(profileName = name).normalized() else profile
        }
        save(updated, active)
    }

    // ------------------------------------------------------------ 활성 프로필의 옵션·대상(호환)

    var options: LaunchOptions
        get() = activeProfile().options
        set(value) {
            updateActiveOptions { value.normalized() }
        }

    var targetPackage: String
        get() = activeProfile().packageName
        set(value) {
            setActive(value)
        }

    var targetLabel: String
        get() = activeProfile().label
        set(value) {
            val list = profiles()
            val active = activePackage
            save(list.map { if (it.packageName == active) it.copy(label = value) else it }, active)
        }

    // ------------------------------------------------------------ 예전(v1.0.0) 저장값 읽기

    private fun legacyProfile(): GameProfile {
        val packageName = prefs.getString(KEY_TARGET_PACKAGE, null)?.takeIf { it.isNotBlank() }
            ?: DefaultGame.PACKAGE
        val label = prefs.getString(KEY_TARGET_LABEL, null)?.takeIf { it.isNotBlank() }
            ?: if (packageName == DefaultGame.PACKAGE) DefaultGame.LABEL else packageName
        val legacyOptions = LaunchOptions(
            dndEnabled = prefs.getBoolean(KEY_DND, false),
            dndMode = DndMode.PRIORITY,
            brightnessEnabled = prefs.getBoolean(KEY_BRIGHTNESS, true),
            brightnessPercent = prefs.getInt(KEY_BRIGHTNESS_PERCENT, LaunchOptions.DEFAULT_BRIGHTNESS),
            volumeEnabled = prefs.getBoolean(KEY_VOLUME, true),
            volumePercent = prefs.getInt(KEY_VOLUME_PERCENT, LaunchOptions.DEFAULT_VOLUME),
            rotationEnabled = prefs.getBoolean(KEY_ROTATION, true),
            rotationMode = RotationMode.fromName(prefs.getString(KEY_ROTATION_MODE, null)),
            cleanBackgroundEnabled = prefs.getBoolean(KEY_CLEAN, false),
            restoreAfterGame = prefs.getBoolean(KEY_RESTORE, true),
        ).normalized()
        return GameProfile(
            packageName = packageName,
            label = label,
            options = legacyOptions,
        ).normalized()
    }

    // ------------------------------------------------------------ 즐겨찾기·제외·세션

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
        const val KEY_PROFILES = "profiles_v1"
        const val KEY_ACTIVE_PACKAGE = "active_profile_package"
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
