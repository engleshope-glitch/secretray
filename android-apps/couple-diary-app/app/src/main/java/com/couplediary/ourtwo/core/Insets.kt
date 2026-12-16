package com.couplediary.ourtwo.core

/**
 * 화면 인셋 → WebView 안에서 쓸 값. 순수 계산만 한다(단위 시험 가능).
 *
 * v1.1.3 부터 앱은 WebView 를 화면 **아래 끝까지** 늘려 두고, 내비게이션 바가 차지하는 높이를
 * CSS 변수(`--app-bottom-inset`)로 웹앱에 넘긴다. 웹앱의 하단 탭 바·모달은 그만큼만 비워 두므로
 * 탭 바 배경이 화면 끝까지 이어지고 아이콘은 제스처 바 위에 앉는다.
 * (앱이 WebView 를 띄워 두면 `env(safe-area-inset-bottom)` 은 WebView 안에서 0 이 된다.)
 */
object Insets {

    /**
     * 물리 px 인셋을 **CSS px** 로 바꾼다.
     * WebView 의 devicePixelRatio 는 `displayMetrics.density` 와 같으므로 그 값으로 나눈다.
     * (예: 밀도 3.0 기기의 내비게이션 바 72px → CSS 24px)
     */
    fun cssPx(physicalPx: Int, density: Float): Int {
        if (physicalPx <= 0) return 0
        val scale = if (density > 0f) density else 1f
        return Math.round(physicalPx / scale)
    }

    /**
     * WebView 아래 여백(물리 px) — 키보드가 열렸을 때만 IME 높이만큼 띄우고,
     * 평소에는 0 으로 두어 탭 바가 화면 최하단까지 닿게 한다.
     */
    fun bottomPadding(imeBottom: Int, keyboardVisible: Boolean): Int =
        if (keyboardVisible) maxOf(0, imeBottom) else 0
}
