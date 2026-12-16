package com.calendarmanager.calendar.core

import kotlin.math.roundToInt

/**
 * 달력에서 **오늘**을 은은하게 도드라지게 하는 규칙 — v1.2.2, 칸 채움 방식 v1.2.4.
 *
 * 앱 본체 달력(`ui/MonthScreen`)과 월간 달력 위젯(`widget/MonthSpanPainter`),
 * 설정의 위젯 미리보기(`ui/WidgetStylePreview`)가 **같은 값**을 쓴다.
 *
 * v1.2.3 까지는 날짜 숫자를 감싸는 **얇은 원 + 1dp 테두리**였다. 투명 위젯 위에서는 그 원이
 * 작고 흐리게 보여 오늘이 한눈에 들어오지 않았다(김진현 님 제보). v1.2.4 부터는
 *
 * - **오늘 칸(셀) 전체에 둥근 모서리의 파스텔 반투명 배경**을 깐다([FILL_ALPHA] 20%).
 *   강조색을 20%만 섞으므로 배경(라이트·다크·투명 위젯)을 거의 가리지 않고,
 *   글자는 반투명 색 위에서도 대비(WCAG AA 4.5:1 이상)를 유지한다.
 * - 테두리는 두지 않는다 — 채운 면만으로 오늘이 구분되고, 고른 날짜의 테두리와도 섞이지 않는다.
 * - 날짜 숫자는 살짝 굵게(앱·위젯 공통) 칠해 채움과 함께 오늘을 표시한다.
 *
 * 안드로이드 리소스에 기대지 않는 순수 계산이라 단위 테스트로 알파·사각형·대비를 그대로 검증한다.
 */
object TodayStyle {

    /**
     * 오늘 칸을 채우는 파스텔 배경의 알파 — 강조색을 20% 섞는다.
     * (칸 전체를 채우므로 10% 는 너무 옅고, 30% 를 넘으면 일정 막대 색과 섞여 배경이 탁해진다.)
     */
    const val FILL_ALPHA = 0.20f

    /** 다른 날짜를 골랐을 때 그 칸을 감싸는 둥근 테두리의 알파(앱 달력). */
    const val SELECTED_RING_ALPHA = 0.32f

    /** 오늘 칸 배경의 모서리 반지름(dp) — 칸 모양(앱 달력 7dp)과 비슷하게. */
    const val CORNER_DP = 6f

    /** 배경이 칸 경계에 딱 붙지 않게 두는 좌우 여백(dp). */
    const val INSET_X_DP = 1.5f

    /** 배경이 위아래 칸 경계에 붙지 않게 두는 여백(dp). */
    const val INSET_Y_DP = 1f

    /** 오늘 칸 배경의 ARGB(강조색 RGB 유지, 알파만 [FILL_ALPHA]). */
    fun fillArgb(accent: Int): Int = withAlpha(accent, FILL_ALPHA)

    /** 고른 날짜 칸 테두리의 ARGB(강조색 RGB 유지, 알파만 [SELECTED_RING_ALPHA]). */
    fun selectedRingArgb(accent: Int): Int = withAlpha(accent, SELECTED_RING_ALPHA)

    /** 오늘 칸 배경의 모서리 반지름(px). */
    fun cornerPx(density: Float): Float = CORNER_DP * safeDensity(density)

    /**
     * 오늘 칸 배경의 사각형(px) — `[left, top, right, bottom]`.
     *
     * 위젯은 RemoteViews 로 칸 높이를 뷰에 맡길 수 없어(API 31 미만) 주 비트맵 위에 직접 칠하므로,
     * 칸 번호(0~6)와 칸 폭, 칠할 높이(한 주 칸 높이)에서 사각형을 계산한다.
     * 칸 폭보다 넓어지지 않게 좌우 여백을 빼고, 높이는 최소 1px 을 남긴다.
     */
    fun cellBounds(column: Int, columnPx: Float, heightPx: Float, density: Float): FloatArray {
        val d = safeDensity(density)
        val insetX = INSET_X_DP * d
        val insetY = INSET_Y_DP * d
        val col = column.coerceIn(0, 6)
        val left = columnPx * col + insetX
        val right = (columnPx * (col + 1) - insetX).coerceAtLeast(left + 1f)
        val top = insetY
        val bottom = (heightPx - insetY).coerceAtLeast(top + 1f)
        return floatArrayOf(left, top, right, bottom)
    }

    private fun safeDensity(density: Float): Float = if (density > 0f) density else 1f

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (a shl 24)
    }
}
