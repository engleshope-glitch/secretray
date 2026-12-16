package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 백그라운드 동기화 주기·등록 규칙.
 *
 * 사용자 피드백으로 15분 → **30분**으로 늘린 값이 실제로 등록에 쓰이는지,
 * 로그인/로그아웃에 따라 등록·취소가 갈리는지 확인한다.
 */
class BackgroundSyncPolicyTest {

    @Test
    fun `주기는 30분이다`() {
        assertEquals(30L, BackgroundSyncPolicy.INTERVAL_MINUTES)
        assertEquals(30L, BackgroundSyncPolicy.intervalMinutes())
    }

    @Test
    fun `주기는 WorkManager 최소 주기 15분보다 짧아지지 않는다`() {
        assertEquals(15L, BackgroundSyncPolicy.MIN_INTERVAL_MINUTES)
        assertTrue(BackgroundSyncPolicy.intervalMinutes() >= BackgroundSyncPolicy.MIN_INTERVAL_MINUTES)
    }

    @Test
    fun `로그인하면 등록하고 로그아웃하면 취소한다`() {
        assertEquals(BackgroundSyncPolicy.Schedule.REGISTER, BackgroundSyncPolicy.scheduleFor(true))
        assertEquals(BackgroundSyncPolicy.Schedule.CANCEL, BackgroundSyncPolicy.scheduleFor(false))
    }

    @Test
    fun `위젯 새로고침은 로그인했을 때만 서버 동기화를 먼저 한다`() {
        assertTrue(BackgroundSyncPolicy.refreshSyncFirst(true))
        assertFalse(BackgroundSyncPolicy.refreshSyncFirst(false))
    }

    @Test
    fun `새로고침 동기화 대기는 방송 한도 10초 안에서 끝난다`() {
        assertTrue(BackgroundSyncPolicy.REFRESH_SYNC_TIMEOUT_MS > 0)
        assertTrue(BackgroundSyncPolicy.REFRESH_SYNC_TIMEOUT_MS < BackgroundSyncPolicy.BROADCAST_LIMIT_MS)
        assertEquals(10_000L, BackgroundSyncPolicy.BROADCAST_LIMIT_MS)
    }

    @Test
    fun `고유 작업 이름은 비어 있지 않고 고정돼 있다`() {
        assertEquals("todo-periodic-sync", BackgroundSyncPolicy.UNIQUE_WORK_NAME)
    }

    @Test
    fun `재시도 간격은 WorkManager 최소 백오프 10분이다`() {
        assertEquals(10L, BackgroundSyncPolicy.BACKOFF_MINUTES)
    }
}
