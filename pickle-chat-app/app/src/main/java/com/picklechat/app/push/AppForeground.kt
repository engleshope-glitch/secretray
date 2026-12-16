package com.picklechat.app.push

/**
 * 단톡방 화면이 지금 눈에 보이는 상태인가.
 *
 * 앱을 보고 있는 동안은 웹앱이 이미 새 글을 받아 화면에 붙이므로 알림을 띄우지 않는다
 * (알림은 앱 밖에 있을 때 온 글에만 — 기존 15분 확인 방식과 같은 규칙).
 */
object AppForeground {

    @Volatile
    var visible: Boolean = false
        private set

    fun onStart() {
        visible = true
    }

    fun onStop() {
        visible = false
    }
}
