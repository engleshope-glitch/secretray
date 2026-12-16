package com.calendarmanager.calendar.core

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 알람 시각 계산·프리셋·직접 지정·종일 일정·계획(재부팅 뒤 재등록 포함) 검증. */
class AlarmTest {

    private val seoul: ZoneId = ZoneId.of("Asia/Seoul")

    /** 2026-12-02 18:00 (KST) */
    private val now: Long = at("2026-12-02T18:00")

    private fun at(local: String): Long =
        LocalDateTime.parse(local).atZone(seoul).toInstant().toEpochMilli()

    private fun event(
        id: String = "ev_1",
        date: String = "2026-12-03",
        time: String = "14:00",
        title: String = "회의",
        kind: EventKind = EventKind.WORK,
        recurring: String = "",
        rrule: String = "",
        done: Boolean = false,
    ): Event = Event(
        id = id,
        date = date,
        time = time,
        title = title,
        kind = kind,
        createdAt = Events.nowIso(now),
        recurring = recurring,
        rrule = rrule,
        done = done,
    )

    // ------------------------------ 프리셋 ------------------------------

    @Test
    fun `시간 일정 프리셋은 시작 시각을 기준으로 계산한다`() {
        val cases = mapOf(
            AlarmSetting(AlarmMode.AT_START) to "2026-12-03T14:00",
            AlarmSetting(AlarmMode.BEFORE, 10) to "2026-12-03T13:50",
            AlarmSetting(AlarmMode.BEFORE, 30) to "2026-12-03T13:30",
            AlarmSetting(AlarmMode.BEFORE, 60) to "2026-12-03T13:00",
            AlarmSetting(AlarmMode.BEFORE, 24 * 60) to "2026-12-02T14:00",
            AlarmSetting(AlarmMode.PREV_DAY_9) to "2026-12-02T09:00",
        )
        for ((setting, expected) in cases) {
            val trigger = Alarms.triggerAt(setting, "2026-12-03", "14:00", seoul)
            assertEquals("${Alarms.label(setting)}", at(expected), trigger)
        }
    }

    @Test
    fun `종일 일정은 그날 오전 9시를 시작으로 본다`() {
        assertEquals(at("2026-12-03T09:00"), Alarms.triggerAt(AlarmSetting(AlarmMode.AT_START), "2026-12-03", "", seoul))
        assertEquals(at("2026-12-03T08:50"), Alarms.triggerAt(AlarmSetting(AlarmMode.BEFORE, 10), "2026-12-03", "", seoul))
        assertEquals(at("2026-12-02T09:00"), Alarms.triggerAt(AlarmSetting(AlarmMode.PREV_DAY_9), "2026-12-03", "", seoul))
        // 1일 전 정시 = 종일 일정에서는 전날 오전 9시
        assertEquals(at("2026-12-02T09:00"), Alarms.triggerAt(AlarmSetting(AlarmMode.BEFORE, 24 * 60), "2026-12-03", "", seoul))
    }

    @Test
    fun `없는 알람과 잘못된 날짜는 시각을 만들지 않는다`() {
        assertNull(Alarms.triggerAt(AlarmSetting.OFF, "2026-12-03", "14:00", seoul))
        assertNull(Alarms.triggerAt(AlarmSetting(AlarmMode.AT_START), "2026-02-30", "14:00", seoul))
        assertNull(Alarms.triggerAt(AlarmSetting(AlarmMode.AT, atLocal = ""), "2026-12-03", "14:00", seoul))
    }

    // ------------------------------ 직접 지정 ------------------------------

    @Test
    fun `직접 지정 - N일 N시간 N분 전`() {
        val setting = AlarmSetting(AlarmMode.BEFORE, 2 * 24 * 60 + 3 * 60 + 30)
        assertEquals(at("2026-12-01T10:30"), Alarms.triggerAt(setting, "2026-12-03", "14:00", seoul))
        assertEquals("2일 3시간 30분 전", Alarms.label(setting))
    }

    @Test
    fun `직접 지정 - 날짜와 시각`() {
        val setting = AlarmSetting(AlarmMode.AT, atLocal = "2026-12-02 07:15")
        assertEquals(at("2026-12-02T07:15"), Alarms.triggerAt(setting, "2026-12-03", "14:00", seoul))
        assertEquals("직접 지정", Alarms.label(setting))
    }

    @Test
    fun `설정 문자열 왕복 - 프리셋과 직접 지정`() {
        val all = listOf(
            AlarmSetting.OFF,
            AlarmSetting(AlarmMode.AT_START),
            AlarmSetting(AlarmMode.BEFORE, 10),
            AlarmSetting(AlarmMode.BEFORE, 24 * 60),
            AlarmSetting(AlarmMode.BEFORE, 3 * 24 * 60 + 45),
            AlarmSetting(AlarmMode.PREV_DAY_9),
            AlarmSetting(AlarmMode.AT, atLocal = "2026-12-01 21:40"),
        )
        for (setting in all) {
            assertEquals(setting, AlarmSetting.decode(setting.encode()))
        }
        assertEquals(AlarmSetting.OFF, AlarmSetting.decode(""))
        assertEquals(AlarmSetting.OFF, AlarmSetting.decode("엉뚱한 값"))
        assertEquals(AlarmSetting.OFF, AlarmSetting.decode("before:-5"))
        assertEquals(AlarmSetting.OFF, AlarmSetting.decode("at:2026-13-01 09:00"))
    }

    @Test
    fun `직접 지정은 30일 전까지만 걸 수 있다`() {
        val tooFar = AlarmSetting(AlarmMode.BEFORE, 90 * 24 * 60)
        assertEquals(Alarms.MAX_BEFORE_MINUTES, AlarmSetting.decode(tooFar.encode()).beforeMinutes)
    }

    @Test
    fun `프리셋 이름과 시간 표기`() {
        assertEquals("30분 전", Alarms.label(AlarmSetting(AlarmMode.BEFORE, 30)))
        assertEquals("1시간 전", Alarms.label(AlarmSetting(AlarmMode.BEFORE, 60)))
        assertEquals("1일 전 정시", Alarms.label(AlarmSetting(AlarmMode.BEFORE, 24 * 60)))
        assertEquals("1일 전 오전 9시", Alarms.label(AlarmSetting(AlarmMode.PREV_DAY_9)))
        assertEquals("정각", Alarms.label(AlarmSetting(AlarmMode.BEFORE, 0)))
        assertEquals("오후 1:50", Dates.formatTime("13:50"))
        assertEquals("12.03 (목) 오후 1:50", Alarms.formatTrigger(at("2026-12-03T13:50"), seoul))
    }

    // ------------------------------ 계획 ------------------------------

    @Test
    fun `계획은 지난 알람과 완료한 일정을 빼고 가까운 순서로 고른다`() {
        val events = listOf(
            event(id = "past", date = "2026-12-02", time = "10:00"),   // 이미 지남
            event(id = "soon", date = "2026-12-03", time = "09:00"),
            event(id = "later", date = "2026-12-05", time = "14:00"),
            event(id = "done", date = "2026-12-03", time = "11:00", done = true),
            event(id = "off", date = "2026-12-03", time = "12:00"),
        )
        val settings = mapOf(
            "past" to AlarmSetting(AlarmMode.AT_START),
            "soon" to AlarmSetting(AlarmMode.BEFORE, 30),
            "later" to AlarmSetting(AlarmMode.PREV_DAY_9),
            "done" to AlarmSetting(AlarmMode.AT_START),
        )
        val planned = Alarms.plan(events, settings, now, seoul)
        assertEquals(listOf("soon", "later"), planned.map { it.eventId })
        assertEquals(at("2026-12-03T08:30"), planned[0].triggerAt)
        assertEquals(at("2026-12-04T09:00"), planned[1].triggerAt)
    }

    @Test
    fun `반복 일정은 머리에 둔 알람으로 회차마다 계획한다`() {
        val master = event(id = "ev_master", date = "2026-12-03", time = "09:00", rrule = "FREQ=DAILY")
        val occurrences = (1..2).map { offset ->
            event(
                id = "ev_occ_$offset",
                date = Dates.addDays("2026-12-03", offset),
                time = "09:00",
                recurring = "ev_master",
            )
        }
        val settings = mapOf("ev_master" to AlarmSetting(AlarmMode.BEFORE, 10))
        val planned = Alarms.plan(listOf(master) + occurrences, settings, now, seoul, horizonDays = 30)
        assertEquals(
            listOf("ev_master", "ev_occ_1", "ev_occ_2"),
            planned.map { it.eventId },
        )
        assertTrue(planned.all { it.settingId == "ev_master" })
        assertEquals(at("2026-12-03T08:50"), planned.first().triggerAt)
    }

    @Test
    fun `계획은 기간과 개수 상한을 지킨다`() {
        val events = (1..10).map { offset ->
            event(id = "ev_$offset", date = Dates.addDays("2026-12-02", offset), time = "09:00")
        }
        val settings = events.associate { it.id to AlarmSetting(AlarmMode.AT_START) }
        val limited = Alarms.plan(events, settings, now, seoul, horizonDays = 3)
        assertEquals(listOf("ev_1", "ev_2", "ev_3"), limited.map { it.eventId })
        val capped = Alarms.plan(events, settings, now, seoul, horizonDays = 30, max = 4)
        assertEquals(4, capped.size)
        assertTrue(capped.all { it.triggerAt > now })
    }

    @Test
    fun `계획이 없으면 빈 목록`() {
        assertTrue(Alarms.plan(emptyList(), emptyMap(), now, seoul).isEmpty())
        assertTrue(Alarms.plan(listOf(event()), emptyMap(), now, seoul).isEmpty())
    }

    @Test
    fun `재부팅 뒤 저장해 둔 설정으로 같은 알람을 다시 계획한다`() {
        val events = listOf(
            event(id = "a", date = "2026-12-03", time = "09:00"),
            event(id = "b", date = "2026-12-04", time = "", kind = EventKind.PERSONAL),
        )
        val saved = mapOf(
            "a" to AlarmSetting(AlarmMode.BEFORE, 30),
            "b" to AlarmSetting(AlarmMode.PREV_DAY_9),
        )
        val before = Alarms.plan(events, saved, now, seoul)

        // 재부팅: 기기에는 설정 문자열만 남아 있고 AlarmManager 의 예약은 사라진 상태
        val restored = saved.mapValues { (_, setting) -> AlarmSetting.decode(setting.encode()) }
        val after = Alarms.plan(events, restored, now, seoul)

        assertEquals(before, after)
        assertEquals(2, after.size)
        // 요청 번호도 같아야 예전 예약과 겹치지 않고 같은 알람을 가리킨다
        assertEquals(Alarms.requestCode(after[0]), Alarms.requestCode(before[0]))
    }

    @Test
    fun `요청 번호는 일정과 시각마다 다르고 같은 알람이면 같다`() {
        val a = event(id = "ev_a")
        val b = event(id = "ev_b")
        val code = Alarms.requestCode(a.id, 60_000L)
        assertEquals(code, Alarms.requestCode("ev_a", 60_000L))
        assertFalse(code == Alarms.requestCode(b.id, 60_000L))
        assertFalse(code == Alarms.requestCode(a.id, 120_000L))
        assertTrue(code >= 0)
    }

    @Test
    fun `알림 본문은 시간과 분류를 보여 준다`() {
        assertEquals("오후 2:00 · 업무", Alarms.notificationText("14:00", "업무"))
        assertEquals("종일 · 기념일", Alarms.notificationText("", "기념일"))
    }
}
