package com.submaterialinventory.app.ui

/**
 * 화면 인셋(상태 바 · 내비게이션 바 · 키보드)을 **한 번만** 적용하기 위한 규칙.
 *
 * - 위쪽: 상태 바 높이만큼 웹뷰를 내린다(상단 바가 상태 바에 가리지 않게).
 * - 아래쪽: 키보드가 올라오면 웹뷰를 키보드 위까지만 줄이고, 그 외에는 화면 끝까지 채운 뒤
 *   페이지가 `--safe-b` 로 내비게이션 바 높이만큼 비운다. 두 곳에서 동시에 비우지 않는다.
 */
object InsetsPolicy {

    /** 웹뷰 아래 패딩(px): 키보드가 내비게이션 바보다 높을 때만 키보드 높이, 아니면 0. */
    fun webViewBottomPadding(imeBottom: Int, navBottom: Int): Int =
        if (isKeyboardVisible(imeBottom, navBottom)) maxOf(imeBottom, 0) else 0

    /** 페이지에 넘기는 하단 안전영역(CSS px): 키보드가 없을 때만 내비게이션 바 높이. */
    fun pageSafeAreaBottom(density: Float, imeBottom: Int, navBottom: Int): Int {
        if (isKeyboardVisible(imeBottom, navBottom)) return 0
        if (navBottom <= 0 || density <= 0f) return 0
        return Math.round(navBottom / density)
    }

    /** 위쪽 여백(px): 상태 바·컷아웃 높이. */
    fun topPadding(statusTop: Int): Int = maxOf(statusTop, 0)

    private fun isKeyboardVisible(imeBottom: Int, navBottom: Int): Boolean = imeBottom > navBottom
}
