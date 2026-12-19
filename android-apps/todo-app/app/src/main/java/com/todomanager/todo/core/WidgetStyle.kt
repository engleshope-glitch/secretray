package com.todomanager.todo.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 홈 화면 위젯의 **배경 투명도 · 배경 테마 · 글자색 · 글자 크기** — 위젯 리시버가 RemoteViews 로 칠할 색과
 * 글자 크기(sp)를 계산한다.
 *
 * 안드로이드 클래스(Resources·Color)에 기대지 않는 순수 계산이라, 단위 테스트에서 ARGB 값·sp 값 그대로 확인한다.
 * 색은 모두 `0xAARRGGBB` Int 다.
 *
 * - 배경 테마: `시스템(자동)` 은 휴대폰의 다크 모드를 따르고, `라이트`·`다크` 는 그 색으로 고정한다.
 * - 배경 투명도: `투명(0%)`·`반투명(50%)`·`불투명(100%)` 을 **알파**로 바꿔 배경과 테두리에 함께 준다.
 *   (0% 면 배경이 완전히 비쳐 글자·아이콘만 남는다.)
 * - 글자색: `자동(배경 맞춤)` 은 고른 테마의 밝기에 맞춰 밝은/어두운 글자를 쓰고,
 *   `흰색`·`검정` 은 제목·할 일 문구·부가 안내·아이콘 틴트를 그 색으로 고정한다.
 *   분류 배지(업무 초록 / 개인 파랑)의 강조색은 테마 색을 그대로 쓴다(분류를 색으로 구분해야 해서).
 * - 글자 크기: `작게`(×0.85)·`보통`(×1.0)·`크게`(×1.15)·`아주 크게`(×1.3) 네 단계.
 *   `보통` 은 레이아웃 XML 의 크기 그대로(실기기 홈 화면에서 시스템 본문과 비슷하거나 조금 크게)이고,
 *   v1.0.4 에서 기준을 한 단계 올렸다(할 일 본문 12.5sp → 14.5sp, 제목 13sp → 16sp).
 *
 * ### 투명(0%) + 자동 글자색의 대비
 *
 * 배경을 0% 로 비우면 위젯 뒤에 보이는 것은 **홈 화면 배경화면**이다. 그래서 그때만 배경화면이
 * 어두운지([wallpaperSupportsDarkText] 로 전달) 확인해, 어두운 배경화면이면 테마와 상관없이
 * 밝은 글자를 고른다. 확인하지 못했으면(`null`) 휴대폰 다크 모드로 대신 판단한다.
 * 다크 테마(또는 시스템 다크 모드)는 투명도와 무관하게 언제나 밝은 글자를 쓴다.
 */
object WidgetStyle {

    /** 배경 투명도 — 화면에는 괄호 안 퍼센트를 함께 보여 준다. */
    enum class Transparency(val percent: Int, val wire: String) {
        TRANSPARENT(0, "transparent"),
        TRANSLUCENT(50, "translucent"),
        OPAQUE(100, "opaque"),
        ;

        /** 배경·테두리에 줄 알파(0~255). 0/128/255 로 반올림한다. */
        val alpha: Int get() = (percent * 255 + 50) / 100

        companion object {
            val DEFAULT = OPAQUE

            /** 저장된 문자열 → 값. 모르는 값·빈 값은 기본값(불투명). */
            fun of(raw: String?): Transparency =
                entries.firstOrNull { it.wire == raw?.trim()?.lowercase() } ?: DEFAULT
        }
    }

    /** 배경 테마 — 시스템 다크 모드를 따를지, 밝게/어둡게 고정할지. */
    enum class Theme(val wire: String) {
        SYSTEM("system"),
        LIGHT("light"),
        DARK("dark"),
        ;

        companion object {
            val DEFAULT = SYSTEM

            fun of(raw: String?): Theme =
                entries.firstOrNull { it.wire == raw?.trim()?.lowercase() } ?: DEFAULT
        }
    }

    /**
     * 글자 크기 — `보통` 은 지금 크기 그대로, 나머지는 같은 비율로 키우거나 줄인다.
     *
     * v1.0.4 에서 `작게`(×0.85)를 더해 **네 단계**가 되었다(메모관리·일정관리와 같은 기준).
     * `작게` 본문은 12.5sp 로, 예전(v1.0.3) `보통` 과 같은 크기다 — 작게를 고르면 화면이 빽빽해진다.
     */
    enum class FontSize(val wire: String, val scale: Float) {
        SMALL("small", 0.85f),
        NORMAL("normal", 1.0f),
        LARGE("large", 1.15f),
        XLARGE("xlarge", 1.3f),
        ;

        /** 기준 크기 [baseSp] 를 이 글자 크기의 비율로 키워 0.5sp 단위로 반올림한다. */
        fun sp(baseSp: Float): Float = (baseSp * scale * 2f).roundToInt() / 2f

        companion object {
            val DEFAULT = NORMAL

            fun of(raw: String?): FontSize =
                entries.firstOrNull { it.wire == raw?.trim()?.lowercase() } ?: DEFAULT
        }
    }

    /** 글자색 — 배경에 맞춰 자동, 또는 흰색/검정 고정. */
    enum class TextColor(val wire: String) {
        AUTO("auto"),
        WHITE("white"),
        BLACK("black"),
        ;

        companion object {
            val DEFAULT = AUTO

            fun of(raw: String?): TextColor =
                entries.firstOrNull { it.wire == raw?.trim()?.lowercase() } ?: DEFAULT
        }
    }

    /** 위젯 스타일 설정 한 벌(기본: 불투명 · 시스템 · 자동 · 보통). */
    data class Style(
        val transparency: Transparency = Transparency.DEFAULT,
        val theme: Theme = Theme.DEFAULT,
        val textColor: TextColor = TextColor.DEFAULT,
        val fontSize: FontSize = FontSize.DEFAULT,
    ) {
        companion object {
            val DEFAULT = Style()
        }
    }

    /** 위젯을 그릴 때 실제로 칠할 ARGB 색. */
    data class Colors(
        /** 위젯 배경(투명도가 알파로 들어 있다). */
        val background: Int,
        /** 배경 테두리(같은 투명도). */
        val stroke: Int,
        /** 제목 `할 일` — 글자색 설정을 따른다. */
        val title: Int,
        /** 할 일 문구 — 글자색 설정을 따른다. */
        val text: Int,
        /** 부가 안내(남은 n개·빈 안내) — 글자색 설정을 따르되 한 단계 옅게. */
        val sub: Int,
        /** `+n개 더` 강조 — 테마 강조색. */
        val accent: Int,
        /** 업무 분류 배지 — 테마 강조색. */
        val work: Int,
        /** 개인 분류 배지 — 테마 강조색. */
        val personal: Int,
        /** 위젯 아이콘(↻·완료 동그라미) 틴트 — 글자색 설정을 따른다. */
        val icon: Int,
        /** 완료된 줄의 동그라미 — 테마 강조색. */
        val checkOn: Int,
        /** 실제로 어두운 색으로 그리는지(테마 SYSTEM 이면 휴대폰 설정, 투명 0% 면 배경화면까지 따른 결과). */
        val dark: Boolean,
    )

    /** 위젯 글자별 크기(sp) — 위젯 리시버가 `setTextViewTextSize` 로 그대로 넘긴다. */
    data class TextSizes(
        /** 상단 제목 `할 일`. */
        val title: Float,
        /** `남은 n개` — 부가 안내. */
        val count: Float,
        /** 할 일 문구. */
        val text: Float,
        /** `업무`·`개인` 분류 배지. */
        val kind: Float,
        /** 빈 상태 안내. */
        val empty: Float,
        /** `완료 n개` — v1.0.6 부터 위젯이 이 줄을 그리지 않지만(목록이 스크롤됨) 계산은 그대로 둔다. */
        val more: Float,
        /** 상단 탭 `전체`·`💼 업무`·`🏠 개인`. */
        val tab: Float,
    )

    /**
     * 레이아웃 `widget_todo.xml` 의 기준 크기(sp). `보통` 은 이 값 그대로다.
     *
     * v1.0.4 — 실기기 홈 화면에서 시스템 일반 텍스트보다 작아 보이던 것을 올렸다.
     * (제목 13→16sp, 본문 12.5→14.5sp, 남은 개수·빈 안내 11·12→13sp, 분류 배지·더 보기 11→12sp)
     * 이 값으로 `크게`(×1.15)는 본문 16.5sp, `아주 크게`(×1.3)는 본문 19sp 가 된다.
     */
    private const val TITLE_BASE_SP = 16f
    private const val COUNT_BASE_SP = 13f
    private const val TEXT_BASE_SP = 14.5f
    private const val KIND_BASE_SP = 12f
    private const val EMPTY_BASE_SP = 13f
    private const val MORE_BASE_SP = 12f
    private const val TAB_BASE_SP = 12.5f

    /** 고른 글자 크기로 위젯의 모든 글자 크기를 계산한다. */
    fun sizes(fontSize: FontSize): TextSizes = TextSizes(
        title = fontSize.sp(TITLE_BASE_SP),
        count = fontSize.sp(COUNT_BASE_SP),
        text = fontSize.sp(TEXT_BASE_SP),
        kind = fontSize.sp(KIND_BASE_SP),
        empty = fontSize.sp(EMPTY_BASE_SP),
        more = fontSize.sp(MORE_BASE_SP),
        tab = fontSize.sp(TAB_BASE_SP),
    )

    /** 테마와 휴대폰 다크 모드로 **실제로 어두운 배경인지** 판단한다(투명도·배경화면은 아직 고려 전). */
    fun themeDark(theme: Theme, systemDark: Boolean): Boolean = when (theme) {
        Theme.SYSTEM -> systemDark
        Theme.LIGHT -> false
        Theme.DARK -> true
    }

    /**
     * 배경화면 밝기를 확인해야 하는가 — **투명(0%) + 자동 글자색** 이면서 테마가 이미 밝지 않을 때만.
     * 다크 테마(또는 시스템 다크)는 배경화면과 상관없이 밝은 글자라 확인할 필요가 없다.
     * 위젯 리시버는 이 값이 true 일 때만 `WallpaperManager` 를 읽는다(매번 읽지 않게).
     */
    fun needsWallpaperProbe(style: Style, systemDark: Boolean): Boolean =
        style.textColor == TextColor.AUTO &&
            style.transparency == Transparency.TRANSPARENT &&
            !themeDark(style.theme, systemDark)

    /**
     * [style] 과 휴대폰 다크 모드 여부([systemDark]), 배경화면 밝기([wallpaperSupportsDarkText])로
     * 위젯 색을 계산한다. 같은 입력이면 언제나 같은 값이 나온다(위젯 다시 그리기가 흔들리지 않게).
     *
     * [wallpaperSupportsDarkText] 는 **투명(0%) + 자동 글자색** 일 때만 의미가 있다:
     * `true` = 배경화면이 밝아 검정 글자가 보임, `false` = 어두워 흰색 글자가 필요, `null` = 모름(다크 모드로 대신 판단).
     */
    fun colors(
        style: Style,
        systemDark: Boolean,
        wallpaperSupportsDarkText: Boolean? = null,
    ): Colors {
        val themeIsDark = themeDark(style.theme, systemDark)
        // 배경이 완전히 비치면 실제 바탕은 배경화면이다. 어두운 배경화면이면 자동 글자색은
        // 테마(라이트·시스템 라이트)와 상관없이 밝은 쪽으로 뒤집는다.
        // (밝은 배경화면이라고 해서 다크 테마의 흰 글자를 검정으로 바꾸지는 않는다 — 고른 테마를 존중.)
        val wallpaperIsDark = style.textColor == TextColor.AUTO &&
            style.transparency == Transparency.TRANSPARENT &&
            wallpaperSupportsDarkText == false
        val dark = themeIsDark || wallpaperIsDark
        val palette = if (dark) DARK else LIGHT
        val alpha = style.transparency.alpha

        // 글자색 고정값(자동이면 null → 테마 색 그대로).
        val fixed = when (style.textColor) {
            TextColor.AUTO -> null
            TextColor.WHITE -> OPAQUE_WHITE
            TextColor.BLACK -> OPAQUE_BLACK
        }

        fun fg(themeColor: Int, fixedAlpha: Int = 255): Int =
            if (fixed == null) themeColor else withAlpha(fixed, fixedAlpha)

        return Colors(
            background = withAlpha(palette.background, alpha),
            // 테두리는 원래 옅은 색이라, 투명도만큼 알파를 더 줄여 함께 사라지게 한다.
            stroke = withAlpha(palette.stroke, alphaOf(palette.stroke) * alpha / 255),
            title = fg(palette.title),
            text = fg(palette.text),
            sub = fg(palette.sub, SUB_ALPHA),
            accent = palette.accent,
            work = palette.work,
            personal = palette.personal,
            icon = fg(palette.title),
            checkOn = palette.checkOn,
            dark = dark,
        )
    }

    /** `0xAARRGGBB` 의 RGB 는 두고 알파만 [alpha] 로 바꾼다. */
    fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    fun alphaOf(color: Int): Int = (color ushr 24) and 0xFF

    /** WCAG 상대 휘도(0=검정, 1=흰색). 알파는 보지 않는다. */
    fun relativeLuminance(color: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel((color shr 16) and 0xFF) +
            0.7152 * channel((color shr 8) and 0xFF) +
            0.0722 * channel(color and 0xFF)
    }

    /** 두 색의 명암 대비(1:1 ~ 21:1). */
    fun contrast(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /**
     * 이 색 위에서 **어두운(검정 계열) 글자가 읽히는가** — WCAG AA(4.5:1) 기준.
     * `WallpaperColors.HINT_SUPPORTS_DARK_TEXT` 를 쓸 수 없는 API 27~30 에서 배경화면 대표색으로
     * 같은 판단을 하려고 둔 순수 함수다.
     */
    fun supportsDarkText(background: Int): Boolean =
        contrast(background, OPAQUE_BLACK) >= AA_CONTRAST

    /** WCAG AA 본문 대비 기준. */
    private const val AA_CONTRAST = 4.5

    private const val OPAQUE_WHITE = 0xFFFFFFFF.toInt()
    private const val OPAQUE_BLACK = 0xFF000000.toInt()

    /** 흰색/검정 글자를 골랐을 때 부가 안내에 주는 알파(80%) — 제목·본문과 층이 남게. */
    private const val SUB_ALPHA = 0xCC

    private data class Palette(
        val background: Int,
        val stroke: Int,
        val title: Int,
        val text: Int,
        val sub: Int,
        val accent: Int,
        val work: Int,
        val personal: Int,
        val checkOn: Int,
    )

    /** `res/values/colors.xml` 의 widget_* 색과 같은 값(라이트) + 개인 분류 강조색. */
    private val LIGHT = Palette(
        background = 0xFFFFFFFF.toInt(),
        stroke = 0x1F20212B,
        title = 0xFF1B1B1F.toInt(),
        text = 0xFF2A2A31.toInt(),
        sub = 0xFF74747F.toInt(),
        // v1.0.21 — 위젯 강조색을 앱 primary(#4F46E5)로 통일(완료 체크 checkOn 은 성공 의미의 초록 유지).
        accent = 0xFF4F46E5.toInt(),
        // 업무·개인 배지·탭은 분류 팔레트(v1.0.10)의 초록·파랑과 같은 값이다.
        work = 0xFF487A68.toInt(),
        personal = 0xFF5A689A.toInt(),
        checkOn = 0xFF0E8F62.toInt(),
    )

    /** `res/values-night/colors.xml` 의 widget_* 색과 같은 값(다크) + 개인 분류 강조색. */
    private val DARK = Palette(
        background = 0xFF1C1C21.toInt(),
        stroke = 0x33FFFFFF,
        title = 0xFFF3F3F6.toInt(),
        text = 0xFFE4E4EA.toInt(),
        sub = 0xFF9A9AA6.toInt(),
        // v1.0.21 — 앱 다크 primary(#A5B4FC)와 맞춘다.
        accent = 0xFFA5B4FC.toInt(),
        work = 0xFFB5D9CC.toInt(),
        personal = 0xFFB5BDD9.toInt(),
        checkOn = 0xFF4FBF8F.toInt(),
    )
}
