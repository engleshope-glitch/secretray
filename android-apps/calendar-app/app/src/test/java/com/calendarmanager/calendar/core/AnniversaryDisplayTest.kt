package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `기념일 일정 표시` 3가지 모드 × 탭(전체/업무/기념일/맞춤 분류) — v1.1.7.
 *
 * 앱 달력·일정 목록·두 위젯이 모두 [DisplayRules] 하나를 쓰므로 여기서 규칙을 고정한다.
 */
class AnniversaryDisplayTest {

    private val custom = "cat_family"
    private val list = listOf(
        TestDocs.event(id = "w1", date = "2026-12-02", time = "09:00", kind = EventKind.WORK),
        TestDocs.event(id = "w2", date = "2026-12-03", kind = EventKind.WORK),
        TestDocs.event(id = "p1", date = "2026-12-02", time = "15:00", kind = EventKind.PERSONAL),
        TestDocs.event(id = "a1", date = "2026-12-02", kind = EventKind.ANNIVERSARY),
        TestDocs.event(id = "a2", date = "2026-12-10", kind = EventKind.ANNIVERSARY),
        TestDocs.event(id = "c1", date = "2026-12-05", kind = EventKind(custom)),
    )
    private val counts = Events.counts(list)

    private fun ids(filter: EventFilter, mode: AnniversaryDisplay): List<String> =
        Events.filter(list, filter, mode).map { it.id }.sorted()

    @Test
    fun `기본값은 전체 + 기념일 탭 - 저장된 값이 없으면 그대로`() {
        assertEquals(AnniversaryDisplay.ALL_AND_ANNIVERSARY, AnniversaryDisplay.DEFAULT)
        assertEquals(AnniversaryDisplay.DEFAULT, AnniversaryDisplay.of(null))
        assertEquals(AnniversaryDisplay.DEFAULT, AnniversaryDisplay.of("  "))
        assertEquals(AnniversaryDisplay.DEFAULT, AnniversaryDisplay.of("모르는값"))
        AnniversaryDisplay.entries.forEach { mode ->
            assertEquals(mode, AnniversaryDisplay.of(mode.wire))
        }
        assertEquals(DisplayOptions().anniversary, AnniversaryDisplay.DEFAULT)
        assertTrue(DisplayOptions().showHolidays)
        assertTrue(DisplayOptions().showSolarTerms)
        assertTrue(DisplayOptions().showWeekNumbers)
    }

    @Test
    fun `모든 탭에 항상 표시 - 전체와 모든 분류 탭에 기념일이 함께 보인다`() {
        val mode = AnniversaryDisplay.ALL_TABS
        assertEquals(listOf("a1", "a2", "c1", "p1", "w1", "w2"), ids(EventFilter.ALL, mode))
        assertEquals(listOf("a1", "a2", "w1", "w2"), ids(EventFilter.WORK, mode))
        assertEquals(listOf("a1", "a2", "p1"), ids(EventFilter.PERSONAL, mode))
        assertEquals(listOf("a1", "a2"), ids(EventFilter.ANNIVERSARY, mode))
        assertEquals(listOf("a1", "a2", "c1"), ids(EventFilter(custom), mode))

        assertEquals(6, counts.of(EventFilter.ALL, mode))
        assertEquals(4, counts.of(EventFilter.WORK, mode))
        assertEquals(3, counts.of(EventFilter.PERSONAL, mode))
        assertEquals(2, counts.of(EventFilter.ANNIVERSARY, mode))
        assertEquals(3, counts.of(EventFilter(custom), mode))
    }

    @Test
    fun `전체 + 기념일 탭만 - 기존과 같다`() {
        val mode = AnniversaryDisplay.ALL_AND_ANNIVERSARY
        assertEquals(listOf("a1", "a2", "c1", "p1", "w1", "w2"), ids(EventFilter.ALL, mode))
        assertEquals(listOf("w1", "w2"), ids(EventFilter.WORK, mode))
        assertEquals(listOf("p1"), ids(EventFilter.PERSONAL, mode))
        assertEquals(listOf("a1", "a2"), ids(EventFilter.ANNIVERSARY, mode))
        assertEquals(listOf("c1"), ids(EventFilter(custom), mode))

        assertEquals(6, counts.of(EventFilter.ALL, mode))
        assertEquals(2, counts.of(EventFilter.WORK, mode))
        assertEquals(1, counts.of(EventFilter.PERSONAL, mode))
        assertEquals(2, counts.of(EventFilter.ANNIVERSARY, mode))
        assertEquals(1, counts.of(EventFilter(custom), mode))
    }

    @Test
    fun `기념일 탭에서만 - 전체에서도 숨기고 기념일 탭에서만 보인다`() {
        val mode = AnniversaryDisplay.ANNIVERSARY_ONLY
        assertEquals(listOf("c1", "p1", "w1", "w2"), ids(EventFilter.ALL, mode))
        assertEquals(listOf("w1", "w2"), ids(EventFilter.WORK, mode))
        assertEquals(listOf("p1"), ids(EventFilter.PERSONAL, mode))
        assertEquals(listOf("a1", "a2"), ids(EventFilter.ANNIVERSARY, mode))
        assertEquals(listOf("c1"), ids(EventFilter(custom), mode))

        assertEquals(4, counts.of(EventFilter.ALL, mode))
        assertEquals(2, counts.of(EventFilter.WORK, mode))
        assertEquals(1, counts.of(EventFilter.PERSONAL, mode))
        assertEquals(2, counts.of(EventFilter.ANNIVERSARY, mode))
        assertEquals(1, counts.of(EventFilter(custom), mode))
    }

    @Test
    fun `규칙은 분류마다 독립적이다 - 기념일이 아닌 분류는 언제나 그대로`() {
        assertFalse(DisplayRules.accepts(EventKind.ANNIVERSARY, EventFilter.WORK, AnniversaryDisplay.ALL_AND_ANNIVERSARY))
        assertTrue(DisplayRules.accepts(EventKind.ANNIVERSARY, EventFilter.WORK, AnniversaryDisplay.ALL_TABS))
        assertFalse(DisplayRules.accepts(EventKind.ANNIVERSARY, EventFilter.ALL, AnniversaryDisplay.ANNIVERSARY_ONLY))
        assertTrue(DisplayRules.accepts(EventKind.ANNIVERSARY, EventFilter.ANNIVERSARY, AnniversaryDisplay.ANNIVERSARY_ONLY))
        assertTrue(DisplayRules.accepts(EventKind.WORK, EventFilter.ALL, AnniversaryDisplay.ANNIVERSARY_ONLY))
        assertFalse(DisplayRules.accepts(EventKind.PERSONAL, EventFilter.WORK, AnniversaryDisplay.ALL_TABS))
        assertFalse(DisplayRules.accepts(EventKind(custom), EventFilter.WORK, AnniversaryDisplay.ALL_TABS))
    }

    @Test
    fun `날짜별 목록도 같은 규칙을 따른다`() {
        val day = "2026-12-02"
        assertEquals(
            listOf("a1", "p1", "w1"),
            Events.onDate(list, day, EventFilter.ALL, AnniversaryDisplay.ALL_AND_ANNIVERSARY).map { it.id }.sorted(),
        )
        assertEquals(
            listOf("p1", "w1"),
            Events.onDate(list, day, EventFilter.ALL, AnniversaryDisplay.ANNIVERSARY_ONLY).map { it.id }.sorted(),
        )
        assertEquals(
            listOf("a1", "p1"),
            Events.onDate(list, day, EventFilter.PERSONAL, AnniversaryDisplay.ALL_TABS).map { it.id }.sorted(),
        )
    }

    @Test
    fun `달력과 목록 묶음도 같은 규칙을 쓴다`() {
        val months = CalendarMonth.weeks(list, "2026-12", EventFilter.ALL, 2, AnniversaryDisplay.ANNIVERSARY_ONLY)
        val countOnSecond = months.first().counts[3] // 12/02(수)
        assertEquals(2, countOnSecond) // 업무 + 개인만(기념일 숨김)

        val buckets = Series.buckets(list, "2026-12-02", EventFilter.WORK, groupRecurring = false, anniversary = AnniversaryDisplay.ALL_TABS)
        assertTrue(buckets.today.map { it.id }.containsAll(listOf("a1", "w1")))
    }
}
