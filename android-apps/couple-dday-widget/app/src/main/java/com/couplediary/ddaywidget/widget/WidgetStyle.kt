package com.couplediary.ddaywidget.widget

import com.couplediary.ddaywidget.core.json.Json
import com.couplediary.ddaywidget.core.json.JsonValue

/**
 * 배경 투명도 — 사용자가 고르는 0/50/100%.
 *
 * 100% 가 **불투명**이다. 그래서 0% 는 "투명도 0"이 아니라 **완전 투명**(배경 없음)이다.
 * 설정 화면에는 숫자와 함께 [caption] 을 같이 보여 줘 헷갈리지 않게 한다(v1.1.5).
 */
enum class WidgetTransparency(val percent: Int, val label: String, val caption: String) {
    CLEAR(0, "0%", "완전 투명"),
    HALF(50, "50%", "반투명"),
    SOLID(100, "100%", "불투명");

    companion object {
        fun of(percent: Int): WidgetTransparency = when {
            percent <= 25 -> CLEAR
            percent <= 75 -> HALF
            else -> SOLID
        }
    }
}

/** 글자 크기 4단계 — 다른 앱(메모·할일·일정)과 같은 배율을 쓴다. */
enum class WidgetFontStep(val scale: Float, val key: String, val label: String) {
    SMALL(0.85f, "small", "작게"),
    NORMAL(1.0f, "normal", "보통"),
    LARGE(1.15f, "large", "크게"),
    XLARGE(1.3f, "xlarge", "아주 크게");

    companion object {
        fun of(key: String?): WidgetFontStep =
            entries.firstOrNull { it.key == key.orEmpty().trim().lowercase() } ?: NORMAL
    }
}

/** 테마 — 시스템(기기 다크 모드 따름) / 라이트 / 다크. */
enum class WidgetTheme(val key: String, val label: String) {
    SYSTEM("system", "시스템"),
    LIGHT("light", "라이트"),
    DARK("dark", "다크");

    companion object {
        fun of(key: String?): WidgetTheme =
            entries.firstOrNull { it.key == key.orEmpty().trim().lowercase() } ?: SYSTEM
    }
}

/** 글자색 — 자동(테마에 맞춤) / 흰색 / 검정. */
enum class WidgetTextColor(val key: String, val label: String) {
    AUTO("auto", "자동"),
    WHITE("white", "흰색"),
    BLACK("black", "검정");

    companion object {
        fun of(key: String?): WidgetTextColor =
            entries.firstOrNull { it.key == key.orEmpty().trim().lowercase() } ?: AUTO
    }
}

/** 위젯 설정 한 벌 — 앱 설정 카드에서 바꾸고 `SharedPreferences` 에 남긴다. */
data class WidgetStyle(
    val transparency: WidgetTransparency = WidgetTransparency.SOLID,
    val font: WidgetFontStep = WidgetFontStep.NORMAL,
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val textColor: WidgetTextColor = WidgetTextColor.AUTO,
) {
    fun toJson(): String = Json.encode(
        JsonValue.Obj.of(
            "transparency" to JsonValue.of(transparency.percent),
            "font" to JsonValue.of(font.key),
            "theme" to JsonValue.of(theme.key),
            "textColor" to JsonValue.of(textColor.key),
        ),
    )

    companion object {
        val DEFAULT = WidgetStyle()

        fun parse(text: String?): WidgetStyle {
            val root = Json.parseObjectOrNull(text) ?: return DEFAULT
            val percent = (root["transparency"] as? JsonValue.Num)?.double?.toInt()
            val transparency = when {
                percent != null -> WidgetTransparency.of(percent)
                else -> when ((root["transparency"] as? JsonValue.Str)?.value?.trim()?.lowercase()) {
                    "clear", "transparent", "0" -> WidgetTransparency.CLEAR
                    "half", "50" -> WidgetTransparency.HALF
                    "solid", "100" -> WidgetTransparency.SOLID
                    else -> DEFAULT.transparency
                }
            }
            return WidgetStyle(
                transparency = transparency,
                font = WidgetFontStep.of((root["font"] as? JsonValue.Str)?.value),
                theme = WidgetTheme.of((root["theme"] as? JsonValue.Str)?.value),
                textColor = WidgetTextColor.of((root["textColor"] as? JsonValue.Str)?.value),
            )
        }
    }
}

/** 배경 drawable 종류 — 화면 없이도 검증할 수 있게 이름으로 돌려준다. */
enum class WidgetBackgroundKind { CLEAR, LIGHT_HALF, DARK_HALF, LIGHT_SOLID, DARK_SOLID }

/** 위젯이 실제로 칠할 색 한 벌(ARGB). */
data class WidgetPalette(
    val dark: Boolean,
    val title: Int,
    val sub: Int,
    val text: Int,
    val out: Int,
    val sun: Int,
    val sat: Int,
    val todayText: Int,
    val accent: Int,
    val todayFill: Int,
    val chipBg: Int,
) {
    fun background(style: WidgetStyle): WidgetBackgroundKind = when {
        style.transparency == WidgetTransparency.CLEAR -> WidgetBackgroundKind.CLEAR
        style.transparency == WidgetTransparency.HALF && dark -> WidgetBackgroundKind.DARK_HALF
        style.transparency == WidgetTransparency.HALF -> WidgetBackgroundKind.LIGHT_HALF
        dark -> WidgetBackgroundKind.DARK_SOLID
        else -> WidgetBackgroundKind.LIGHT_SOLID
    }
}

/**
 * 위젯 색 계산 — 웹앱의 팔레트(`:root` 토큰)에서 가져왔다.
 *
 * 배경이 완전히 투명하면(=배경화면이 비치면) 글자색 `자동` 은 배경화면 밝기를 보고,
 * 배경화면을 읽지 못하면 기기 다크 모드를 따른다.
 */
object WidgetColors {

    private const val LIGHT_TITLE = 0xFF4C3C43.toInt()
    private const val LIGHT_SUB = 0xFF6C5A62.toInt()
    private const val LIGHT_TEXT = 0xFF4C3C43.toInt()
    private const val LIGHT_OUT = 0xFFC9BAC0.toInt()
    private const val LIGHT_SUN = 0xFFD1687A.toInt()
    private const val LIGHT_SAT = 0xFF7E9CC4.toInt()
    private const val LIGHT_TODAY_TEXT = 0xFFC05F78.toInt()
    private const val LIGHT_ACCENT = 0xFFF4A3B6.toInt()
    private const val LIGHT_CHIP = 0x8CFFFFFF.toInt()

    /** 선택되지 않은 분류 칩(다크) — 밤하늘·어두운 카드 위에 어울리는 **먹색** 톤. */
    private const val DARK_CHIP_TONE = 0xFF332835.toInt()

    /** 분류 칩의 실제 알파 — 그림자(ImageView)의 setImageAlpha 로 준다. */
    private const val LIGHT_TAB_ALPHA = 0x8C
    private const val DARK_TAB_ALPHA = 0x80

    private const val DARK_TITLE = 0xFFF6ECF2.toInt()
    private const val DARK_SUB = 0xFFD6C5CE.toInt()
    private const val DARK_TEXT = 0xFFF6ECF2.toInt()
    private const val DARK_OUT = 0xFF77697A.toInt()
    private const val DARK_SUN = 0xFFF0A0B3.toInt()
    private const val DARK_SAT = 0xFFA9C6EA.toInt()
    private const val DARK_TODAY_TEXT = 0xFFF4BCCB.toInt()
    private const val DARK_ACCENT = 0xFFF0A0B3.toInt()
    private const val DARK_CHIP = 0x59FFFFFF.toInt()

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK_TEXT = 0xFF2A2226.toInt()

    /**
     * 글자색 `자동` 이 따를 바탕이 어두운가.
     *
     * v1.1.7 — 규칙은 v1.1.6 그대로다(**고른 테마가 먼저**). 바뀐 것은 배경화면 판정 그 자체다.
     *  - 글자색을 `흰색`/`검정` 으로 직접 골랐으면 그 색에 맞는 톤을 쓴다(흰 글자 → 어두운 카드 톤).
     *  - 테마가 `다크`/`라이트` 면 그 테마를 따른다(사용자가 고른 테마가 우선).
     *  - 테마가 `시스템` 이면 기기 다크 모드를 따르고, **배경이 투명하면** 배경화면 밝기를 먼저 본다.
     *    실기기(라이트 모드 폰 + 밤하늘 배경화면 + `0% · 시스템 · 자동`)에서 `uiMode`(라이트)로 떨어져
     *    글자가 묻혔기 때문에, 이 경우만은 **반드시 배경화면 판정**이 기준이다([WidgetEnv.wallpaperProbe]).
     */
    fun isDark(style: WidgetStyle, systemDark: Boolean, wallpaperDark: Boolean?): Boolean {
        when (style.textColor) {
            WidgetTextColor.WHITE -> return true
            WidgetTextColor.BLACK -> return false
            WidgetTextColor.AUTO -> Unit
        }
        val transparent = style.transparency == WidgetTransparency.CLEAR
        return when (style.theme) {
            WidgetTheme.DARK -> true
            WidgetTheme.LIGHT -> false
            WidgetTheme.SYSTEM -> if (transparent) wallpaperDark ?: systemDark else systemDark
        }
    }

    fun resolve(style: WidgetStyle, systemDark: Boolean, wallpaperDark: Boolean? = null): WidgetPalette {
        val dark = isDark(style, systemDark, wallpaperDark)
        val base = if (dark) {
            WidgetPalette(
                dark = true,
                title = DARK_TITLE,
                sub = DARK_SUB,
                text = DARK_TEXT,
                out = DARK_OUT,
                sun = DARK_SUN,
                sat = DARK_SAT,
                todayText = DARK_TODAY_TEXT,
                accent = DARK_ACCENT,
                todayFill = withAlpha(mix(DARK_ACCENT, 0xFF000000.toInt(), 0.78f), 0x33),
                chipBg = DARK_CHIP,
            )
        } else {
            WidgetPalette(
                dark = false,
                title = LIGHT_TITLE,
                sub = LIGHT_SUB,
                text = LIGHT_TEXT,
                out = LIGHT_OUT,
                sun = LIGHT_SUN,
                sat = LIGHT_SAT,
                todayText = LIGHT_TODAY_TEXT,
                accent = LIGHT_ACCENT,
                todayFill = withAlpha(mix(LIGHT_ACCENT, WHITE, 0.72f), 0x3D),
                chipBg = LIGHT_CHIP,
            )
        }
        return when (style.textColor) {
            WidgetTextColor.AUTO -> base
            WidgetTextColor.WHITE -> base.copy(
                title = WHITE,
                sub = 0xD9FFFFFF.toInt(),
                text = WHITE,
                out = 0x80FFFFFF.toInt(),
                sun = 0xFFFFC9D2.toInt(),
                sat = 0xFFC9DCF5.toInt(),
                todayText = WHITE,
            )

            WidgetTextColor.BLACK -> base.copy(
                title = BLACK_TEXT,
                sub = 0xCC2A2226.toInt(),
                text = BLACK_TEXT,
                out = 0x802A2226.toInt(),
                sun = 0xFF9E3448.toInt(),
                sat = 0xFF3A5C8A.toInt(),
                todayText = 0xFF7A2C3E.toInt(),
            )
        }
    }

    /**
     * 분류 색 저장값 → ARGB.
     *
     * v1.1.10 부터 웹앱은 **24색 ID**(`blue`~`gray`)를 저장한다. ID 는 라이트에서 대표색,
     * 다크에서 그 색의 **밝은 톤**(웹앱 `CAT_PALETTE` 의 `dark` 와 같은 값)으로 칠한다.
     * 예전 저장분의 `#f4a3b6` 같은 hex 는 그대로 그리고, 다크에서만 조금 밝게 올린다.
     * 둘 다 아니면 기본 장미색.
     */
    fun categoryColor(value: String, dark: Boolean): Int {
        val entry = CategoryPalette.entryOf(value)
        if (entry != null) return if (dark) entry.dark else entry.light
        val raw = parseHex(value) ?: DEFAULT_CATEGORY
        return if (dark) mix(raw, WHITE, 0.18f) else raw
    }

    /** 분류 색을 읽지 못했을 때의 기본 장미색 — v1.1.9 까지의 기본값 그대로. */
    val DEFAULT_CATEGORY = 0xFFF4A3B6.toInt()

    fun parseHex(hex: String): Int? {
        val text = hex.trim()
        if (!Regex("^#[0-9a-fA-F]{6}$").matches(text)) return null
        return (0xFF000000L or text.substring(1).toLong(16)).toInt()
    }

    /** 저장값이 hex 인가 — 24색 ID 와 구별해 사본을 만들 때 쓴다. */
    fun isHex(value: String?): Boolean = parseHex(value.orEmpty()) != null

    /** [a] 위에 [b] 를 [ratio](0..1) 만큼 섞는다(알파 유지). */
    fun mix(a: Int, b: Int, ratio: Float): Int {
        val r = ratio.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * r).toInt().coerceIn(0, 255)
        }
        return (a and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** 알파만 바꾼다 — 오늘 칸은 배경이 비치는 **반투명** 파스텔이어야 한다. */
    fun withAlpha(argb: Int, alpha: Int): Int = (alpha.coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF)

    /** 색 위에 읽히는 글자색 — 밝은 파스텔에는 짙은 글자, 어두운 색에는 흰 글자. */
    fun textOn(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        return if (luminance > 0.62) 0xFF3A2E34.toInt() else 0xFFFFFFFF.toInt()
    }

    /** 칩 배경 — 분류 색을 아주 옅게 깔아 글자색(분류 색)이 읽히게 한다. */
    fun chipFill(categoryArgb: Int, dark: Boolean): Int =
        if (dark) mix(categoryArgb, 0xFF2A2230.toInt(), 0.72f) else mix(categoryArgb, WHITE, 0.80f)

    /**
     * 선택되지 않은 **분류 탭** 칩의 불투명 톤.
     *
     * v1.1.5~v1.1.6 은 `chipBg`(다크 35% 흰색)를 `setColorFilter` 로 얹었는데, 그 방식은 원본 도형의
     * 불투명 알파를 그대로 써서 **불투명 흰 알약**이 됐다(SRC_ATOP 는 알파를 무시한다). 그래서 다크 테마·
     * 투명 배경에서도 칩만 하얗게 떠 있었다. 이제 톤(불투명)과 알파를 따로 준다 — [tabChipAlpha].
     */
    fun tabChipTone(dark: Boolean): Int = if (dark) DARK_CHIP_TONE else WHITE

    /** 분류 탭 칩의 알파(0..255) — 다크는 어두운 반투명, 라이트는 옅은 흰색. */
    fun tabChipAlpha(dark: Boolean): Int = if (dark) DARK_TAB_ALPHA else LIGHT_TAB_ALPHA
}
