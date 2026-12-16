package com.carlog.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 화면 인셋 규칙 — 상태 바·내비게이션 바·키보드를 두 번 비우지 않는지. */
class InsetsPolicyTest {

    @Test
    fun keyboardOpenUsesImeHeightOnly() {
        assertEquals(900, InsetsPolicy.webViewBottomPadding(900, 60))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(2.5f, 900, 60))
    }

    @Test
    fun keyboardClosedKeepsWebViewFullHeightAndSafeArea() {
        assertEquals(0, InsetsPolicy.webViewBottomPadding(0, 60))
        assertEquals(24, InsetsPolicy.pageSafeAreaBottom(2.5f, 0, 60))
    }

    @Test
    fun noNavigationBarMeansNoSafeArea() {
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(2.0f, 0, 0))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(0f, 0, 60))
    }

    @Test
    fun statusBarPaddingIsNeverNegative() {
        assertEquals(0, InsetsPolicy.topPadding(-10))
        assertEquals(72, InsetsPolicy.topPadding(72))
    }

    @Test
    fun imeSmallerThanNavBarIsNotKeyboard() {
        assertEquals(0, InsetsPolicy.webViewBottomPadding(40, 60))
    }
}
