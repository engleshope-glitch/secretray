package com.customkeyboard.danmoum.core

/**
 * 쌍자음·겹모음 입력 방식.
 * 삼성 단모음처럼 같은 키를 연타하는 DOUBLE_TAP 이 기본값이다(2026-12-20 v1.0.2부터).
 */
enum class DoubleConsonantMode(val key: String, val label: String) {
    DOUBLE_TAP("DOUBLE_TAP", "두 번 탭"),
    LONG_PRESS("LONG_PRESS", "길게 누르기"),
    SHIFT("SHIFT", "시프트 키");

    companion object {
        fun fromKey(key: String?, fallback: DoubleConsonantMode = DOUBLE_TAP): DoubleConsonantMode =
            entries.firstOrNull { it.key == key } ?: fallback
    }
}

/** 백스페이스를 길게 누를 때 */
enum class BackspaceLongPress(val key: String, val label: String) {
    REPEAT("REPEAT", "연속 삭제"),
    WORD("WORD", "단어 삭제");

    companion object {
        fun fromKey(key: String?, fallback: BackspaceLongPress = REPEAT): BackspaceLongPress =
            entries.firstOrNull { it.key == key } ?: fallback
    }
}

/** 키 진동 세기 */
enum class HapticStrength(val level: Int, val label: String, val durationMs: Long, val amplitude: Int) {
    LOW(1, "약", 8L, 50),
    MEDIUM(2, "중", 12L, 120),
    HIGH(3, "강", 18L, 230);

    companion object {
        fun fromLevel(level: Int, fallback: HapticStrength = MEDIUM): HapticStrength =
            entries.firstOrNull { it.level == level } ?: fallback
    }
}

/** 한손 모드: 키보드 본체를 화면 폭의 일부로 줄여 왼쪽/오른쪽에 붙인다(v1.0.6). */
enum class HandMode(val key: String, val label: String) {
    FULL("FULL", "전체"),
    LEFT("LEFT", "왼손"),
    RIGHT("RIGHT", "오른손");

    companion object {
        fun fromKey(key: String?, fallback: HandMode = FULL): HandMode =
            entries.firstOrNull { it.key == key } ?: fallback
    }
}

/**
 * 키보드 테마 프리셋.
 * v1.0.9: 라이트/다크 중 어느 계열인지 [isLight] 로 구분해 '시스템 설정 따르기'를 켤 때
 * 지금 쓰던 스킨을 밝은 계열·어두운 계열 중 맞는 쪽으로 이어받는다.
 */
enum class ThemePreset(val key: String, val label: String, val isLight: Boolean) {
    LIGHT("LIGHT", "라이트", true),
    DARK("DARK", "다크", false),
    SOFT_INDIGO("SOFT_INDIGO", "소프트 인디고", true),
    DEEP_GREEN("DEEP_GREEN", "딥 그린", false),
    WARM_SAND("WARM_SAND", "웜 샌드", true),
    MIDNIGHT("MIDNIGHT", "미드나잇", false);

    companion object {
        fun fromKey(key: String?, fallback: ThemePreset = LIGHT): ThemePreset =
            entries.firstOrNull { it.key == key } ?: fallback
    }
}

/** 키보드 설정 값(불변 데이터). 모든 범위는 [normalized]로 보정한다. */
data class KeyboardSettings(
    val keyboardHeightPercent: Int = 100,
    val keyGapDp: Int = 3,
    val cornerRadiusDp: Int = 12,
    val fontSizeSp: Int = 21,
    val screenMarginDp: Int = 4,
    /** v1.0.8: 툴바(divider)와 첫 키 줄 사이의 위 여백(dp). 기본 0dp, 0~32dp. */
    val topMarginDp: Int = 0,
    /** v1.0.7: 키보드 본체 아래~시스템 내비게이션 바 위쪽 바깥 여백(dp). 기본 0dp, 0~48dp. */
    val bottomMarginDp: Int = 0,
    val numberRow: Boolean = false,
    /** 수동 모드(themeFollowSystem=false)에서 쓰는 테마. */
    val theme: ThemePreset = ThemePreset.LIGHT,
    /** v1.0.9: 폰의 라이트/다크 모드 설정에 맞춰 스킨을 자동으로 바꿀지 여부. 기본 꺼짐(기존 동작 유지). */
    val themeFollowSystem: Boolean = false,
    /** v1.0.9: 시스템이 라이트 모드일 때 적용할 스킨. */
    val lightTheme: ThemePreset = ThemePreset.LIGHT,
    /** v1.0.9: 시스템이 다크 모드일 때 적용할 스킨. */
    val darkTheme: ThemePreset = ThemePreset.DARK,
    val hapticEnabled: Boolean = true,
    val hapticStrength: HapticStrength = HapticStrength.MEDIUM,
    val keyPopup: Boolean = true,
    val touchCorrection: Boolean = true,
    val spaceCursorSwipe: Boolean = true,
    val doubleConsonantMode: DoubleConsonantMode = DoubleConsonantMode.DOUBLE_TAP,
    val doubleTapWindowMs: Int = 320,
    val backspaceLongPress: BackspaceLongPress = BackspaceLongPress.REPEAT,
    val clipboardAutoCapture: Boolean = true,
    val handMode: HandMode = HandMode.FULL,
) {
    fun normalized(): KeyboardSettings = copy(
        keyboardHeightPercent = keyboardHeightPercent.coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT),
        keyGapDp = keyGapDp.coerceIn(MIN_KEY_GAP_DP, MAX_KEY_GAP_DP),
        cornerRadiusDp = cornerRadiusDp.coerceIn(MIN_CORNER_RADIUS_DP, MAX_CORNER_RADIUS_DP),
        fontSizeSp = fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP),
        screenMarginDp = screenMarginDp.coerceIn(MIN_SCREEN_MARGIN_DP, MAX_SCREEN_MARGIN_DP),
        topMarginDp = topMarginDp.coerceIn(MIN_TOP_MARGIN_DP, MAX_TOP_MARGIN_DP),
        bottomMarginDp = bottomMarginDp.coerceIn(MIN_BOTTOM_MARGIN_DP, MAX_BOTTOM_MARGIN_DP),
        doubleTapWindowMs = doubleTapWindowMs.coerceIn(MIN_DOUBLE_TAP_MS, MAX_DOUBLE_TAP_MS),
    )

    /**
     * v1.0.9: '시스템 설정 따르기' 토글 전환.
     * 켤 때 지금 쓰던 [theme] 이 밝은 계열이면 [lightTheme] 으로, 어두운 계열이면 [darkTheme] 으로
     * 이어받아 기존 스킨이 사라지지 않게 한다. 다른 쪽은 이미 고른 값을 그대로 둔다.
     * 끌 때는 [theme](수동 모드 스킨)을 그대로 유지한다.
     */
    fun withThemeFollowSystem(enabled: Boolean): KeyboardSettings = when {
        enabled == themeFollowSystem -> this
        enabled -> if (theme.isLight) copy(themeFollowSystem = true, lightTheme = theme)
        else copy(themeFollowSystem = true, darkTheme = theme)
        else -> copy(themeFollowSystem = false)
    }

    companion object {
        // v1.0.4: 손이 작은 사용자를 위해 최소 50%까지 줄일 수 있게 확장(기존 70%).
        const val MIN_HEIGHT_PERCENT = 50
        const val MAX_HEIGHT_PERCENT = 150
        const val MIN_KEY_GAP_DP = 0
        const val MAX_KEY_GAP_DP = 10
        const val MIN_CORNER_RADIUS_DP = 2
        const val MAX_CORNER_RADIUS_DP = 24
        const val MIN_FONT_SIZE_SP = 12
        const val MAX_FONT_SIZE_SP = 30
        const val MIN_SCREEN_MARGIN_DP = 0
        const val MAX_SCREEN_MARGIN_DP = 16
        // v1.0.8: 상하 여백. 위(툴바와 첫 키 줄 사이) 0~32dp, 아래(키보드 아래~내비게이션 바 위) 0~48dp.
        const val MIN_TOP_MARGIN_DP = 0
        const val MAX_TOP_MARGIN_DP = 32
        const val MIN_BOTTOM_MARGIN_DP = 0
        const val MAX_BOTTOM_MARGIN_DP = 48
        const val MIN_DOUBLE_TAP_MS = 150
        const val MAX_DOUBLE_TAP_MS = 500

        val DEFAULT = KeyboardSettings()
    }
}
