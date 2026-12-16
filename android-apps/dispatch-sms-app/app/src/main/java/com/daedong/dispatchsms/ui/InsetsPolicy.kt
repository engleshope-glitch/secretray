package com.daedong.dispatchsms.ui

/**
 * 아래쪽 시스템 인셋(내비게이션 바 · 키보드)을 **한 번만** 적용하기 위한 규칙.
 *
 * v1.0.1 까지의 배치:
 * - `Scaffold` 가 `contentWindowInsets`(systemBars)로 아래를 한 번 비웠고,
 * - `bottomBar` 의 50dp 탭 바가 `navigationBarsPadding()` 으로 또 한 번 비웠으며,
 * - 본문 `Box` 가 `imePadding()` 으로 키보드 높이를 또 비웠다.
 *
 * 그래서 키보드가 올라오면 창은 그대로인데(edge-to-edge) 탭 바는 키보드 뒤로 사라지고
 * 본문만 키보드 높이만큼 올라가, `[복사 / 저장 / 문자 앱 열기]` 바 아래에
 * **탭 바 높이(50dp) + 내비게이션 바 높이** 만큼의 흰 여백이 남았다.
 *
 * 지금의 규칙(아래쪽은 한 곳에서만 쓴다):
 * - 키보드가 없을 때 : 탭 바가 `navigationBarsPadding()` 으로 내비게이션 바만 비운다.
 * - 키보드가 있을 때 : 탭 바를 **숨기고**, 본문 `Box` 가 `imePadding()` 으로 키보드만 비운다.
 *   (`Scaffold` 의 `contentWindowInsets` 에서는 위·아래를 뺐다.)
 *
 * 그래서 키보드가 올라오면 액션 바가 키보드 바로 위에 붙고, 내려가면
 * 액션 바 + 50dp 탭 바가 원래대로 놓인다.
 */
object InsetsPolicy {

    /**
     * 키보드가 올라왔는지.
     *
     * `ime` 인셋이 내비게이션 바보다 클 때만 키보드로 봅니다. Android 10 이하에서는
     * 키보드가 없어도 `ime` 가 내비게이션 바 높이로 보고되는 경우가 있어,
     * "0보다 큰가" 대신 "내비게이션 바보다 큰가"로 판단합니다.
     */
    fun isKeyboardVisible(imeBottom: Int, navigationBarBottom: Int): Boolean =
        imeBottom > navigationBarBottom

    /** 하단 50dp 탭 바를 그릴지. 키보드가 올라오면 숨겨서 액션 바가 키보드에 붙게 한다. */
    fun tabBarVisible(imeBottom: Int, navigationBarBottom: Int): Boolean =
        !isKeyboardVisible(imeBottom, navigationBarBottom)
}
