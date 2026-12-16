package com.memomanager.memo.widget

import androidx.work.PeriodicWorkRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위젯 · 백그라운드 동기화의 결정 로직 검증.
 * WorkManager 자체는 안드로이드 서비스라 여기서는 "무엇을 언제 부르는가"를 확인한다.
 */
class WidgetSyncTest {

    private val calls = mutableListOf<String>()
    private val toasts = mutableListOf<String>()
    private var nextResult = WidgetRefreshResult.SYNCED
    private var syncThrows: Exception? = null

    private fun widgetSync() = WidgetSync(
        schedulePeriodic = { calls += "schedule" },
        cancelPeriodic = { calls += "cancel" },
        syncNow = {
            calls += "sync"
            syncThrows?.let { throw it }
            nextResult
        },
        refreshWidget = { calls += "refresh" },
    )

    @Test
    fun `로그인하면 주기 동기화를 건다`() {
        widgetSync().onSignedIn()
        assertEquals(listOf("schedule"), calls)
    }

    @Test
    fun `로그아웃하면 주기 동기화를 취소하고 위젯을 다시 그린다`() {
        widgetSync().onSignedOut()
        assertEquals(listOf("cancel", "refresh"), calls)
    }

    @Test
    fun `위젯 새로고침은 서버 동기화 뒤에 위젯을 다시 그린다`() = runBlocking {
        val result = widgetSync().syncThenRefresh()
        // 순서가 중요하다 — 동기화가 먼저, 위젯 갱신이 나중.
        assertEquals(listOf("sync", "refresh"), calls)
        assertEquals(WidgetRefreshResult.SYNCED, result)
    }

    @Test
    fun `로그인 상태가 아니면 위젯만 다시 그리고 NOT_LOGGED_IN 을 돌려준다`() = runBlocking {
        nextResult = WidgetRefreshResult.NOT_LOGGED_IN
        val result = widgetSync().syncThenRefresh()
        assertEquals(listOf("sync", "refresh"), calls)
        assertEquals(WidgetRefreshResult.NOT_LOGGED_IN, result)
    }

    @Test
    fun `동기화가 예외를 던져도 위젯은 다시 그리고 예외는 밖으로 나가지 않는다`() = runBlocking {
        syncThrows = IllegalStateException("boom")
        val result = widgetSync().syncThenRefresh()
        assertEquals(listOf("sync", "refresh"), calls)
        assertEquals(WidgetRefreshResult.FAILED, result)
    }

    @Test
    fun `직접 누른 새로고침은 동기화·갱신 뒤 결과 문구를 한 번 알린다`() = runBlocking {
        nextResult = WidgetRefreshResult.SYNCED
        widgetSync().refreshFromWidget { toasts += it }
        assertEquals(listOf("sync", "refresh"), calls)
        assertEquals(listOf("동기화 완료"), toasts)
    }

    @Test
    fun `변경이 없으면 최신 상태예요 로 알린다`() = runBlocking {
        nextResult = WidgetRefreshResult.UP_TO_DATE
        widgetSync().refreshFromWidget { toasts += it }
        assertEquals(listOf("최신 상태예요"), toasts)
    }

    @Test
    fun `오프라인이면 오프라인 상태예요 로 알린다`() = runBlocking {
        nextResult = WidgetRefreshResult.OFFLINE
        widgetSync().refreshFromWidget { toasts += it }
        assertEquals(listOf("오프라인 상태예요"), toasts)
    }

    @Test
    fun `로그아웃 상태에서 누르면 먼저 로그인해 주세요 로 알린다`() = runBlocking {
        nextResult = WidgetRefreshResult.NOT_LOGGED_IN
        widgetSync().refreshFromWidget { toasts += it }
        assertEquals(listOf("먼저 로그인해 주세요"), toasts)
    }

    @Test
    fun `백그라운드 동기화는 토스트를 띄우지 않는다`() = runBlocking {
        // WorkManager 가 부르는 길(syncThenRefresh)은 문구를 넘길 곳이 없다.
        widgetSync().syncThenRefresh()
        assertTrue(toasts.isEmpty())
        assertEquals(listOf("sync", "refresh"), calls)
    }

    @Test
    fun `토스트를 못 띄워도 위젯 갱신은 끝난 상태다`() = runBlocking {
        val result = widgetSync().refreshFromWidget { throw IllegalStateException("no toast") }
        assertEquals(listOf("sync", "refresh"), calls)
        assertEquals(WidgetRefreshResult.SYNCED, result)
    }

    @Test
    fun `주기 작업은 30분 간격·네트워크 연결 조건이다`() {
        val spec = WidgetSyncScheduler.spec()
        assertEquals(30L, spec.intervalMinutes)
        assertTrue(spec.requiresNetwork)
        assertEquals("memo_widget_sync", WidgetSyncScheduler.WORK_NAME)
    }

    @Test
    fun `주기 작업 요청을 만들 수 있다`() {
        val request = WidgetSyncScheduler.buildRequest()
        assertNotNull(request.id)
        assertEquals(PeriodicWorkRequest::class.java, request.javaClass)
    }
}
