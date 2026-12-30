package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.19 달력 좌우 스와이프로 달 넘기기 — [MonthSwipe] 판단 로직.
 *
 * 김진현 님 요청: *"일정어플 옆으로 스와이프 하면 달력 넘기는 기능 넣어주고"*.
 * - 왼쪽으로 밀면 다음 달(+1), 오른쪽으로 밀면 이전 달(-1)
 * - 세로 스크롤과 다투지 않는다 — 가로 이동이 충분히 크고 가로 우세일 때만｜
 * - 화면 좌우 가장자리에서 시작한 터치는 무시한다(뒤로가기 제스처)
 *
 * 기준값은 웹 일정수첩 v1.49 와 같다(가장자리 20 · 최소 50 · 기울기 1.4 · 방향 판정 8).
 */
class MonthSwipeTest {

    /** 기준값이 웹 일정수첩 v1.49 와 같다. */
    @Test
    fun `기준값은 웹 일정수첩 v1_49 와 같다`() {
        assertEquals(20f, MonthSwipe.EDGE_DP)
        assertEquals(50f, MonthSwipe.MIN_DISTANCE_DP)
        assertEquals(1.4f, MonthSwipe.SLOPE)
        assertEquals(8f, MonthSwipe.SLOP_DP)
    }

    /** 왼쪽으로 밀면 다음 달(+1), 오른쪽으로 밀면 이전 달(-1). */
    @Test
    fun `왼쪽은 다음 달 오른쪽은 이전 달이다`() {
        assertEquals(1, MonthSwipe.monthDelta(dx = -60f, dy = 0f))
        assertEquals(-1, MonthSwipe.monthDelta(dx = 60f, dy = 0f))
        // 세로가 조금 섞여도 가로가 뚜렷이 우세하면 넘긴다.
        assertEquals(1, MonthSwipe.monthDelta(dx = -80f, dy = 20f))
        assertEquals(-1, MonthSwipe.monthDelta(dx = 80f, dy = -20f))
    }

    /** 가로 이동이 최소 거리(50)보다 짧으면 넘기지 않는다 — 탭·작은 흔들림은 달을 넘기지 않는다. */
    @Test
    fun `최소 거리보다 짧으면 넘기지 않는다`() {
        assertEquals(0, MonthSwipe.monthDelta(dx = 0f, dy = 0f))
        assertEquals(0, MonthSwipe.monthDelta(dx = -30f, dy = 0f))
        assertEquals(0, MonthSwipe.monthDelta(dx = 49f, dy = 0f))
        // 경계값 그대로 50 은 넘긴다.
        assertEquals(1, MonthSwipe.monthDelta(dx = -50f, dy = 0f))
        assertEquals(-1, MonthSwipe.monthDelta(dx = 50f, dy = 0f))
    }

    /** 세로 이동이 커서 가로 우세(`|dx| > |dy| * 1.4`)가 아니면 넘기지 않는다 — 세로 스크롤에 맡긴다. */
    @Test
    fun `세로로 더 많이 움직이면 넘기지 않는다`() {
        assertEquals(0, MonthSwipe.monthDelta(dx = -60f, dy = 60f))
        // 60 <= 50 * 1.4 = 70 → 넘기지 않는다.
        assertEquals(0, MonthSwipe.monthDelta(dx = -60f, dy = 50f))
        // 71 > 50 * 1.4 = 70 → 넘긴다.
        assertEquals(1, MonthSwipe.monthDelta(dx = -71f, dy = 50f))
    }

    /** 처음 움직임으로 끄는 방향을 정한다 — 8 보다 작으면 아직 모르고(null), 가로가 클 때만 X. */
    @Test
    fun `처음 움직임으로 방향을 정한다`() {
        assertNull(MonthSwipe.axis(dx = 3f, dy = 2f))
        assertNull(MonthSwipe.axis(dx = -7.9f, dy = 0f))
        assertEquals(MonthSwipe.Axis.X, MonthSwipe.axis(dx = 8f, dy = 0f))
        assertEquals(MonthSwipe.Axis.Y, MonthSwipe.axis(dx = 0f, dy = -8f))
        assertEquals(MonthSwipe.Axis.X, MonthSwipe.axis(dx = -20f, dy = 10f))
        // 같은 크기(대각선)는 세로로 본다 — 달을 넘기지 않는 쪽으로 안전하게.
        assertEquals(MonthSwipe.Axis.Y, MonthSwipe.axis(dx = 15f, dy = 15f))
    }

    /** 화면 좌우 가장자리(20) 안에서 시작한 터치는 무시한다 — 뒤로가기 제스처를 빼앗지 않는다. */
    @Test
    fun `가장자리에서 시작한 터치는 무시한다`() {
        // 폭 360dp 화면 기준.
        assertTrue(MonthSwipe.isEdgeStart(x = 0f, width = 360f))
        assertTrue(MonthSwipe.isEdgeStart(x = 20f, width = 360f))
        assertTrue(MonthSwipe.isEdgeStart(x = 340f, width = 360f))
        assertTrue(MonthSwipe.isEdgeStart(x = 360f, width = 360f))
        assertFalse(MonthSwipe.isEdgeStart(x = 20.1f, width = 360f))
        assertFalse(MonthSwipe.isEdgeStart(x = 180f, width = 360f))
        assertFalse(MonthSwipe.isEdgeStart(x = 339.9f, width = 360f))
        // 폭을 모르면(0) 가장자리로 치지 않는다.
        assertFalse(MonthSwipe.isEdgeStart(x = 0f, width = 0f))
    }

    /** 기준값을 바꾸면 그 값으로 판단한다(화면·테스트가 같은 규칙을 쓴다). */
    @Test
    fun `기준값을 바꾸면 그 값으로 판단한다`() {
        assertEquals(0, MonthSwipe.monthDelta(dx = -40f, dy = 0f, minDistance = 80f))
        assertEquals(1, MonthSwipe.monthDelta(dx = -40f, dy = 0f, minDistance = 30f))
        assertTrue(MonthSwipe.isEdgeStart(x = 30f, width = 360f, edge = 30f))
        assertEquals(MonthSwipe.Axis.X, MonthSwipe.axis(dx = 5f, dy = 0f, slop = 4f))
    }
}
