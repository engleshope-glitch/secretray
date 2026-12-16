package com.todomanager.todo.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 `↻` 새로고침 — 서버 동기화를 먼저 하고 위젯을 다시 그리되,
 * 오프라인·오류에도 위젯은 반드시 그려진다(기기에 저장된 할 일로).
 */
class WidgetRefreshTest {

    @Test
    fun `로그인 상태면 서버 동기화가 끝난 뒤 위젯을 그린다`() = runTest {
        val steps = mutableListOf<String>()

        val result = WidgetRefresh.refresh(
            loggedIn = true,
            sync = {
                steps += "sync"
                SyncOutcome.SYNCED
            },
            render = { steps += "render" },
        )

        assertEquals(listOf("sync", "render"), steps)
        assertEquals(SyncOutcome.SYNCED, result.syncOutcome)
        assertTrue(result.rendered)
    }

    @Test
    fun `로그아웃 상태면 서버에 묻지 않고 기기 저장분만 그린다`() = runTest {
        var syncCalled = false
        var renderCalled = false

        val result = WidgetRefresh.refresh(
            loggedIn = false,
            sync = {
                syncCalled = true
                SyncOutcome.SYNCED
            },
            render = { renderCalled = true },
        )

        assertEquals(false, syncCalled)
        assertTrue(renderCalled)
        assertNull(result.syncOutcome)
        assertTrue(result.rendered)
    }

    @Test
    fun `오프라인이어도 위젯을 그린다`() = runTest {
        var renderCalled = false

        val result = WidgetRefresh.refresh(
            loggedIn = true,
            sync = { SyncOutcome.OFFLINE },
            render = { renderCalled = true },
        )

        assertTrue(renderCalled)
        assertEquals(SyncOutcome.OFFLINE, result.syncOutcome)
    }

    @Test
    fun `동기화가 예외로 끝나도 위젯을 그리고 예외를 밖으로 던지지 않는다`() = runTest {
        var renderCalled = false

        val result = WidgetRefresh.refresh(
            loggedIn = true,
            sync = { throw IllegalStateException("boom") },
            render = { renderCalled = true },
        )

        assertTrue(renderCalled)
        assertEquals(SyncOutcome.FAILED, result.syncOutcome)
        assertNotNull(result)
    }

    @Test
    fun `새로고침 결과는 네 가지 안내 중 하나로 알린다`() {
        assertEquals(WidgetRefresh.Notice.SYNCED, WidgetRefresh.notice(SyncOutcome.SYNCED))
        assertEquals(WidgetRefresh.Notice.OFFLINE, WidgetRefresh.notice(SyncOutcome.OFFLINE))
        assertEquals(WidgetRefresh.Notice.FAILED, WidgetRefresh.notice(SyncOutcome.FAILED))
        assertEquals(WidgetRefresh.Notice.LOGGED_OUT, WidgetRefresh.notice(SyncOutcome.SKIPPED))
        assertEquals(4, WidgetRefresh.Notice.values().size)
    }

    @Test
    fun `로그아웃 상태에서 누르면 먼저 로그인해 달라고 알린다`() {
        assertEquals(WidgetRefresh.Notice.LOGGED_OUT, WidgetRefresh.notice(null))
    }

    @Test
    fun `동기화가 오래 걸려도 결과를 받은 뒤 한 번만 그린다`() = runTest {
        var renders = 0

        WidgetRefresh.refresh(
            loggedIn = true,
            sync = { SyncOutcome.FAILED },
            render = { renders++ },
        )

        assertEquals(1, renders)
    }
}
