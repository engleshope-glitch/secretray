package com.submaterialinventory.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 상태 바·내비게이션 바·키보드 인셋이 두 번 들어가지 않는지 지키는 규칙. */
class InsetsPolicyTest {

    private val density = 2.625f          // 420dpi 급 국내 기기(FHD+)
    private val navBottom = 126           // 48dp
    private val keyboard = 700            // 267dp 정도 올라온 키보드

    @Test
    fun `키보드가 없으면 웹뷰 아래 패딩은 0`() {
        assertEquals(0, InsetsPolicy.webViewBottomPadding(imeBottom = 0, navBottom = navBottom))
    }

    @Test
    fun `키보드가 없으면 페이지가 내비게이션 바 높이만큼만 비운다`() {
        assertEquals(48, InsetsPolicy.pageSafeAreaBottom(density, imeBottom = 0, navBottom = navBottom))
    }

    @Test
    fun `키보드가 올라오면 웹뷰가 키보드 위까지만 줄고 페이지 안전영역은 0`() {
        assertEquals(keyboard, InsetsPolicy.webViewBottomPadding(keyboard, navBottom))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(density, keyboard, navBottom))
    }

    @Test
    fun `두 값이 동시에 0보다 커지지 않는다`() {
        listOf(0, 63, 126, 300, 700, 1200).forEach { ime ->
            listOf(0, 63, 126).forEach { nav ->
                val native = InsetsPolicy.webViewBottomPadding(ime, nav)
                val page = InsetsPolicy.pageSafeAreaBottom(density, ime, nav)
                assert(native == 0 || page == 0) { "ime=$ime nav=$nav" }
            }
        }
    }

    @Test
    fun `제스처 내비게이션이면 아무 여백도 더하지 않는다`() {
        assertEquals(0, InsetsPolicy.webViewBottomPadding(0, 0))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(density, 0, 0))
    }

    @Test
    fun `화면 배율이 비정상이어도 0으로 떨어진다`() {
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(0f, 0, navBottom))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(-1f, 0, navBottom))
    }

    @Test
    fun `키보드가 내비게이션 바보다 작으면 키보드로 보지 않는다`() {
        assertEquals(0, InsetsPolicy.webViewBottomPadding(60, navBottom))
        assertEquals(48, InsetsPolicy.pageSafeAreaBottom(density, 60, navBottom))
    }

    @Test
    fun `상태 바 높이만큼 위를 비운다`() {
        assertEquals(63, InsetsPolicy.topPadding(63))
        assertEquals(0, InsetsPolicy.topPadding(0))
        assertEquals(0, InsetsPolicy.topPadding(-5))
    }
}
