package com.couplediary.ourtwo.core

/**
 * 뒤로 가기 한 번을 어디로 보낼지 정하는 규칙.
 *
 * 순서: 웹이 연 모달/시트를 닫을 수 있으면 웹에 맡기고 → 웹 히스토리가 있으면 뒤로 →
 * 앱을 나갈 차례면 "한 번 더 누르면 종료" 안내를 한 번 보여 준 뒤 종료한다.
 */
object BackStep {

    /** 종료 안내를 보여 준 뒤 이 시간 안에 다시 누르면 종료한다. */
    const val EXIT_HINT_MS = 2000L

    enum class Action { WEB, HISTORY, EXIT_HINT, FINISH }

    fun decide(
        webHandled: Boolean,
        canGoBack: Boolean,
        lastHintAt: Long,
        now: Long,
    ): Action = when {
        webHandled -> Action.WEB
        canGoBack -> Action.HISTORY
        lastHintAt > 0 && now - lastHintAt <= EXIT_HINT_MS -> Action.FINISH
        else -> Action.EXIT_HINT
    }
}
