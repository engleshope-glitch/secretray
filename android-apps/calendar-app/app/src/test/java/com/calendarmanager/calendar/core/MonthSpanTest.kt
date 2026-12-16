package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 월간 위젯의 일정 **막대(Pill)** — v1.1.9 에서 시작해 v1.2.0 에서 표시 규칙을 통일했다.
 *
 * 실기기에서 2일짜리 일정(`12/1~12/2 관리감독자 교육`)이 앱 달력에서는 한 줄로 이어지는데
 * 위젯에서는 날짜 칸마다 끊겨 두 번 보이던 문제를 고친 뒤의 동작을 고정하고,
 * v1.2.0 의 세 가지 규칙([BarStyle])을 함께 고정한다.
 */
class MonthSpanTest {

    private val today = "2026-12-03"

    private fun snapshot(
        events: List<Event>,
        chipLines: Int = MonthMetrics.MAX_CHIP_LINES,
        filter: EventFilter = EventFilter.ALL,
        anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    ): WidgetData.MonthSnapshot =
        WidgetData.month(
            events,
            "2026-12",
            today,
            filter = filter,
            chipLines = chipLines,
            anniversary = anniversary,
        )

    private fun WidgetData.MonthSnapshot.weekOf(date: String): Int =
        weeks.indexOfFirst { row -> row.any { it.key == date } }

    private fun WidgetData.MonthSnapshot.cell(date: String): WidgetData.MonthCell =
        weeks.flatten().first { it.key == date }

    @Test
    fun `같은 날 겹치는 여러 날 일정은 서로 다른 레인에 놓인다`() {
        val a = TestDocs.event(id = "a", date = "2026-12-02", endDate = "2026-12-04", title = "A")
        val b = TestDocs.event(id = "b", date = "2026-12-03", endDate = "2026-12-05", title = "B")
        val snapshot = snapshot(listOf(a, b))
        val week = snapshot.weekOf("2026-12-03")
        val spans = snapshot.spansOfWeek(week)
        assertEquals(2, spans.size)
        // 레인 0·1 — 같은 레인에서 칸이 겹치지 않는다
        assertEquals(listOf(0, 1), spans.map { it.lane }.sorted())
        assertEquals(2, snapshot.lanesOfWeek(week))
        assertTrue(spans.all { it.startCol <= it.endCol && it.span >= 2 })
    }

    @Test
    fun `겹치지 않는 여러 날 일정은 한 레인을 나눠 쓴다`() {
        val first = TestDocs.event(id = "a", date = "2026-12-01", endDate = "2026-12-02", title = "월화 교육")
        val second = TestDocs.event(id = "b", date = "2026-12-04", endDate = "2026-12-05", title = "금토 행사")
        val snapshot = snapshot(listOf(first, second))
        val week = snapshot.weekOf("2026-12-01")
        val spans = snapshot.spansOfWeek(week)
        assertEquals(2, spans.size)
        assertEquals(listOf(0, 0), spans.map { it.lane })
        assertEquals(1, snapshot.lanesOfWeek(week))
        assertEquals(6, spans.map { it.endCol }.max())
    }

    @Test
    fun `레인이 모자란 여러 날 일정은 +N 으로 센다`() {
        // 칩 3줄 → 막대 2줄까지만 낼 수 있다
        assertEquals(2, MonthMetrics.spanLanesFor(3))
        val events = (1..4).map {
            TestDocs.event(id = "m$it", date = "2026-12-02", endDate = "2026-12-03", title = "여러날$it")
        }
        val snapshot = snapshot(events, chipLines = 3)
        val week = snapshot.weekOf("2026-12-02")
        assertEquals(2, snapshot.spansOfWeek(week).size)
        assertEquals(2, snapshot.lanesOfWeek(week))
        val cell = snapshot.cell("2026-12-02")
        assertEquals(4, cell.count)
        assertEquals(2, cell.overflow) // 막대에 못 들어간 2개를 `+N` 으로
        assertTrue(cell.chips.isEmpty())
    }

    @Test
    fun `막대가 줄을 쓰면 그 주의 단일 일정 칩 줄이 줄어든다`() {
        val span = TestDocs.event(id = "s", date = "2026-12-01", endDate = "2026-12-02", title = "교육")
        val singles = (1..3).map { TestDocs.event(id = "e$it", date = "2026-12-03", time = "0$it:00", title = "일정$it") }
        val snapshot = snapshot(listOf(span) + singles, chipLines = 3)
        val week = snapshot.weekOf("2026-12-03")
        assertEquals(1, snapshot.lanesOfWeek(week))
        // 칩 3줄 중 1줄을 막대에 내줬으니 칩 1개 + `+2`
        val cell = snapshot.cell("2026-12-03")
        assertEquals(1, cell.chips.size)
        assertEquals(2, cell.overflow)
        assertEquals(2, cell.chipLines)
    }

    @Test
    fun `막대가 걸친 날에도 그날의 단일 일정 칩은 남는다`() {
        val span = TestDocs.event(id = "s", date = "2026-12-01", endDate = "2026-12-02", title = "교육")
        val one = TestDocs.event(id = "one", date = "2026-12-01", time = "09:00", title = "회의")
        val snapshot = snapshot(listOf(span, one), chipLines = 3)
        val cell = snapshot.cell("2026-12-01")
        assertEquals(2, cell.count)
        assertEquals(listOf("회의"), cell.chips.map { it.title })
        assertEquals(0, cell.overflow)
        assertEquals(listOf("s"), snapshot.spansOfWeek(snapshot.weekOf("2026-12-01")).map { it.id })
    }

    @Test
    fun `완료한 여러 날 일정과 줄바꿈 제목이 막대에 실린다`() {
        val e = TestDocs.event(id = "d", date = "2026-12-01", endDate = "2026-12-02", title = "줄1\n줄2", done = true)
        val span = snapshot(listOf(e)).spansOfWeek(0).single()
        assertTrue(span.done)
        assertEquals("줄1 줄2", span.title)
        assertEquals(EventKind.WORK, span.kind)
    }

    @Test
    fun `분류 탭을 바꾸면 그 분류의 막대만 남는다`() {
        val work = TestDocs.event(id = "w", date = "2026-12-01", endDate = "2026-12-02", title = "업무 교육")
        val personal = TestDocs.event(
            id = "p",
            date = "2026-12-01",
            endDate = "2026-12-02",
            title = "개인 여행",
            kind = EventKind.PERSONAL,
        )
        val all = snapshot(listOf(work, personal))
        assertEquals(2, all.spansOfWeek(0).size)

        val only = snapshot(listOf(work, personal), filter = EventFilter.PERSONAL)
        assertEquals(listOf("p"), only.spansOfWeek(0).map { it.id })
        assertEquals(listOf(0), only.spansOfWeek(0).map { it.lane })
        assertEquals(1, only.lanesOfWeek(0))

        val none = snapshot(listOf(work, personal), filter = EventFilter.ANNIVERSARY)
        assertTrue(none.spansOfWeek(0).isEmpty())
        assertEquals(0, none.lanesOfWeek(0))
    }

    @Test
    fun `기념일 표시 설정이 막대에도 그대로 적용된다`() {
        val anniv = TestDocs.event(
            id = "a",
            date = "2026-12-01",
            endDate = "2026-12-02",
            title = "결혼기념일",
            kind = EventKind.ANNIVERSARY,
        )
        // 기본값(전체 + 기념일 탭)에서는 `전체` 탭에 기념일도 보인다
        assertEquals(1, snapshot(listOf(anniv)).spansOfWeek(0).size)
        // `기념일 탭에서만` 이면 전체 탭에서는 숨긴다
        assertTrue(
            snapshot(listOf(anniv), anniversary = AnniversaryDisplay.ANNIVERSARY_ONLY)
                .spansOfWeek(0)
                .isEmpty(),
        )
        assertEquals(
            1,
            snapshot(listOf(anniv), anniversary = AnniversaryDisplay.ALL_TABS).spansOfWeek(0).size,
        )
    }

    @Test
    fun `여러 날 일정과 시각 없는 하루 일정은 막대, 시각 있는 하루 일정은 칸 칩이다`() {
        val timed = TestDocs.event(id = "one", date = "2026-12-02", time = "14:00", title = "하루 회의")
        val allday = TestDocs.event(id = "allday", date = "2026-12-02", title = "종일 교육")
        val multi = TestDocs.event(id = "many", date = "2026-12-02", endDate = "2026-12-03", title = "이틀 교육")
        val snapshot = snapshot(listOf(timed, allday, multi))
        // v1.2.0 — 시각이 있는 하루 일정만 칸 칩으로 남는다.
        assertEquals(listOf("하루 회의"), snapshot.cell("2026-12-02").chips.map { it.title })
        val week = snapshot.weekOf("2026-12-02")
        assertEquals(
            listOf("many", "allday"),
            snapshot.spansOfWeek(week).sortedBy { it.lane }.map { it.id },
        )
        // 막대 두 줄이 먼저, 그 아래에 `|` 칩 — 서로 자리를 다투지 않는다
        assertEquals(2, snapshot.lanesOfWeek(week))
    }

    @Test
    fun `1일 종일 일정도 2일 이상 일정과 같은 막대 규칙을 쓴다`() {
        // 규칙 2 — 시간이 없으면 하루짜리도 막대(앱 달력·월간 위젯 모두).
        val one = TestDocs.event(id = "allday", date = "2026-12-02", title = "월급")
        val snapshot = snapshot(listOf(one))
        val span = snapshot.spansOfWeek(snapshot.weekOf("2026-12-02")).single()
        assertEquals(span.startCol, span.endCol)
        assertEquals(0, span.lane)
        assertTrue(BarStyle.isPill(one))
    }

    @Test
    fun `시각 있는 하루 일정은 앱과 위젯 모두 stripe 규칙이다`() {
        val timed = TestDocs.event(id = "t", date = "2026-12-02", time = "14:00", title = "DSP 배이사")
        // 다일 일정은 시각이 있어도 막대다(규칙 1)
        val timedMulti = TestDocs.event(id = "tm", date = "2026-12-02", endDate = "2026-12-03", time = "14:00", title = "이틀 출장")
        assertTrue(BarStyle.isStripe(timed))
        assertTrue(BarStyle.isPill(timedMulti))
        assertTrue(BarStyle.isPill(TestDocs.event(id = "ad", date = "2026-12-02", title = "종일")))
        // 두 규칙은 서로 배타적이고 빠짐이 없다
        for (e in listOf(timed, timedMulti)) {
            assertTrue(BarStyle.isPill(e) != BarStyle.isStripe(e))
        }
    }

    @Test
    fun `막대 바탕색은 어떤 분류 색에서도 흰 글자 대비 4_5 대 1 이상이다`() {
        for (color in CategoryColor.entries) {
            for (dark in listOf(false, true)) {
                val base = color.argb(dark)
                val fill = BarStyle.pillFill(base)
                val ratio = BarStyle.pillContrast(fill)
                assertTrue("$color(dark=$dark) 대비 ${ratio}", ratio >= BarStyle.MIN_CONTRAST)
                // 알파는 항상 불투명 — 반투명 막대는 배경화면에 따라 대비를 보장할 수 없다
                assertEquals(0xFF, (fill ushr 24) and 0xFF)
            }
        }
        // 라이트 테마의 짙은 분류 색은 이미 충분해 그대로 쓰이고,
        assertEquals(CategoryColor.BLUE.argb(false), BarStyle.pillFill(CategoryColor.BLUE.argb(false)))
        // 다크 테마의 파스텔은 흰 글자가 읽히는 같은 색조로 어두워진다(예전에는 여기에 짙은 글자를 썼다).
        val darkBlue = CategoryColor.BLUE.argb(true)
        val darkFill = BarStyle.pillFill(darkBlue)
        assertTrue(BarStyle.luminance(darkFill) < BarStyle.luminance(darkBlue))
        // 막대 위 글자는 언제나 선명한 흰색
        assertEquals(0xFFFFFFFF.toInt(), BarStyle.PILL_TEXT)
        assertFalse(BarStyle.PILL_TEXT == 0x00000000)
    }
}
