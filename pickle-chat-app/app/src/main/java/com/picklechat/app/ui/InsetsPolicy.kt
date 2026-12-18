package com.picklechat.app.ui

import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat

/**
 * 화면 인셋(상태 바 · 내비게이션 바 · 키보드)을 **한 번만** 적용하기 위한 규칙.
 *
 * - 위쪽: 상태 바 높이만큼 웹뷰를 내린다(단톡방 헤더가 상태 바에 가리지 않게).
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

    /**
     * 웹뷰(페이지)로 내려보낼 인셋. 상태 바·내비게이션 바·컷아웃은 앱이 직접 패딩과
     * `--safe-b`/`--safe-t` CSS 값으로 처리하므로, 웹뷰에는 0으로 내려 이중 적용을 막는다.
     *
     * Android 15 edge-to-edge 에서는 WebView 가 받은 인셋을 `env(safe-area-inset-*)` 로
     * 웹페이지에 넘기므로, 패딩을 적용한 뒤 그대로 내려보내면 상태 바 높이만큼 여백이 두 번 생긴다.
     * 키보드(ime) 인셋은 그대로 둔다.
     */
    fun withoutSystemBars(insets: WindowInsetsCompat): WindowInsetsCompat =
        WindowInsetsCompat.Builder(insets)
            .setInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
                Insets.NONE,
            )
            .build()

    private fun isKeyboardVisible(imeBottom: Int, navBottom: Int): Boolean = imeBottom > navBottom
}
