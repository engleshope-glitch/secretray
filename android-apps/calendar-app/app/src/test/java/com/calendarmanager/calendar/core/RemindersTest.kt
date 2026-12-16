package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import com.calendarmanager.calendar.core.json.jsonEquals
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.2.1 — 일정 알림(reminder) 검증.
 *
 * ① 알림이 있어도 구글 push 바디는 **항상** `reminders: { useDefault: false, overrides: [] }`
 * ② 구글에서 받아온 일정(pull)이 앱의 알림 값을 덮어쓰지 않는다
 * ③ 알림은 일정 문서에 남아 클라우드로 이어지고, 실제 알람은 구글 연동 여부와 무관하게
 *    **앱 로컬 알람**(Alarms.plan)이 계획한다
 */
class RemindersTest {

    private val seoul: ZoneId = ZoneId.of("Asia/Seoul")
    private val now: Long = at("2026-12-02T18:00")

    private fun at(local: String): Long =
        LocalDateTime.parse(local).atZone(seoul).toInstant().toEpochMilli()

    // ------------------------------ ① 구글 push ------------------------------

    @Test
    fun `알림이 있어도 구글 push 바디는 항상 기본 알림 없음이다`() {
        val cases = listOf(
            Reminders.NONE,
            0,
            10,
            30,
            60,
            24 * 60,
            Reminders.MAX_MINUTES,
        )
        for (reminder in cases) {
            for (timed in listOf(true, false)) {
                val event = TestDocs.event(
                    id = "ev_$reminder",
                    date = "2026-12-04",
                    time = if (timed) "14:30" else "",
                    endDate = if (timed) "" else "2026-12-06",
                    reminder = reminder,
                )
                val body = Gcal.body(event)
                val reminders = body.obj("reminders")
                assertNotNull("reminder=$reminder timed=$timed", reminders)
                val useDefault = (reminders!!["useDefault"] as? JsonValue.Bool)?.value
                assertEquals(false, useDefault)
                val overrides = reminders.arr("overrides")
                assertNotNull(overrides)
                assertEquals(0, overrides!!.size)
                // 실제 전송 문자열에도 그대로 들어간다(빈 배열·false)
                val encoded = Json.encode(body)
                assertTrue(encoded, encoded.contains("\"reminders\":{\"useDefault\":false,\"overrides\":[]}"))
            }
        }
    }

    @Test
    fun `반복 머리·회차 push 바디도 같은 알림 규칙을 쓴다`() {
        val master = TestDocs.event(id = "ev_m", date = "2026-12-02", rrule = "FREQ=WEEKLY;BYDAY=WE", reminder = 30)
        val occurrence = TestDocs.event(id = "ev_o", date = "2026-12-09", localSeries = true, recurring = "ev_m", reminder = 30)
        for (event in listOf(master, occurrence)) {
            val reminders = Gcal.body(event).obj("reminders")!!
            assertEquals(false, (reminders["useDefault"] as? JsonValue.Bool)?.value)
            assertEquals(0, reminders.arr("overrides")!!.size)
        }
    }

    @Test
    fun `구글에 보내는 알림 값은 늘 같은 고정 값이다`() {
        val a = Gcal.noReminders()
        val b = Gcal.noReminders()
        assertTrue(jsonEquals(a, b))
        assertEquals(2, a.size)
    }

    // ------------------------------ ② pull ------------------------------

    @Test
    fun `구글에서 받아온 일정은 앱의 알림 값을 지우지 않는다`() {
        // 앱: 알림 30분 전으로 저장된 일정
        val local = TestDocs.event(
            id = "ev_1",
            date = "2026-12-04",
            time = "14:00",
            title = "회의",
            googleEventId = "g_1",
            googleUpdated = "2026-12-01T00:00:00.000Z",
            reminder = 30,
        ).let { it.copy(googleSig = it.signature) }

        // 구글: 알림 정보가 아예 없는(또는 기본 알림) 일정 + 제목이 바뀐 상태
        val remote = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g_1","summary":"회의(변경)","start":{"dateTime":"2026-12-04T14:00:00+09:00"},
                   "end":{"dateTime":"2026-12-04T15:00:00+09:00"},
                   "reminders":{"useDefault":true},
                   "updated":"2026-12-02T00:00:00.000Z"}""",
            )!!,
        )!!

        val plan = Gcal.plan(listOf(local), listOf(remote), dirty = emptySet(), todayKey = "2026-12-02")
        assertEquals(1, plan.updates.size)

        val (applied, _) = Gcal.applyPlan(listOf(local), plan)
        val updated = applied.first { it.id == "ev_1" }
        assertEquals("회의(변경)", updated.title)
        assertEquals(30, updated.reminder)
    }

    @Test
    fun `구글에서 새로 받아온 일정의 알림은 없음으로 시작한다`() {
        val remote = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g_9","summary":"새 일정","start":{"date":"2026-12-05"},
                   "reminders":{"useDefault":true,"overrides":[{"method":"popup","minutes":10}]},
                   "updated":"2026-12-02T00:00:00.000Z"}""",
            )!!,
        )!!
        val plan = Gcal.plan(emptyList(), listOf(remote), dirty = emptySet(), todayKey = "2026-12-02")
        val (applied, _) = Gcal.applyPlan(emptyList(), plan)
        val created = applied.first()
        assertEquals(Reminders.NONE, created.reminder)
    }

    // ------------------------------ ③ 문서·로컬 알람 ------------------------------

    @Test
    fun `알림은 일정 문서에 남아 다시 읽힌다`() {
        val event = TestDocs.event(id = "ev_r", date = "2026-12-04", time = "14:00", reminder = 30)
        val json = event.toJson()
        assertEquals("30", (json["reminder"] as? JsonValue.Num)?.raw)

        val restored = Events.fromJson(Json.parseObjectOrNull(Json.encode(json))!!)!!
        assertEquals(30, restored.reminder)

        // 알림 없음은 null 로 남고(웹 v1.18 과 같은 규약), 없는 옛 문서도 없음으로 읽힌다
        val noneJson = TestDocs.event(reminder = Reminders.NONE).toJson()
        assertTrue(noneJson["reminder"] is JsonValue.Null)
        assertEquals(Reminders.NONE, Events.fromJson(noneJson)!!.reminder)
        // 웹이 쓰는 빈 문자열도 없음으로 읽고, 숫자 문자열은 값으로 읽는다
        assertEquals(
            Reminders.NONE,
            Events.fromJson(
                Json.parseObjectOrNull(
                    """{"id":"ev_w","date":"2026-12-04","title":"웹 일정","reminder":"","createdAt":"2026-12-01T00:00:00.000Z"}""",
                )!!,
            )!!.reminder,
        )
        assertEquals(
            30,
            Events.fromJson(
                Json.parseObjectOrNull(
                    """{"id":"ev_s","date":"2026-12-04","title":"웹 일정","reminder":"30","createdAt":"2026-12-01T00:00:00.000Z"}""",
                )!!,
            )!!.reminder,
        )
        val legacy = Events.fromJson(
            Json.parseObjectOrNull(
                """{"id":"ev_old","date":"2026-12-04","title":"옛 일정","createdAt":"2026-12-01T00:00:00.000Z"}""",
            )!!,
        )!!
        assertEquals(Reminders.NONE, legacy.reminder)
        // 알 수 없는 값은 없음으로 다듬는다
        val broken = Events.fromJson(
            Json.parseObjectOrNull(
                """{"id":"ev_bad","date":"2026-12-04","title":"깨진 값","reminder":-5,"createdAt":"2026-12-01T00:00:00.000Z"}""",
            )!!,
        )!!
        assertEquals(Reminders.NONE, broken.reminder)
    }

    @Test
    fun `모르는 필드(extras)가 정식 알림 값을 덮지 않는다`() {
        val event = TestDocs.event(id = "ev_x", reminder = 30)
            .copy(extras = mapOf("reminder" to JsonValue.Num("99")))
        assertEquals("30", (event.toJson()["reminder"] as JsonValue.Num).raw)
    }

    @Test
    fun `알림이 있는 일정은 서명이 달라져 한 번 다시 올린다`() {
        val plain = TestDocs.event(id = "ev_p", date = "2026-12-04", time = "14:00", title = "회의")
        val withReminder = plain.copy(reminder = 30)
        assertFalse(plain.signature == withReminder.signature)
        assertTrue(withReminder.signature.contains("!30"))
        // 없음이면 예전(v1.2.0) 서명과 똑같다 → 기존 일정을 한꼟번에 다시 올리지 않는다
        assertEquals(plain.signature, plain.copy(reminder = Reminders.NONE).signature)
    }

    @Test
    fun `구글 연동 여부와 무관하게 앱 로컬 알람이 알림 값을 그대로 계획한다`() {
        val events = listOf(
            TestDocs.event(id = "ev_30", date = "2026-12-03", time = "14:00", reminder = 30),
            TestDocs.event(id = "ev_start", date = "2026-12-03", time = "16:00", reminder = 0),
            TestDocs.event(id = "ev_day", date = "2026-12-04", time = "", reminder = 24 * 60),
            TestDocs.event(id = "ev_none", date = "2026-12-03", time = "18:00", reminder = Reminders.NONE),
        )
        // 기기에 둔 옛 알람 설정이 비어 있어도(구글 연동 여부와 무관) 문서의 알림으로 계획한다
        val planned = Alarms.plan(events, emptyMap(), now, seoul)
        assertEquals(listOf("ev_day", "ev_30", "ev_start"), planned.map { it.eventId })
        assertEquals(at("2026-12-03T13:30"), planned.first { it.eventId == "ev_30" }.triggerAt)
        assertEquals(at("2026-12-03T16:00"), planned.first { it.eventId == "ev_start" }.triggerAt)
        // 종일 일정은 그날 오전 9시 기준 1일 전 = 전날 오전 9시
        assertEquals(at("2026-12-03T09:00"), planned.first { it.eventId == "ev_day" }.triggerAt)
        // 완료한 일정은 울리지 않는다
        val done = TestDocs.event(id = "ev_done", date = "2026-12-03", time = "14:00", reminder = 10, done = true)
        assertTrue(Alarms.plan(listOf(done), emptyMap(), now, seoul).isEmpty())
    }

    @Test
    fun `반복 일정은 머리의 알림으로 회차마다 울린다`() {
        val master = TestDocs.event(
            id = "ev_master",
            date = "2026-12-03",
            time = "09:00",
            rrule = "FREQ=DAILY",
            reminder = 10,
        )
        val occurrences = (1..2).map { offset ->
            TestDocs.event(
                id = "ev_occ_$offset",
                date = Dates.addDays("2026-12-03", offset),
                time = "09:00",
                recurring = "ev_master",
            )
        }
        val planned = Alarms.plan(listOf(master) + occurrences, emptyMap(), now, seoul, horizonDays = 30)
        assertEquals(listOf("ev_master", "ev_occ_1", "ev_occ_2"), planned.map { it.eventId })
        assertTrue(planned.all { it.triggerAt <= at("2026-12-05T09:00") })
        assertEquals(at("2026-12-03T08:50"), planned.first().triggerAt)
        assertEquals(at("2026-12-04T08:50"), planned[1].triggerAt)
    }

    @Test
    fun `알림 값을 없애면 예약도 없어진다`() {
        val on = TestDocs.event(id = "ev_a", date = "2026-12-03", time = "14:00", reminder = 10)
        assertEquals(1, Alarms.plan(listOf(on), emptyMap(), now, seoul).size)
        assertEquals(0, Alarms.plan(listOf(on.copy(reminder = Reminders.NONE)), emptyMap(), now, seoul).size)
    }

    @Test
    fun `옛 기기 알람 설정은 문서 알림으로 환산된다`() {
        assertEquals(0, Reminders.minutesOf(AlarmSetting(AlarmMode.AT_START), "2026-12-03", "14:00"))
        assertEquals(30, Reminders.minutesOf(AlarmSetting(AlarmMode.BEFORE, 30), "2026-12-03", "14:00"))
        // 1일 전 오전 9시 → 2026-12-02 09:00 ~ 12-03 14:00 = 29시간
        assertEquals(29 * 60, Reminders.minutesOf(AlarmSetting(AlarmMode.PREV_DAY_9), "2026-12-03", "14:00"))
        // 날짜·시각 직접 지정 → 시작까지 남은 분
        assertEquals(
            120,
            Reminders.minutesOf(AlarmSetting(AlarmMode.AT, atLocal = "2026-12-03 12:00"), "2026-12-03", "14:00"),
        )
        assertEquals(Reminders.NONE, Reminders.minutesOf(AlarmSetting.OFF, "2026-12-03", "14:00"))
    }

    @Test
    fun `알림 선택지와 이름`() {
        assertEquals(listOf("없음", "정각", "10분 전", "30분 전", "1시간 전", "1일 전"), Reminders.PRESETS.map { it.second })
        assertEquals(listOf(-1, 0, 10, 30, 60, 1440), Reminders.PRESETS.map { it.first })
        assertEquals("없음", Reminders.label(Reminders.NONE))
        assertEquals("정각", Reminders.label(0))
        assertEquals("30분 전", Reminders.label(30))
        assertEquals("2일 전", Reminders.label(2 * 24 * 60))
        assertEquals("1시간 30분 전", Reminders.label(90))
        // 다듬기
        assertEquals(Reminders.NONE, Reminders.normalize(-3))
        assertEquals(Reminders.MAX_MINUTES, Reminders.normalize(Reminders.MAX_MINUTES + 100))
        assertEquals(0, Reminders.normalize(0))
        assertTrue(Reminders.isSet(0))
        assertFalse(Reminders.isSet(Reminders.NONE))
    }

    @Test
    fun `알림 분과 로컬 알람 설정은 서로 맞물린다`() {
        assertEquals(AlarmSetting.OFF, Reminders.setting(Reminders.NONE))
        assertEquals(AlarmSetting(AlarmMode.AT_START), Reminders.setting(0))
        assertEquals(AlarmSetting(AlarmMode.BEFORE, 30), Reminders.setting(30))
        // 앱이 고른 알림은 시각으로 그대로 이어진다
        assertEquals(at("2026-12-03T13:30"), Alarms.triggerAt(Reminders.setting(30), "2026-12-03", "14:00", seoul))
    }
}
