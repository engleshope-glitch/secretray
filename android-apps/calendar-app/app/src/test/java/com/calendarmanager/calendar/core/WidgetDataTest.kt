package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetDataTest {

    private val today = "2026-12-02"

    @Test
    fun `오늘 위젯은 오늘과 다가오는 일정만 담는다`() {
        val list = listOf(
            TestDocs.event(id = "past", date = "2026-11-28", title = "지난 일정"),
            TestDocs.event(id = "today2", date = "2026-12-02", time = "15:00", title = "오후 회의"),
            TestDocs.event(id = "today1", date = "2026-12-02", time = "09:00", title = "아침 회의"),
            TestDocs.event(id = "multi", date = "2026-12-01", endDate = "2026-12-03", title = "출장"),
            TestDocs.event(id = "soon", date = "2026-12-05", title = "주말 약속", kind = EventKind.PERSONAL),
        )
        val snapshot = WidgetData.today(list, today, maxRows = 5)
        assertEquals(4, snapshot.rows.size)
        assertEquals(3, snapshot.todayCount)
        assertEquals(4, snapshot.total)
        assertEquals(0, snapshot.overflow)
        assertFalse(snapshot.isEmpty)
        assertEquals("오늘 3 · 앞으로 1", snapshot.summary)
        // 오늘(종일 → 시간 순), 그다음 다가오는 일정
        assertEquals(listOf("multi", "today1", "today2", "soon"), snapshot.rows.map { it.id })
        assertEquals("오늘", snapshot.rows.first().whenLabel)
        assertEquals("오전 9:00", snapshot.rows[1].timeLabel)
        assertEquals("12.05 (토)", snapshot.rows.last().whenLabel)
    }

    @Test
    fun `줄 수를 넘으면 더 보기로 센다`() {
        val list = (1..7).map { TestDocs.event(id = "ev_$it", date = "2026-12-0$it", title = "일정$it") }
        val snapshot = WidgetData.today(list, today, maxRows = 5)
        assertEquals(5, snapshot.rows.size)
        assertEquals(6, snapshot.total)
        assertEquals(1, snapshot.overflow)
    }

    @Test
    fun `일정이 없으면 빈 상태다`() {
        val snapshot = WidgetData.today(emptyList(), today)
        assertTrue(snapshot.isEmpty)
        assertEquals(0, snapshot.total)
        assertEquals("", snapshot.summary)
    }

    @Test
    fun `오늘 위젯도 분류 필터를 따른다`() {
        val list = listOf(
            TestDocs.event(id = "w", date = "2026-12-02", kind = EventKind.WORK),
            TestDocs.event(id = "p", date = "2026-12-02", kind = EventKind.PERSONAL),
            TestDocs.event(id = "a", date = "2026-12-02", kind = EventKind.ANNIVERSARY),
        )
        val personal = WidgetData.today(list, today, filter = EventFilter.PERSONAL)
        assertEquals(listOf("p"), personal.rows.map { it.id })
        assertEquals(1, personal.todayCount)
    }

    @Test
    fun `미니 달력은 6주 42칸에 오늘과 일정 있는 날을 표시한다`() {
        val list = listOf(
            TestDocs.event(id = "a", date = "2026-12-02", title = "오늘 일정"),
            TestDocs.event(id = "b", date = "2026-12-04", endDate = "2026-12-06", title = "주말 행사"),
            TestDocs.event(id = "c", date = "2027-01-05", title = "다음 달"),
        )
        val snapshot = WidgetData.month(list, "2026-12", today)
        assertEquals(6, snapshot.weeks.size)
        assertTrue(snapshot.weeks.all { it.size == 7 })
        val cells = snapshot.weeks.flatten()
        assertEquals(42, cells.size)
        val todayCell = cells.first { it.key == today }
        assertTrue(todayCell.isToday)
        assertTrue(todayCell.hasEvents)
        assertTrue(cells.first { it.key == "2026-12-04" }.hasEvents)
        assertTrue(cells.first { it.key == "2026-12-05" }.hasEvents)
        assertTrue(cells.first { it.key == "2026-12-06" }.hasEvents)
        assertFalse(cells.first { it.key == "2026-12-07" }.hasEvents)
        assertFalse(cells.first { it.key == "2026-12-03" }.hasEvents)
        // 이 달(12월)에 걸친 날 수만 센다
        assertEquals(4, snapshot.eventDays)
        assertEquals("2026년 12월", snapshot.label)
    }

    @Test
    fun `달력 위젯은 일요일과 토요일을 구분한다`() {
        val snapshot = WidgetData.month(emptyList(), "2026-12", today)
        val cells = snapshot.weeks.flatten()
        val sunday = cells.first { it.key == "2026-12-06" }
        val saturday = cells.first { it.key == "2026-12-05" }
        assertTrue(sunday.sun)
        assertTrue(saturday.sat)
        assertFalse(cells.first { it.key == "2026-12-02" }.isToday.not())
    }

    @Test
    fun `칸에 그날 일정 제목 칩이 시각 순서로 들어간다`() {
        // v1.2.0 — 칸 칩은 **시각이 정해진 하루 일정**만 쓰고, 시각 없는 하루 일정은 막대가 된다.
        val list = listOf(
            TestDocs.event(id = "late", date = "2026-12-02", time = "15:00", title = "오후 회의"),
            TestDocs.event(id = "early", date = "2026-12-02", time = "09:00", title = "아침 회의", kind = EventKind.PERSONAL),
        )
        val snapshot = WidgetData.month(list, "2026-12", today, chipLines = 3)
        val cell = snapshot.weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(2, cell.count)
        assertEquals(listOf("early", "late"), cell.chips.map { it.id })
        assertEquals(listOf("아침 회의", "오후 회의"), cell.chips.map { it.title })
        assertEquals(
            listOf(EventKind.PERSONAL, EventKind.WORK),
            cell.chips.map { it.kind },
        )
        assertEquals(0, cell.overflow)
        assertTrue(cell.isToday)
        assertEquals("2026-12-02", cell.key)
    }

    @Test
    fun `시각 없는 하루 일정은 여러 날 일정처럼 막대가 된다`() {
        // v1.2.0 규칙 2 — 1일 종일 일정도 전체를 감싸는 막대(Pill)로 그린다(앱 달력·월간 위젯 공통).
        val list = listOf(TestDocs.event(id = "allday", date = "2026-12-02", title = "종일 행사", kind = EventKind.ANNIVERSARY))
        val snapshot = WidgetData.month(list, "2026-12", today, chipLines = 3)
        val week = snapshot.weeks.indexOfFirst { row -> row.any { it.key == "2026-12-02" } }
        val span = snapshot.spansOfWeek(week).single()
        assertEquals("종일 행사", span.title)
        assertEquals(span.startCol, span.endCol) // 하루짜리 막대
        assertEquals(1, snapshot.lanesOfWeek(week))
        val cell = snapshot.weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(1, cell.count)
        assertTrue(cell.chips.isEmpty())
        assertEquals(0, cell.overflow)
    }

    @Test
    fun `여러 날 일정은 한 주 안에서 이어진 막대 하나가 된다`() {
        // 12/1(화)~12/2(수) — 같은 주(11/29~12/5) 안의 이틀
        val list = listOf(TestDocs.event(id = "edu", date = "2026-12-01", endDate = "2026-12-02", title = "관리감독자 교육"))
        val snapshot = WidgetData.month(list, "2026-12", today)
        val cells = snapshot.weeks.flatten()
        for (key in listOf("2026-12-01", "2026-12-02")) {
            val cell = cells.first { it.key == key }
            // 칸에는 개별 칩이 들어가지 않고, 그날 걸친 일정 수만 센다.
            assertEquals(1, cell.count)
            assertTrue(cell.chips.isEmpty())
            assertEquals(0, cell.overflow)
        }
        val week = snapshot.weeks.indexOfFirst { row -> row.any { it.key == "2026-12-01" } }
        val span = snapshot.spansOfWeek(week).single()
        assertEquals("관리감독자 교육", span.title)
        assertEquals(2, span.startCol) // 화요일
        assertEquals(3, span.endCol) // 수요일
        assertEquals(2, span.span)
        assertEquals(0, span.lane)
        assertEquals(1, snapshot.lanesOfWeek(week))
        assertFalse(span.continuesBefore)
        assertFalse(span.continuesAfter)
        // 주가 다른 12/3(목)에는 칩도 막대도 없다
        assertTrue(cells.first { it.key == "2026-12-03" }.chips.isEmpty())
        // 다른 주는 막대에 줄을 내주지 않는다
        assertTrue(snapshot.weekSpans.withIndex().all { (i, w) -> i == week || w.lanes == 0 })
    }

    @Test
    fun `주 경계를 넘는 여러 날 일정은 주마다 나뉘어 이어진다`() {
        // 12/4(금)~12/6(일) — 토요일과 일요일 사이(주 경계)를 넘는다
        val list = listOf(TestDocs.event(id = "trip", date = "2026-12-04", endDate = "2026-12-06", title = "출장"))
        val snapshot = WidgetData.month(list, "2026-12", today)
        val first = snapshot.weeks.indexOfFirst { row -> row.any { it.key == "2026-12-04" } }
        val second = first + 1

        val left = snapshot.spansOfWeek(first).single()
        assertEquals(5, left.startCol) // 금요일
        assertEquals(6, left.endCol) // 토요일
        assertFalse(left.continuesBefore)
        assertTrue(left.continuesAfter)

        val right = snapshot.spansOfWeek(second).single()
        assertEquals(0, right.startCol) // 일요일
        assertEquals(0, right.endCol)
        assertTrue(right.continuesBefore)
        assertFalse(right.continuesAfter)

        // 두 주 모두 한 줄씩 막대에 내준다
        assertEquals(1, snapshot.lanesOfWeek(first))
        assertEquals(1, snapshot.lanesOfWeek(second))
        assertEquals(3, listOf("2026-12-04", "2026-12-05", "2026-12-06")
            .sumOf { key -> snapshot.weeks.flatten().first { it.key == key }.count })
    }

    @Test
    fun `낮은 위젯에서는 예전처럼 여러 날 일정을 날마다 칩으로 펼친다`() {
        val list = listOf(TestDocs.event(id = "trip", date = "2026-12-04", endDate = "2026-12-06", title = "출장"))
        // 칩 한 줄뿐인 위젯은 막대 줄을 낼 수 없다([MonthMetrics.spanLanesFor] = 0)
        val snapshot = WidgetData.month(list, "2026-12", today, chipLines = 1)
        val cells = snapshot.weeks.flatten()
        assertTrue(snapshot.weekSpans.all { it.spans.isEmpty() && it.lanes == 0 })
        assertEquals(listOf("출장"), cells.first { it.key == "2026-12-04" }.chips.map { it.title })
        assertTrue(cells.first { it.key == "2026-12-05" }.chips.first().continued)
        assertTrue(cells.first { it.key == "2026-12-06" }.chips.first().continued)
    }

    @Test
    fun `칸에 다 못 넣은 일정은 +N 으로 센다`() {
        val list = (1..5).map {
            TestDocs.event(id = "ev_$it", date = "2026-12-02", time = "0$it:00", title = "일정$it")
        }
        // 칩 3줄 → 2개 칩 + `+3`
        val three = WidgetData.month(list, "2026-12", today, chipLines = 3)
            .weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(5, three.count)
        assertEquals(listOf("일정1", "일정2"), three.chips.map { it.title })
        assertEquals(3, three.overflow)
        assertEquals(3, three.chipLines)

        // 낮은 위젯(칩 2줄) → 1개 칩 + `+4`
        val two = WidgetData.month(list, "2026-12", today, chipLines = 2)
            .weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(listOf("일정1"), two.chips.map { it.title })
        assertEquals(4, two.overflow)
        assertEquals(2, two.chipLines)

        // 딱 맞으면 넘침이 없다
        val exact = WidgetData.month(list.take(2), "2026-12", today, chipLines = 2)
            .weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(2, exact.chips.size)
        assertEquals(0, exact.overflow)
    }

    @Test
    fun `일정이 적고 칸이 넉넉하면 칩이 두 줄로 감긴다`() {
        val one = listOf(TestDocs.event(id = "long", date = "2026-12-02", time = "09:00", title = "관리감독자 교육"))
        // 칩 2줄 이상 쓸 수 있는 칸 → 제목을 두 줄로 보여 주고 `+N` 이 없다
        val wide = WidgetData.month(one, "2026-12", today, chipLines = 4)
            .weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(1, wide.chips.size)
        assertEquals(MonthMetrics.MAX_LINES_PER_CHIP, wide.chips.first().maxLines)
        assertEquals(0, wide.overflow)
        assertEquals(2, wide.chipLines)

        // 줄이 하나뿐인 칸은 예전처럼 한 줄
        val narrow = WidgetData.month(one, "2026-12", today, chipLines = 1)
            .weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(1, narrow.chips.size)
        assertEquals(1, narrow.chips.first().maxLines)

        // 일정 두 개 + 칩 4줄 → 둘 다 두 줄
        val two = one + TestDocs.event(id = "b", date = "2026-12-02", time = "14:00", title = "카드결제금액")
        val bothWide = WidgetData.month(two, "2026-12", today, chipLines = 4)
            .weeks.flatten().first { it.key == "2026-12-02" }
        assertEquals(2, bothWide.chips.size)
        assertTrue(bothWide.chips.all { it.maxLines == 2 })
        assertEquals(0, bothWide.overflow)

        // 일정이 많아지면 자동으로 한 줄 + `+N`
        val many = (1..4).map { TestDocs.event(id = "m$it", date = "2026-12-02", time = "0$it:00", title = "일정$it") }
        val dense = WidgetData.month(many, "2026-12", today, chipLines = 5)
            .weeks.flatten().first { it.key == "2026-12-02" }
        assertTrue(dense.chips.all { it.maxLines == 1 })
        assertEquals(2, dense.chips.size)
        assertEquals(2, dense.overflow)
    }

    @Test
    fun `칸의 칩도 분류 필터를 따르고 빈 날은 칩이 없다`() {
        val list = listOf(
            TestDocs.event(id = "w", date = "2026-12-02", time = "09:00", title = "업무 일정", kind = EventKind.WORK),
            TestDocs.event(id = "p", date = "2026-12-02", time = "11:00", title = "개인 일정", kind = EventKind.PERSONAL),
        )
        val personal = WidgetData.month(list, "2026-12", today, filter = EventFilter.PERSONAL)
        val cell = personal.weeks.flatten().first { it.key == today }
        assertEquals(1, cell.count)
        assertEquals(listOf("p"), cell.chips.map { it.id })

        val empty = WidgetData.month(emptyList(), "2026-12", today)
        assertTrue(empty.weeks.flatten().all { it.chips.isEmpty() && it.overflow == 0 })
    }

    @Test
    fun `이 달을 넘어가는 일정은 보이는 칸까지만 막대로 잇는다`() {
        // 11월 29일 ~ 12월 2일(12월 달력 첫 칸은 11월 29일)
        val list = listOf(TestDocs.event(id = "span", date = "2026-11-29", endDate = "2026-12-02", title = "이어지는 일"))
        val snapshot = WidgetData.month(list, "2026-12", today)
        val cells = snapshot.weeks.flatten()
        assertEquals("2026-11-29", cells.first().key)
        val span = snapshot.spansOfWeek(0).single()
        assertEquals(0, span.startCol)
        assertEquals(3, span.endCol)
        // 첫 보이는 칸이 일정 첫날이라 이어짐 표시가 없다
        assertFalse(span.continuesBefore)
        assertFalse(span.continuesAfter)
        assertTrue(span.outside.not()) // 12/1·12/2 는 이 달이다 → 흐리지 않게
        assertEquals(1, cells.first { it.key == "2026-12-02" }.count)
        assertTrue(cells.first { it.key == "2026-12-02" }.chips.isEmpty())
        assertTrue(cells.first { it.key == "2026-12-03" }.chips.isEmpty())
        // 이 달에 걸친 날 수만 센다
        assertEquals(2, snapshot.eventDays)
    }

    @Test
    fun `위젯 높이에 따라 칸의 칩 줄 수를 고른다`() {
        // 4×5 기본(320dp)은 날짜 한 줄 + 칩 한 줄, 세로로 키울수록 줄이 늘어난다.
        // v1.1.6 에서 분류 탭 줄(26dp)이 월간 위젯 헤더에 붙어, 같은 높이에서 한 줄씩 줄었다.
        assertEquals(1, MonthMetrics.chipLinesForHeight(320))
        assertEquals(1, MonthMetrics.chipLinesForHeight(350))
        assertEquals(2, MonthMetrics.chipLinesForHeight(400))
        assertEquals(2, MonthMetrics.chipLinesForHeight(420))
        assertEquals(5, MonthMetrics.chipLinesForHeight(1200))
        assertEquals(MonthMetrics.MAX_CHIP_LINES, MonthMetrics.chipLinesForHeight(1200))
        // 높이 순서를 지킨다(높을수록 더 많이)
        val heights = listOf(150, 250, 290, 330, 380, 460, 900)
        val counts = heights.map { MonthMetrics.chipLinesForHeight(it) }
        assertEquals(counts.sorted(), counts)
        assertTrue(counts.all { it in 1..MonthMetrics.MAX_CHIP_LINES })
        // 예전 이름(한 줄짜리 칩 수)은 3개로 자른다
        assertEquals(1, MonthMetrics.chipsForHeight(320))
        assertEquals(MonthMetrics.MAX_CHIPS_PER_DAY, MonthMetrics.chipsForHeight(1200))
    }

    @Test
    fun `글자를 키우면 같은 높이에서 칩 줄 수가 줄어든다`() {
        val heights = listOf(300, 320, 360, 400, 440, 520, 900)
        for (h in heights) {
            val normal = MonthMetrics.chipLinesForHeight(h, WidgetFontSize.NORMAL, WidgetFontSize.NORMAL)
            val large = MonthMetrics.chipLinesForHeight(h, WidgetFontSize.LARGE, WidgetFontSize.LARGE)
            val xlarge = MonthMetrics.chipLinesForHeight(h, WidgetFontSize.XLARGE, WidgetFontSize.XLARGE)
            assertTrue("$h 보통($normal) >= 크게($large)", normal >= large)
            assertTrue("$h 크게($large) >= 아주 크게($xlarge)", large >= xlarge)
            assertTrue(normal in 1..MonthMetrics.MAX_CHIP_LINES)
            assertTrue(xlarge in 1..MonthMetrics.MAX_CHIP_LINES)
        }
        // 날짜만 키우면 제목 칩 줄은 줄어들고, 제목만 키워도 마찬가지다
        assertEquals(
            1,
            MonthMetrics.chipLinesForHeight(320, WidgetFontSize.XLARGE, WidgetFontSize.NORMAL),
        )
        assertEquals(
            2,
            MonthMetrics.chipLinesForHeight(420, WidgetFontSize.XLARGE, WidgetFontSize.NORMAL),
        )
        assertEquals(
            1,
            MonthMetrics.chipLinesForHeight(320, WidgetFontSize.NORMAL, WidgetFontSize.XLARGE),
        )
        // 기기 글자 크기가 큰 경우에도 줄 수가 넘치지 않는다
        assertEquals(
            1,
            MonthMetrics.chipLinesForHeight(320, WidgetFontSize.NORMAL, WidgetFontSize.NORMAL, fontScale = 1.3f),
        )
    }

    /** v1.2.6 — 분류 탭이 두 줄로 접히면 그만큼 칸 높이와 칩 줄이 줄어든다(레이아웃이 깨지지 않게). */
    @Test
    fun `탭이 여러 줄이면 칸 높이와 칩 줄이 그만큼 줄어든다`() {
        // 탭 한 줄 = 26dp(v1.2.7 에서 v1.2.4·v1.2.5 크기로 원복). 줄마다 자리를 비운다.
        assertEquals(26, MonthMetrics.TAB_DP)
        val one = MonthMetrics.cellHeightDp(320, tabRows = 1)
        val two = MonthMetrics.cellHeightDp(320, tabRows = 2)
        val three = MonthMetrics.cellHeightDp(320, tabRows = 3)
        assertTrue("$one > $two", one > two)
        assertTrue("$two > $three", two > three)
        // 칸 높이는 6등분 값이라 탭 한 줄(26dp)만큼이 아니라 그 1/6 만큼 줄어든다.
        assertEquals(MonthMetrics.TAB_DP / 6, one - two)
        // 4×5(320dp)에서는 어느 줄 수에서도 최소 1줄은 남는다.
        for (rows in 1..3) assertTrue(MonthMetrics.chipLinesForHeight(320, tabRows = rows) >= 1)
        // 세로로 넉넉한 위젯에서도 탭 줄이 늘면 칩 줄이 줄어든다.
        assertEquals(2, MonthMetrics.chipLinesForHeight(400, tabRows = 1))
        assertEquals(1, MonthMetrics.chipLinesForHeight(400, tabRows = 2))
        // 0 이하로 들어와도 한 줄로 본다(계산이 무너지지 않는다).
        assertEquals(one, MonthMetrics.cellHeightDp(320, tabRows = 0))
    }

    /** v1.2.7 — 분류 탭 줄 위·아래 여백이 같아 보이도록: 헤더가 남기는 위 여백 = 아래 여백(TAB_GAP_DP). */
    @Test
    fun `분류 탭 줄 위아래 여백이 같다`() {
        // 위: 헤더 줄 66dp 가운데에 `오늘` 상자(v1.2.11 부터 높이 40dp)가 놓여 (66-40)/2 = 13dp 가 남는다.
        val above = (MonthMetrics.HEADER_DP - MonthHeader.TODAY_BOX_HEIGHT_DP.toInt()) / 2
        val below = MonthMetrics.TAB_GAP_DP
        assertTrue("위 $above · 아래 $below", kotlin.math.abs(above - below) <= 1)
        // 아래 여백도 칸 높이 계산에서 빠진다(위젯이 그만큼 더 높아진 것을 반영).
        val withGap = MonthMetrics.cellHeightDp(360, tabRows = 1)
        assertEquals((360 - (MonthMetrics.HEADER_DP + MonthMetrics.TAB_DP +
            MonthMetrics.TAB_GAP_DP + MonthMetrics.WEEKDAY_DP + MonthMetrics.ROOT_PADDING_DP)) / 6, withGap)
    }

    @Test
    fun `한 줄만 들어가는 칸은 제목 하나에 남은 개수를 붙인다`() {
        val list = (1..3).map { i -> TestDocs.event(id = "e$i", date = today, time = "0$i:00", title = "일정$i") }
        val cell = WidgetData.month(list, "2026-12", today, chipLines = 1)
            .weeks.flatten().first { it.key == today }
        assertEquals(1, cell.chips.size)
        assertEquals("일정1 +2", cell.chips.first().title)
        assertEquals(0, cell.overflow)

        val only = WidgetData.month(list.take(1), "2026-12", today, chipLines = 1)
            .weeks.flatten().first { it.key == today }
        assertEquals("일정1", only.chips.first().title)
        assertEquals(0, only.overflow)
    }

    // ------------------------------ v1.1.7 달력 표시 설정 ------------------------------

    private val kindList = listOf(
        TestDocs.event(id = "w", date = "2026-12-02", time = "09:00", kind = EventKind.WORK),
        TestDocs.event(id = "p", date = "2026-12-02", time = "15:00", kind = EventKind.PERSONAL),
        TestDocs.event(id = "a", date = "2026-12-02", kind = EventKind.ANNIVERSARY),
    )

    @Test
    fun `오늘 위젯도 기념일 표시 설정을 따른다`() {
        val all = WidgetData.today(kindList, today, anniversary = AnniversaryDisplay.ALL_AND_ANNIVERSARY)
        assertEquals(listOf("w", "p", "a"), all.rows.map { it.id })

        val onlyAnniversaryTab = WidgetData.today(kindList, today, anniversary = AnniversaryDisplay.ANNIVERSARY_ONLY)
        assertEquals(listOf("w", "p"), onlyAnniversaryTab.rows.map { it.id })
        assertEquals(2, onlyAnniversaryTab.todayCount)

        val workWithAnniversary = WidgetData.today(
            kindList,
            today,
            filter = EventFilter.WORK,
            anniversary = AnniversaryDisplay.ALL_TABS,
        )
        assertEquals(listOf("w", "a"), workWithAnniversary.rows.map { it.id })
        assertEquals(2, workWithAnniversary.todayCount)

        val workOnly = WidgetData.today(kindList, today, filter = EventFilter.WORK)
        assertEquals(listOf("w"), workOnly.rows.map { it.id })

        val anniversaryTab = WidgetData.today(kindList, today, filter = EventFilter.ANNIVERSARY)
        assertEquals(listOf("a"), anniversaryTab.rows.map { it.id })
    }

    @Test
    fun `월간 위젯도 기념일 표시 설정을 따른다`() {
        fun count(mode: AnniversaryDisplay, filter: EventFilter = EventFilter.ALL): Int =
            WidgetData.month(kindList, "2026-12", today, filter = filter, anniversary = mode)
                .weeks.flatten().first { it.key == today }.count

        assertEquals(3, count(AnniversaryDisplay.ALL_AND_ANNIVERSARY))
        assertEquals(2, count(AnniversaryDisplay.ANNIVERSARY_ONLY))
        assertEquals(1, count(AnniversaryDisplay.ALL_AND_ANNIVERSARY, EventFilter.WORK))
        assertEquals(2, count(AnniversaryDisplay.ALL_TABS, EventFilter.WORK))

        val annivTab = WidgetData.month(kindList, "2026-12", today, filter = EventFilter.ANNIVERSARY)
            .weeks.flatten().first { it.key == today }
        assertEquals(1, annivTab.count)
        // 시각 없는 하루 일정(기념일)은 v1.2.0 부터 막대로 그려지므로 칸에는 칩이 없다.
        assertTrue(annivTab.chips.isEmpty())
    }

    @Test
    fun `월간 위젯은 공휴일·24절기·주차를 설정대로 담는다`() {
        val plain = WidgetData.month(emptyList(), "2026-12", today)
        assertEquals("", plain.weeks.flatten().first { it.key == "2026-12-25" }.holiday)
        assertEquals("", plain.weeks.flatten().first { it.key == "2026-12-07" }.term)
        assertEquals(0, plain.weeks.first().first().weekOfMonth)
        assertEquals("", plain.weeks.flatten().first { it.key == "2026-12-25" }.note)

        val shown = WidgetData.month(
            emptyList(),
            "2026-12",
            today,
            showHolidays = true,
            showSolarTerms = true,
            showWeekNumbers = true,
        )
        val cells = shown.weeks.flatten()
        val christmas = cells.first { it.key == "2026-12-25" }
        assertEquals("기독탄신일", christmas.holiday)
        assertEquals("성탄", christmas.note)
        assertEquals("대설", cells.first { it.key == "2026-12-07" }.term)

        assertEquals(listOf(1, 2, 3, 4, 5, 0), shown.weeks.map { it.first().weekOfMonth })
        assertEquals("1주차", WeekNumbers.label(shown.weeks.first().first().weekOfMonth))
        assertEquals(0, shown.weeks.flatten().first { it.key == "2026-12-25" }.weekOfMonth)

        val holidaysOff = WidgetData.month(
            emptyList(),
            "2026-12",
            today,
            showHolidays = false,
            showSolarTerms = true,
        )
        assertEquals("", holidaysOff.weeks.flatten().first { it.key == "2026-12-25" }.holiday)
        assertEquals("대설", holidaysOff.weeks.flatten().first { it.key == "2026-12-07" }.term)

        val termsOff = WidgetData.month(
            emptyList(),
            "2026-12",
            today,
            showHolidays = true,
            showSolarTerms = false,
        )
        assertEquals("", termsOff.weeks.flatten().first { it.key == "2026-12-07" }.term)
        assertEquals("기독탄신일", termsOff.weeks.flatten().first { it.key == "2026-12-25" }.holiday)
    }
}
