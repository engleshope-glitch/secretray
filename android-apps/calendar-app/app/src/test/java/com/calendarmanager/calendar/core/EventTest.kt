package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventTest {

    @Test
    fun `일정 원소를 웹과 같은 키 순서로 저장한다`() {
        val json = Json.encode(TestDocs.event(id = "ev_1", title = "점검").toJson())
        assertEquals(
            "{\"id\":\"ev_1\",\"date\":\"2026-12-02\",\"time\":\"\",\"endDate\":\"\",\"title\":\"점검\"," +
                "\"kind\":\"work\",\"memo\":\"\",\"important\":false,\"done\":false,\"recurring\":\"\"," +
                "\"googleRecurringId\":\"\",\"createdAt\":\"2026-12-01T00:00:00.000Z\",\"googleEventId\":\"\"," +
                "\"googleUpdated\":\"\",\"googleSig\":\"\",\"rrule\":\"\",\"localSeries\":false," +
                "\"googleRruleSig\":\"\",\"gcalEventType\":\"\"," +
                "\"reminder\":null}",
            json,
        )
    }

    @Test
    fun `모르는 필드는 값과 표기 그대로 보존한다`() {
        val obj = Json.parseObjectOrNull(
            """{"id":"ev_x","date":"2026-12-02","title":"일정","unknownField":{"n":1.50},"another":[2.0]}""",
        )!!
        val event = Events.fromJson(obj)!!
        val out = event.toJson()
        assertEquals("1.50", (out.obj("unknownField")!!["n"] as JsonValue.Num).raw)
        assertEquals("2.0", ((out.arr("another")!!.items[0]) as JsonValue.Num).raw)
    }

    @Test
    fun `날짜나 제목이 없으면 일정으로 읽지 않는다`() {
        assertNull(Events.fromJson(Json.parseObjectOrNull("""{"id":"a","title":"제목만"}""")!!))
        assertNull(Events.fromJson(Json.parseObjectOrNull("""{"id":"a","date":"2026-02-30","title":"날짜"}""")!!))
        assertNull(Events.fromJson(Json.parseObjectOrNull("""{"id":"a","date":"2026-12-02","title":"   "}""")!!))
    }

    @Test
    fun `끝 날짜가 시작보다 앞이면 하루 일정으로 다룬다`() {
        val e = Events.fromJson(
            Json.parseObjectOrNull("""{"id":"a","date":"2026-12-05","endDate":"2026-12-04","title":"일정"}""")!!,
        )!!
        assertEquals("", e.endDate)
        assertEquals("2026-12-05", e.endKey)
        assertEquals(1, e.spanDays)
    }

    @Test
    fun `분류는 아이디를 그대로 두고 빈 값만 업무로 읽는다`() {
        assertEquals(EventKind.PERSONAL, EventKind.of("personal"))
        assertEquals(EventKind.ANNIVERSARY, EventKind.of("anniversary"))
        // 사용자가 만든 분류(모르는 id)도 버리지 않는다 — 화면이 이름·색을 붙여 보여 준다.
        assertEquals(EventKind("cat_ab12"), EventKind.of("cat_ab12"))
        assertEquals(EventKind("vacation"), EventKind.of("vacation"))
        assertEquals(EventKind.WORK, EventKind.of(null))
        assertEquals(EventKind.WORK, EventKind.of("   "))
        // 쓸 수 없는 문자(공백·기호)가 섞인 값은 업무로 안전하게 떨어뜨린다.
        assertEquals(EventKind.WORK, EventKind.of("bad kind!"))
    }

    @Test
    fun `웹 sClean 규칙으로 제목과 메모를 다듬는다`() {
        assertEquals("줄1\n 줄2", Events.clean("  줄1 \r\n 줄2  "))
        assertEquals("탭", Events.clean("탭\t"))
        assertEquals("가".repeat(120), Events.clean("가".repeat(200), Events.MAX_TITLE))
        assertEquals(300, Events.clean("나".repeat(500), Events.MAX_MEMO).length)
        // 제어 문자는 지우고 줄바꿈·탭은 남긴다
        assertEquals("ab\nc", Events.clean("a\u0001b\nc"))
    }

    @Test
    fun `시간은 24시간 HH mm 만 받는다`() {
        assertTrue(Dates.isTime("00:00"))
        assertTrue(Dates.isTime("23:59"))
        assertFalse(Dates.isTime("24:00"))
        assertFalse(Dates.isTime("9:00"))
        assertFalse(Dates.isTime(""))
        assertEquals("오후 2:30", Dates.formatTime("14:30"))
        assertEquals("오전 12:05", Dates.formatTime("00:05"))
        assertEquals("오후 12:00", Dates.formatTime("12:00"))
    }

    @Test
    fun `웹과 같은 날짜 정렬 - 날짜 시간 중요 적은시각 id`() {
        val list = listOf(
            TestDocs.event(id = "c", date = "2026-12-03", time = "09:00"),
            TestDocs.event(id = "a", date = "2026-12-02", time = "18:00"),
            TestDocs.event(id = "b", date = "2026-12-02", time = ""),
            TestDocs.event(id = "d", date = "2026-12-02", time = "08:00", important = true),
        )
        assertEquals(listOf("d", "a", "b", "c"), Events.sort(list).map { it.id })
    }

    @Test
    fun `여러 날 일정은 그 사이 모든 날짜를 덮는다`() {
        val e = TestDocs.event(date = "2026-12-30", endDate = "2027-01-02")
        assertTrue(e.covers("2026-12-30"))
        assertTrue(e.covers("2027-01-01"))
        assertTrue(e.covers("2027-01-02"))
        assertFalse(e.covers("2026-12-29"))
        assertFalse(e.covers("2027-01-03"))
        assertEquals(4, e.spanDays)
        assertTrue(e.isMultiDay)
    }

    @Test
    fun `시리즈 키는 머리면 자기 id 회차면 recurring`() {
        val master = TestDocs.event(id = "ev_m", rrule = "FREQ=WEEKLY;BYDAY=WE")
        assertEquals("ev_m", master.seriesKey)
        assertEquals("", TestDocs.event(id = "ev_plain").seriesKey)
        val occurrence = TestDocs.event(id = "ev_o", recurring = "ev_m", localSeries = true)
        assertEquals("ev_m", occurrence.seriesKey)
        val googleInstance = TestDocs.event(id = "l_1", recurring = "gseries", googleRecurringId = "gseries")
        assertEquals("gseries", googleInstance.seriesKey)
    }

    @Test
    fun `RRULE 은 안전한 모양만 통과하고 접두사를 뗀다`() {
        assertEquals("FREQ=WEEKLY;BYDAY=MO;COUNT=6", Events.cleanRrule("RRULE:FREQ=WEEKLY;BYDAY=MO;COUNT=6"))
        assertEquals("", Events.cleanRrule("FREQ=HOURLY;COUNT=3"))
        assertEquals("", Events.cleanRrule("javascript:alert(1)"))
        assertEquals("FREQ=DAILY", Events.cleanRrule("  RRULE:FREQ=DAILY  "))
        // 웹 정규식과 같이 알 수 없는 키라도 형식이 맞으면 통과시킨다
        assertEquals("FREQ=DAILY;X=1", Events.cleanRrule("FREQ=DAILY;X=1"))
    }

    @Test
    fun `필터와 개수를 센다`() {
        val list = listOf(
            TestDocs.event(id = "1", kind = EventKind.WORK),
            TestDocs.event(id = "2", kind = EventKind.PERSONAL),
            TestDocs.event(id = "3", kind = EventKind.ANNIVERSARY),
            TestDocs.event(id = "4", kind = EventKind.WORK),
        )
        val counts = Events.counts(list)
        assertEquals(4, counts.all)
        assertEquals(2, counts.of(EventKind.WORK))
        assertEquals(1, counts.of(EventKind.PERSONAL))
        assertEquals(1, counts.of(EventKind.ANNIVERSARY))
        assertEquals(2, counts.of(EventFilter.WORK))
        assertEquals(4, counts.of(EventFilter.ALL))
        assertEquals(listOf("1", "4"), Events.filter(list, EventFilter.WORK).map { it.id })
        assertEquals(4, Events.filter(list, EventFilter.ALL).size)
    }

    @Test
    fun `서명은 여러 날 일정만 끝 날짜를 덧붙인다`() {
        val oneDay = TestDocs.event(title = "회의", time = "09:00")
        val multi = TestDocs.event(title = "회의", time = "09:00", endDate = "2026-12-04")
        assertFalse(oneDay.signature.contains("~"))
        assertTrue(multi.signature.contains("~2026-12-04"))
        // 제목만 바꾸면 서명이 달라진다(구글에 다시 올릴 판단)
        assertTrue(oneDay.signature != oneDay.copy(title = "회의2").signature)
    }

    @Test
    fun `알 수 없는 표기의 작성 시각은 지금으로 다듬는다`() {
        val obj = Json.parseObjectOrNull("""{"id":"a","date":"2026-12-02","title":"일정","createdAt":"어제"}""")!!
        val e = Events.fromJson(obj, now = "2026-12-02T03:04:05.006Z")!!
        assertEquals("2026-12-02T03:04:05.006Z", e.createdAt)
        assertNotNull(Events.parseMillis("2026-12-02T03:04:05Z"))
        assertEquals("2026-12-02T03:04:05.000Z", Events.isoOr("2026-12-02T03:04:05Z", ""))
    }
}
