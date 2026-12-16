package com.memomanager.memo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.8 — 위젯 높이에 맞춰 탭을 한 줄(4칸)로 둘지 두 줄(8칸)로 펼지 정하는 규칙.
 *
 * 기준값은 `res/layout/widget_memo.xml` 의 실제 크기(머리 48dp, 탭 줄 28dp, 위 4 + 아래 8)
 * 이고, `widget.WidgetLayoutTest` 가 XML 과 어긋나지 않는지 함께 확인한다.
 */
class WidgetLayoutPlanTest {

    @Test
    fun `가장 작은 4x2 위젯은 탭 한 줄에 빈 안내도 짧게`() {
        val plan = WidgetLayout.plan(110)
        assertEquals(1, plan.tabRows)
        assertEquals(4, plan.tabSlots)
        assertTrue(plan.compact)
    }

    @Test
    fun `4x3 은 탭 한 줄이지만 빈 안내는 두 줄`() {
        val plan = WidgetLayout.plan(180)
        assertEquals(1, plan.tabRows)
        assertFalse(plan.compact)
    }

    @Test
    fun `4x4 부터는 탭 두 줄 여덟 칸`() {
        val plan = WidgetLayout.plan(250)
        assertEquals(2, plan.tabRows)
        assertEquals(8, plan.tabSlots)
        assertFalse(plan.compact)
    }

    @Test
    fun `크기를 못 읽거나 아주 작게 보고되면 기본 4x4 로 본다`() {
        // 위젯 고르기 미리보기 등 아직 크기가 없는 경우.
        assertEquals(WidgetLayout.plan(WidgetLayout.DEFAULT_HEIGHT_DP), WidgetLayout.plan(0))
        assertEquals(8, WidgetLayout.plan(0).tabSlots)
        // 음수도 크기를 못 읽은 것으로 보고 기본값, 최소보다 작은 값은 4x2 로 본다.
        assertEquals(WidgetLayout.plan(0), WidgetLayout.plan(-5))
        assertEquals(WidgetLayout.plan(110), WidgetLayout.plan(80))
    }

    @Test
    fun `경계 높이에서 탭이 두 줄로 바뀐다`() {
        // 한 줄 + 목록 두 줄(72dp)이 겨우 남는 높이: 12 + 48 + 2 + 2 + 28 + 72 = 164.
        assertEquals(1, WidgetLayout.plan(163).tabRows)
        assertEquals(2, WidgetLayout.plan(192).tabRows)
        assertTrue(WidgetLayout.plan(163).compact)
    }
}
