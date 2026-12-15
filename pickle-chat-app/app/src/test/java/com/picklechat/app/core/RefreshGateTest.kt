package com.picklechat.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshGateTest {

    @Test
    fun `대화 목록이 맨 위이고 더 올릴 것이 없을 때만 새로고침`() {
        assertTrue(RefreshGate.canRefresh(feedAtTop = true, childCanScrollUp = false))
    }

    @Test
    fun `대화 중간에서는 당겨도 새로고침하지 않는다`() {
        assertFalse(RefreshGate.canRefresh(feedAtTop = false, childCanScrollUp = false))
    }

    @Test
    fun `페이지가 위로 더 스크롤할 수 있으면 새로고침하지 않는다`() {
        assertFalse(RefreshGate.canRefresh(feedAtTop = true, childCanScrollUp = true))
    }

    @Test
    fun `둘 다 아니면 새로고침하지 않는다`() {
        assertFalse(RefreshGate.canRefresh(feedAtTop = false, childCanScrollUp = true))
    }
}
