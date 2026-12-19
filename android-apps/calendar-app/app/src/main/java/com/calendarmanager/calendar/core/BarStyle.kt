package com.calendarmanager.calendar.core

import kotlin.math.roundToInt

/**
 * 달력에서 일정을 그리는 **모양 규칙** — v1.2.0.
 *
 * 앱 본체 달력(`ui/MonthScreen`)과 월간 달력 위젯(`widget/MonthSpanPainter`)이 **같은 규칙**을 쓴다.
 *
 * 1. **2일 이상(다일) 일정** — 시간이 있어도 없어도 칸을 감싸는 둥근 색 막대(**알약/Pill**)
 * 2. **1일 일정 · 시간 미지정(종일)** — 둥근 색 막대(Pill)
 * 3. **1일 일정 · 시각 지정** — 배경 없이 앞에 세로 색 막대(`|`) + 글자
 *
 * 왜 3번만 막대가 아닌가: 시각이 정해진 하루 일정은 사용자가 "몇 시에 무엇"을 달력에서
 * 훑어보는 줄이고, 여러 날 일정·종일 일정은 "그날을 채우는 일"이라 막대로 칠해 구분한다.
 *
 * 막대(Pill) 위 글자는 **언제나 선명한 흰색**([PILL_TEXT])이다. 위젯은 배경 투명도 0% +
 * 어두운 배경화면에서도 그려질 수 있는데, 분류 색이 밝은 톤(다크 테마의 파스텔)이면
 * 흰 글자가 묻히고, 반대로 바탕 밝기를 보고 짙은 글자를 고르면 어두운 배경화면에서
 * 어두운 글씨가 나온다(실기기 캡처 v1.1.9 문제). 그래서 **바탕을 흰 글자가 읽히는
 * 밝기까지 어둡게 만든 뒤([pillFill]) 항상 흰 글자**를 쓴다 — 배경화면·테마와 무관하게 대비가 보장된다.
 */
object BarStyle {

    /** 막대 위 글자 — 분류·테마와 상관없이 선명한 흰색. */
    const val PILL_TEXT: Int = 0xFFFFFFFF.toInt()

    /** 흰 글자가 읽히는 최소 대비(WCAG AA 본문 기준). */
    const val MIN_CONTRAST: Float = 4.5f

    /** 그 대비를 만족하는 막대 바탕의 최대 상대 휘도 — 1.05 / (L + 0.05) = 4.5 → L ≈ 0.183. */
    const val PILL_MAX_LUMINANCE: Float = 0.175f

    /**
     * 이 일정이 **둥근 색 막대(Pill)** 로 그려지는가.
     * 다일 일정은 시각이 있어도, 하루 일정은 시각이 없을 때 막대가 된다.
     */
    fun isPill(event: Event): Boolean = event.isMultiDay || !event.isTimed

    /** 이 일정이 배경 없는 `|` + 글자 줄로 그려지는가 — 시각이 정해진 하루 일정. */
    fun isStripe(event: Event): Boolean = !isPill(event)

    /**
     * 막대 바탕색 — 분류 색의 **색조(hue)는 그대로** 두고, 흰 글자가 읽히는 밝기까지 어둡게 만든다.
     *
     * 라이트 테마의 짙은 분류 색은 이미 대비가 충분해 그대로 돌아온다(색이 바뀌지 않는다).
     * 다크 테마의 파스텔 색은 같은 색조의 남색·자주·청록으로 내려간다.
     * 알파는 항상 불투명(0xFF) — 막대 자체가 배경화면 위에 놓이므로 반투명이면 대비를 보장할 수 없다.
     */
    fun pillFill(argb: Int): Int {
        val rgb = argb and 0x00FFFFFF
        if (luminance(OPAQUE or rgb) <= PILL_MAX_LUMINANCE) return OPAQUE or rgb
        // 채널을 같은 비율로 곱해 색조를 지키며 어둡게 — 흰 글자가 읽힐 때까지(최대 32단계).
        var factor = 1f
        var out = OPAQUE or rgb
        repeat(32) {
            factor *= 0.94f
            val r = (((rgb shr 16) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
            val g = (((rgb shr 8) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
            val b = ((rgb and 0xFF) * factor).roundToInt().coerceIn(0, 255)
            out = OPAQUE or (r shl 16) or (g shl 8) or b
            if (luminance(out) <= PILL_MAX_LUMINANCE) return out
        }
        return out
    }

    /** 막대 바탕 [fill]([pillFill] 결과) 위 흰 글자의 대비비 — 문서·테스트에서 확인에 쓴다. */
    fun pillContrast(fill: Int): Float = contrast(fill, PILL_TEXT)

    /** 색의 상대 휘도(0~1, WCAG). 알파는 무시하고 RGB 만 본다. */
    fun luminance(argb: Int): Float {
        val r = linear(((argb shr 16) and 0xFF) / 255f)
        val g = linear(((argb shr 8) and 0xFF) / 255f)
        val b = linear((argb and 0xFF) / 255f)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /** 두 색의 대비비(1~21). */
    fun contrast(a: Int, b: Int): Float {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = if (la > lb) la else lb
        val lo = if (la > lb) lb else la
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private const val OPAQUE = 0xFF000000.toInt()

    private fun linear(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f
        else Math.pow(((channel + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
}
