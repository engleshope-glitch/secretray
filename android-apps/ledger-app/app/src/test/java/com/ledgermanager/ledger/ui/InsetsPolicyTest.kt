package com.ledgermanager.ledger.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v1.0.1 — 하단 탭 바 아래 두꺼운 여백 수정.
 * 내비게이션 바 인셋이 네이티브 패딩과 웹의 safe-area 로 두 번 들어가지 않는지 지키는 규칙.
 */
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
        // 126px / 2.625 = 48 CSS px — 딱 한 번만 적용된 값
        assertEquals(48, InsetsPolicy.pageSafeAreaBottom(density, imeBottom = 0, navBottom = navBottom))
    }

    @Test
    fun `키보드가 올라오면 웹뷰가 키보드 위까지만 줄고 페이지 안전영역은 0`() {
        assertEquals(keyboard, InsetsPolicy.webViewBottomPadding(keyboard, navBottom))
        assertEquals(0, InsetsPolicy.pageSafeAreaBottom(density, keyboard, navBottom))
    }

    @Test
    fun `두 값이 동시에 0보다 커지지 않는다`() {
        // 이중 적용 방지의 핵심 성질 — 어떤 조합에서도 아래쪽 여백은 한 곳에서만 생긴다.
        listOf(0, 63, 126, 300, 700, 1200).forEach { ime ->
            listOf(0, 63, 126).forEach { nav ->
                val native = InsetsPolicy.webViewBottomPadding(ime, nav)
                val page = InsetsPolicy.pageSafeAreaBottom(density, ime, nav)
                assert(native == 0 || page == 0) { "ime=$ime nav=$nav" }
            }
        }
    }

    @Test
    fun `제스처 내비게이션처럼 인셋이 0이면 아무 여백도 더하지 않는다`() {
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
}
