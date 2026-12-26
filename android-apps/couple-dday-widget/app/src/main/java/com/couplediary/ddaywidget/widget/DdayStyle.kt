package com.couplediary.ddaywidget.widget

import com.couplediary.ddaywidget.core.json.Json
import com.couplediary.ddaywidget.core.json.JsonValue

/**
 * D-day 위젯의 모양 — 월간 위젯과 **따로** 둔다.
 *
 * 월간 위젯은 달력이라 글자 크기·테마를 자기 방식으로 쓰지만, D-day 위젯은 큰 숫자가
 * 중심이라 파스텔 카드·강조색이 따로 필요하다. 그래서 앱 설정의 D-day 카드에서
 * 투명도·글자 크기·테마·글자색에 **파스텔톤**과 **표시할 D-day**를 더해 저장한다.
 */
data class DdayStyle(
    val transparency: WidgetTransparency = WidgetTransparency.SOLID,
    /** 예전 단일 글자 크기(v1.0.1 까지) — 보조 글자·하위 호환 폴백용으로 유지한다. */
    val font: WidgetFontStep = WidgetFontStep.NORMAL,
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val textColor: WidgetTextColor = WidgetTextColor.AUTO,
    /** 파스텔톤 — 분홍·라벤더가 섞인 부드러운 카드. 끄면 월간 위젯과 같은 담백한 바탕. */
    val pastel: Boolean = true,
    /** 표시할 D-day id. 비어 있으면 `핀 고정 우선` 자동. */
    val pick: String = "",
    /** **디데이 숫자**(`D-22`) 글자 크기 (v1.0.2 — `#2465` 피드백으로 제목과 분리). */
    val countFont: WidgetFontStep = WidgetFontStep.NORMAL,
    /** **제목**(`사귄 날`) 글자 크기 (v1.0.2 — 숫자와 따로 지정). */
    val titleFont: WidgetFontStep = WidgetFontStep.NORMAL,
) {

    /** 월간 위젯과 같은 색 계산을 쓰기 위한 변환. */
    fun asWidgetStyle(): WidgetStyle = WidgetStyle(
        transparency = transparency,
        font = font,
        theme = theme,
        textColor = textColor,
    )

    fun toJson(): String = Json.encode(
        JsonValue.Obj.of(
            "transparency" to JsonValue.of(transparency.percent),
            "font" to JsonValue.of(font.key),
            "theme" to JsonValue.of(theme.key),
            "textColor" to JsonValue.of(textColor.key),
            "pastel" to JsonValue.of(pastel),
            "pick" to JsonValue.of(pick),
            "countFont" to JsonValue.of(countFont.key),
            "titleFont" to JsonValue.of(titleFont.key),
        ),
    )

    companion object {
        val DEFAULT = DdayStyle()

        private const val MAX_PICK = 40

        fun parse(text: String?): DdayStyle {
            val root = Json.parseObjectOrNull(text) ?: return DEFAULT
            val base = WidgetStyle.parse(text)
            val pastel = when (val value = root["pastel"]) {
                is JsonValue.Bool -> value.value
                is JsonValue.Str -> !listOf("0", "false", "off", "no").contains(value.value.trim().lowercase())
                is JsonValue.Num -> value.double != 0.0
                else -> DEFAULT.pastel
            }
            val pick = (root["pick"] as? JsonValue.Str)?.value.orEmpty().trim().take(MAX_PICK)
            // v1.0.2 — `countFont`·`titleFont` 키가 없는 v1.0.0/v1.0.1 저장분은 기존 `font` 값을 그대로 물려받는다.
            val legacyFont = base.font
            return DdayStyle(
                transparency = base.transparency,
                font = legacyFont,
                theme = base.theme,
                textColor = base.textColor,
                pastel = pastel,
                pick = pick,
                countFont = fontField(root, "countFont", legacyFont),
                titleFont = fontField(root, "titleFont", legacyFont),
            )
        }

        /** 새 글자 크기 키를 읽는다 — 키가 없거나 비었으면 [legacy] (기존 `font`) 로 폴백, 모르는 값은 기본(보통). */
        private fun fontField(root: JsonValue.Obj, key: String, legacy: WidgetFontStep): WidgetFontStep {
            val raw = (root[key] as? JsonValue.Str)?.value ?: return legacy
            if (raw.isBlank()) return legacy
            return WidgetFontStep.of(raw)
        }
    }
}

/** D-day 위젯이 고르는 배경 drawable 종류. */
enum class DdayBackgroundKind {
    CLEAR,
    PASTEL_LIGHT_SOLID,
    PASTEL_LIGHT_HALF,
    PASTEL_DARK_SOLID,
    PASTEL_DARK_HALF,
    LIGHT_SOLID,
    LIGHT_HALF,
    DARK_SOLID,
    DARK_HALF,
}

/**
 * D-day 위젯이 실제로 칠할 색 한 벌.
 * [base] 는 월간 위젯과 같은 글자색 규칙이고, 그 위에 파스텔 카드·강조색을 더한다.
 */
data class DdayPalette(
    val dark: Boolean,
    val pastel: Boolean,
    val base: WidgetPalette,
    /** 크게 보여 주는 카드의 바탕 톤(불투명 RGB). 실제 투명도는 [heroAlpha] 로 따로 준다. */
    val heroTone: Int,
    /** `D-23` 알약의 바탕 톤(불투명 RGB). 실제 투명도는 [pillAlpha]. */
    val pillTone: Int,
    /** 카드 투명도 0..1 — 0% 면 0(카드 없음), 50% 면 반투명, 100% 면 1. */
    val heroAlpha: Float,
    /** 알약 투명도 0..1. */
    val pillAlpha: Float,
    val today: Int,
    val soon: Int,
    val past: Int,
) {
    /** 알약·카드를 그릴 필요가 있는가 — 완전 투명이면 둘 다 그리지 않는다. */
    val drawsHero: Boolean get() = heroAlpha > 0f
    val drawsPill: Boolean get() = pillAlpha > 0f


    /** 테마·투명도·파스텔에 맞는 바탕 drawable. */
    fun background(style: DdayStyle): DdayBackgroundKind = DdayColors.backgroundOf(style, dark)
}

object DdayColors {

    /** 웹앱의 장미색 — 오늘·곧 다가오는 D-day 에 쓴다. */
    private const val ROSE_LIGHT = 0xFFC05F78.toInt()
    private const val ROSE_DARK = 0xFFF4BCCB.toInt()

    private const val LIGHT_CARD = 0xFFFFFFFF.toInt()
    private const val DARK_CARD = 0xFF2A2230.toInt()

    private val WHITE = 0xFFFFFFFF.toInt()

    fun resolve(
        style: DdayStyle,
        systemDark: Boolean,
        wallpaperDark: Boolean? = null,
    ): DdayPalette {
        val base = WidgetColors.resolve(style.asWidgetStyle(), systemDark, wallpaperDark)
        val dark = base.dark
        val accent = base.accent
        val forced = style.textColor != WidgetTextColor.AUTO
        val card = if (dark) DARK_CARD else LIGHT_CARD
        /*
         * 배경 투명도(0/50/100%)는 **바깥 배경만이 아니라 카드·알약에도** 그대로 적용한다.
         *  - 0%(완전 투명): 카드·알약을 그리지 않는다 → 글자가 배경화면 위에 바로 얹힌다.
         *  - 50%(반투명): 테마 색 카드를 반투명으로 깐다.
         *  - 100%(불투명): 지금까지처럼 꽉 찬 카드.
         * 색은 불투명 톤으로 정하고, 투명도는 ImageView 의 drawable alpha(setImageAlpha)로 준다.
         * (setColorFilter 는 SRC_ATOP 이라 알파를 무시하고 흰 카드를 불투명하게 칠해 버렸다 — v1.1.4 버그.)
         */
        val heroTone = if (style.pastel) {
            WidgetColors.mix(accent, card, if (dark) 0.80f else 0.84f)
        } else {
            // 심플 — 월간 위젯과 같은 담백한 카드. 어두운 테마에서는 어두운 카드라야 흰 글자가 읽힌다.
            card
        }
        val pillTone = if (style.pastel) {
            WidgetColors.mix(accent, card, if (dark) 0.62f else 0.58f)
        } else {
            WidgetColors.mix(accent, card, if (dark) 0.82f else 0.86f)
        }
        return DdayPalette(
            dark = dark,
            pastel = style.pastel,
            base = base,
            heroTone = heroTone,
            pillTone = pillTone,
            heroAlpha = alphaOf(style.transparency, half = 0.45f),
            pillAlpha = alphaOf(style.transparency, half = 0.55f),
            today = if (forced) base.title else if (dark) ROSE_DARK else ROSE_LIGHT,
            soon = if (forced) base.title else base.sun,
            past = base.sub,
        )
    }

    /** 투명도 설정을 0..1 알파로 — 0%(완전 투명) 0 · 50% 반 · 100% 1. */
    fun alphaOf(transparency: WidgetTransparency, half: Float): Float = when (transparency) {
        WidgetTransparency.CLEAR -> 0f
        WidgetTransparency.HALF -> half.coerceIn(0f, 1f)
        WidgetTransparency.SOLID -> 1f
    }

    /** D-day 개수의 글자색 — 오늘/곧이면 장미색, 지난 날은 흐리게. */
    fun countColor(tone: DdayTone, palette: DdayPalette): Int = when (tone) {
        DdayTone.TODAY -> palette.today
        DdayTone.SOON -> palette.soon
        DdayTone.FAR -> palette.base.title
        DdayTone.PAST -> palette.past
    }

    /** 바탕 drawable 고르기 — 파스텔이면 파스텔 바탕, 아니면 월간 위젯과 같은 바탕. */
    fun backgroundOf(style: DdayStyle, dark: Boolean): DdayBackgroundKind = when {
        style.transparency == WidgetTransparency.CLEAR -> DdayBackgroundKind.CLEAR
        style.pastel && style.transparency == WidgetTransparency.HALF && dark -> DdayBackgroundKind.PASTEL_DARK_HALF
        style.pastel && style.transparency == WidgetTransparency.HALF -> DdayBackgroundKind.PASTEL_LIGHT_HALF
        style.pastel && dark -> DdayBackgroundKind.PASTEL_DARK_SOLID
        style.pastel -> DdayBackgroundKind.PASTEL_LIGHT_SOLID
        style.transparency == WidgetTransparency.HALF && dark -> DdayBackgroundKind.DARK_HALF
        style.transparency == WidgetTransparency.HALF -> DdayBackgroundKind.LIGHT_HALF
        dark -> DdayBackgroundKind.DARK_SOLID
        else -> DdayBackgroundKind.LIGHT_SOLID
    }
}
