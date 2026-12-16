package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 날짜 칸의 하트 표기 — 1~3개는 나란히, 4개 이상은 `×N`, 칸 폭에 안 들어가면 더 짧은 표기.
 * 좁은 위젯(250dp → 한 칸 ≈ 33dp)에서 글자가 넘치지 않는지 폭 어림으로 확인한다.
 */
class HeartLabelTest {

    @Test
    fun `1에서 3개는 아이콘을 나란히 그린다`() {
        assertEquals("🩷", HeartLabel.of(1, 0, 40f, 7f))
        assertEquals("🩷🩷", HeartLabel.of(2, 0, 40f, 7f))
        assertEquals("🩷🩷🩷", HeartLabel.of(3, 0, 40f, 7f))
        assertEquals("❤️", HeartLabel.of(0, 1, 40f, 7f))
        assertEquals("❤️❤️❤️", HeartLabel.of(0, 3, 40f, 7f))
    }

    @Test
    fun `4개 이상은 컴팩트 표기다`() {
        assertEquals("🩷×4", HeartLabel.of(4, 0, 90f, 7f))
        assertEquals("🩷×9", HeartLabel.of(9, 0, 90f, 7f))
        assertEquals("❤️×12", HeartLabel.of(0, 12, 90f, 7f))
    }

    @Test
    fun `하트가 없으면 빈 글자다`() {
        assertEquals("", HeartLabel.of(0, 0, 40f, 7f))
    }

    @Test
    fun `두 종류를 넓은 칸에서는 나란히 쓴다`() {
        val label = HeartLabel.of(2, 1, 120f, 7f)
        assertEquals("🩷🩷 ❤️", label)
    }

    @Test
    fun `좁은 칸에서는 두 종류를 컴팩트로 줄인다`() {
        val label = HeartLabel.of(2, 9, 33f, 7f)
        assertTrue("넘치지 않아야 한다: $label", HeartLabel.estimateWidth(label, 7f) <= 33f)
        assertTrue(label.contains("🩷"))
        assertTrue(label.contains("❤️"))
    }

    @Test
    fun `아주 좁으면 하트가 많은 쪽만 남긴다`() {
        val label = HeartLabel.of(2, 30, 12f, 7f)
        assertTrue("넘치지 않아야 한다: $label", HeartLabel.estimateWidth(label, 7f) <= 12f)
        assertTrue(label.startsWith("❤️"))
    }

    @Test
    fun `폭 어림은 글자가 커지면 함께 커진다`() {
        val small = HeartLabel.estimateWidth("🩷🩷", 7f)
        val big = HeartLabel.estimateWidth("🩷🩷", 12f)
        assertTrue(big > small)
        assertEquals(0f, HeartLabel.estimateWidth("", 7f), 0.001f)
    }

    @Test
    fun `D-day 날 최소 1개는 WidgetMonth 가 채운다`() {
        val s = WidgetSnapshot.parse(
            """
            {"events":[],"hearts":{},"ddays":[{"id":"d","date":"2026-12-29","mode":"until","repeat":"none","label":"여행"}]}
            """.trimIndent(),
        )!!
        assertEquals("🩷", HeartLabel.of(WidgetMonth.heartsOf(s, "2026-12-29").pink, 0, 33f, 7f))
    }
}
