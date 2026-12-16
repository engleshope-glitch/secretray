package com.memomanager.memo.core

import kotlin.math.roundToInt

/**
 * 홈 화면 위젯의 스타일 — 배경 투명도 · 배경 테마 · 글자색 · 글자 크기 (v1.0.3 ~ v1.0.6).
 *
 * 안드로이드에 기대지 않는 순수 코틀린이라 단위 테스트로 색 계산을 그대로 검증한다.
 * 위젯(`MemoWidgetProvider`)과 설정 화면의 미리보기가 **같은 함수**로 색을 얻으므로
 * 화면에서 고른 모양과 홈 화면 위젯이 어긋나지 않는다.
 *
 * 색은 모두 ARGB(`0xAARRGGBB`) 정수다.
 * - 배경: 테마의 바탕색(라이트 `#FFFFFF` / 다크 `#1C1C21`)에 투명도 알파를 곱한다.
 * - 글자: 제목·메모 문구는 진한 색, 개수·날짜·`↻` 아이콘은 한 단계 옅은 색.
 * - 테두리: 배경 투명도와 상관없이 테마의 옅은 테두리를 유지한다(투명 위젯도 위치를 알아보게).
 *
 * v1.0.2 까지의 모양이 기본값이다 — [DEFAULT] = 불투명 · 시스템 테마 · 자동 글자색 · 보통 크기.
 *
 * ## v1.0.4 — 어두운 배경 위에서 `자동` 글자색
 *
 * `자동` 은 "배경 테마"만 보고 글자색을 골랐기 때문에, **배경 투명도 0%** 로 바탕을 완전히 비우면
 * 홈 화면 배경화면이 그대로 드러나는데도 테마가 라이트(또는 라이트 모드의 `시스템`)면
 * 어두운 배경화면 위에 검정 글자가 놓여 보이지 않았다. 이제 0% 일 때는 배경화면의 밝기
 * (`wallpaperDark` — `WallpaperContrast` 가 읽어 온 값)까지 보고 글자색을 고른다.
 *
 * 규칙(단위 테스트로 고정):
 * - 배경 테마 `다크` → 투명도와 무관하게 **항상 흰색 계열**.
 * - 배경 테마 `시스템` + 다크모드 → 투명도와 무관하게 **항상 흰색 계열**.
 * - 배경 테마 `시스템` + 라이트모드 + 투명도 0% → **배경화면이 어두울 때만** 흰색 계열
 *   (밝은 배경화면·알 수 없음이면 v1.0.3 과 같이 검정 계열).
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
        /** v1.0.2 처럼 불투명이 기본. 모르는 값(예전 저장값·빈 값)도 불투명으로 읽는다. */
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

/** 위젯 글자색(제목·메모 문구·날짜·아이콘 틴트). */
enum class WidgetTextColor(val wire: String, val label: String) {
    /** 배경 테마(필요하면 배경화면 밝기까지)에 맞춰 읽기 좋은 색을 고른다(v1.0.2 와 같은 색). */
    AUTO("auto", "자동"),
    WHITE("white", "흰색"),
    BLACK("black", "검정"),
    ;

    companion object {
        fun of(raw: String?): WidgetTextColor = entries.firstOrNull { it.wire == raw } ?: AUTO
    }
}

/**
 * 위젯 글자 크기 — `작게` · `보통` · `크게` · `아주 크게` (v1.0.6 에서 4단계로 넓혔다).
 *
 * 배율은 레이아웃의 기본 sp([WidgetTextSize])에 곱해 쓴다 — 제목·메모 문구·날짜·개수·빈 안내·
 * `📌` 가 함께 커지거나 작아지므로 한 줄에 들어가는 글자 수가 달라지고, 위젯 높이가 그대로면 보이는 줄 수가 달라진다.
 *
 * v1.0.6: `할일관리`·`일정관리` 와 같은 기준으로 `작게`(0.85×)를 더해 **네 단계**가 되었다.
 * `작게` 메모 문구는 12.6sp 로 v1.0.4 `보통`(12.5sp)과 비슷해 위젯이 빽빽해진다.
 * 저장값(`normal`/`large`/`xlarge`)은 그대로 읽히고, 없거나 모르는 값은 `보통` 이다.
 */
enum class WidgetFontSize(val wire: String, val label: String, val scale: Float) {
    SMALL("small", "작게", 0.85f),
    NORMAL("normal", "보통", 1.0f),
    LARGE("large", "크게", 1.15f),
    XLARGE("xlarge", "아주 크게", 1.3f),
    ;

    companion object {
        /** 고르지 않았거나 모르는 값이면 v1.0.3 과 같은 보통 크기. */
        fun of(raw: String?): WidgetFontSize = entries.firstOrNull { it.wire == raw } ?: NORMAL
    }
}

/**
 * 위젯 레이아웃(`res/layout/widget_memo.xml`)의 기본 글자 크기(sp).
 *
 * 글자 크기 옵션은 이 값에 배율을 곱하고, 같은 값이 레이아웃 XML 에도 들어 있다
 * (`WidgetTextSizingTest` 가 둘이 어긋나지 않는지 확인한다).
 *
 * v1.0.5: 실기기 홈 화면에서 v1.0.4(`12.5sp` 문구)가 시스템 글자보다 작아 보인다는 피드백으로
 * 한 단계 이상 올렸다 — 제목 13 → 16, 개수·빈 안내 11/12 → 13, 메모 문구 12.5 → 14.8,
 * 날짜·`📌` 11 → 12.5. 문구 14.8sp 는 배율을 곱해도 목표 범위에 떨어진다:
 * `작게` 12.6sp · `크게` 17.0sp · `아주 크게` 19.2sp (v1.0.6 4단계 기준).
 *
 * v1.0.7: 메모 줄이 제목([MEMO_SP], 굵게) + 요약([SUMMARY_SP]) + 분류 배지([KIND_SP]) + 날짜로 나뉘었다.
 * 제목은 v1.0.6 의 메모 문구 크기(14.8sp)를 그대로 써서 한눈에 들어오게 하고, 요약·배지는 한 단계 작게 둔다.
 */
object WidgetTextSize {
    const val TITLE_SP = 16f
    const val COUNT_SP = 13f
    const val EMPTY_SP = 13f
    const val MEMO_SP = 14.8f
    const val SUMMARY_SP = 12.8f
    const val KIND_SP = 11.5f
    const val DATE_SP = 12.5f
    const val PIN_SP = 12.5f
    const val TAB_SP = 12.5f
}

data class WidgetStyle(
    val transparency: WidgetTransparency = WidgetTransparency.OPAQUE,
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val textColor: WidgetTextColor = WidgetTextColor.AUTO,
    val fontSize: WidgetFontSize = WidgetFontSize.NORMAL,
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

    /** 제목(`메모`) 색. */
    fun titleArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int =
        textArgbOf(systemDark, wallpaperDark, DARK_TITLE, LIGHT_TITLE)

    /** 메모 문구 색. */
    fun textArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int =
        textArgbOf(systemDark, wallpaperDark, DARK_TEXT, LIGHT_TEXT)

    /** 개수·날짜·빈 안내처럼 한 단계 옅은 글자 색. */
    fun subArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int = when (textColor) {
        WidgetTextColor.AUTO ->
            argb(OPAQUE_ALPHA, if (backgroundIsDark(systemDark, wallpaperDark)) DARK_SUB else LIGHT_SUB)
        WidgetTextColor.WHITE -> argb(DIM_WHITE_ALPHA, WHITE)
        WidgetTextColor.BLACK -> argb(DIM_BLACK_ALPHA, BLACK)
    }

    /** `↻` 아이콘 틴트 — 글자색과 같은 계열(옅은 쪽). */
    fun iconArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int =
        subArgb(systemDark, wallpaperDark)

    /**
     * 1dp 테두리 색.
     *
     * v1.0.5: 배경 투명도 **0%** 는 테두리도 그리지 않는다(완전 투명) — `할일관리` 와 같은 동작이다.
     * 반투명·불투명은 바탕([backgroundIsDark])의 반대쪽 옅은 색 테두리를 배경 그림에 유지한다.
     */
    fun strokeArgb(systemDark: Boolean, wallpaperDark: Boolean? = null): Int = when {
        transparency == WidgetTransparency.TRANSPARENT -> 0x00000000
        backgroundIsDark(systemDark, wallpaperDark) -> argb(LIGHT_STROKE_ALPHA, WHITE)
        else -> argb(DARK_STROKE_ALPHA, DARK_STROKE_RGB)
    }

    /** 레이아웃 기본 크기 [baseSp] 에 글자 크기 배율을 곱한 값(0.1sp 단위 반올림). */
    fun scaledSp(baseSp: Float): Float = (baseSp * fontSize.scale * 10f).roundToInt() / 10f

    private fun textArgbOf(
        systemDark: Boolean,
        wallpaperDark: Boolean?,
        darkRgb: Int,
        lightRgb: Int,
    ): Int = when (textColor) {
        WidgetTextColor.AUTO ->
            argb(OPAQUE_ALPHA, if (backgroundIsDark(systemDark, wallpaperDark)) darkRgb else lightRgb)
        WidgetTextColor.WHITE -> argb(OPAQUE_ALPHA, WHITE)
        WidgetTextColor.BLACK -> argb(OPAQUE_ALPHA, BLACK)
    }

    /** 저장값(문자열)에서 되살린다. 모르는 값은 각 항목의 기본값으로. */
    companion object {

        /** v1.0.2 와 같은 모양 — 불투명 · 시스템 테마 · 자동 글자색 · 보통 크기. */
        val DEFAULT = WidgetStyle()

        private const val OPAQUE_ALPHA = 0xFF
        private const val DIM_WHITE_ALPHA = 0xCC
        private const val DIM_BLACK_ALPHA = 0x99

        private const val WHITE = 0xFFFFFF
        private const val BLACK = 0x000000

        /** 위젯 바탕의 기준색 — 분류 배지 색의 대비를 계산할 때 함께 쓴다(v1.0.11). */
        const val LIGHT_BG = 0xFFFFFF
        const val DARK_BG = 0x1C1C21

        private const val LIGHT_TITLE = 0x1B1B1F
        private const val DARK_TITLE = 0xF3F3F6
        private const val LIGHT_TEXT = 0x2A2A31
        private const val DARK_TEXT = 0xE4E4EA
        private const val LIGHT_SUB = 0x74747F
        private const val DARK_SUB = 0x9A9AA6

        /** 라이트 테마 테두리 — `#1F20212B` (v1.0.2 의 widget_stroke). */
        private const val DARK_STROKE_RGB = 0x20212B
        private const val DARK_STROKE_ALPHA = 0x1F

        /** 다크 테마 테두리 — `#33FFFFFF` (v1.0.2 의 values-night widget_stroke). */
        private const val LIGHT_STROKE_ALPHA = 0x33

        fun of(
            transparency: String?,
            theme: String?,
            textColor: String?,
            fontSize: String? = null,
        ): WidgetStyle = WidgetStyle(
            transparency = WidgetTransparency.of(transparency),
            theme = WidgetTheme.of(theme),
            textColor = WidgetTextColor.of(textColor),
            fontSize = WidgetFontSize.of(fontSize),
        )

        private fun argb(alpha: Int, rgb: Int): Int = (alpha shl 24) or (rgb and 0xFFFFFF)
    }
}
