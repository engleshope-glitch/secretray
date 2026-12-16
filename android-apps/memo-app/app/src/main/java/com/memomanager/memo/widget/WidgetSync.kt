package com.memomanager.memo.widget

import kotlinx.coroutines.CancellationException

/**
 * 위젯과 서버 동기화를 잇는 결정 로직.
 *
 * 안드로이드에 기대지 않는 순수 코틀린이라 단위 테스트로 그대로 검증한다.
 * - 로그인하면 주기 동기화를 걸고, 로그아웃하면 취소한다.
 * - 위젯의 `↻` 나 백그라운드 작업은 **서버에서 먼저 받아 온 뒤** 위젯을 다시 그린다.
 *   동기화가 실패해도 위젯은 지금 기기에 있는 내용으로 다시 그린다.
 * - 토스트 문구는 **사용자가 `↻` 를 직접 눌렀을 때만** 넘긴다([refreshFromWidget]).
 *   백그라운드 작업은 [syncThenRefresh] 만 불러 조용히 지나간다.
 */
class WidgetSync(
    private val schedulePeriodic: () -> Unit,
    private val cancelPeriodic: () -> Unit,
    /** 서버 동기화. 로그인 상태가 아니면 [WidgetRefreshResult.NOT_LOGGED_IN]. */
    private val syncNow: suspend () -> WidgetRefreshResult,
    private val refreshWidget: () -> Unit,
) {

    /** 로그인했을 때: 주기 동기화를 건다(같은 작업은 WorkManager 가 KEEP 으로 하나만 유지). */
    fun onSignedIn() {
        runCatching { schedulePeriodic() }
    }

    /** 로그아웃했을 때: 주기 동기화를 취소하고 위젯을 기기 내용으로 다시 그린다. */
    fun onSignedOut() {
        runCatching { cancelPeriodic() }
        runCatching { refreshWidget() }
    }

    /**
     * 위젯 `↻` · 백그라운드 작업이 부르는 한 번의 동기화 + 위젯 갱신.
     * 토스트는 띄우지 않는다(백그라운드 30분 동기화가 이 길로 지나간다).
     */
    suspend fun syncThenRefresh(): WidgetRefreshResult {
        val result = try {
            syncNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 네트워크·서버 오류는 삼킨다. 위젯은 아래에서 기기 내용으로 다시 그린다.
            WidgetRefreshResult.FAILED
        }
        runCatching { refreshWidget() }
        return result
    }

    /**
     * 사용자가 위젯 `↻` 를 직접 눌렀을 때 — 동기화·위젯 갱신 뒤 결과 한 줄을 [showToast] 로 넘긴다.
     *
     * 문구를 넘기는 일이 실패해도(토스트를 못 띄우는 기기 등) 위젯 갱신은 이미 끝난 상태다.
     */
    suspend fun refreshFromWidget(showToast: (String) -> Unit): WidgetRefreshResult {
        val result = syncThenRefresh()
        runCatching { showToast(WidgetRefreshMessages.textFor(result)) }
        return result
    }
}
