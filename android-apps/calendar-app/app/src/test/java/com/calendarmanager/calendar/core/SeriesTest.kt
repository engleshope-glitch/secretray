package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTest {

    private val today = "2026-12-02"

    private fun master(count: Int = 4, mode: RepeatMode = RepeatMode.WEEKLY): Event = TestDocs.event(
        id = "ev_m",
        date = "2026-12-02",
        time = "10:00",
        title = "주간 회의",
        kind = EventKind.WORK,
        rrule = Rrule.build(
            RepeatSpec(mode = mode, weekdays = listOf(3), end = RepeatEnd.COUNT, count = count),
            "2026-12-02",
            "10:00",
        ),
    )

    @Test
    fun `시리즈를 펼치면 머리 말고 회차만 localSeries 로 만든다`() {
        val list = Series.generate(listOf(master(4)), master(4), "2026-12-02T00:00:00.000Z")
        assertEquals(4, list.size)
        val m = list.first { it.id == "ev_m" }
        assertEquals("FREQ=WEEKLY;BYDAY=WE;COUNT=4", m.rrule)
        val occurrences = list.filter { it.localSeries }
        assertEquals(3, occurrences.size)
        assertEquals(listOf("2026-12-09", "2026-12-16", "2026-12-23"), occurrences.map { it.date })
        assertTrue(occurrences.all { it.recurring == "ev_m" && it.googleRecurringId == "ev_m" })
        assertTrue(occurrences.all { it.time == "10:00" && it.title == "주간 회의" && it.kind == EventKind.WORK })
        assertTrue(occurrences.all { it.googleEventId.isEmpty() })
    }

    @Test
    fun `다시 펼치면 옛 회차를 지우고 새로 만든다`() {
        val first = Series.generate(listOf(master(4)), master(4), "2026-12-02T00:00:00.000Z")
        val changed = master(2)
        val second = Series.generate(first, changed, "2026-12-02T00:00:00.000Z")
        assertEquals(2, second.size)
        assertEquals(listOf("2026-12-09"), second.filter { it.localSeries }.map { it.date })
    }

    @Test
    fun `빠진 회차만 채운다`() {
        val generated = Series.generate(listOf(master(4)), master(4), "2026-12-02T00:00:00.000Z")
        val removed = generated.filterNot { it.date == "2026-12-16" }
        val topped = Series.topUp(removed, "2026-12-02T00:00:00.000Z")
        assertEquals(4, topped.size)
        assertEquals(4, topped.map { it.date }.distinct().size)
        // 이미 있던 회차는 새로 만들지 않는다(개수 그대로)
        assertEquals(topped.size, Series.topUp(topped, "2026-12-02T00:00:00.000Z").size)
    }

    @Test
    fun `여러 날 일정을 반복하면 회차도 같은 기간을 가진다`() {
        val m = TestDocs.event(
            id = "ev_m",
            date = "2026-12-02",
            endDate = "2026-12-04",
            title = "행사",
            rrule = "FREQ=WEEKLY;BYDAY=WE;COUNT=3",
        )
        val list = Series.generate(listOf(m), m, "2026-12-02T00:00:00.000Z")
        val second = list.first { it.date == "2026-12-09" }
        assertEquals("2026-12-11", second.endDate)
        assertEquals(3, second.spanDays)
    }

    @Test
    fun `목록은 오늘 이후 가장 가까운 회차 하나로 묶는다`() {
        val list = Series.generate(listOf(master(4)), master(4), "2026-12-02T00:00:00.000Z")
        val grouped = Series.group(list, today)
        assertEquals(1, grouped.size)
        assertEquals("2026-12-02", grouped.first().date)

        val later = Series.group(list, "2026-12-15")
        // 12-16 회차가 오늘 이후 가장 가까운 회차
        assertEquals("2026-12-16", later.first().date)
    }

    @Test
    fun `모두 지난 시리즈는 가장 최근 회차를 보여 준다`() {
        val list = Series.generate(listOf(master(3)), master(3), "2026-12-02T00:00:00.000Z")
        val grouped = Series.group(list, "2027-01-10")
        assertEquals("2026-12-16", grouped.first().date)
    }

    @Test
    fun `시리즈 정보에 주기와 끝 표시 배지가 담긴다`() {
        val list = Series.generate(listOf(master(6)), master(6), "2026-12-02T00:00:00.000Z")
        val info = Series.index(list, today)["ev_m"]!!
        assertEquals(6, info.count)
        assertEquals("매주", info.period)
        assertEquals("6회", info.endLabel)
        assertEquals("🔁 반복 · 매주 · 6회", info.badge)
        assertNotNull(info.master)
    }

    @Test
    fun `구글에서 받아온 시리즈는 주기만 짐작해 배지에 넣는다`() {
        val list = listOf(
            TestDocs.event(id = "g1", date = "2026-12-02", recurring = "gs", googleRecurringId = "gs", googleEventId = "g1"),
            TestDocs.event(id = "g2", date = "2026-12-09", recurring = "gs", googleRecurringId = "gs", googleEventId = "g2"),
        )
        val info = Series.index(list, today)["gs"]!!
        assertEquals("매주", info.period)
        assertEquals("", info.endLabel)
        assertEquals("🔁 반복 · 매주", info.badge)
        assertNull(info.master)
    }

    @Test
    fun `회차를 골라도 시리즈 전체가 일괄 변경 대상이 된다`() {
        val list = Series.generate(listOf(master(4)), master(4), "2026-12-02T00:00:00.000Z")
        val expanded = Series.expandSeries(list, listOf("ev_m"))
        assertEquals(4, expanded.size)
        val occurrenceId = list.first { it.localSeries }.id
        assertEquals(4, Series.expandSeries(list, listOf(occurrenceId)).size)

        val plan = Series.bulkKindPlan(list, listOf(occurrenceId), EventKind.PERSONAL)
        assertEquals(4, plan.targets)
        assertEquals(4, plan.changedIds.size)
        assertEquals(0, plan.unchanged)

        val same = Series.bulkKindPlan(list, listOf("ev_m"), EventKind.WORK)
        assertEquals(0, same.changedIds.size)
        assertEquals(4, same.unchanged)
    }

    @Test
    fun `회차 지우기는 머리 설정을 건드리지 않는다`() {
        val list = Series.generate(listOf(master(4)), master(4), "2026-12-02T00:00:00.000Z")
        val kept = Series.removeOccurrences(list, "ev_m")
        assertEquals(1, kept.size)
        assertEquals("ev_m", kept.first().id)
        assertFalse(kept.first().localSeries)
    }

    @Test
    fun `오늘 다가오는 지난 묶음으로 나눈다`() {
        val list = listOf(
            TestDocs.event(id = "past", date = "2026-11-20"),
            TestDocs.event(id = "today", date = "2026-12-02"),
            TestDocs.event(id = "future", date = "2026-12-20"),
            TestDocs.event(id = "ongoing", date = "2026-11-30", endDate = "2026-12-03"),
        )
        val buckets = Series.buckets(list, today, EventFilter.ALL, groupRecurring = false)
        assertEquals(listOf("ongoing", "today"), buckets.today.map { it.id })
        assertEquals(listOf("future"), buckets.upcoming.map { it.id })
        assertEquals(listOf("past"), buckets.past.map { it.id })
    }

    @Test
    fun `반복 없는 일정은 묶지 않는다`() {
        val list = listOf(
            TestDocs.event(id = "a", date = "2026-12-02"),
            TestDocs.event(id = "b", date = "2026-12-03"),
        )
        assertEquals(2, Series.group(list, today).size)
        assertTrue(Series.index(list, today).isEmpty())
    }
}
