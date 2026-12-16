package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 높이에 맞춰 탭을 한 줄/두 줄로 접는 규칙(`4×2` 축소 지원).
 *
 * 목록은 ListView 라 스크롤되므로 여기서 정하는 것은 **탭 칸 수**와 **빈 안내를 짧게 쓸지**다.
 */
class WidgetLayoutTest {

    @Test
    fun `4x2 높이에서는 탭 한 줄에 빈 안내는 짧게`() {
        val plan = WidgetLayout.plan(110)
        assertEquals(1, plan.tabRows)
        assertEquals(4, plan.tabSlots)
        assertTrue(plan.compact)
    }

    @Test
    fun `4x2 보다 조금 높아도 아직 탭은 한 줄`() {
        val plan = WidgetLayout.plan(150)
        assertEquals(1, plan.tabRows)
        assertFalse(plan.compact)
    }

    @Test
    fun `4x4 정도면 탭 두 줄`() {
        val plan = WidgetLayout.plan(200)
        assertEquals(2, plan.tabRows)
        assertEquals(8, plan.tabSlots)
        assertFalse(plan.compact)
    }

    @Test
    fun `아주 큰 위젯도 탭은 두 줄까지`() {
        val plan = WidgetLayout.plan(600)
        assertEquals(2, plan.tabRows)
        assertEquals(8, plan.tabSlots)
    }

    @Test
    fun `크기를 못 읽으면 4x4 로 본다`() {
        assertEquals(WidgetLayout.plan(WidgetLayout.DEFAULT_HEIGHT_DP), WidgetLayout.plan(0))
        assertEquals(2, WidgetLayout.plan(0).tabRows)
        assertFalse(WidgetLayout.plan(0).compact)
    }

    @Test
    fun `2칸보다 낮게 보고돼도 4x2 로 본다`() {
        assertEquals(WidgetLayout.plan(WidgetLayout.MIN_HEIGHT_DP), WidgetLayout.plan(70))
        assertTrue(WidgetLayout.plan(70).compact)
    }

    @Test
    fun `낮은 쪽에서 두 줄 탭으로 바뀌는 경계는 목록 두 줄을 남긴다`() {
        // 경계 바로 아래는 한 줄, 바로 위는 두 줄 — 어느 쪽이든 스크롤 목록이 설 자리는 남는다.
        val oneRow = (100..320).filter { WidgetLayout.plan(it).tabRows == 1 }
        val twoRows = (100..320).filter { WidgetLayout.plan(it).tabRows == 2 }
        assertTrue(oneRow.isNotEmpty())
        assertTrue(twoRows.isNotEmpty())
        assertTrue(oneRow.max() < twoRows.min())
    }
}
