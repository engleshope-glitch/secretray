package com.todomanager.todo.work

import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import com.todomanager.todo.core.BackgroundSyncPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * WorkManager 에 실제로 넘기는 주기 작업의 모양 —
 * 30분 주기, 네트워크 연결 조건, 고유 이름 태그, 재시도 간격.
 *
 * (기기·에뮬레이터 없이 JVM 에서 `PeriodicWorkRequest` 를 만들어 그 값을 읽는다.
 *  예약을 실제로 돌리는 것은 WorkManager 엔진의 일이라 여기서는 등록 내용을 확인한다.)
 */
class TodoSyncSchedulerTest {

    private fun request(): PeriodicWorkRequest = TodoSyncScheduler.request()

    @Test
    fun `30분마다 도는 주기 작업을 만든다`() {
        val request = request()
        assertEquals(
            TimeUnit.MINUTES.toMillis(30),
            request.workSpecIntervalMillis(),
        )
    }

    @Test
    fun `네트워크가 연결됐을 때만 실행하도록 조건을 건다`() {
        assertEquals(NetworkType.CONNECTED, TodoSyncScheduler.constraints().requiredNetworkType)
        assertEquals(NetworkType.CONNECTED, request().specConstraints().requiredNetworkType)
    }

    @Test
    fun `고유 이름 태그가 붙어 하나만 남는다`() {
        assertTrue(request().tags.contains(BackgroundSyncPolicy.UNIQUE_WORK_NAME))
    }

    @Test
    fun `실패하면 10분부터 지수로 다시 시도한다`() {
        val spec = request().workSpec()
        assertEquals(
            TimeUnit.MINUTES.toMillis(BackgroundSyncPolicy.BACKOFF_MINUTES),
            spec.backoffDelayMillisLong(),
        )
    }

    // ------------------------- WorkSpec 값 읽기(공개 getter/필드) -------------------------

    private fun PeriodicWorkRequest.workSpec(): Any =
        javaClass.getMethod("getWorkSpec").invoke(this)

    private fun PeriodicWorkRequest.workSpecIntervalMillis(): Long {
        val spec = workSpec()
        val field = spec.javaClass.getDeclaredField("intervalDuration")
        field.isAccessible = true
        return field.getLong(spec)
    }

    private fun PeriodicWorkRequest.specConstraints(): androidx.work.Constraints {
        val field = workSpec().javaClass.getDeclaredField("constraints")
        field.isAccessible = true
        return field.get(workSpec()) as androidx.work.Constraints
    }

    private fun Any.backoffDelayMillisLong(): Long {
        val field = javaClass.getDeclaredField("backoffDelayDuration")
        field.isAccessible = true
        return field.getLong(this)
    }
}
