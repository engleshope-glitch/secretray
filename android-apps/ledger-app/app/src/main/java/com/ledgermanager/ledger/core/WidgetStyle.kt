package com.ledgermanager.ledger.core

/**
 * 홈 화면 `＋ 빠른 기록` 위젯의 모양 — 배경 투명도 · 배경 테마 · 글자/아이콘 색.
 *
 * 다른 앱(메모·할일·일정) 위젯과 같은 규칙·같은 색을 써서 홈 화면에서 한 벌처럼 보이게 한다.
 * 안드로이드에 기대지 않는 순수 코틀린이라 단위 테스트로 색 계산을 그대로 검증한다.
 * 위젯(`QuickEntryWidgetProvider`)과 설정 화면의 미리보기가 **같은 함수**로 색을 얻으므로
 * 화면에서 고른 모양과 홈 화면 위젯이 어긋나지 않는다.
 *
 * 색은 모두 ARGB(`0xAARRGGBB`) 정수다.
 * - 배경: 테마의 바탕색(라이트 `#FFFFFF` / 다크 `#1C1C21`)에 투명도 알파를 곱한다.
 * - 글자: `＋` 와 `빠른 기록` 모두 같은 색(자동이면 바탕에 맞춰 흰색/검정 계열).
 * - 테두리: 투명(0%)은 테두리도 그리지 않고, 반투명·불투명은 테마의 옅은 테두리를 유지한다.
 *
 * 기본값([DEFAULT])은 v1.0.1 까지의 모양과 가장 가까운 **불투명 · 시스템 · 자동**이다.
 *
 * ## 자동 글자색과 배경화면
 *
 * 배경 투명도 0% 면 위젯 바탕이 완전히 비어 홈 화면 배경화면이 그대로 드러난다.
 * 이때 `자동` 은 테마만 보지 않고 배경화면 밝기(`wallpaperDark` — `WallpaperContrast` 가 읽어 온 값)까지 본다.
 *
 * 규칙(단위 테스트로 고정):
 * - 배경 테마 `다크` → 투명도와 무관하게 **항상 흰색 계열**.
 * - 배경 테마 `시스템` + 다크모드 → 투명도와 무관하게 **항상 흰색 계열**.
 * - 배경 테마 `시스템` + 라이트모드 + 투명도 0% → **배경화면이 어두울 때만** 흰색 계열.
 * - 배경 테마 `라이트` → 항상 검정 계열(사용자가 고른 테마를 존중).
 * - 불투명·반투명은 위젯 바탕이 보이므로 배경화면을 보지 않는다.
 */

/** 배경 투명도. 알파는 0(완전 투명) ~ 255(불투명). */
enum class WidgetTransparency(val percent: Int, val wire: String, val label: String) {
    TRANSPARENT(0, "transparent", "투명"),
    SEMI(50, "semi", "반투명"),
    OPAQUE(100, "opaque", "불투명"),
    ;

    /** 0 → 0, 50 → 128, 100 → 255 (반올림). */
    val alpha: Int get() = (percent * 255 + 50) / 100

    /** 설정 화면에 그대로 쓰는 이름: `불투명 (100%)`. */
    val optionLabel: String get() = "$label ($percent%)"

    companion object {
        /** 고르지 않았거나 모르는 값(예전 저장값·빈 값)이면 불투명. */
        fun of(raw: String?): WidgetTransparency = entries.firstOrNull { it.wire == raw } ?: OPAQUE
    }
}

/** 위젯 배경 테마. `시스템` 은 홈 화면(기기)의 라이트/다크를 따른다. */
enum class WidgetTheme(val wire: String, val label: String) {
    SYSTEM("system", "시스템"),
    LIGHT("light", "라이트"),
    DARK("dark", "다크"),
    ;

    companion object {
        fun of(raw: String?): WidgetTheme = entries.firstOrNull { it.wire == raw } ?: SYSTEM
    }
}

/** 위젯 글자·아이콘 색. */
enum class WidgetTextColor(val wire: String, val label: String) {
    /** 배경 테마(필요하면 배경화면 밝기까지)에 맞춰 읽기 좋은 색을 고른다. */
    AUTO("auto", "자동"),
    WHITE("white", "흰색"),
    BLACK("black", "검정"),
    ;

    companion object {
        fun of(raw: String?): WidgetTextColor = entries.firstOrNull { it.wire == raw } ?: AUTO
    }
}

/** 위젯 레이아웃(`res/layout/widget_quick_entry.xml`)의 기본 글자 크기(sp). */
object WidgetTextSize {
    const val PLUS_SP = 26f
    const val LABEL_SP = 11f
}

data class WidgetStyle(
    val transparency: WidgetTransparency = WidgetTransparency.OPAQUE,
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val textColor: WidgetTextColor = WidgetTextColor.AUTO,
) {

    /** 이 스타일이 실제로 그릴 테마가 어두운 쪽인가(배경화면은 보지 않는다). */
    fun isDark(systemDark: Boolean): Boolean = when (theme) {
        WidgetTheme.SYSTEM -> systemDark
        WidgetTheme.LIGHT -> false
        WidgetTheme.DARK -> true
    }

    /**
     * 위젯이 놓이는 바탕이 실제로 어두운가 — 배경 그림·테두리·`자동` 글자색의 기준.
     *
     * [isDark] 와 다른 점은 **투명도 0%** 일 때다. 바탕을 완전히 비우면 위젯 뒤에 홈 화면
     * 배경화면이 그대로 보이므로, 배경화면이 어두우면 이 위젯의 바탕도 어두운 것으로 본다.
     *
     * @param wallpaperDark 홈 화면 배경화면이 어두운가. `null` 이면 알 수 없음 → [isDark] 로 폴백.
     */
    fun backgroundIsDark(systemDark: Boolean, wallpaperDark: Boolean? = null): Boolean = when (theme) {
        WidgetTheme.SYSTEM -> systemDark || (transparency == WidgetTransparency.TRANSPARENT && wallpaperDark == true)
        WidgetTheme.LIGHT -> false
        WidgetTheme.DARK -> true
    }

    /**
     * 글자색을 정하려고 홈 화면 배경화면의 밝기를 읽어야 하는가.
     *
     * 0% 투명 + `시스템` 테마 + 라이트모드 + `자동` 일 때만 결과가 달라질 수 있으므로,
     * 그때만 `WallpaperManager` 를 부른다(다른 조합에서는 읽지 않는다).
     */
    fun needsWallpaperContrast(systemDark: Boolean): Boolean =
        transparency == WidgetTransparency.TRANSPARENT &&
            theme == WidgetTheme.SYSTEM &&
            !systemDark &&
            textColor == WidgetTextColor.AUTO

    /** 위젯 바탕 ARGB — 테마 바탕색 + 투명도 알파. */
    fun backgroundArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int {
        val rgb = if (backgroundIsDark(systemDark, wallpaperDark)) DARK_BG else LIGHT_BG
        return argb(transparency.alpha, rgb)
    }

    /** `＋` 와 `빠른 기록` 글자 색(위젯 아이콘도 같은 색을 쓴다). */
    fun textArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int = when (textColor) {
        WidgetTextColor.AUTO ->
            argb(OPAQUE_ALPHA, if (backgroundIsDark(systemDark, wallpaperDark)) DARK_TEXT else LIGHT_TEXT)
        WidgetTextColor.WHITE -> argb(OPAQUE_ALPHA, WHITE)
        WidgetTextColor.BLACK -> argb(OPAQUE_ALPHA, BLACK)
    }

    /** `＋` 를 조금 옅게 그릴 때 쓰는 색(같은 계열). */
    fun plusArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int = textArgb(systemDark, wallpaperDark)

    /**
     * 1dp 테두리 색.
     *
     * 배경 투명도 **0%** 는 테두리도 그리지 않는다(완전 투명) — 다른 앱 위젯과 같은 동작이다.
     */
    fun strokeArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int = when {
        transparency == WidgetTransparency.TRANSPARENT -> 0x00000000
        backgroundIsDark(systemDark, wallpaperDark) -> argb(LIGHT_STROKE_ALPHA, WHITE)
        else -> argb(DARK_STROKE_ALPHA, DARK_STROKE_RGB)
    }

    /** 저장값(문자열)에서 되살린다. 모르는 값은 각 항목의 기본값으로. */
    companion object {

        /** 고르지 않았을 때 — 불투명 · 시스템 테마 · 자동 글자색. */
        val DEFAULT = WidgetStyle()

        private const val OPAQUE_ALPHA = 0xFF

        private const val WHITE = 0xFFFFFF
        private const val BLACK = 0x000000

        /** 메모·할일·일정 위젯과 같은 바탕색(라이트 #FFFFFF / 다크 #1C1C21). */
        private const val LIGHT_BG = 0xFFFFFF
        private const val DARK_BG = 0x1C1C21

        private const val LIGHT_TEXT = 0x1B1B1F
        private const val DARK_TEXT = 0xF3F3F6

        /** 라이트 테마 테두리 — `#1F20212B`. */
        private const val DARK_STROKE_RGB = 0x20212B
        private const val DARK_STROKE_ALPHA = 0x1F

        /** 다크 테마 테두리 — `#33FFFFFF`. */
        private const val LIGHT_STROKE_ALPHA = 0x33

        fun of(
            transparency: String?,
            theme: String?,
            textColor: String?,
        ): WidgetStyle = WidgetStyle(
            transparency = WidgetTransparency.of(transparency),
            theme = WidgetTheme.of(theme),
            textColor = WidgetTextColor.of(textColor),
        )

        private fun argb(alpha: Int, rgb: Int): Int = (alpha shl 24) or (rgb and 0xFFFFFF)
    }
}
