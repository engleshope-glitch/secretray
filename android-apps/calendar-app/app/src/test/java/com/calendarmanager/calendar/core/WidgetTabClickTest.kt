package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 탭 클릭 파이프라인 — v1.1.8.
 *
 * 실기기에서 탭 하이라이트는 바뀌는데 달력·일정 내용이 그대로이던 문제의 회귀 방지.
 * 클릭 → (동기 저장) → 그 위젯의 필터 읽기 → 위젯 데이터 다시 계산 까지를 순수 로직으로 따라간다.
 */
class WidgetTabClickTest {

    private val today = "2026-12-03"
    private val now = "2026-12-03T03:00:00.000Z"
    private val categories = Categories.normalize(
        listOf(
            EventCategory("work", "업무"),
            EventCategory("personal", "개인"),
            EventCategory("anniversary", "기념일"),
        ),
    )
    private val events = listOf(
        TestDocs.event(id = "w", date = "2026-12-03", time = "09:00", title = "업무 회의", kind = EventKind.WORK),
        TestDocs.event(id = "p", date = "2026-12-03", time = "15:00", title = "개인 약속", kind = EventKind.PERSONAL),
        TestDocs.event(id = "a", date = "2026-12-03", time = "19:00", title = "생일", kind = EventKind.ANNIVERSARY),
    )

    /**
     * 위젯이 탭 클릭 방송에서 하는 일: 선택을 저장(commit) → 곧바로 다시 읽어 필터 결정.
     * 저장·읽기를 `WidgetTabs.encode`/`decode` 로 실제 기기 저장소 왕복과 같은 모양으로 돈다.
     */
    private fun tap(state: WidgetTabs.State, widgetId: Int, filter: EventFilter): WidgetTabs.State =
        WidgetTabs.decode(WidgetTabs.encode(state.withTab(widgetId, filter)))

    @Test
    fun `업무 탭을 누르면 그 위젯만 업무 일정으로 바뀐다`() {
        var state = WidgetTabs.State()
        state = tap(state, 7, EventFilter.WORK)

        val filter = state.filterFor(7, categories)
        assertEquals(EventFilter.WORK, filter)

        val snapshot = WidgetData.today(events, today, filter = filter)
        assertEquals(listOf("w"), snapshot.rows.map { it.id })
        assertEquals("오늘 1", snapshot.summary)

        // 다른 위젯은 그대로 `전체`
        assertEquals(EventFilter.ALL, state.filterFor(8, categories))
        assertEquals(3, WidgetData.today(events, today, filter = state.filterFor(8, categories)).total)
    }

    @Test
    fun `개인 탭으로 바꾸면 오늘 위젯 목록이 실제로 달라진다`() {
        var state = WidgetTabs.State()
        state = tap(state, 7, EventFilter.WORK)
        val before = WidgetData.today(events, today, filter = state.filterFor(7, categories)).rows.map { it.id }

        state = tap(state, 7, EventFilter.PERSONAL)
        val after = WidgetData.today(events, today, filter = state.filterFor(7, categories)).rows.map { it.id }

        assertEquals(listOf("w"), before)
        assertEquals(listOf("p"), after)
        assertNotEquals(before, after)
    }

    @Test
    fun `월간 달력도 탭을 바꾸면 칩이 달라진다`() {
        var state = tap(WidgetTabs.State(), 12, EventFilter.WORK)
        val work = WidgetData.month(events, "2026-12", todayKey = today, filter = state.filterFor(12, categories))
        val workChips = work.weeks.flatten().first { it.key == today }.chips.map { it.title }
        assertEquals(listOf("업무 회의"), workChips)

        state = tap(state, 12, EventFilter.PERSONAL)
        val personal = WidgetData.month(events, "2026-12", todayKey = today, filter = state.filterFor(12, categories))
        val personalChips = personal.weeks.flatten().first { it.key == today }.chips.map { it.title }
        assertEquals(listOf("개인 약속"), personalChips)
    }

    @Test
    fun `전체 탭을 누르면 기억을 지우고 다시 전부 보여 준다`() {
        var state = tap(WidgetTabs.State(), 7, EventFilter.WORK)
        state = tap(state, 7, EventFilter.ALL)
        assertEquals(EventFilter.ALL, state.filterFor(7, categories))
        assertEquals(0, state.size)
        assertEquals(3, WidgetData.today(events, today, filter = state.filterFor(7, categories)).total)
    }

    @Test
    fun `맞춤 분류 탭도 저장·복원 뒤 그대로 살아 있다`() {
        val doc = CategoryEdits.add(TestDocs.empty(), "여행", "✈️", CategoryColor.TEAL, now)!!.doc
        val custom = Categories.stored(doc).first { it.id.startsWith("cat_") }
        val withCustom = Categories.normalize(Categories.fromDocument(doc))

        val state = tap(WidgetTabs.State(), 21, EventFilter(custom.id))
        val restored = WidgetTabs.decode(WidgetTabs.encode(state))
        assertEquals(EventFilter(custom.id), restored.filterFor(21, withCustom))

        val list = listOf(
            TestDocs.event(id = "trip", date = today, title = "제주", kind = EventKind(custom.id)),
            TestDocs.event(id = "work", date = today, title = "회의"),
        )
        val snapshot = WidgetData.today(list, today, filter = restored.filterFor(21, withCustom))
        assertEquals(listOf("trip"), snapshot.rows.map { it.id })
    }

    @Test
    fun `지워진 분류를 기억한 위젯은 전체로 돌아간다`() {
        val state = tap(WidgetTabs.State(), 7, EventFilter("cat_gone"))
        assertTrue(state.filterFor(7, categories).isAll)
        assertEquals(EventFilter.ALL, state.filterFor(7, categories))
    }
}
