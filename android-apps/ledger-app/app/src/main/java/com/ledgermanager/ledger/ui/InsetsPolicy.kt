package com.ledgermanager.ledger.ui

/**
 * 아래쪽 시스템 인셋(내비게이션 바 · 키보드)을 **한 번만** 적용하기 위한 규칙.
 *
 * 예전(v1.0.0)에는 웹뷰를 담은 화면이 내비게이션 바 높이만큼 아래를 비우고,
 * 웹 페이지도 `env(safe-area-inset-bottom)` 으로 같은 높이를 또 비워서 탭 바가 위로 떴다.
 * (WebView 의 `env()` 는 웹뷰가 화면 어디에 놓였든 창 전체의 내비게이션 바 인셋을 돌려준다.)
 *
 * 지금은 아래쪽을 한 곳에서만 쓴다.
 * - 웹뷰(네이티브) 패딩 : 키보드가 올라왔을 때만 키보드 높이. 그 외에는 0(화면 끝까지 채운다).
 * - 웹 페이지(--safe-b) : 키보드가 없을 때만 내비게이션 바 높이(CSS px). 그 외에는 0.
 *
 * 그래서 탭 바는 내비게이션 바 바로 위에 8px 여백으로 붙고, 키보드가 올라오면
 * 키보드 위로 올라온다.
 */
object InsetsPolicy {

    /** 웹뷰 아래 패딩(px): 키보드가 내비게이션 바보다 높을 때만 키보드 높이, 아니면 0. */
    fun webViewBottomPadding(imeBottom: Int, navBottom: Int): Int =
        if (isKeyboardVisible(imeBottom, navBottom)) maxOf(imeBottom, 0) else 0

    /** 웹 페이지에 넘기는 하단 안전영역(CSS px): 키보드가 없을 때만 내비게이션 바 높이. */
    fun pageSafeAreaBottom(density: Float, imeBottom: Int, navBottom: Int): Int {
        if (isKeyboardVisible(imeBottom, navBottom)) return 0
        if (navBottom <= 0 || density <= 0f) return 0
        return Math.round(navBottom / density)
    }

    private fun isKeyboardVisible(imeBottom: Int, navBottom: Int): Boolean = imeBottom > navBottom
}
