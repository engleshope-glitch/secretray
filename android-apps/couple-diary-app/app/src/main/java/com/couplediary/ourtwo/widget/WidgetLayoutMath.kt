package com.couplediary.ourtwo.widget

/**
 * 위젯 크기(높이)에 맞춰 몇 줄을 그릴 수 있는지 정하는 순수 계산.
 *
 * RemoteViews 는 칸 높이를 코드로 바꿀 수 없어 레이아웃이 위젯 높이를 6주(또는 5주)에 나눠 갖는다.
 * 그 나눠 가진 높이 안에 날짜 숫자·하트 줄·막대·칩이 들어가도록 줄 수를 미리 줄인다.
 * (넘치면 잘리므로 넉넉한 쪽이 아니라 **확실히 들어가는 쪽**을 고른다.)
 */
object WidgetLayoutMath {

    /** 하트 줄 높이(dp) — 날짜 숫자 아래, 막대 위. 모든 주에 같은 높이로 둔다(칸 정렬). */
    const val HEARTS_LINE_DP = 9.0f

    /** 한 줄(막대·칩) 높이(dp) — 9.5sp 칩 글자가 들어가는 높이. */
    const val LANE_DP = 13.0f

    /** 날짜 숫자 줄 높이(dp) — 12.5sp 글자 + 위 여백 1dp. */
    fun numberLineDp(scale: Float, systemFontScale: Float = 1f): Float =
        12.5f * scale * systemFontScale * 1.3f

    /** 상단 고정 높이(dp) — root 패딩 4 + 헤더 48 + 탭(줄당 24 + 아래 7) + 요일 15. */
    fun chromeDp(tabRows: Int): Float = 48f + (tabRows * 24f + 7f) + 15f + 4f

    /** 한 주 칸의 높이(dp) — 위젯 높이에서 고정 부분을 빼고 주 수로 나눈다. */
    fun rowHeightDp(heightDp: Float, weekCount: Int, tabRows: Int): Float {
        val grid = (heightDp - chromeDp(tabRows)).coerceAtLeast(120f)
        val weeks = weekCount.coerceIn(4, 6)
        return grid / weeks
    }

    /**
     * [maxSpans] 는 한 주에 그릴 여러 날 막대 줄 수, [lines] 는 날짜 숫자·하트 줄을 뺀 나머지 줄 수다.
     * 칸 칩은 그 주가 막대에 쓴 줄을 뺀 만큼([WidgetMonth] 가 주마다 정한다) 들어간다.
     */
    data class Budget(val maxSpans: Int, val maxChips: Int, val rowHeightDp: Float, val lines: Int)

    /**
     * [scale] 은 위젯 설정의 글자 크기 배율(0.85~1.3), [systemFontScale] 은 기기 글자 크기 배율.
     * 둘 다 곱해 실제 글자 높이를 어림한다.
     */
    fun budget(
        heightDp: Float,
        weekCount: Int,
        tabRows: Int,
        scale: Float,
        systemFontScale: Float = 1f,
    ): Budget {
        val row = rowHeightDp(heightDp, weekCount, tabRows)
        val s = (scale * systemFontScale).coerceIn(0.6f, 2.0f)
        val numbers = numberLineDp(scale, systemFontScale)
        val hearts = HEARTS_LINE_DP * s
        val lane = LANE_DP * s
        val lines = ((row - numbers - hearts) / lane).toInt().coerceIn(0, 4)
        // 줄이 하나뿐이면 여러 날 막대를 먼저 살린다(그 주에 하루 일정은 `+N` 으로).
        val spans = if (lines >= 1) 2 else 0
        val chips = lines.coerceIn(0, 2)
        return Budget(maxSpans = spans, maxChips = chips, rowHeightDp = row, lines = lines)
    }

    /** 비트맵 띠의 높이(px) — 하트 줄 + 막대 줄. */
    fun stripHeightPx(heartsLinePx: Float, lanePx: Float, lanes: Int): Float =
        heartsLinePx + lanePx * lanes.coerceAtLeast(0)
}
