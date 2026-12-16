package com.calendarmanager.calendar.core

import kotlin.math.roundToInt

/**
 * 완료된 일정(`done == true`)을 미완료 일정과 한눈에 구분하는 표기 — v1.1.8.
 *
 * 앱 목록·달력 칩·홈 화면 위젯 두 종이 **같은 수치**를 쓰도록 한 곳에 둔다.
 * - 제목에는 **취소선**(앱 `TextDecoration.LineThrough`, 위젯 `Paint.STRIKE_THRU_TEXT_FLAG`)
 * - 글자·분류 색 막대·칩 배경은 **살짝 흐리게**(알파를 낮춘다)
 *
 * 색은 안드로이드 `Color` 대신 ARGB `Int` 로 직접 다뤄 단위 테스트에서 그대로 검증한다.
 */
object DoneStyle {

    /** 목록 행 전체를 흐리게 할 때의 알파(0~1). */
    const val ROW_ALPHA = 0.55f

    /** 위젯 글자·칩·막대를 흐리게 할 때의 알파(0~1). 위젯은 배경이 제각각이라 조금 덜 흐리게 둔다. */
    const val WIDGET_ALPHA = 0.5f

    /** 완료 일정이면 알파, 아니면 1. */
    fun alpha(done: Boolean, base: Float = ROW_ALPHA): Float = if (done) base else 1f

    /** 완료 일정이면 취소선을 긋는다. */
    fun struck(done: Boolean): Boolean = done

    /**
     * 색을 흐리게 — 원래 색의 RGB 는 그대로 두고 **알파만** 낮춘다.
     * 이미 반투명한 색(예: 달력 밖 날짜 막대 0.55)은 그 알파에 배율을 곱해 더 흐려지지 않게 한다.
     */
    fun fade(color: Int, done: Boolean, alpha: Float = WIDGET_ALPHA): Int {
        if (!done) return color
        val original = (color ushr 24) and 0xFF
        val scaled = (original * alpha.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (scaled shl 24)
    }

    /** `#AARRGGBB` 를 알파와 함께 돌려준다(테스트·문서용). */
    fun argb(alpha: Int, rgb: Int): Int = ((alpha.coerceIn(0, 255)) shl 24) or (rgb and 0x00FFFFFF)
}
