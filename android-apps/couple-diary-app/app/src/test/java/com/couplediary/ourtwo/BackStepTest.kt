package com.couplediary.ourtwo

import com.couplediary.ourtwo.core.BackStep
import org.junit.Assert.assertEquals
import org.junit.Test

class BackStepTest {

    @Test
    fun `웹이 닫을 것이 있으면 웹에 맡긴다`() {
        assertEquals(
            BackStep.Action.WEB,
            BackStep.decide(webHandled = true, canGoBack = true, lastHintAt = 0L, now = 1000L),
        )
    }

    @Test
    fun `웹 히스토리가 있으면 뒤로 간다`() {
        assertEquals(
            BackStep.Action.HISTORY,
            BackStep.decide(webHandled = false, canGoBack = true, lastHintAt = 0L, now = 1000L),
        )
    }

    @Test
    fun `처음 누르면 종료 안내`() {
        assertEquals(
            BackStep.Action.EXIT_HINT,
            BackStep.decide(webHandled = false, canGoBack = false, lastHintAt = 0L, now = 1000L),
        )
    }

    @Test
    fun `안내 뒤 2초 안에 다시 누르면 종료`() {
        assertEquals(
            BackStep.Action.FINISH,
            BackStep.decide(webHandled = false, canGoBack = false, lastHintAt = 1000L, now = 2000L),
        )
    }

    @Test
    fun `안내 뒤 2초가 지나면 다시 안내`() {
        assertEquals(
            BackStep.Action.EXIT_HINT,
            BackStep.decide(webHandled = false, canGoBack = false, lastHintAt = 1000L, now = 4001L),
        )
    }
}
