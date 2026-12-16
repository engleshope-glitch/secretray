package com.calendarmanager.calendar.core

import kotlin.math.roundToInt

/**
 * 월간 위젯 상단 연월 줄(`‹   2026년 12월   ›   [5]   +   ↻`)의 크기 계산.
 *
 * v1.2.5 까지는 `‹` · (연월 + `오늘` 알약) · `›` · `↻` 네 칸이었고, 화살표에 둥근 네모 바탕이 있었다.
 * v1.2.6 은 김진현 님이 최종 확정한 시안대로 **다섯 칸**으로 나눴고, v1.2.8 은 `[5]` 와 `↻` 사이에
 * **`+`(새 일정)를 더해 여섯 칸**으로 늘렸다.
 *
 * ```text
 * [ ‹ ][      2026년 12월      ][ › ][ [5] ][ + ][ ↻ ]
 *       ← ‹ 와 › 사이 정중앙          ↑  좌우 여백이 같다
 * ```
 *
 * - 화살표의 **둥근 네모 바탕을 뺀다**(v1.2.5 의 `widget_nav_bg_*` 미사용).
 * - `오늘` 버튼도 **알약을 뺀다** — 대신 **둥근 사각형 테두리 안에 오늘 날짜의 일 숫자**(예: 5)를 넣는다.
 *   v1.2.11 부터는 그 상자 안이 **위 작은 `오늘` + 아래 큰 숫자** 두 줄이다(배경 없이 테두리·글자만 테마 색).
 * - `+` 는 **배경 없는 아이콘** 하나 — 색은 연월·`[5]` 와 같은 [WidgetPalette.title] 이다.
 *
 * ## 여섯 칸을 어떻게 나누는가 (v1.2.8)
 *
 * 칸 폭을 w1(‹)·w2(연월)·w3(›)·w4(`[5]`)·w5(`+`)·w6(↻)라 한다. 위젯 안쪽 폭은 폭에 따라 236dp(250dp 위젯)
 * 에서 500dp 를 넘게까지 달라지므로, 글자가 들어갈 자리를 지키려면 나머지 칸은 **가중치**로 나눈다.
 *
 * - 연월이 `‹` 와 `›` 의 정중앙: w1 = w3 (둘 다 가중치 1).
 * - `[5]` 칸은 **44dp 고정**([TODAY_CELL_DP]) — 테두리 36dp([TODAY_BOX_DP]) 좌우에 4dp 씩 남긴다.
 * - `+` 의 **좌우 여백을 같게**(v1.2.8 요구): `+` 아이콘(24dp)을 칸 가운데에 두면, 왼쪽 이웃(`[5]`)의
 *   테두리는 자기 칸 끝에서 4dp 안쪽, 오른쪽 이웃(`↻`)의 글리프도 자기 칸 끝에서 `padding` 4dp 안쪽이다.
 *   그래서 두 이웃 모두 칸 끝에서 4dp 떨어진 곳이 실제 그림이라, `+` 만 칸 가운데에 있으면
 *   **어느 위젯 폭에서도 좌우 여백이 정확히 같다**([HeaderLayout.plusLeftGapDp] · [HeaderLayout.plusRightGapDp]).
 *   (`[5]` 칸을 가중치로 두면 폭에 따라 이 4dp 가 달라져 여백이 어긋난다 — 그래서 고정 폭이다.)
 *
 * 위젯 폭은 놓는 칸에 따라 250dp(4×5 최소)에서 500dp 넘게까지 달라진다. 연월 글자를 1.5배(25sp)로 그대로 쓰면
 * 좁은 위젯에서 연월이 칸을 넘치므로, **연월 칸에 실제로 들어가는 폭**을 구해([labelWidthDp]) 넘칠 때만
 * 배율을 줄인다([sizes] 의 `fit`, 하한 [MIN_FIT]). 글자 폭은 Android `Paint` 없이 글자 종류별 em 폭([widthEm])으로
 * 어림한다 — 순수 함수라 단위 테스트로 “좁은 위젯에서도 잘리지 않는다”를 그대로 검증한다.
 */
object MonthHeader {

    /** v1.2.4 대비 배율 — 줄 높이·글자 크기를 1.5배로(v1.2.5 와 같다). */
    const val SCALE = 1.5f

    /** 위젯 옵션에서 폭을 못 읽을 때 가정하는 값(dp) — month_widget_info 의 minWidth(4×5). */
    const val FALLBACK_WIDTH_DP = 250

    /** 위젯 루트의 좌우 여백 합(dp) — widget_month.xml 의 paddingStart 8 + paddingEnd 6. */
    const val ROOT_SIDE_PADDING_DP = 14f

    /** 상단 줄 높이(dp) — v1.2.4 의 44dp × 1.5. [MonthMetrics.HEADER_DP] 와 같은 값이어야 한다. */
    const val ROW_HEIGHT_DP = 66

    // ── 여섯 칸의 가중치 (v1.2.8 시안) ─────────────────────────────────────────
    // `‹` 1 : 연월 5.8 : `›` 1 : `오늘` 44dp(고정) : `+` 1.4 : `↻` 1
    // 화살표 둘을 같은 값으로 두어야 “연월은 ‹ › 의 정중앙”이 모든 폭에서 성립한다.
    // (`+` 1.4 는 `↻` 보다 조금 넓게 — 터치 영역을 넉넉히 두려는 값이다.)
    const val PREV_WEIGHT = 1.0f
    const val LABEL_WEIGHT = 5.8f
    const val NEXT_WEIGHT = 1.0f
    const val PLUS_WEIGHT = 1.4f
    const val REFRESH_WEIGHT = 1.0f

    /** 가중치로 나누는 칸들의 합(`오늘` 은 고정 폭이라 빠진다). */
    const val TOTAL_WEIGHT = PREV_WEIGHT + LABEL_WEIGHT + NEXT_WEIGHT + PLUS_WEIGHT + REFRESH_WEIGHT

    /**
     * v1.2.6 까지의 `오늘` 칸 가중치 — 이제 위젯은 고정 폭([TODAY_CELL_DP])을 쓴다.
     * 앱 본체 달력 헤더(`MonthScreen`)는 ⚙ 버튼까지 있어 칸 구성이 달라 이 값을 그대로 쓴다.
     */
    const val TODAY_WEIGHT = 2.8f

    /** v1.2.4 `보통` 값 — 여기에 [SCALE] 을 곱한다. */
    const val BASE_LABEL_SP = 16.5f

    /** `‹` `›` 화살표 — v1.2.4 는 월 이름 + 7sp 였다. */
    const val BASE_NAV_SP = 23.5f

    /** `오늘` 버튼 안 날짜 숫자 — v1.2.4 의 `오늘` 글자 11sp 에서 출발한다. */
    const val BASE_TODAY_SP = 11f

    /** `오늘` 버튼 둥근 사각형의 폭(dp) — layout 의 month_today_box 폭과 같아야 한다. */
    const val TODAY_BOX_DP = 36f

    /**
     * `오늘` 버튼 둥근 사각형의 높이(dp) — v1.2.11 두 줄(`오늘` + 숫자)이 들어가는 높이.
     *
     * [ROW_HEIGHT_DP] 66dp 안에서 위아래 여백이 (66 − 40) / 2 = 13dp 로, 탭 줄 아래 여백
     * [MonthMetrics.TAB_GAP_DP] 14dp 와 1dp 차이라 탭 줄이 위아래로 고르게 보인다.
     */
    const val TODAY_BOX_HEIGHT_DP = 40f

    /** `오늘` 칸의 고정 폭(dp) — 테두리 36dp + 좌우 4dp. 여백 균등 계산의 기준이다. */
    const val TODAY_CELL_DP = 44f

    /** `오늘` 칸이 테두리 바깥으로 남기는 여백(dp) — [TODAY_CELL_DP] − [TODAY_BOX_DP] 의 절반. */
    const val TODAY_INSET_DP = (TODAY_CELL_DP - TODAY_BOX_DP) / 2f

    /** `+` 아이콘 한 변(dp) — layout 의 month_add_icon 크기와 같아야 한다. */
    const val PLUS_ICON_DP = 24f

    /** `↻` 아이콘이 자기 칸 안에서 안쪽으로 들어오는 여백(dp) — layout 의 month_refresh padding. */
    const val REFRESH_PADDING_DP = 4f

    /** `오늘` 버튼 숫자는 연월 글자의 이 비율만큼 — 상자 안에 여백을 남긴다. */
    const val TODAY_TEXT_RATIO = 0.8f

    /** `오늘` 버튼 숫자의 최대 크기(sp) — 36dp 상자 안 두 줄 중 아래 줄이 꽉 차지 않게. */
    const val TODAY_TEXT_MAX_SP = 19f

    /**
     * `오늘` 버튼 위 작은 글씨(`오늘`)의 크기 = 아래 숫자의 이 비율 (v1.2.11 확정 시안).
     * 숫자의 40% 라 두 줄이 한눈에 `오늘 / 6` 으로 읽힌다.
     */
    const val TODAY_LABEL_RATIO = 0.40f

    /** 위 작은 글씨의 최대 크기(sp) — 상자 폭 36dp 안에서 두 글자가 꽉 차지 않게. */
    const val TODAY_LABEL_MAX_SP = 8f

    /** 위 작은 글씨의 최소 크기(sp) — 더 줄이면 읽기 어렵다. */
    const val TODAY_LABEL_MIN_SP = 5.5f

    /**
     * 글자 폭 어림값에 더하는 안전 여유 — 굵은 글자·글꼴 차이로 실제 폭이 2~3% 넓어져도
     * 연월이 잘리지 않도록 5%를 미리 빼 두고 배율을 정한다.
     */
    const val WIDTH_SAFETY = 1.05f

    /** 화살표 한 글자가 차지하는 폭(em) — `‹` `›` 는 글자 폭의 0.4 안팎이다. */
    const val NAV_GLYPH_EM = 0.42f

    /**
     * 좁은 위젯에서 줄일 수 있는 하한 — 이 아래로는 글자가 너무 작아진다.
     *
     * 가장 좁은 위젯(250dp) + `아주 크게` + 기기 글자 크기까지 키운 극단 조합에서는 이 하한에 걸리고,
     * 그때는 layout 의 `ellipsize` 가 마지막 안전장치로 `…` 를 붙인다(글자가 상단 줄 밖으로 번지지는 않는다).
     */
    const val MIN_FIT = 0.5f

    /**
     * 설정 화면 미리보기(폭 250dp)에 쓰는 배율 — 가장 좁은 위젯에서 실제로 줄어드는 만큼(연월 ≈19.5sp)을
     * 반영해 미리보기와 홈 화면이 비슷한 비율로 보이게 한다(19.5 ÷ 16.5 ≈ 1.18, 여유를 두어 1.2).
     */
    const val PREVIEW_SCALE = 1.2f

    /** 한 줄에 들어가는 상단 줄의 글자 크기(sp). */
    data class Sizes(
        /** 1.5배를 그대로 쓸 수 있는가(1.0) — 좁으면 [MIN_FIT] 까지 줄어든다. */
        val fit: Float,
        val labelSp: Float,
        val navSp: Float,
        val todaySp: Float,
        /** 위 작은 `오늘` 글씨 크기(sp) — v1.2.11 두 줄 버튼. */
        val todayLabelSp: Float = 0f,
    )

    /** 상단 줄의 한 칸 — 위젯 왼쪽 끝(안쪽 폭 기준)에서의 시작 위치와 폭(dp). */
    data class HeaderCell(val startDp: Float, val widthDp: Float) {
        val endDp: Float get() = startDp + widthDp
        val centerDp: Float get() = startDp + widthDp / 2f
    }

    /**
     * 상단 줄 여섯 칸의 가로 배치 — `+` 의 좌우 여백을 그대로 꺼내 확인할 수 있게 한다.
     *
     * 좌표는 위젯 안쪽 폭([innerWidthDp])의 왼쪽 끝이 0 이다.
     */
    data class HeaderLayout(
        val prev: HeaderCell,
        val label: HeaderCell,
        val next: HeaderCell,
        val today: HeaderCell,
        val plus: HeaderCell,
        val refresh: HeaderCell,
    ) {
        /** `[5]` 테두리의 오른쪽 끝 — `+` 왼쪽 여백의 기준. */
        val todayRingEndDp: Float get() = today.centerDp + TODAY_BOX_DP / 2f

        /** `[5]` 테두리의 왼쪽 끝. */
        val todayRingStartDp: Float get() = today.centerDp - TODAY_BOX_DP / 2f

        /** `+` 아이콘의 왼쪽 끝. */
        val plusIconStartDp: Float get() = plus.centerDp - PLUS_ICON_DP / 2f

        /** `+` 아이콘의 오른쪽 끝. */
        val plusIconEndDp: Float get() = plus.centerDp + PLUS_ICON_DP / 2f

        /** `↻` 글리프의 왼쪽 끝 — 칸 안에서 [REFRESH_PADDING_DP] 만큼 안쪽. */
        val refreshGlyphStartDp: Float get() = refresh.startDp + REFRESH_PADDING_DP

        /** `[5]` 테두리와 `+` 아이콘 사이 여백(dp) — v1.2.8 “좌우 여백 균등”의 왼쪽. */
        val plusLeftGapDp: Float get() = plusIconStartDp - todayRingEndDp

        /** `+` 아이콘과 `↻` 글리프 사이 여백(dp) — v1.2.8 “좌우 여백 균등”의 오른쪽. */
        val plusRightGapDp: Float get() = refreshGlyphStartDp - plusIconEndDp

        /** 칸 폭의 합 — 안쪽 폭과 같아야 한다(빈틈·겹침 없음). */
        val totalWidthDp: Float
            get() = prev.widthDp + label.widthDp + next.widthDp +
                today.widthDp + plus.widthDp + refresh.widthDp
    }

    /** 위젯 안쪽 폭(dp) — 좌우 여백을 뺀 값. */
    fun innerWidthDp(widthDp: Int): Float = (widthDp - ROOT_SIDE_PADDING_DP).coerceAtLeast(1f)

    /** 가중치로 나누는 칸들이 쓰는 폭(dp) — 안쪽 폭에서 `오늘` 고정 칸을 뺀 값. */
    fun flexibleWidthDp(widthDp: Int): Float =
        (innerWidthDp(widthDp) - TODAY_CELL_DP).coerceAtLeast(1f)

    /** 연월 칸 폭(dp) — 가중치 몫 × 5.8/10.2. */
    fun labelWidthDp(widthDp: Int): Float = flexibleWidthDp(widthDp) * LABEL_WEIGHT / TOTAL_WEIGHT

    /** `오늘` 칸 폭(dp) — v1.2.8 부터 고정 44dp. */
    fun todayWidthDp(widthDp: Int): Float = TODAY_CELL_DP

    /** `‹` `›` 화살표 칸 폭(dp) — 가중치 몫 × 1/10.2. */
    fun navWidthDp(widthDp: Int): Float = flexibleWidthDp(widthDp) * PREV_WEIGHT / TOTAL_WEIGHT

    /** `+` 칸 폭(dp) — 가중치 몫 × 1.4/10.2(터치 영역). */
    fun plusWidthDp(widthDp: Int): Float = flexibleWidthDp(widthDp) * PLUS_WEIGHT / TOTAL_WEIGHT

    /** `↻` 칸 폭(dp) — 가중치 몫 × 1/10.2. */
    fun refreshWidthDp(widthDp: Int): Float = flexibleWidthDp(widthDp) * REFRESH_WEIGHT / TOTAL_WEIGHT

    /**
     * 여섯 칸의 가로 배치 — 위젯 폭 하나로 정해진다.
     * 왼쪽부터 `‹` · 연월 · `›` · `[5]` · `+` · `↻` 순서로 이어 붙인다.
     */
    fun widgetLayout(widthDp: Int): HeaderLayout {
        val nav = navWidthDp(widthDp)
        val label = labelWidthDp(widthDp)
        val today = todayWidthDp(widthDp)
        val plus = plusWidthDp(widthDp)
        val refresh = refreshWidthDp(widthDp)
        val prev = HeaderCell(0f, nav)
        val labelCell = HeaderCell(prev.endDp, label)
        val next = HeaderCell(labelCell.endDp, nav)
        val todayCell = HeaderCell(next.endDp, today)
        val plusCell = HeaderCell(todayCell.endDp, plus)
        val refreshCell = HeaderCell(plusCell.endDp, refresh)
        return HeaderLayout(prev, labelCell, next, todayCell, plusCell, refreshCell)
    }

    /**
     * 글자 폭을 em 단위로 어림한다 — 한글·한자 1.0, 숫자 0.56, 영문 소문자 0.55, 공백 0.30.
     * (실제 렌더링 폭과 2~3% 안쪽으로 맞춘 값이라, 이 값으로 배율을 정하면 잘리지 않는다.)
     */
    fun widthEm(text: String): Float {
        var em = 0f
        for (c in text) {
            em += when {
                c == ' ' -> 0.30f
                c in '0'..'9' -> 0.56f
                c == '.' || c == ':' || c == '-' || c == '/' || c == ',' -> 0.30f
                c in 'A'..'Z' -> 0.68f
                c in 'a'..'z' -> 0.55f
                // 한글 음절·자모, 한자, 전각 기호는 정사각에 가깝다.
                c.code in 0x3131..0x318E -> 1.0f
                c.code in 0x4E00..0x9FFF -> 1.0f
                c.code in 0xAC00..0xD7A3 -> 1.0f
                else -> 0.6f
            }
        }
        return em
    }

    /**
     * 위젯 폭에 맞춘 상단 줄 글자 크기.
     *
     * @param widthDp 위젯 옵션의 현재 폭([WidgetStyling.width]).
     * @param dateSize 설정에서 고른 날짜 축 글자 크기(월 이름·요일·날짜).
     * @param fontScale 기기 글자 크기 배율 — sp 가 커지면 차지하는 폭도 커진다.
     * @param label 실제로 그릴 연월 문자열(`2026년 12월`).
     */
    fun sizes(
        widthDp: Int,
        dateSize: WidgetFontSize = WidgetFontSize.NORMAL,
        fontScale: Float = 1f,
        label: String = "2026년 12월",
    ): Sizes {
        val safeScale = if (fontScale > 0f) fontScale else 1f
        val labelSp = WidgetFontSizes.sp(BASE_LABEL_SP, dateSize) * SCALE
        // `오늘` 버튼의 숫자는 연월 글자의 0.8배(최대 19sp) — 위 `오늘` 글씨와 함께 36×40dp 상자 안에 넣는다.
        val todayBase = minOf(
            WidgetFontSizes.sp(BASE_LABEL_SP, dateSize) * SCALE * TODAY_TEXT_RATIO,
            TODAY_TEXT_MAX_SP,
        )
        // 위 작은 `오늘` 글씨는 아래 숫자의 40%(최대 8sp) — 두 줄이 상자 안에 함께 들어간다.
        val todayLabelBase = minOf(todayBase * TODAY_LABEL_RATIO, TODAY_LABEL_MAX_SP)
        val navSp = WidgetFontSizes.sp(BASE_NAV_SP, dateSize) * SCALE
        // 연월·`오늘` 상자·화살표·`+` 아이콘이 각자 칸에 들어가는 배율 중 가장 작은 값을 쓴다.
        val labelNeed = widthEm(label) * labelSp * safeScale * WIDTH_SAFETY
        val todayNeed = TODAY_BOX_DP
        val navNeed = NAV_GLYPH_EM * navSp * safeScale
        val plusNeed = PLUS_ICON_DP
        val fit = minOf(
            labelWidthDp(widthDp) / labelNeed.coerceAtLeast(1f),
            todayWidthDp(widthDp) / todayNeed.coerceAtLeast(1f),
            navWidthDp(widthDp) / navNeed.coerceAtLeast(1f),
            plusWidthDp(widthDp) / plusNeed.coerceAtLeast(1f),
        ).coerceIn(MIN_FIT, 1f)
        return Sizes(
            fit = fit,
            labelSp = roundHalf(labelSp * fit),
            navSp = roundHalf(navSp * fit),
            todaySp = roundHalf(todayBase * fit),
            todayLabelSp = roundHalf(
                (todayLabelBase * fit).coerceIn(TODAY_LABEL_MIN_SP, TODAY_LABEL_MAX_SP),
            ),
        )
    }

    private fun roundHalf(value: Float): Float = (value * 2f).roundToInt() / 2f
}
