package com.customkeyboard.danmoum.data

import android.content.Context
import android.content.SharedPreferences
import com.customkeyboard.danmoum.core.BackspaceLongPress
import com.customkeyboard.danmoum.core.DoubleConsonantMode
import com.customkeyboard.danmoum.core.HandMode
import com.customkeyboard.danmoum.core.HapticStrength
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset

/** 설정과 클립보드 저장소를 SharedPreferences 에 보관한다. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun loadSettings(): KeyboardSettings {
        val d = KeyboardSettings.DEFAULT
        return KeyboardSettings(
            keyboardHeightPercent = sp.getInt(KEY_HEIGHT, d.keyboardHeightPercent),
            keyGapDp = sp.getInt(KEY_GAP, d.keyGapDp),
            cornerRadiusDp = sp.getInt(KEY_RADIUS, d.cornerRadiusDp),
            fontSizeSp = sp.getInt(KEY_FONT, d.fontSizeSp),
            screenMarginDp = sp.getInt(KEY_MARGIN, d.screenMarginDp),
            topMarginDp = sp.getInt(KEY_TOP_MARGIN, d.topMarginDp),
            bottomMarginDp = sp.getInt(KEY_BOTTOM_MARGIN, d.bottomMarginDp),
            numberRow = sp.getBoolean(KEY_NUMBER_ROW, d.numberRow),
            theme = ThemePreset.fromKey(sp.getString(KEY_THEME, d.theme.key), d.theme),
            themeFollowSystem = sp.getBoolean(KEY_THEME_FOLLOW_SYSTEM, d.themeFollowSystem),
            lightTheme = ThemePreset.fromKey(sp.getString(KEY_LIGHT_THEME, d.lightTheme.key), d.lightTheme),
            darkTheme = ThemePreset.fromKey(sp.getString(KEY_DARK_THEME, d.darkTheme.key), d.darkTheme),
            hapticEnabled = sp.getBoolean(KEY_HAPTIC, d.hapticEnabled),
            hapticStrength = HapticStrength.fromLevel(
                sp.getInt(KEY_HAPTIC_LEVEL, d.hapticStrength.level),
                d.hapticStrength,
            ),
            keyPopup = sp.getBoolean(KEY_POPUP, d.keyPopup),
            touchCorrection = sp.getBoolean(KEY_TOUCH_CORRECTION, d.touchCorrection),
            spaceCursorSwipe = sp.getBoolean(KEY_SPACE_SWIPE, d.spaceCursorSwipe),
            doubleConsonantMode = DoubleConsonantMode.fromKey(
                sp.getString(KEY_DOUBLE_CONSONANT_MODE, d.doubleConsonantMode.key),
                d.doubleConsonantMode,
            ),
            doubleTapWindowMs = sp.getInt(KEY_DOUBLE_TAP_WINDOW, d.doubleTapWindowMs),
            backspaceLongPress = BackspaceLongPress.fromKey(
                sp.getString(KEY_BACKSPACE_LONG_PRESS, d.backspaceLongPress.key),
                d.backspaceLongPress,
            ),
            clipboardAutoCapture = sp.getBoolean(KEY_CLIPBOARD_AUTO, d.clipboardAutoCapture),
            handMode = HandMode.fromKey(sp.getString(KEY_HAND_MODE, d.handMode.key), d.handMode),
        ).normalized()
    }

    fun saveSettings(settings: KeyboardSettings) {
        val v = settings.normalized()
        sp.edit()
            .putInt(KEY_HEIGHT, v.keyboardHeightPercent)
            .putInt(KEY_GAP, v.keyGapDp)
            .putInt(KEY_RADIUS, v.cornerRadiusDp)
            .putInt(KEY_FONT, v.fontSizeSp)
            .putInt(KEY_MARGIN, v.screenMarginDp)
            .putInt(KEY_TOP_MARGIN, v.topMarginDp)
            .putInt(KEY_BOTTOM_MARGIN, v.bottomMarginDp)
            .putBoolean(KEY_NUMBER_ROW, v.numberRow)
            .putString(KEY_THEME, v.theme.key)
            .putBoolean(KEY_THEME_FOLLOW_SYSTEM, v.themeFollowSystem)
            .putString(KEY_LIGHT_THEME, v.lightTheme.key)
            .putString(KEY_DARK_THEME, v.darkTheme.key)
            .putBoolean(KEY_HAPTIC, v.hapticEnabled)
            .putInt(KEY_HAPTIC_LEVEL, v.hapticStrength.level)
            .putBoolean(KEY_POPUP, v.keyPopup)
            .putBoolean(KEY_TOUCH_CORRECTION, v.touchCorrection)
            .putBoolean(KEY_SPACE_SWIPE, v.spaceCursorSwipe)
            .putString(KEY_DOUBLE_CONSONANT_MODE, v.doubleConsonantMode.key)
            .putInt(KEY_DOUBLE_TAP_WINDOW, v.doubleTapWindowMs)
            .putString(KEY_BACKSPACE_LONG_PRESS, v.backspaceLongPress.key)
            .putBoolean(KEY_CLIPBOARD_AUTO, v.clipboardAutoCapture)
            .putString(KEY_HAND_MODE, v.handMode.key)
            .apply()
    }

    var clipboardHistoryRaw: String
        get() = sp.getString(KEY_CLIPBOARD_HISTORY, "") ?: ""
        set(value) {
            sp.edit().putString(KEY_CLIPBOARD_HISTORY, value).apply()
        }

    var clipboardPinnedRaw: String
        get() = sp.getString(KEY_CLIPBOARD_PINNED, "") ?: ""
        set(value) {
            sp.edit().putString(KEY_CLIPBOARD_PINNED, value).apply()
        }

    /** 설정 변경을 즉시 감지해 화면을 다시 그리기 위한 리스너 등록(v1.0.7). */
    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val NAME = "danmoum_keyboard_prefs"

        private const val KEY_HEIGHT = "kb_height_pct"
        private const val KEY_GAP = "key_gap_dp"
        private const val KEY_RADIUS = "corner_radius_dp"
        private const val KEY_FONT = "font_size_sp"
        private const val KEY_MARGIN = "screen_margin_dp"
        private const val KEY_TOP_MARGIN = "top_margin_dp"
        private const val KEY_BOTTOM_MARGIN = "bottom_margin_dp"
        private const val KEY_NUMBER_ROW = "number_row"
        private const val KEY_THEME = "theme"
        private const val KEY_THEME_FOLLOW_SYSTEM = "theme_follow_system"
        private const val KEY_LIGHT_THEME = "light_theme"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_HAPTIC = "haptic_enabled"
        private const val KEY_HAPTIC_LEVEL = "haptic_level"
        private const val KEY_POPUP = "key_popup"
        private const val KEY_TOUCH_CORRECTION = "touch_correction"
        private const val KEY_SPACE_SWIPE = "space_cursor_swipe"
        private const val KEY_DOUBLE_CONSONANT_MODE = "double_consonant_mode"
        private const val KEY_DOUBLE_TAP_WINDOW = "double_tap_window_ms"
        private const val KEY_BACKSPACE_LONG_PRESS = "backspace_long_press"
        private const val KEY_CLIPBOARD_AUTO = "clipboard_auto_capture"
        private const val KEY_HAND_MODE = "hand_mode"
        private const val KEY_CLIPBOARD_HISTORY = "clipboard_history"
        private const val KEY_CLIPBOARD_PINNED = "clipboard_pinned"
    }
}
