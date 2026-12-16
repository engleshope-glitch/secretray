package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 월간 위젯 칸 슬롯 — v1.1.8 버그(칩이 지워지지 않고 남던 문제) 회귀 방지.
 *
 * 런처는 같은 레이아웃의 RemoteViews 를 기존 뷰 위에 다시 적용하므로, 새 RemoteViews 에
 * 숨김 액션이 없으면 지난번 칩이 그대로 남는다. 그래서 칸마다 **항상 같은 개수**의 슬롯을
 * 돌려주고, 빈 슬롯은 `visible = false` 로 나와 매번 `GONE` 이 전송된다.
 */
class MonthChipSlotsTest {

    private val today = "2026-12-03"

    private fun cell(
        date: String,
        events: List<Event>,
        filter: EventFilter = EventFilter.ALL,
    ): WidgetData.MonthCell {
        val snapshot = WidgetData.month(events, "2026-12", todayKey = today, filter = filter)
        return snapshot.weeks.flatten().first { it.key == date }
    }

    @Test
    fun `칸마다 언제나 칩 세 칸과 더보기 한 칸을 낸다`() {
        val empty = MonthChipSlots.of(null)
        assertEquals(MonthChipSlots.COUNT, empty.size)
        assertTrue(empty.none { it.visible })

        val cell = cell("2026-12-03", listOf(TestDocs.event(id = "a", date = "2026-12-03", time = "09:00", title = "회의")))
        val slots = MonthChipSlots.of(cell)
        assertEquals(MonthChipSlots.COUNT, slots.size)
        assertTrue(slots.first().visible)
        assertEquals("회의", slots.first().title)
        assertFalse(slots[1].visible)
        assertFalse(slots[MonthChipSlots.MORE_INDEX].visible)
    }

    @Test
    fun `탭을 바꾸면 같은 칸의 칩이 숨김으로 돌아간다`() {
        val events = listOf(
            TestDocs.event(id = "w", date = "2026-12-03", time = "09:00", title = "업무 회의", kind = EventKind.WORK),
            TestDocs.event(id = "p", date = "2026-12-03", time = "15:00", title = "개인 약속", kind = EventKind.PERSONAL),
        )
        val all = MonthChipSlots.of(cell("2026-12-03", events, EventFilter.ALL))
        assertEquals(listOf("개인 약속", "업무 회의"), all.mapNotNull { it.chip?.title }.sorted())

        // 업무 탭 → 개인 칩은 사라지고 세 번째 칸까지 모두 숨김으로 나온다.
        val work = MonthChipSlots.of(cell("2026-12-03", events, EventFilter.WORK))
        assertEquals(listOf("업무 회의"), work.mapNotNull { it.chip?.title })
        assertEquals(1, work.count { it.visible })
        assertEquals(MonthChipSlots.COUNT - 1, work.count { !it.visible })

        // 개인 탭도 마찬가지 — 위젯이 매번 GONE 을 보내므로 지난 칩이 남지 않는다.
        val personal = MonthChipSlots.of(cell("2026-12-03", events, EventFilter.PERSONAL))
        assertEquals(listOf("개인 약속"), personal.mapNotNull { it.chip?.title })
    }

    @Test
    fun `넘치는 일정은 마지막 칸이 더보기로 나온다`() {
        val events = (1..5).map {
            TestDocs.event(id = "e$it", date = "2026-12-03", time = "0$it:00", title = "일정$it")
        }
        val slots = MonthChipSlots.of(cell("2026-12-03", events))
        assertTrue(slots.count { it.chip != null } in 1..MonthMetrics.MAX_CHIPS_PER_DAY)
        val more = slots[MonthChipSlots.MORE_INDEX]
        assertTrue(more.visible)
        assertTrue(more.isMore)
        assertTrue(more.title.startsWith("+"))
    }

    @Test
    fun `완료한 일정은 칩에도 완료 표시가 실린다`() {
        val cell = cell(
            "2026-12-03",
            listOf(
                TestDocs.event(id = "done", date = "2026-12-03", time = "09:00", title = "끝난 일", done = true),
                TestDocs.event(id = "todo", date = "2026-12-03", time = "11:00", title = "남은 일"),
            ),
        )
        val chips = cell.chips
        assertEquals(true, chips.first { it.id == "done" }.done)
        assertEquals(false, chips.first { it.id == "todo" }.done)
    }
}
