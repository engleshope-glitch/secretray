package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 달력에 무엇을 어디에 그릴지 — 여러 날 막대·하루 칩·하트·분류 필터.
 * 화면 없이 순수 로직만 검사한다(실기기 없이 규칙이 지켜지는지 빌드에서 잡는다).
 */
class WidgetMonthTest {

    private fun MonthPlan.days(): List<DayPlan> = weeks.flatMap { it.days }

    private fun snapshot(events: String, hearts: String = "{}", ddays: String = "[]"): WidgetSnapshot =
        WidgetSnapshot.parse(
            """
            {
              "meta": {"updatedAt": "2026-12-06T10:00:00.000Z"},
              "cats": [
                {"key":"date","label":"데이트","emoji":"💑","color":"#f4a3b6"},
                {"key":"trip","label":"여행","emoji":"✈️","color":"#8fd2bd"},
                {"key":"etc","label":"기타","emoji":"📌","color":"#efad8f"}
              ],
              "ddays": $ddays,
              "hearts": $hearts,
              "events": $events
            }
            """.trimIndent(),
        )!!

    @Test
    fun `여러 날 일정은 주 안에서 막대로 이어지고 주 경계에서 잘린다`() {
        val s = snapshot(
            """
            [{"id":"a","date":"2026-12-29","end":"2027-01-02","time":"","title":"겨울 여행","cat":"trip"}]
            """.trimIndent(),
        )
        val plan = WidgetMonth.build(s, 2026, 12, "2026-12-06")
        val lastWeek = plan.weeks.last()
        assertEquals(1, lastWeek.spans.size)
        val bar = lastWeek.spans.first()
        // 12월 27일(일)이 0칸 → 29일은 2칸, 1월 2일(토)은 6칸.
        assertEquals(2, bar.startCol)
        assertEquals(6, bar.endCol)
        assertTrue("이번 주에서 시작했다", bar.startsHere)
        assertTrue("이번 주에서 끝난다", bar.endsHere)
        assertEquals("trip", bar.cat)
        assertEquals(1, lastWeek.laneCount)
    }

    @Test
    fun `앞 주에서 넘어온 막대는 시작이 각지고 이번 주 끝까지 이어진다`() {
        val s = snapshot(
            """
            [{"id":"a","date":"2026-12-01","end":"2026-12-08","time":"","title":"긴 여행","cat":"trip"}]
            """.trimIndent(),
        )
        val plan = WidgetMonth.build(s, 2026, 12, "2026-12-06")
        // 둘째 주(12/6~12/12)에 보이는 조각.
        val week = plan.weeks[1]
        val bar = week.spans.first()
        assertEquals(0, bar.startCol)
        assertFalse("앞 주에서 이어졌다", bar.startsHere)
        assertEquals(2, bar.endCol)
        assertTrue(bar.endsHere)
    }

    @Test
    fun `겹치는 막대는 아래 줄로 내려가고 줄이 모자라면 +N 으로 센다`() {
        val s = snapshot(
            """
            [{"id":"a","date":"2026-12-07","end":"2026-12-10","time":"","title":"첫째","cat":"trip"},
             {"id":"b","date":"2026-12-08","end":"2026-12-11","time":"","title":"둘째","cat":"date"},
             {"id":"c","date":"2026-12-09","end":"2026-12-12","time":"","title":"셋째","cat":"etc"}]
            """.trimIndent(),
        )
        val plan = WidgetMonth.build(s, 2026, 12, "2026-12-06", maxSpans = 2, maxLines = 3)
        val week = plan.weeks[1]
        assertEquals(2, week.laneCount)
        assertEquals(listOf(0, 1), week.spans.map { it.lane })
        // 셋째 막대는 자리가 없어 12월 9일 칸의 +N 으로 센다.
        val day9 = week.days.first { it.key == "2026-12-09" }
        assertEquals(1, day9.more)
    }

    @Test
    fun `하루 일정은 시간 순서로 칩이 되고 넘치면 마지막 칸이 +N`() {
        val s = snapshot(
            """
            [{"id":"a","date":"2026-12-10","end":"","time":"19:30","title":"저녁","cat":"date"},
             {"id":"b","date":"2026-12-10","end":"","time":"09:00","title":"아침","cat":"etc"},
             {"id":"c","date":"2026-12-10","end":"","time":"","title":"종일","cat":"trip"}]
            """.trimIndent(),
        )
        val plan = WidgetMonth.build(s, 2026, 12, "2026-12-06", maxSpans = 1, maxLines = 2)
        val day = plan.days().first { it.key == "2026-12-10" }
        // 시간 없는 일정이 먼저, 그다음 이른 시간. 칸이 두 줄뿐이라 한 칸은 목록,
        // 남은 한 줄은 `+N` 이 된다(줄 수가 늘지 않게 마지막 칸을 비운다).
        assertEquals(listOf("종일"), day.chips.map { it.title })
        assertEquals(2, day.more)
    }

    @Test
    fun `분류 필터는 그 분류 일정만 그린다`() {
        val s = snapshot(
            """
            [{"id":"a","date":"2026-12-10","end":"","time":"","title":"데이트","cat":"date"},
             {"id":"b","date":"2026-12-10","end":"","time":"","title":"여행","cat":"trip"}]
            """.trimIndent(),
        )
        val all = WidgetMonth.build(s, 2026, 12, "2026-12-06", filterCat = WidgetMonth.ALL)
        val day = all.weeks.flatMap { it.days }.first { it.key == "2026-12-10" }
        assertEquals(2, day.chips.size)

        val trip = WidgetMonth.build(s, 2026, 12, "2026-12-06", filterCat = "trip")
        val only = trip.weeks.flatMap { it.days }.first { it.key == "2026-12-10" }
        assertEquals(listOf("여행"), only.chips.map { it.title })
    }

    @Test
    fun `D-day 날은 저장값이 0이어도 하트가 1개다`() {
        val s = snapshot(
            events = "[]",
            hearts = """{"2026-12-29":{"pink":0,"red":0},"2026-12-10":{"pink":2,"red":1}}""",
            ddays = """[{"id":"d","date":"2026-12-29","mode":"until","repeat":"none","label":"여행","emoji":"✈️"}]""",
        )
        // 0/0 은 저장 단계에서 사라지므로 D-day 규칙만으로 1개가 되어야 한다.
        assertEquals(WidgetHeart(1, 0), WidgetMonth.heartsOf(s, "2026-12-29"))
        assertEquals(WidgetHeart(2, 1), WidgetMonth.heartsOf(s, "2026-12-10"))
        assertEquals(WidgetHeart(0, 0), WidgetMonth.heartsOf(s, "2026-12-11"))

        val plan = WidgetMonth.build(s, 2026, 12, "2026-12-06")
        val dday = plan.days().first { it.key == "2026-12-29" }
        assertEquals(1, dday.pink)
        assertTrue(plan.weeks.any { it.hasHearts })
    }

    @Test
    fun `매년 반복 D-day 는 그해 같은 날도 D-day 다`() {
        val s = snapshot(
            events = "[]",
            ddays = """[{"id":"d","date":"2020-03-14","mode":"since","repeat":"yearly","label":"사귄 날","emoji":"💗"}]""",
        )
        assertTrue(WidgetMonth.ddayFor(s, "2026-03-14") != null)
        assertTrue(WidgetMonth.ddayFor(s, "2027-03-14") != null)
        assertNull(WidgetMonth.ddayFor(s, "2026-03-15"))
        assertEquals(1, WidgetMonth.heartsOf(s, "2026-03-14").pink)
    }

    @Test
    fun `오늘 칸과 다른 달 칸을 구분한다`() {
        val s = snapshot("[]")
        val plan = WidgetMonth.build(s, 2026, 12, "2026-12-06")
        val today = plan.days().first { it.isToday }
        assertEquals("2026-12-06", today.key)
        assertTrue(today.inMonth)
        val outside = plan.days().first { !it.inMonth }
        assertEquals("2026-11-29", outside.key)
    }

    @Test
    fun `자료가 없어도 달력은 그린다`() {
        val plan = WidgetMonth.build(null, 2026, 12, "2026-12-06")
        assertEquals(5, plan.weekCount)
        assertEquals(35, plan.days().size)
        assertTrue(plan.weeks.all { it.spans.isEmpty() && it.laneCount == 0 })
    }

    @Test
    fun `막대 줄이 0이면 막대를 그리지 않고 칸의 +N 만 남긴다`() {
        val s = snapshot(
            """
            [{"id":"a","date":"2026-12-07","end":"2026-12-09","time":"","title":"여행","cat":"trip"}]
            """.trimIndent(),
        )
        val plan = WidgetMonth.build(s, 2026, 12, "2026-12-06", maxSpans = 0, maxLines = 1)
        assertTrue(plan.weeks.all { it.spans.isEmpty() })
        val day = plan.weeks[1].days.first { it.key == "2026-12-07" }
        assertEquals(1, day.more)
    }

    @Test
    fun `필터 칩은 전체가 늘 맨 앞이다`() {
        val s = snapshot("[]")
        val tabs = WidgetMonth.filterTabs(s)
        assertEquals(WidgetMonth.ALL, tabs.first().key)
        assertEquals("전체", tabs.first().label)
        assertEquals(4, tabs.size)
    }
}
