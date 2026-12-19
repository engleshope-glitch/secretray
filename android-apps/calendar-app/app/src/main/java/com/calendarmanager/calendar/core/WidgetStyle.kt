package com.calendarmanager.calendar.core

import kotlin.math.roundToInt

/**
 * 홈 화면 위젯 스타일 — 배경 투명도·테마·글자색·글자 크기.
 *
 * 안드로이드 리소스에 기대지 않는 순수 계산이라 단위 테스트로 ARGB 값과 sp 값을 그대로 검증한다.
 * (위젯 리시버는 [WidgetStyles.resolve] 가 준 색과 [WidgetFontSizes] 가 준 sp 를 RemoteViews 에 넣기만 한다.)
 *
 * 두 위젯(오늘/다가오는 일정, 월간 미니 달력)이 같은 팔레트·글자 크기를 쓴다.
 */
enum class WidgetTransparency(val percent: Int, val label: String) {
    CLEAR(0, "투명 (0%)"),
    HALF(50, "반투명 (50%)"),
    OPAQUE(100, "불투명 (100%)"),
    ;

    /** 배경 알파(0·128·255). */
    val alpha: Int get() = when (this) {
        CLEAR -> 0x00
        HALF -> 0x80
        OPAQUE -> 0xFF
    }

    companion object {
        fun of(raw: String?): WidgetTransparency =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OPAQUE
    }
}

enum class WidgetThemeChoice(val label: String) {
    SYSTEM("시스템(자동)"),
    LIGHT("라이트"),
    DARK("다크"),
    ;

    companion object {
        fun of(raw: String?): WidgetThemeChoice =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

/**
 * 위젯 글자 크기 단계 — `작게` / `보통` / `크게` / `아주 크게` (v1.1.3 에서 4단계로 넓혔다).
 *
 * 달력 칸이 좁은 기기·작은 위젯에서는 글자를 무조건 키우면 오히려 칸 밖으로 넘치므로,
 * v1.1.2 화면 그대로인 `작게` 부터 `보통`(한 단계 상향) · `크게` · `아주 크게` 까지 직접 고를 수 있게 한다.
 * **날짜 숫자**(달력 날짜·요일·월 이름)와 **일정 제목**(칩·`+N`·오늘 일정 줄)에 같은 4단계를 따로 고른다.
 * 역할별 실제 sp 값은 [WidgetFontSizes] 가 계산한다(순수 함수라 단위 테스트로 검증).
 */
enum class WidgetFontSize(val label: String, val scale: Float) {
    /** 세 앱이 같은 4단계 비율을 쓴다 — `작게` 0.85× · `보통` 1.0× · `크게` 1.15× · `아주 크게` 1.3×. */
    SMALL("작게", 0.85f),
    NORMAL("보통", 1.0f),
    LARGE("크게", 1.15f),
    XLARGE("아주 크게", 1.3f),
    ;

    companion object {
        fun of(raw: String?): WidgetFontSize =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

/** 위젯 한 장에 쓰는 역할별 글자 크기(sp). */
data class WidgetTypeScale(
    val monthLabel: Float,
    val weekday: Float,
    val dayNumber: Float,
    val chip: Float,
    val overflow: Float,
    val todayTitle: Float,
    val todayCount: Float,
    val todayRowTitle: Float,
    val todayRowWhen: Float,
    val todayDot: Float,
    val todayEmpty: Float,
    val todayMore: Float,
    /** 위장 상단의 분류 탭(`전체 | 업무 | …`) 글자 크기. */
    val tab: Float,
)

/**
 * 선택한 글자 크기별 sp 값.
 *
 * `보통`(v1.1.3 기준값)이 v1.1.2 `보통` 보다 한 단계 크고, `작게`(×0.85) · `크게`(×1.15) · `아주 크게`(×1.3)는
 * 메모관리·할일관리와 같은 4단계 비율을 쓴다. 0.5sp 단위로 맞춰 화면에서 또렷하게 떨어지게 한다.
 */
object WidgetFontSizes {

    // v1.1.3 `보통` 기준 — v1.1.2 는 월 15 · 요일 12 · 날짜 12 · 칩 11.5 · 오늘 줄 제목 14sp 였다.
    const val MONTH_LABEL_SP = 16.5f
    const val WEEKDAY_SP = 13f
    const val DAY_NUMBER_SP = 12.5f
    const val CHIP_SP = 12f
    const val OVERFLOW_SP = 12f
    const val TODAY_TITLE_SP = 16f
    const val TODAY_COUNT_SP = 13f
    const val TODAY_ROW_TITLE_SP = 15f
    const val TODAY_ROW_WHEN_SP = 13f
    const val TODAY_DOT_SP = 11f
    const val TODAY_EMPTY_SP = 14f
    const val TODAY_MORE_SP = 12.5f
    const val TAB_SP = 12.5f

    /**
     * 역할별 sp — **날짜 축**(월 이름·요일·날짜 숫자)과 **제목 축**(칩·`+N`·오늘 일정)을 따로 받는다.
     */
    fun of(dateSize: WidgetFontSize, titleSize: WidgetFontSize): WidgetTypeScale = WidgetTypeScale(
        monthLabel = sp(MONTH_LABEL_SP, dateSize),
        weekday = sp(WEEKDAY_SP, dateSize),
        dayNumber = sp(DAY_NUMBER_SP, dateSize),
        chip = sp(CHIP_SP, titleSize),
        overflow = sp(OVERFLOW_SP, titleSize),
        todayTitle = sp(TODAY_TITLE_SP, titleSize),
        todayCount = sp(TODAY_COUNT_SP, titleSize),
        todayRowTitle = sp(TODAY_ROW_TITLE_SP, titleSize),
        todayRowWhen = sp(TODAY_ROW_WHEN_SP, titleSize),
        todayDot = sp(TODAY_DOT_SP, titleSize),
        todayEmpty = sp(TODAY_EMPTY_SP, titleSize),
        todayMore = sp(TODAY_MORE_SP, titleSize),
        tab = sp(TAB_SP, titleSize),
    )

    /** 두 축을 같은 단계로 고를 때(기본값·단일 설정 화면). */
    fun of(size: WidgetFontSize): WidgetTypeScale = of(size, size)

    /** 기준 sp 에 글자 크기 배율을 곱해 0.5sp 단위로 맞춘다. */
    fun sp(baseSp: Float, size: WidgetFontSize): Float = roundHalf(baseSp * size.scale)

    private fun roundHalf(value: Float): Float = (value * 2f).roundToInt() / 2f
}

enum class WidgetTextColor(val label: String) {
    AUTO("자동(배경 맞춤)"),
    WHITE("흰색"),
    BLACK("검정"),
    ;

    companion object {
        fun of(raw: String?): WidgetTextColor =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

/** 설정 화면에서 고른 위젯 스타일. */
data class WidgetStyle(
    val transparency: WidgetTransparency = WidgetTransparency.OPAQUE,
    val theme: WidgetThemeChoice = WidgetThemeChoice.SYSTEM,
    val textColor: WidgetTextColor = WidgetTextColor.AUTO,
    /** 달력 날짜 숫자(·요일·월 이름) 크기 — `작게` · `보통`(기본) · `크게` · `아주 크게`. */
    val dateSize: WidgetFontSize = WidgetFontSize.NORMAL,
    /** 일정 제목(달력 칩·`+N`·오늘 일정 줄) 크기 — 날짜와 따로 고른다. */
    val titleSize: WidgetFontSize = WidgetFontSize.NORMAL,
) {
    fun encode(): String =
        "${transparency.name}|${theme.name}|${textColor.name}|${dateSize.name}|${titleSize.name}"

    companion object {
        val DEFAULT = WidgetStyle()

        /** v1.1.1 이전에 저장된 `투명도|테마|글자색` 문자열도 그대로 읽는다(글자 크기 = 보통). */
        fun decode(raw: String?): WidgetStyle {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return DEFAULT
            val parts = s.split('|')
            // v1.1.2 까지는 네 칸(`…|글자크기`) — 그 하나를 날짜·제목 두 축에 같이 쓴다.
            return WidgetStyle(
                transparency = WidgetTransparency.of(parts.getOrNull(0)),
                theme = WidgetThemeChoice.of(parts.getOrNull(1)),
                textColor = WidgetTextColor.of(parts.getOrNull(2)),
                dateSize = WidgetFontSize.of(parts.getOrNull(3)),
                titleSize = WidgetFontSize.of(parts.getOrNull(4) ?: parts.getOrNull(3)),
            )
        }
    }
}

/** 위젯이 실제로 칠할 색(ARGB). */
data class WidgetPalette(
    /** 어두운 배경인가(오늘 강조·테두리 선택에 쓴다). */
    val dark: Boolean,
    /** 배경 알파(0·128·255). */
    val alpha: Int,
    /** 배경색(알파 포함). */
    val background: Int,
    val title: Int,
    val text: Int,
    val sub: Int,
    val accent: Int,
    val work: Int,
    val personal: Int,
    val anniversary: Int,
    val sun: Int,
    val sat: Int,
    val out: Int,
    val todayBackground: Int,
    val todayText: Int,
    /** 위젯 테두리(불투명·반투명일 때). */
    val stroke: Int,
) {
    /** 배경이 완전히 비었는가 — 테두리도 그리지 않는다. */
    val transparent: Boolean get() = alpha == 0
}

/**
 * 분류 색 → 위젯에 칠할 ARGB.
 *
 * 위젯의 글자색 설정(`자동`/`흰색`/`검정`)과 상관없이 분류 색은 분류 색대로 칠한다
 * (글자색은 제목·본문에만 쓴다). 업무=파랑 · 개인=초록 · 기념일=장미는 분류 팔레트의 대표색과 같은 값이다
 * (v1.2.12 — 일정수첩 v1.30 · DesktopCalendar v1.0.21 과 같다).
 */
fun categoryColorArgbs(color: CategoryColor, dark: Boolean): Int = color.argb(dark)

object WidgetStyles {

    /** `#RRGGBB` → 불투명 ARGB. */
    private fun rgb(value: Long): Int = (0xFF000000L or (value and 0xFFFFFFL)).toInt()

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    // 라이트(기본) — values/colors.xml 의 widget_* 값과 같다.
    private val LIGHT_BG = rgb(0xFFFFFF)
    private val LIGHT_TITLE = rgb(0x1B1B1F)
    private val LIGHT_TEXT = rgb(0x2A2A31)
    private val LIGHT_SUB = rgb(0x74747F)
    /* v1.2.17 — 앱 primary(#4F46E5)와 같은 인디고로 위젯 강조색을 통일 */
    private val LIGHT_ACCENT = rgb(0x4F46E5)
    private val LIGHT_WORK = rgb(0x5A689A)
    private val LIGHT_PERSONAL = rgb(0x487A68)
    private val LIGHT_ANNIVERSARY = rgb(0x9A4A60)
    private val LIGHT_SUN = rgb(0xC0263C)
    private val LIGHT_SAT = rgb(0x4F46E5)
    private val LIGHT_OUT = rgb(0xB4B4BE)
    private val LIGHT_TODAY_BG = rgb(0xE0E7FF)
    private val LIGHT_TODAY_FG = rgb(0x0B1C63)
    private val LIGHT_STROKE = rgb(0x20212B)

    // 다크 — values-night/colors.xml 의 widget_* 값과 같다.
    private val DARK_BG = rgb(0x1C1C21)
    private val DARK_TITLE = rgb(0xF3F3F6)
    private val DARK_TEXT = rgb(0xE4E4EA)
    private val DARK_SUB = rgb(0x9A9AA6)
    /* v1.2.17 — 앱 다크 primary(#A5B4FC)와 맞춘다 */
    private val DARK_ACCENT = rgb(0xA5B4FC)
    private val DARK_WORK = rgb(0xB5BDD9)
    private val DARK_PERSONAL = rgb(0xB5D9CC)
    private val DARK_ANNIVERSARY = rgb(0xDEAFBC)
    private val DARK_SUN = rgb(0xFF9AA8)
    private val DARK_SAT = rgb(0xA5B4FC)
    private val DARK_OUT = rgb(0x6A6A76)
    private val DARK_TODAY_BG = rgb(0x26346F)
    private val DARK_TODAY_FG = rgb(0xDDE3FF)
    private val DARK_STROKE = rgb(0xFFFFFF)

    /**
     * 위젯이 놓이는 배경이 어두운가 — 글자색 ‘자동’의 기준.
     *
     * - 테마 `다크` 는 투명도(0·50·100%)와 상관없이 **항상 어두운 배경**으로 본다.
     * - 테마 `라이트` 는 항상 밝은 배경으로 본다.
     * - 테마 `시스템(자동)` 은 기기 다크 모드를 따르고, **배경이 완전히 투명(0%)일 때만**
     *   배경화면 밝기([wallpaperDark])를 먼저 본다(모르면 기기 다크 모드).
     *
     * @param wallpaperDark 배경화면이 어두운가 — 모르면 null(기기 다크 모드로 대체).
     */
    fun darkBackground(
        style: WidgetStyle,
        systemDark: Boolean,
        wallpaperDark: Boolean? = null,
    ): Boolean = when (style.theme) {
        WidgetThemeChoice.DARK -> true
        WidgetThemeChoice.LIGHT -> false
        WidgetThemeChoice.SYSTEM ->
            if (style.transparency == WidgetTransparency.CLEAR && wallpaperDark != null) wallpaperDark else systemDark
    }

    /**
     * 설정과 기기 다크 모드를 보고 팔레트를 고른다.
     *
     * - 테마 `시스템(자동)` 이면 기기 설정을 따르고, `라이트`/`다크` 는 그대로 강제한다.
     * - 글자색 `자동` 은 [darkBackground] 가 정한 배경 밝기에 맞춰 **어두운 배경에는 흰색 계열,
     *   밝은 배경에는 검정 계열**을 고른다(투명도와 상관없이 테마가 다크면 흰색 계열).
     * - 글자색 `흰색`/`검정` 은 제목·본문·보조글자·요일 색을 그 색 계열로 바꾼다
     *   (배경이 밝은데 흰 글자를 고르면 잘 안 보인다 — 설정 화면에서 안내한다).
     */
    fun resolve(
        style: WidgetStyle,
        systemDark: Boolean,
        wallpaperDark: Boolean? = null,
    ): WidgetPalette {
        val dark = darkBackground(style, systemDark, wallpaperDark)
        val alpha = style.transparency.alpha
        val bg = withAlpha(if (dark) DARK_BG else LIGHT_BG, alpha)
        val stroke = withAlpha(if (dark) DARK_STROKE else LIGHT_STROKE, if (alpha == 0) 0 else 0x33)
        val base = if (dark) {
            WidgetPalette(
                dark = true,
                alpha = alpha,
                background = bg,
                title = DARK_TITLE,
                text = DARK_TEXT,
                sub = DARK_SUB,
                accent = DARK_ACCENT,
                work = DARK_WORK,
                personal = DARK_PERSONAL,
                anniversary = DARK_ANNIVERSARY,
                sun = DARK_SUN,
                sat = DARK_SAT,
                out = DARK_OUT,
                todayBackground = DARK_TODAY_BG,
                todayText = DARK_TODAY_FG,
                stroke = stroke,
            )
        } else {
            WidgetPalette(
                dark = false,
                alpha = alpha,
                background = bg,
                title = LIGHT_TITLE,
                text = LIGHT_TEXT,
                sub = LIGHT_SUB,
                accent = LIGHT_ACCENT,
                work = LIGHT_WORK,
                personal = LIGHT_PERSONAL,
                anniversary = LIGHT_ANNIVERSARY,
                sun = LIGHT_SUN,
                sat = LIGHT_SAT,
                out = LIGHT_OUT,
                todayBackground = LIGHT_TODAY_BG,
                todayText = LIGHT_TODAY_FG,
                stroke = stroke,
            )
        }
        return when (style.textColor) {
            WidgetTextColor.AUTO -> base
            WidgetTextColor.WHITE -> base.copy(
                title = rgb(0xFFFFFF),
                text = rgb(0xF4F4F8),
                sub = rgb(0xD2D2DC),
                accent = rgb(0xB9C6FF),
                work = rgb(0xB9C6FF),
                personal = rgb(0x8FE3C2),
                anniversary = rgb(0xFFB6C7),
                sun = rgb(0xFFAFBA),
                sat = rgb(0xB9C6FF),
                out = rgb(0x9E9EA8),
                todayBackground = withAlpha(rgb(0xFFFFFF), 0x33),
                todayText = rgb(0xFFFFFF),
            )
            WidgetTextColor.BLACK -> base.copy(
                title = rgb(0x101014),
                text = rgb(0x1E1E24),
                sub = rgb(0x5C5C66),
                accent = rgb(0x1F3AC0),
                work = rgb(0x1F3AC0),
                personal = rgb(0x0B6848),
                anniversary = rgb(0x9E2E4C),
                sun = rgb(0xB01F33),
                sat = rgb(0x1F3AC0),
                out = rgb(0x8E8E98),
                todayBackground = rgb(0xDDE3FF),
                todayText = rgb(0x0B1C63),
            )
        }
    }
}
