package com.couplediary.ourtwo.core

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 화면 인셋 → 웹앱 CSS 값.
 *
 * v1.1.3 부터 WebView 는 화면 아래 끝까지 늘어나고, 내비게이션 바 높이만
 * `--app-bottom-inset`(CSS px)으로 넘긴다. 단위를 틀리면 탭 바가 두 배로 뜨거나 글자가 가린다.
 */
class InsetsTest {

    @Test
    fun `물리 px 을 CSS px 로 나눈다`() {
        // 밀도 3.0 기기의 내비게이션 바 72px → CSS 24px.
        assertEquals(24, Insets.cssPx(72, 3f))
        assertEquals(9, Insets.cssPx(24, 2.75f))
        assertEquals(16, Insets.cssPx(24, 1.5f))
        assertEquals(48, Insets.cssPx(48, 1f))
    }

    @Test
    fun `0 이나 음수, 밀도를 모를 때도 값을 잃지 않는다`() {
        assertEquals(0, Insets.cssPx(0, 3f))
        assertEquals(0, Insets.cssPx(-10, 3f))
        assertEquals(10, Insets.cssPx(10, 0f))
        assertEquals(10, Insets.cssPx(10, -1f))
    }

    @Test
    fun `아래 여백은 키보드가 열렸을 때만 준다`() {
        // 평소에는 0 — 탭 바가 화면 최하단까지 닿는다.
        assertEquals(0, Insets.bottomPadding(800, keyboardVisible = false))
        // 키보드가 열리면 키보드 높이만큼 띄운다.
        assertEquals(800, Insets.bottomPadding(800, keyboardVisible = true))
        assertEquals(0, Insets.bottomPadding(-3, keyboardVisible = true))
    }
}
