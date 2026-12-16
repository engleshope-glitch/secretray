package com.todomanager.todo.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 백그라운드 작업의 한 번 실행 판단 —
 * 로그인 안 했으면 건너뛰고, 성공은 성공으로, 네트워크·오류는 다음 기회에 다시.
 */
class BackgroundSyncRunnerTest {

    @Test
    fun `로그인하지 않았으면 동기화를 부르지 않고 성공으로 끝낸다`() = runTest {
        var called = false

        val result = BackgroundSyncRunner.run(
            loggedIn = false,
            sync = {
                called = true
                SyncOutcome.SYNCED
            },
        )

        assertFalse(called)
        assertEquals(BackgroundSyncRunner.Outcome.SKIPPED, result.outcome)
    }

    @Test
    fun `서버와 맞췄으면 성공이다`() = runTest {
        var called = false

        val result = BackgroundSyncRunner.run(
            loggedIn = true,
            sync = {
                called = true
                SyncOutcome.SYNCED
            },
        )

        assertTrue(called)
        assertEquals(BackgroundSyncRunner.Outcome.SYNCED, result.outcome)
    }

    @Test
    fun `네트워크가 없으면 다음 기회에 다시 시도한다`() = runTest {
        val result = BackgroundSyncRunner.run(
            loggedIn = true,
            sync = { SyncOutcome.OFFLINE },
        )

        assertEquals(BackgroundSyncRunner.Outcome.RETRY, result.outcome)
        assertTrue(result.detail.isNotBlank())
    }

    @Test
    fun `서버 오류도 다시 시도한다`() = runTest {
        val result = BackgroundSyncRunner.run(
            loggedIn = true,
            sync = { SyncOutcome.FAILED },
        )

        assertEquals(BackgroundSyncRunner.Outcome.RETRY, result.outcome)
    }

    @Test
    fun `동기화가 예외를 던져도 작업이 죽지 않고 다시 시도로 끝난다`() = runTest {
        val result = BackgroundSyncRunner.run(
            loggedIn = true,
            sync = { throw IllegalStateException("socket closed") },
        )

        assertEquals(BackgroundSyncRunner.Outcome.RETRY, result.outcome)
        assertEquals("socket closed", result.detail)
    }

    @Test
    fun `작업 취소는 그대로 전파한다`() = runTest {
        var thrown = false
        try {
            BackgroundSyncRunner.run(
                loggedIn = true,
                sync = { throw CancellationException("cancel") },
            )
        } catch (e: CancellationException) {
            thrown = true
        }

        assertTrue(thrown)
    }

    @Test
    fun `세션이 사라졌으면 건너뛴다`() = runTest {
        val result = BackgroundSyncRunner.run(
            loggedIn = true,
            sync = { SyncOutcome.SKIPPED },
        )

        assertEquals(BackgroundSyncRunner.Outcome.SKIPPED, result.outcome)
    }
}
