package com.picklechat.app.ui

import android.content.Context
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.picklechat.app.core.RefreshGate

/**
 * 당겨서 새로고침 — 대화 목록이 **맨 위일 때만** 반응한다.
 *
 * 채팅 화면은 문서가 아니라 대화 목록이 스크롤되어 WebView 의 스크롤 위치가 늘 0 이다.
 * 그대로 두면 대화 중간에서 아래로 끌어도 새로고침이 걸리므로, 페이지가 알려 준
 * '목록이 맨 위인가'를 [RefreshGate] 로 함께 본다.
 */
class ChatSwipeRefresh(
    context: Context,
    private val feedAtTop: () -> Boolean,
) : SwipeRefreshLayout(context) {

    override fun canChildScrollUp(): Boolean {
        val childScrollUp = childCount > 0 && getChildAt(0).canScrollVertically(-1)
        return !RefreshGate.canRefresh(feedAtTop(), childScrollUp)
    }
}
