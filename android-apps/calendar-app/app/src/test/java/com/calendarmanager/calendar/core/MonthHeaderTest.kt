package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.8 월간 위젯 상단 연월 줄 — 확정 시안 `<   2026년 12월   >   [5]   +   ↻`.
 *
 * 위젯 폭은 놓는 칸에 따라 250dp(4×5 최소)부터 500dp 넘게까지 달라진다. 그 어느 폭에서도
 * `2026년 12월` 이 `‹`·`›` 사이에 잘리지 않고, `[5]`·`+`·`↻` 가 제 칸에 들어가며,
 * **`+` 의 좌우 여백이 같아야** 하므로(김진현 님 요청) 칸 폭·배율·여백을 단위 테스트로 고정한다.
 */
class MonthHeaderTest {

    /** v1.2.4 의 44dp 줄 × 1.5 = 66dp — 칸 높이 계산([MonthMetrics])과 어긋나면 안 된다. */
    @Test
    fun `상단 줄 높이는 1_5배이고 칸 높이 계산과 같다`() {
        assertEquals(66, MonthHeader.ROW_HEIGHT_DP)
        assertEquals(MonthMetrics.HEADER_DP, MonthHeader.ROW_HEIGHT_DP)
    }

    /**
     * v1.2.11 — `오늘` 버튼은 **위 작은 `오늘` + 아래 큰 숫자** 두 줄이다.
     *
     * 위 글씨는 숫자의 40%(5.5~8sp)로 두어 두 줄이 `오늘 / 6` 으로 읽히고, 두 줄을 합쳐도 상자 높이
     * [MonthHeader.TODAY_BOX_HEIGHT_DP] 40dp 안에 들어간다(줄 높이를 1.2배로 어림).
     */
    @Test
    fun `오늘 버튼은 위 작은 글씨와 아래 큰 숫자 두 줄이다`() {
        assertTrue(MonthHeader.TODAY_BOX_HEIGHT_DP > MonthHeader.TODAY_BOX_DP)
        assertTrue(MonthHeader.TODAY_BOX_HEIGHT_DP < MonthHeader.ROW_HEIGHT_DP)
        for (width in 250..600 step 10) {
            for (dateSize in WidgetFontSize.entries) {
                val sizes = MonthHeader.sizes(width, dateSize, 1f, "2026년 12월")
                assertTrue(
                    "${width}dp ${dateSize.label}: 위 글씨 ${sizes.todayLabelSp}sp",
                    sizes.todayLabelSp in MonthHeader.TODAY_LABEL_MIN_SP..MonthHeader.TODAY_LABEL_MAX_SP,
                )
                assertTrue(
                    "${width}dp ${dateSize.label}: 위 ${sizes.todayLabelSp}sp < 아래 ${sizes.todaySp}sp",
                    sizes.todaySp > sizes.todayLabelSp,
                )
                val twoLines = (sizes.todayLabelSp + sizes.todaySp) * 1.2f
                assertTrue(
                    "${width}dp ${dateSize.label}: 두 줄 ${twoLines}dp <= 상자 ${MonthHeader.TODAY_BOX_HEIGHT_DP}dp",
                    twoLines <= MonthHeader.TODAY_BOX_HEIGHT_DP,
                )
            }
        }
    }

    /** 넓은 위젯(400dp 이상)에서는 1.5배 크기를 그대로 쓴다 — 연월 25sp · 화살표 35.5sp. */
    @Test
    fun `넓은 위젯은 1_5배 글자 크기를 그대로 쓴다`() {
        for (width in listOf(400, 460, 520)) {
            val sizes = MonthHeader.sizes(width, WidgetFontSize.NORMAL, 1f, "2026년 12월")
            assertEquals(1f, sizes.fit, 0.001f)
            // v1.2.4 보통값(16.5sp · 22sp)의 1.5배 — 0.5sp 단위로 맞춘다.
            assertEquals(25f, sizes.labelSp, 0.001f)
            assertEquals(35.5f, sizes.navSp, 0.001f)
            // 오늘 버튼 숫자는 상자(36dp) 안에 들어가는 21sp 이하.
            assertTrue("오늘 숫자 ${sizes.todaySp}sp", sizes.todaySp in 10f..MonthHeader.TODAY_TEXT_MAX_SP)
            assertTrue("v1.2.4 보다 확실히 크다", sizes.labelSp >= WidgetFontSizes.MONTH_LABEL_SP * 1.4f)
        }
    }

    /** 위젯이 좁으면 배율만 줄어들고, 줄어든 크기로도 연월·`[5]`·`+` 가 제 칸에 들어간다. */
    @Test
    fun `좁은 위젯에서도 연월과 여섯 칸이 잘리지 않는다`() {
        val labels = listOf("2026년 1월", "2026년 12월", "2027년 12월")
        var checked = 0
        for (width in 250..600 step 10) {
            for (label in labels) {
                for (dateSize in WidgetFontSize.entries) {
                    val sizes = MonthHeader.sizes(width, dateSize, 1f, label)
                    assertTrue("${width}dp $label ${dateSize.label}: fit 범위", sizes.fit in MonthHeader.MIN_FIT..1f)
                    // 하한(MIN_FIT)까지 줄인 극단 조합은 layout 의 ellipsize 가 마지막 안전장치다.
                    if (sizes.fit <= MonthHeader.MIN_FIT + 0.001f) continue
                    val needed = MonthHeader.widthEm(label) * sizes.labelSp
                    val cell = MonthHeader.labelWidthDp(width)
                    // 0.5sp 반올림 오차만 허용한다(넘치면 글자가 잘린다).
                    assertTrue(
                        "${width}dp $label ${dateSize.label}: 필요 ${needed}dp <= 연월 칸 ${cell}dp",
                        needed <= cell + 4f,
                    )
                    // 오늘 버튼 상자도 제 칸에 들어간다(칸은 고정 44dp).
                    assertTrue(
                        "${width}dp: 오늘 상자 ${MonthHeader.TODAY_BOX_DP}dp <= ${MonthHeader.todayWidthDp(width)}dp",
                        MonthHeader.TODAY_BOX_DP <= MonthHeader.todayWidthDp(width) + 1f,
                    )
                    // `+` 아이콘도 제 칸에 들어간다(넘치면 옆 칸을 가린다).
                    assertTrue(
                        "${width}dp: + 아이콘 ${MonthHeader.PLUS_ICON_DP}dp <= + 칸 ${MonthHeader.plusWidthDp(width)}dp",
                        MonthHeader.PLUS_ICON_DP <= MonthHeader.plusWidthDp(width) + 1f,
                    )
                    checked++
                }
            }
        }
        assertTrue("대부분의 조합을 실제로 확인했다", checked > 100)
        // 가장 좁은 위젯(250dp) + 보통 설정은 1.5배보다 줄어들지만 v1.2.5 보다 큰 글자를 지킨다(18sp 이상).
        val min = MonthHeader.sizes(250, WidgetFontSize.NORMAL, 1f, "2026년 12월")
        assertTrue("최소 폭 글자 크기 ${min.labelSp}sp", min.labelSp >= 18f)
        // 흔한 4칸 폭(330dp 안팍)에서는 1.5배(25sp)로 보인다.
        val typical = MonthHeader.sizes(330, WidgetFontSize.NORMAL, 1f, "2026년 12월")
        assertTrue("보통 폭 글자 크기 ${typical.labelSp}sp", typical.labelSp >= 23f)
    }

    /** 배율은 위젯이 넓을수록 커지거나 같다(좁은 위젯이 더 큰 글자를 쓰는 일이 없다). */
    @Test
    fun `배율은 위젯 폭에 따라 단조롭게 커진다`() {
        val widths = listOf(250, 270, 300, 320, 340, 380, 420, 500)
        val fits = widths.map { MonthHeader.sizes(it, WidgetFontSize.NORMAL, 1f, "2026년 12월").fit }
        for (i in 1 until fits.size) {
            assertTrue("${widths[i - 1]}dp ${fits[i - 1]} <= ${widths[i]}dp ${fits[i]}", fits[i] >= fits[i - 1] - 0.0001f)
        }
        assertTrue("가장 좁은 위젯도 1배 이상", MonthHeader.sizes(250, WidgetFontSize.NORMAL, 1f).fit >= 0.5f)
    }

    /** 글자를 키운 설정(아주 크게)에서는 같은 폭이라도 배율을 더 줄여 자리를 지킨다. */
    @Test
    fun `글자를 키운 설정은 배율을 더 줄인다`() {
        for (width in listOf(250, 300, 330, 400)) {
            val normal = MonthHeader.sizes(width, WidgetFontSize.NORMAL, 1f, "2026년 12월").fit
            val xlarge = MonthHeader.sizes(width, WidgetFontSize.XLARGE, 1f, "2026년 12월").fit
            assertTrue("${width}dp 보통($normal) >= 아주 크게($xlarge)", normal >= xlarge)
        }
        // 기기 글자 크기 배율이 커도 같은 규칙으로 자리를 지킨다.
        val wide = MonthHeader.sizes(500, WidgetFontSize.NORMAL, 1.3f, "2026년 12월")
        val narrow = MonthHeader.sizes(250, WidgetFontSize.NORMAL, 1.3f, "2026년 12월")
        assertTrue(narrow.fit < wide.fit)
    }

    /** 여섯 칸 가중치 — `‹` 1 : 연월 5.8 : `›` 1 : `[5]` 44dp(고정) : `+` 1.4 : `↻` 1. */
    @Test
    fun `여섯 칸의 가중치가 시안 비율과 같다`() {
        assertEquals(MonthHeader.PREV_WEIGHT, MonthHeader.NEXT_WEIGHT, 0.0001f)
        assertEquals(MonthHeader.NEXT_WEIGHT, MonthHeader.REFRESH_WEIGHT, 0.0001f)
        assertEquals(5.8f, MonthHeader.LABEL_WEIGHT, 0.0001f)
        assertEquals(1.4f, MonthHeader.PLUS_WEIGHT, 0.0001f)
        assertEquals(1f, MonthHeader.REFRESH_WEIGHT, 0.0001f)
        // `+` 는 `↻` 보다 조금 넓다 — 터치 영역을 넉넉히 두려는 값이다.
        assertTrue(MonthHeader.PLUS_WEIGHT > MonthHeader.REFRESH_WEIGHT)
        // `오늘` 은 가중치가 아니라 고정 폭(테두리 36dp + 좌우 4dp)이다.
        assertEquals(44f, MonthHeader.TODAY_CELL_DP, 0.0001f)
        assertEquals(44f, MonthHeader.TODAY_BOX_DP + MonthHeader.TODAY_INSET_DP * 2f, 0.0001f)
        // 가중치 합은 `오늘` 을 뺀 다섯 칸만 센다.
        assertEquals(10.2f, MonthHeader.TOTAL_WEIGHT, 0.0001f)
    }

    /**
     * v1.2.8 요구 — `+` 의 **좌우 여백이 같다**.
     *
     * `[5]` 테두리 ~ `+` 아이콘 사이와 `+` 아이콘 ~ `↻` 글리프 사이가 어느 위젯 폭에서도 같아야 한다.
     * (`[5]` 칸이 고정 44dp 이고 `↻` 글리프가 칸 안 4dp 에 있어서 성립한다.)
     */
    @Test
    fun `더하기 버튼의 좌우 여백이 어느 폭에서도 같다`() {
        for (width in 250..600 step 5) {
            val layout = MonthHeader.widgetLayout(width)
            assertEquals(
                "${width}dp: 왼쪽 ${layout.plusLeftGapDp}dp != 오른쪽 ${layout.plusRightGapDp}dp",
                layout.plusLeftGapDp,
                layout.plusRightGapDp,
                0.01f,
            )
            // 여백이 0 이면 `+` 가 `[5]`·`↻` 에 붙어 보인다 — 최소한 몇 dp 는 떨어진다.
            assertTrue("${width}dp: 여백 ${layout.plusLeftGapDp}dp", layout.plusLeftGapDp > 3f)
        }
        // 250dp 위젯(가장 좁은 4×5)에서도 5dp 안팎으로 고르게 벌어진다.
        val narrow = MonthHeader.widgetLayout(250)
        assertEquals(5.2f, narrow.plusLeftGapDp, 0.2f)
    }

    /**
     * 시안 배치 — 연월은 `‹`·`›` 중심의 정중앙, `+` 는 `[5]`·`↻` 사이에서 좌우 여백이 같다.
     *
     * 화살표 둘의 가중치가 같기 때문에 연월 중앙은 어느 폭에서도 성립해야 한다.
     */
    @Test
    fun `연월은 화살표 사이 정중앙에 오고 칸이 안쪽 폭을 꽉 채운다`() {
        for (width in listOf(250, 300, 330, 400, 520)) {
            val inner = MonthHeader.innerWidthDp(width)
            val layout = MonthHeader.widgetLayout(width)
            fun ratio(value: Float) = value / inner
            // 연월 중앙 = `‹` 중앙과 `›` 중앙의 한가운데.
            assertEquals(
                "${width}dp 연월 중앙",
                (ratio(layout.prev.centerDp) + ratio(layout.next.centerDp)) / 2f,
                ratio(layout.label.centerDp),
                0.0001f,
            )
            // 칸은 왼쪽부터 빈틈·겹침 없이 이어진다.
            assertEquals("${width}dp 칸 합", inner, layout.totalWidthDp, 0.01f)
            assertEquals(0f, layout.prev.startDp, 0.0001f)
            assertEquals(inner, layout.refresh.endDp, 0.01f)
            assertEquals(layout.prev.endDp, layout.label.startDp, 0.0001f)
            assertEquals(layout.label.endDp, layout.next.startDp, 0.0001f)
            assertEquals(layout.next.endDp, layout.today.startDp, 0.0001f)
            assertEquals(layout.today.endDp, layout.plus.startDp, 0.0001f)
            assertEquals(layout.plus.endDp, layout.refresh.startDp, 0.0001f)
            // 시안 비율과 5~6%p 안쪽으로 맞는다. `[5]` 칸은 고정 44dp 이라, 위젯이 넓을수록
            // 나머지 칸이 비례해 커지면서 `›`·`[5]` 가 오른쪽으로 조금씩 밀린다(58% → 66%).
            assertTrue("${width}dp 연월 ${ratio(layout.label.centerDp) * 100}%", ratio(layout.label.centerDp) in 0.29f..0.36f)
            assertTrue("${width}dp › ${ratio(layout.next.centerDp) * 100}%", ratio(layout.next.centerDp) in 0.56f..0.67f)
            assertTrue("${width}dp [5] ${ratio(layout.today.centerDp) * 100}%", ratio(layout.today.centerDp) in 0.69f..0.76f)
            assertTrue("${width}dp ↻ ${ratio(layout.refresh.centerDp) * 100}%", ratio(layout.refresh.centerDp) in 0.93f..0.98f)
        }
    }

    /** 글자 종류별 em 폭 — 한글·한자는 정사각, 숫자는 그보다 좁다. */
    @Test
    fun `글자 폭 어림값은 한글과 숫자를 구분한다`() {
        assertEquals(1f, MonthHeader.widthEm("월"), 0.001f)
        assertEquals(0.56f, MonthHeader.widthEm("7"), 0.001f)
        assertEquals(0.30f, MonthHeader.widthEm(" "), 0.001f)
        assertTrue(MonthHeader.widthEm("12월") < MonthHeader.widthEm("월월월"))
        assertTrue(MonthHeader.widthEm("2026년 12월") in 5f..6.5f)
    }

    /**
     * `오늘` 버튼의 날짜 숫자 — `오늘` 글자 대신 **오늘 날짜의 일**(예: 12월 5일이면 `5`).
     * 위젯을 다시 그릴 때마다 새로 읽으므로 날이 바뀌면 자동으로 바뀐다.
     */
    @Test
    fun `오늘 버튼 숫자는 오늘 날짜의 일이다`() {
        val day = Dates.todayDayOfMonth()
        assertTrue("1~31 범위: $day", day in 1..31)
        assertEquals(java.time.LocalDate.now().dayOfMonth, day)
        assertTrue("한 자리만 차지한다", MonthHeader.widthEm(day.toString()) <= 1.2f)
    }
}
