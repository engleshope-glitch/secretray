package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 분류 필터 칩 — 한 줄 6칸, 넘치면 두 줄로 접고 12칸을 넘으면 `⋯`. */
class WidgetTabsTest {

    private val cats = (1..8).map { WidgetCat("c$it", "분류$it", "🔖", "#f4a3b6") }

    @Test
    fun `여섯 개까지는 한 줄이다`() {
        val layout = WidgetTabs.layout(cats.take(5), WidgetMonth.ALL)
        assertEquals(1, layout.rowCount)
        assertEquals(6, layout.flatten().size)
        assertEquals("전체", layout.flatten().first().label)
        assertTrue(layout.flatten().first().selected)
    }

    @Test
    fun `한 줄을 넘으면 두 줄로 고르게 접는다`() {
        // 전체 + 7개 = 8칸 → 4 + 4.
        val layout = WidgetTabs.layout(cats.take(7), WidgetMonth.ALL)
        assertEquals(2, layout.rowCount)
        assertEquals(4, layout.rows[0].size)
        assertEquals(4, layout.rows[1].size)
        assertEquals(8, layout.flatten().size)
    }

    @Test
    fun `열두 칸을 넘으면 마지막 칸이 점점점`() {
        val many = (1..15).map { WidgetCat("c$it", "분류$it", "🔖", "#f4a3b6") }
        val layout = WidgetTabs.layout(many, WidgetMonth.ALL)
        assertEquals(2, layout.rowCount)
        assertEquals(12, layout.flatten().size)
        val last = layout.flatten().last()
        assertTrue(last.more)
        assertEquals("⋯", last.label)
    }

    @Test
    fun `고른 분류가 없으면 전체로 돌아간다`() {
        val layout = WidgetTabs.layout(cats.take(5), "없는분류")
        assertTrue(layout.flatten().first().selected)
    }

    @Test
    fun `고른 분류는 그 칩만 선택 표시다`() {
        val layout = WidgetTabs.layout(cats.take(5), "c3")
        val selected = layout.flatten().filter { it.selected }
        assertEquals(1, selected.size)
        assertEquals("c3", selected.first().key)
    }

    @Test
    fun `분류 이름에 이모지를 붙인다`() {
        assertEquals("💑 데이트", WidgetTabs.labelOf(WidgetCat("date", "데이트", "💑", "#f4a3b6")))
        assertEquals("공부", WidgetTabs.labelOf(WidgetCat("study", "공부", " ", "#f4a3b6")))
        assertEquals("전체", WidgetTabs.labelOf(WidgetCat(WidgetMonth.ALL, "전체", "", "#d97b90")))
    }

    @Test
    fun `분류가 없으면 기본 분류로 채운다`() {
        val layout = WidgetTabs.layout(emptyList(), WidgetMonth.ALL)
        assertEquals(6, layout.flatten().size)
        assertFalse(layout.flatten().first().more)
    }

    @Test
    fun `줄 수는 분류 개수로 정한다`() {
        assertEquals(1, WidgetTabs.rowsOf(cats.take(5)))
        assertEquals(2, WidgetTabs.rowsOf(cats))
    }
}
