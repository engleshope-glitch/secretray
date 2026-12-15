package com.picklechat.app.core

/**
 * 당겨서 새로고침을 시작해도 되는지 판단하는 규칙.
 *
 * 채팅 화면은 문서가 아니라 **대화 목록(`#feed`)** 이 스크롤된다. 그래서 WebView 자체의
 * 스크롤 위치(`canScrollVertically`)는 늘 0 이라 그대로 쓰면 대화 중간에서 아래로 끌어도
 * 새로고침이 걸린다. 페이지가 알려 준 '목록이 맨 위인가'를 함께 본다.
 */
object RefreshGate {

    /**
     * @param feedAtTop 페이지가 알려 준 대화 목록의 맨 위 여부(아직 모르면 true)
     * @param childCanScrollUp WebView 가 위로 더 스크롤할 수 있는가
     */
    fun canRefresh(feedAtTop: Boolean, childCanScrollUp: Boolean): Boolean =
        feedAtTop && !childCanScrollUp
}
