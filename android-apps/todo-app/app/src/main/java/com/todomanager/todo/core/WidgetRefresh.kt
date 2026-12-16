package com.todomanager.todo.core

import kotlinx.coroutines.CancellationException

/**
 * 위젯 `↻` 새로고침 순서 — ①(로그인했으면) 서버와 맞추고 ②그다음 위젯을 다시 그린다.
 *
 * 오프라인이거나 오류가 나도 **반드시 위젯을 다시 그린다**. 기기에 저장된 할 일이 이미
 * 있으므로 위젯이 비거나 사라지지 않는다(서버 동기화는 다음 기회에 다시).
 *
 * 안드로이드 클래스에 기대지 않아 단위 테스트로 순서·오프라인 안전성을 그대로 확인한다.
 */
object WidgetRefresh {

    data class Result(
        /** 서버 동기화를 시도했으면 그 결과, 로그아웃 상태라 시도하지 않았으면 null. */
        val syncOutcome: SyncOutcome?,
        /** 위젯을 다시 그렸는지(항상 true — 예외로 끝나도 그린다). */
        val rendered: Boolean,
    )

    /** `↻` 를 누른 뒤 사용자에게 보여 줄 짧은 안내(토스트). 문구는 화면이 문자열 자원으로 고른다. */
    enum class Notice { LOGGED_OUT, SYNCED, OFFLINE, FAILED }

    /**
     * 동기화 결과 → 안내 종류.
     * 로그아웃 상태([outcome] 이 null)나 세션이 사라진 경우은 "먼저 로그인해 주세요" 로 모은다.
     */
    fun notice(outcome: SyncOutcome?): Notice = when (outcome) {
        null, SyncOutcome.SKIPPED -> Notice.LOGGED_OUT
        SyncOutcome.SYNCED -> Notice.SYNCED
        SyncOutcome.OFFLINE -> Notice.OFFLINE
        SyncOutcome.FAILED -> Notice.FAILED
    }

    /**
     * [sync] 는 정해진 시간만 기다리는 동기화, [render] 는 위젯 다시 그리기.
     * 어떤 예외가 나도 [render] 는 한 번 실행되고, 예외는 밖으로 던지지 않는다.
     */
    suspend fun refresh(
        loggedIn: Boolean,
        sync: suspend () -> SyncOutcome,
        render: () -> Unit,
    ): Result {
        var outcome: SyncOutcome? = null
        if (BackgroundSyncPolicy.refreshSyncFirst(loggedIn)) {
            outcome = try {
                sync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncOutcome.FAILED
            }
        }
        render()
        return Result(syncOutcome = outcome, rendered = true)
    }
}
