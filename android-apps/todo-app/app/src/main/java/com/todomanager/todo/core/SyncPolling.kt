package com.todomanager.todo.core

/**
 * 화면이 보이는 동안 클라우드를 확인하는 주기(v1.0.18).
 *
 * 실시간(WebSocket)이 붙어 있으면 새 변경은 그때 바로 당겨 오므로, 폴링은 **백업**으로만
 * 남긴다 — 15초 → 30초로 늘려 요청 수를 절반으로 줄인다(끊긴 것을 늦게 알아채는 대신).
 * 실시간이 아니면(연결 전·끊김·서버가 publication 을 안 켠 경우) 예전처럼 15초마다 확인한다.
 */
object SyncPolling {

    /** 실시간이 없을 때의 폴링 주기 — v1.0.17 과 같다. */
    const val FOREGROUND_MS = 15_000L

    /** 실시간이 살아 있을 때의 폴링 주기(백업). */
    const val LIVE_MS = 30_000L

    fun intervalMs(live: Boolean): Long = if (live) LIVE_MS else FOREGROUND_MS

    /** 지금 이 순간에 화면이 실시간 연결인지 — 상태 하나만 본다. */
    fun isLive(state: RealtimeState): Boolean = state == RealtimeState.LIVE
}

/** 실시간 연결 상태. 화면·위젯은 이 값으로 "실시간 / 폴링"을 구분해 보여 준다. */
enum class RealtimeState {
    /** 로그인 전이거나 화면이 뒤에 있어 연결하지 않음. */
    OFF,

    /** 붙는 중. */
    CONNECTING,

    /** 붙었고 이벤트를 받고 있음. */
    LIVE,

    /** 끊겨서 다시 붙어 보는 중(그동안은 폴링이 백업). 횟수 제한 없이 백오프로 계속 시도한다. */
    RETRYING;

    val label: String
        get() = when (this) {
            OFF -> "폴링"
            CONNECTING -> "실시간 연결 중"
            LIVE -> "실시간"
            RETRYING -> "실시간 재연결 중"
        }
}
