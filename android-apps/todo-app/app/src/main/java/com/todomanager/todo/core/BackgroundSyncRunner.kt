package com.todomanager.todo.core

import kotlinx.coroutines.CancellationException

/**
 * 백그라운드 주기 작업(`work/TodoSyncWorker`)이 한 번 도는 동안의 판단.
 *
 * - 로그인하지 않았으면 아무것도 하지 않고 성공으로 끝낸다(불필요한 재시도 금지).
 * - 네트워크가 없거나 일시 오류면 **다시 시도**한다(WorkManager 가 지수 간격으로 미룬다).
 * - 성공하면 성공으로 끝내고, 다음 주기에 다시 돈다.
 *
 * 안드로이드 클래스에 기대지 않아 `runTest` 로 그대로 검증한다.
 */
object BackgroundSyncRunner {

    enum class Outcome {
        /** 로그인하지 않아 건너뜀(작업은 성공으로 끝낸다). */
        SKIPPED,

        /** 서버와 맞췄다(바뀐 내용이 있으면 저장소가 위젯도 다시 그린다). */
        SYNCED,

        /** 지금은 못 맞췄다 — 다음 기회에 다시 시도한다. */
        RETRY,
    }

    data class Result(val outcome: Outcome, val detail: String = "")

    suspend fun run(
        loggedIn: Boolean,
        sync: suspend () -> SyncOutcome,
    ): Result {
        if (!loggedIn) {
            return Result(Outcome.SKIPPED, "로그인하지 않아 백그라운드 동기화를 건너뜀")
        }
        val outcome = try {
            sync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result(Outcome.RETRY, e.message ?: e.javaClass.simpleName)
        }
        return when (outcome) {
            SyncOutcome.SYNCED -> Result(Outcome.SYNCED)
            SyncOutcome.SKIPPED -> Result(Outcome.SKIPPED, "로그인 정보가 없어 건너뜀")
            SyncOutcome.OFFLINE -> Result(Outcome.RETRY, "네트워크가 없어 다음 주기에 다시 시도")
            SyncOutcome.FAILED -> Result(Outcome.RETRY, "동기화에 실패해 다음 주기에 다시 시도")
        }
    }
}
