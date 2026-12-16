package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 높이에 맞춰 보여 줄 줄 수 — 넘쳐서 잘리는 일이 없도록 **확실히 들어가는** 쪽을 고른다.
 */
class WidgetLayoutMathTest {

    @Test
    fun `상단 고정 높이는 탭 줄 수를 따라간다`() {
        assertEquals(48f + 31f + 15f + 4f, WidgetLayoutMath.chromeDp(1), 0.01f)
        assertEquals(48f + 55f + 15f + 4f, WidgetLayoutMath.chromeDp(2), 0.01f)
    }

    @Test
    fun `주 높이는 위젯 높이를 주 수로 나눈 값이다`() {
        // 6주: (400 - 98) / 6 = 50.3
        assertEquals(50.3f, WidgetLayoutMath.rowHeightDp(400f, 6, 1), 0.5f)
        // 5주면 같은 높이에서 더 넉넉하다.
        assertTrue(WidgetLayoutMath.rowHeightDp(400f, 5, 1) > WidgetLayoutMath.rowHeightDp(400f, 6, 1))
    }

    @Test
    fun `작은 위젯은 줄을 줄이고 큰 위젯은 두 줄씩 보여 준다`() {
        val small = WidgetLayoutMath.budget(280f, 6, 1, 1.0f)
        val medium = WidgetLayoutMath.budget(360f, 6, 1, 1.0f)
        val large = WidgetLayoutMath.budget(620f, 6, 1, 1.0f)
        assertTrue("작은 위젯은 막대+칩을 한 줄씩", small.maxSpans <= 1 && small.maxChips <= 1)
        assertTrue("큰 위젯은 더 많이", large.maxSpans + large.maxChips >= medium.maxSpans + medium.maxChips)
        assertEquals(2, large.maxSpans)
        assertEquals(2, large.maxChips)
    }

    @Test
    fun `글자가 커지면 같은 높이에서 줄이 줄어든다`() {
        val normal = WidgetLayoutMath.budget(360f, 6, 1, 1.0f)
        val xlarge = WidgetLayoutMath.budget(360f, 6, 1, 1.3f)
        assertTrue(xlarge.maxSpans + xlarge.maxChips <= normal.maxSpans + normal.maxChips)
        // 기기 글자 크기가 크면 더 줄어든다.
        val bigSystem = WidgetLayoutMath.budget(360f, 6, 1, 1.0f, systemFontScale = 1.3f)
        assertTrue(bigSystem.maxSpans + bigSystem.maxChips <= normal.maxSpans + normal.maxChips)
    }

    @Test
    fun `탭이 두 줄이면 달력 칸이 줄어든다`() {
        val one = WidgetLayoutMath.budget(360f, 6, 1, 1.0f)
        val two = WidgetLayoutMath.budget(360f, 6, 2, 1.0f)
        assertTrue(two.rowHeightDp < one.rowHeightDp)
    }

    @Test
    fun `아주 낮은 위젯은 0줄이 될 수 있다`() {
        val tiny = WidgetLayoutMath.budget(150f, 6, 2, 1.3f)
        assertTrue(tiny.maxSpans >= 0)
        assertTrue(tiny.maxChips >= 0)
        assertEquals(0, tiny.lines)
    }

    @Test
    fun `띠 높이는 하트 줄 더하기 막대 줄이다`() {
        assertEquals(9.5f + 14f * 2, WidgetLayoutMath.stripHeightPx(9.5f, 14f, 2), 0.01f)
        assertEquals(9.5f, WidgetLayoutMath.stripHeightPx(9.5f, 14f, 0), 0.01f)
    }
}
