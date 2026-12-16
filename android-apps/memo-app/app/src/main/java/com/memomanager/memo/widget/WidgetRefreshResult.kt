package com.memomanager.memo.widget

/**
 * 위젯 `↻` 를 **사용자가 직접** 눌렀을 때의 결과.
 *
 * 백그라운드(WorkManager 30분) 동기화는 이 결과로 토스트를 띄우지 않는다 —
 * 사용자가 누르지 않았는데 화면에 알림이 뜨면 방해가 되기 때문이다.
 * 안드로이드에 기대지 않는 순수 코틀린이라 단위 테스트로 문구까지 확인한다.
 */
enum class WidgetRefreshResult {
    /** 서버와 맞췄고 새 내용을 받아 왔거나 이 기기 메모를 올렸다. */
    SYNCED,

    /** 서버와 이미 같다 — 바뀐 것이 없다. */
    UP_TO_DATE,

    /** 로그인하지 않아(또는 로그인이 만료되어) 서버와 맞출 수 없다. */
    NOT_LOGGED_IN,

    /** 네트워크가 없거나 서버에 닿지 못했다. */
    OFFLINE,

    /** 그 밖의 오류(서버 오류 등). */
    FAILED,
}

/**
 * [WidgetRefreshResult] → 사용자에게 보여 줄 짧은 문구.
 *
 * 위젯 `↻` 는 화면이 따로 없으므로 결과를 토스트 한 줄로만 알린다.
 */
object WidgetRefreshMessages {

    const val SYNCED = "동기화 완료"
    const val UP_TO_DATE = "최신 상태예요"
    const val NOT_LOGGED_IN = "먼저 로그인해 주세요"
    const val OFFLINE = "오프라인 상태예요"
    const val FAILED = "동기화에 실패했어요"

    fun textFor(result: WidgetRefreshResult): String = when (result) {
        WidgetRefreshResult.SYNCED -> SYNCED
        WidgetRefreshResult.UP_TO_DATE -> UP_TO_DATE
        WidgetRefreshResult.NOT_LOGGED_IN -> NOT_LOGGED_IN
        WidgetRefreshResult.OFFLINE -> OFFLINE
        WidgetRefreshResult.FAILED -> FAILED
    }
}
