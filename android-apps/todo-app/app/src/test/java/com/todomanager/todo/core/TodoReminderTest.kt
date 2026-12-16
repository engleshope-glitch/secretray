package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** v1.0.12 마감 알림 — 언제 울릴지 계산과 알림 문구. */
class TodoReminderTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")

    private fun millis(y: Int, m: Int, d: Int, h: Int = 10, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `마감 10분 전 - 시간 마감`() {
        val due = TodoDue(LocalDate.of(2026, 12, 20), LocalTime.of(14, 30), remind = TodoRemind.Before(10))
        assertEquals(
            millis(2026, 12, 20, 14, 20),
            TodoReminderPlan.triggerAt(due, zone)!!.toEpochMilli(),
        )
    }

    @Test
    fun `1시간 전·하루 전`() {
        val due = TodoDue(LocalDate.of(2026, 12, 20), LocalTime.of(9, 0), remind = TodoRemind.Before(60))
        assertEquals(millis(2026, 12, 20, 8, 0), TodoReminderPlan.triggerAt(due, zone)!!.toEpochMilli())
        val day = due.copy(remind = TodoRemind.Before(1440))
        assertEquals(millis(2026, 12, 19, 9, 0), TodoReminderPlan.triggerAt(day, zone)!!.toEpochMilli())
    }

    @Test
    fun `하루 종일 마감은 그날 9시를 기준으로 센다`() {
        val due = TodoDue(LocalDate.of(2026, 12, 20), remind = TodoRemind.Before(60))
        assertEquals(millis(2026, 12, 20, 8, 0), TodoReminderPlan.triggerAt(due, zone)!!.toEpochMilli())
        val at = due.copy(remind = TodoRemind.At(LocalTime.of(18, 0)))
        assertEquals(millis(2026, 12, 20, 18, 0), TodoReminderPlan.triggerAt(at, zone)!!.toEpochMilli())
    }

    @Test
    fun `알림 설정이 없으면 예약하지 않는다`() {
        assertNull(TodoReminderPlan.triggerAt(TodoDue(LocalDate.of(2026, 12, 20), LocalTime.of(14, 30)), zone))
        assertNull(TodoReminderPlan.triggerMillis(null, millis(2026, 12, 16)))
    }

    @Test
    fun `이미 지난 알림은 예약하지 않는다`() {
        val past = TodoDue(LocalDate.of(2026, 12, 1), LocalTime.of(9, 0), remind = TodoRemind.Before(10))
        assertNull(TodoReminderPlan.triggerMillis(past, millis(2026, 12, 16)))
        val future = TodoDue(LocalDate.of(2026, 12, 20), LocalTime.of(9, 0), remind = TodoRemind.Before(10))
        assertEquals(millis(2026, 12, 20, 8, 50), TodoReminderPlan.triggerMillis(future, millis(2026, 12, 16)))
    }

    @Test
    fun `알림 문구 - 오늘·내일·며칠 뒤·기한 지남`() {
        val now = millis(2026, 12, 16, 10, 0)
        assertEquals(
            "오늘 14:30 마감",
            TodoReminderPlan.phrase(TodoDue(LocalDate.of(2026, 12, 16), LocalTime.of(14, 30)), now, zone),
        )
        assertEquals("오늘 마감", TodoReminderPlan.phrase(TodoDue(LocalDate.of(2026, 12, 16)), now, zone))
        assertEquals("내일 09:00 마감", TodoReminderPlan.phrase(TodoDue(LocalDate.of(2026, 12, 17), LocalTime.of(9, 0)), now, zone))
        assertEquals("내일 마감", TodoReminderPlan.phrase(TodoDue(LocalDate.of(2026, 12, 17)), now, zone))
        assertEquals("3일 뒤 마감", TodoReminderPlan.phrase(TodoDue(LocalDate.of(2026, 12, 19)), now, zone))
        assertEquals("12.28 마감", TodoReminderPlan.phrase(TodoDue(LocalDate.of(2026, 12, 28)), now, zone))
        assertEquals("기한이 지났어요", TodoReminderPlan.phrase(TodoDue(LocalDate.of(2026, 12, 15)), now, zone))
    }
}
