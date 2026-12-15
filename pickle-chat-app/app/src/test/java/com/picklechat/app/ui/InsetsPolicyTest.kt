package com.picklechat.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class InsetsPolicyTest {

    private val density = 2.75f // 갤럭시 S23 계열 밀도

    @Test
    fun `키보드가 없으면 아래 패딩 없이 페이지가 안전영역을 비운다`() {
        assertEquals(0, InsetsPolicy.webViewBottomPadding(imeBottom = 0, navBottom = 63))
        assertEquals(23, InsetsPolicy.pageSafeAreaBottom(density, imeBottom = 0, navBottom = 63))
    }

    @Test
    fun `키보드가 올라오면 키보드 높이만큼 줄이고 페이지 안전영역은 0`() {
        assertEquals(800, InsetsPolicy.webViewBottomPadding(imeBottom = 800, navBottom = 63))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(density, imeBottom = 800, navBottom = 63))
    }

    @Test
    fun `키보드가 내비게이션 바보다 낮으면 키보드로 보지 않는다`() {
        assertEquals(0, InsetsPolicy.webViewBottomPadding(imeBottom = 40, navBottom = 63))
        assertEquals(23, InsetsPolicy.pageSafeAreaBottom(density, imeBottom = 40, navBottom = 63))
    }

    @Test
    fun `상태 바 높이만 위로 내린다`() {
        assertEquals(72, InsetsPolicy.topPadding(72))
        assertEquals(0, InsetsPolicy.topPadding(-1))
    }

    @Test
    fun `밀도가 0 이거나 안전영역이 없으면 0`() {
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(0f, 0, 63))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(density, 0, 0))
    }
}
