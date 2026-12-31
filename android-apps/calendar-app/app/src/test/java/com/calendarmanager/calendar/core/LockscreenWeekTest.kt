package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.20 잠금화면 배경 카드 3 — 이번 주(일~토) 일정 그리드 배치.
 * 2026-12-31(목) 기준 그 주는 12-27(일) ~ 01-02(토).
 */
class LockscreenWeekTest {

    private fun ev(
        id: String,
        date: String,
        time: String = "",
        endDate: String = "",
        title: String = "일정",
        kind: EventKind = EventKind.WORK,
        done: Boolean = false,
        recurring: String = "",
        rrule: String = "",
        localSeries: Boolean = false,
        exdates: List<String> = emptyList(),
        createdAt: String = "2026-12-01T00:00:00.000Z",
    ) = Event(
        id = id, date = date, time = time, endDate = endDate, title = title, kind = kind,
        done = done, recurring = recurring, rrule = rrule, localSeries = localSeries,
        exdates = exdates, createdAt = createdAt,
    )

    @Test
    fun `그 주의 일요일부터 토요일 일곱 날을 만든다`() {
        assertEquals("2026-12-27", LockscreenWeek.weekStart("2026-12-31"))
        assertEquals("2026-12-27", LockscreenWeek.weekStart("2026-12-27"))
        assertEquals(
            listOf("2026-12-27", "2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02"),
            LockscreenWeek.days("2026-12-27"),
        )
        assertEquals("", LockscreenWeek.weekStart(""))
    }

    @Test
    fun `여러 날 일정은 칸을 가로지르는 막대가 되고 겹치면 다음 줄로 간다`() {
        val events = listOf(
            ev("trip", "2026-12-29", endDate = "2026-12-31", title = "출장", kind = EventKind.PERSONAL),
            ev("long", "2026-12-28", endDate = "2026-12-29", title = "준비"),
            ev("cross", "2026-12-26", endDate = "2026-12-28", title = "이어지는 일정"), // 주 시작 전에 시작
        )
        val (bars, lanes) = LockscreenWeek.bars(events, emptyList(), "2026-12-27")
        val byId = bars.associateBy { it.eventId }
        assertEquals(0, byId["cross"]!!.startCol) // 일요일부터 보임
        assertEquals(1, byId["cross"]!!.endCol)
        assertEquals(2, byId["trip"]!!.startCol)
        assertEquals(4, byId["trip"]!!.endCol)
        assertEquals(1, byId["long"]!!.startCol)
        assertEquals(2, byId["long"]!!.endCol)
        // trip 과 long 은 2열에서 겹친다 → 다른 줄
        assertTrue(byId["trip"]!!.lane != byId["long"]!!.lane)
        assertEquals(2, lanes)
        // 겹치지 않는 cross 와 trip 은 같은 줄을 쓸 수 있다
        assertEquals(byId["cross"]!!.lane, byId["trip"]!!.lane)
    }

    @Test
    fun `이번 주 밖 일정과 하루 일정은 막대가 되지 않는다`() {
        val events = listOf(
            ev("prev", "2026-12-20", endDate = "2026-12-22", title = "지난주"),
            ev("next", "2027-01-03", endDate = "2027-01-05", title = "다음주"),
            ev("one", "2026-12-30", time = "10:00", title = "하루"),
        )
        val (bars, lanes) = LockscreenWeek.bars(events, emptyList(), "2026-12-27")
        assertTrue(bars.isEmpty())
        assertEquals(0, lanes)
    }

    @Test
    fun `하루 일정은 시각 순으로 칸에 넣고 종일 일정이 먼저다`() {
        val events = listOf(
            ev("late", "2026-12-30", time = "18:00", title = "저녁"),
            ev("all", "2026-12-30", title = "종일 일정"),
            ev("early", "2026-12-30", time = "09:00", title = "아침"),
            ev("other", "2026-12-29", time = "09:00", title = "다른 날"),
        )
        val layout = LockscreenWeek.layout(events, emptyList(), "2026-12-31", maxPillsPerDay = 5)
        val wed = layout.columns[3] // 12-30 수요일
        assertEquals("2026-12-30", wed.dateKey)
        assertEquals(listOf("all", "early", "late"), wed.pills.map { it.eventId })
        assertEquals("", wed.pills[0].timeLabel)
        assertEquals("09:00", wed.pills[1].timeLabel)
        assertEquals("18:00", wed.pills[2].timeLabel)
        assertEquals(3, wed.total)
        assertEquals(0, wed.overflow)
        assertEquals(1, layout.columns[2].total)
    }

    @Test
    fun `칸에 넣을 수 있는 수를 넘으면 나머지를 넘침으로 센다`() {
        val events = listOf(
            ev("e1", "2026-12-31", time = "08:00", title = "하나"),
            ev("e2", "2026-12-31", time = "09:00", title = "둘"),
            ev("e3", "2026-12-31", time = "10:00", title = "셋"),
            ev("e4", "2026-12-31", time = "11:00", title = "넷"),
        )
        val two = LockscreenWeek.layout(events, emptyList(), "2026-12-31", maxPillsPerDay = 2)
        val thu = two.columns[4]
        assertEquals(listOf("e1", "e2"), thu.pills.map { it.eventId })
        assertEquals(4, thu.total)
        assertEquals(2, thu.overflow)
        assertEquals(2, two.overflowTotal)
        val none = LockscreenWeek.layout(events, emptyList(), "2026-12-31", maxPillsPerDay = 0)
        assertTrue(none.columns[4].pills.isEmpty())
        assertEquals(4, none.columns[4].overflow)
    }

    @Test
    fun `exdates 로 뺀 회차는 이번 주 그리드에서 빠지고 머리 일정은 남는다`() {
        val master = ev(
            "m1", "2026-12-28", time = "09:00", title = "주간 회의", rrule = "FREQ=WEEKLY",
            exdates = listOf("2026-12-30"),
        )
        val occWed = ev("o1", "2026-12-30", time = "09:00", title = "주간 회의", recurring = "m1", localSeries = true)
        val occTue = ev("o2", "2026-12-29", time = "09:00", title = "주간 회의", recurring = "m1", localSeries = true)
        val events = listOf(master, occWed, occTue)

        val visible = LockscreenWeek.visibleEvents(events)
        assertEquals(listOf("m1", "o2"), visible.map { it.id })

        val layout = LockscreenWeek.layout(events, emptyList(), "2026-12-31", maxPillsPerDay = 3)
        // 월요일(12-28)에 머리 회의, 화요일(12-29)에 회차, 수요일(12-30)에는 없다
        assertTrue(layout.columns[1].pills.any { it.eventId == "m1" })
        assertTrue(layout.columns[2].pills.any { it.eventId == "o2" })
        assertFalse(layout.columns[3].pills.any { it.eventId == "o1" })
        assertEquals(0, layout.columns[3].total)
    }

    @Test
    fun `머리 날짜가 exdates 에 있어도 머리는 그대로 보인다`() {
        val master = ev("m1", "2026-12-28", title = "주간 회의", rrule = "FREQ=WEEKLY", exdates = listOf("2026-12-28"))
        assertEquals(listOf("m1"), LockscreenWeek.visibleEvents(listOf(master)).map { it.id })
    }

    @Test
    fun `막대와 알약 바탕은 어느 분류 색이든 흰 글자 대비 4_5 이상이다`() {
        val cats = Categories.forDocument(null) // 기본 세 분류
        for (kind in listOf(EventKind.WORK, EventKind.PERSONAL, EventKind.ANNIVERSARY)) {
            val fill = LockscreenWeek.fillOf(kind, cats)
            assertTrue("${kind.wire} 대비", BarStyle.pillContrast(fill) >= BarStyle.MIN_CONTRAST)
            assertTrue("${kind.wire} 대비", BarStyle.contrast(fill, BarStyle.PILL_TEXT) >= 4.5f)
        }
        // 직접 만든 분류(밝은 프리셋·직접 고른 색)도 같다
        val custom = EventCategory(id = "cat_x", name = "취미", color = CategoryColor.STRAWBERRY)
        val fill = LockscreenWeek.fillOf(EventKind("cat_x"), cats + custom)
        assertTrue(BarStyle.pillContrast(fill) >= BarStyle.MIN_CONTRAST)
    }
}
