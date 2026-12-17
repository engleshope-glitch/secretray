package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * v1.0.16 알림 — **알람 앱처럼 시:분 하나**로 고른 알림.
 *
 * 김진현님 요청(2026-12-17, 단톡방 id 586 · 588 · 589): `⏰` 창에서 시간 줄을 빼고
 * `"알람하듯이 분단위 조정으로 가자 시계처럼"`. 고른 시각이 **그날 그 분**에 그대로 울리는지,
 * 예전 저장분(`before`)이 화면에서 몇 시로 보이고 확인하면 `at` 으로 적히는지 지킨다.
 */
class TodoAlertTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")
    private val day = LocalDate.of(2026, 12, 20)

    private fun millis(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    // ------------------------------ 알림 시각 읽기 ------------------------------

    @Test
    fun `at 알림은 그 시각 그대로`() {
        val due = TodoDue(day, remind = TodoRemind.At(LocalTime.of(8, 37)))
        assertEquals(LocalTime.of(8, 37), due.alertClock())
        assertEquals(LocalDateTime.of(2026, 12, 20, 8, 37), due.alertAt())
    }

    @Test
    fun `예전 before 알림은 마감 시각에서 빼서 보여 준다`() {
        val due = TodoDue(day, LocalTime.of(14, 30), remind = TodoRemind.Before(10))
        assertEquals(LocalTime.of(14, 20), due.alertClock())
        assertEquals(LocalDateTime.of(2026, 12, 20, 14, 20), due.alertAt())
    }

    @Test
    fun `하루 종일 마감의 before 알림은 그날 09시 기준`() {
        val due = TodoDue(day, remind = TodoRemind.Before(60))
        assertEquals(LocalTime.of(8, 0), due.alertClock())
    }

    @Test
    fun `알림이 없으면 null`() {
        assertNull(TodoDue(day).alertClock())
        assertNull(TodoDue(day, LocalTime.of(9, 0)).alertAt())
    }

    // ------------------------------ 알림 시각 적기 ------------------------------

    @Test
    fun `withAlert - at 하나로 적고 마감 시각은 건드리지 않는다`() {
        val allDay = TodoDue(day, repeat = TodoRepeat.DAILY)
        val withAlert = allDay.withAlert(LocalTime.of(7, 5))
        assertNull(withAlert.time)
        assertEquals(TodoRemind.At(LocalTime.of(7, 5)), withAlert.remind)
        assertEquals(TodoRepeat.DAILY, withAlert.repeat)
        // 끄면 알림만 빠지고 반복·마감 시각은 그대로
        val off = TodoDue(day, LocalTime.of(14, 30), remind = TodoRemind.Before(10)).withAlert(null)
        assertNull(off.remind)
        assertEquals(LocalTime.of(14, 30), off.time)
    }

    @Test
    fun `예전 before 알림을 확인하면 같은 시각의 at 으로 적힌다`() {
        val legacy = TodoDue(day, LocalTime.of(14, 30), repeat = TodoRepeat.WEEKLY, remind = TodoRemind.Before(10))
        val picked = legacy.withAlert(legacy.alertClock()!!)
        assertEquals(TodoRemind.At(LocalTime.of(14, 20)), picked.remind)
        // 사람이 보던 뜻(14:20 에 울린다)이 그대로다.
        assertEquals(
            TodoReminderPlan.triggerAt(legacy, zone)!!.toEpochMilli(),
            TodoReminderPlan.triggerAt(picked, zone)!!.toEpochMilli(),
        )
        // 마감 시각·반복은 남는다.
        assertEquals(LocalTime.of(14, 30), picked.time)
        assertEquals(TodoRepeat.WEEKLY, picked.repeat)
    }

    // ------------------------------ 실제로 울리는 때 ------------------------------

    @Test
    fun `고른 시각에 1분 단위로 정확히 울린다`() {
        val due = TodoDue(day).withAlert(LocalTime.of(8, 37))
        assertEquals(millis(2026, 12, 20, 8, 37), TodoReminderPlan.triggerAt(due, zone)!!.toEpochMilli())
        val late = TodoDue(day, repeat = TodoRepeat.EVERY_OTHER_DAY).withAlert(LocalTime.of(23, 59))
        assertEquals(millis(2026, 12, 20, 23, 59), TodoReminderPlan.triggerAt(late, zone)!!.toEpochMilli())
        val midnight = TodoDue(day).withAlert(LocalTime.of(0, 0))
        assertEquals(millis(2026, 12, 20, 0, 0), TodoReminderPlan.triggerAt(midnight, zone)!!.toEpochMilli())
    }

    @Test
    fun `하루 종일 마감이어도 알림은 그날 그 시각`() {
        val due = TodoDue(day, remind = TodoRemind.At(LocalTime.of(6, 30)))
        assertTrue(due.allDay)
        assertEquals(millis(2026, 12, 20, 6, 30), TodoReminderPlan.triggerMillis(due, millis(2026, 12, 17, 10, 0), zone))
    }

    @Test
    fun `이미 지난 알림은 예약하지 않는다`() {
        val due = TodoDue(day).withAlert(LocalTime.of(8, 0))
        assertNull(TodoReminderPlan.triggerMillis(due, millis(2026, 12, 20, 8, 1), zone))
        assertEquals(
            millis(2026, 12, 20, 8, 0),
            TodoReminderPlan.triggerMillis(due, millis(2026, 12, 20, 7, 59), zone),
        )
    }

    // ------------------------------ 저장·다른 앱 호환 ------------------------------

    @Test
    fun `저장 모양은 at 하나이고 마감 시각 키를 새로 쓰지 않는다`() {
        val due = TodoDue(day).withAlert(LocalTime.of(8, 30))
        assertEquals("""{"date":"2026-12-20","remind":{"at":"08:30"}}""", Json.encode(due.toJson()))
        val back = TodoDue.fromJson(due.toJson())!!
        assertEquals(TodoRemind.At(LocalTime.of(8, 30)), back.remind)
        assertNull(back.time)
    }

    @Test
    fun `화면 기억 문자열도 알림 시각을 지킨다`() {
        val due = TodoDue(day, repeat = TodoRepeat.WEEKDAYS, days = setOf(1, 3), remind = TodoRemind.At(LocalTime.of(21, 5)))
        val back = TodoDue.ofWire(due.wire())!!
        assertEquals(due, back)
        assertEquals(LocalTime.of(21, 5), back.alertClock())
    }

    @Test
    fun `창 한 줄 - 반복과 알림을 함께 요약한다`() {
        // 아무것도 정하지 않았을 때(예전 `하루 종일` 자리)
        assertEquals("반복 · 알림", TodoDue(day).extraLabel())
        // 반복만
        assertEquals("매일", TodoDue(day, repeat = TodoRepeat.DAILY).extraLabel())
        // 알림만 — 알람처럼 시:분
        assertEquals("09:00 알림", TodoDue(day).withAlert(LocalTime.of(9, 0)).extraLabel())
        // 둘 다 — 김진현님이 예로 든 모양
        assertEquals(
            "매일 · 09:00 알림",
            TodoDue(day, repeat = TodoRepeat.DAILY).withAlert(LocalTime.of(9, 0)).extraLabel(),
        )
        // 예전 저장분의 마감 시각은 감추지 않는다
        assertEquals("마감 14:30", TodoDue(day, LocalTime.of(14, 30)).extraLabel())
        assertEquals("월·수·금 · 14:20 알림", TodoDue(day, LocalTime.of(14, 30), TodoRepeat.WEEKDAYS, TodoRemind.Before(10), setOf(1, 3, 5)).extraLabel())
    }

    @Test
    fun `강조 여부 - 반복이나 알림이 있으면 켜진 칩`() {
        assertFalse(TodoDue(day).hasExtras)
        assertFalse(TodoDue(day, LocalTime.of(9, 0)).hasExtras)
        assertTrue(TodoDue(day, repeat = TodoRepeat.DAILY).hasExtras)
        assertTrue(TodoDue(day).withAlert(LocalTime.of(9, 0)).hasExtras)
    }
}
