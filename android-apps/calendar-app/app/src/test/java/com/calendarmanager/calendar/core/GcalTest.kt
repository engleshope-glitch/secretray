package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GcalTest {

    @Test
    fun `종일 일정은 구글 end 를 다음 날로 올린다`() {
        val event = TestDocs.event(id = "ev_1", date = "2026-12-04", endDate = "2026-12-06", title = "행사")
        val body = Gcal.body(event)
        assertEquals("행사", body.string("summary"))
        assertEquals("2026-12-04", body.obj("start")!!.string("date"))
        assertEquals("2026-12-07", body.obj("end")!!.string("date"))
        assertEquals("work", body.obj("extendedProperties")!!.obj("private")!!.string("kind"))
        assertEquals("ev_1", body.obj("extendedProperties")!!.obj("private")!!.string("secretaryId"))
        assertNull(body.arr("recurrence"))
    }

    @Test
    fun `시간 일정은 기기 시간대가 붙은 RFC3339 으로 올린다`() {
        val event = TestDocs.event(id = "ev_2", date = "2026-12-04", time = "14:30", title = "회의")
        val body = Gcal.body(event)
        val start = body.obj("start")!!.string("dateTime")!!
        val end = body.obj("end")!!.string("dateTime")!!
        assertTrue(start.matches(Regex("2026-12-04T14:30:00[+-]\\d{2}:\\d{2}")))
        assertTrue(end.matches(Regex("2026-12-04T15:30:00[+-]\\d{2}:\\d{2}")))

        // 올린 값을 다시 읽으면 같은 날짜·시간이 된다(시간대와 무관)
        val parsed = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"x","summary":"회의","start":{"dateTime":"$start"},"end":{"dateTime":"$end"}}""",
            )!!,
        )!!
        assertEquals("2026-12-04", parsed.date)
        assertEquals("14:30", parsed.time)
        assertEquals("", parsed.endDate)
    }

    @Test
    fun `직접 만든 반복은 머리만 RRULE 로 올린다`() {
        val master = TestDocs.event(id = "ev_m", date = "2026-12-02", rrule = "FREQ=WEEKLY;BYDAY=WE;COUNT=6")
        val body = Gcal.body(master)
        assertEquals(listOf("RRULE:FREQ=WEEKLY;BYDAY=WE;COUNT=6"), body.arr("recurrence")!!.items.map { (it as JsonValue.Str).value })

        val occurrence = TestDocs.event(id = "ev_o", date = "2026-12-09", localSeries = true, recurring = "ev_m")
        assertNull(Gcal.body(occurrence).arr("recurrence"))
    }

    @Test
    fun `구글 종일 일정의 끝 날짜 exclusive 를 포함으로 줄인다`() {
        val parsed = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g1","summary":"행사","start":{"date":"2026-12-04"},"end":{"date":"2026-12-07"},
                   "extendedProperties":{"private":{"kind":"anniversary","secretaryId":"ev_1"}},
                   "updated":"2026-11-30T01:00:00.000Z"}""",
            )!!,
        )!!
        assertEquals("2026-12-04", parsed.date)
        assertEquals("2026-12-06", parsed.endDate)
        assertTrue(parsed.allDay)
        assertEquals(EventKind.ANNIVERSARY, parsed.kind)
        assertEquals("ev_1", parsed.secretaryId)
        assertEquals("2026-11-30T01:00:00.000Z", parsed.updated)
    }

    @Test
    fun `자정에 끝나는 구글 일정은 그 전날이 마지막 날이다`() {
        val parsed = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g2","summary":"밤샘","start":{"dateTime":"2026-12-04T22:00:00+09:00"},
                   "end":{"dateTime":"2026-12-05T00:00:00+09:00"}}""",
            )!!,
        )!!
        assertEquals("2026-12-04", parsed.date)
        assertEquals("", parsed.endDate)
    }

    @Test
    fun `취소된 일정과 형식이 틀린 일정은 받지 않는다`() {
        assertNull(Gcal.parseRemote(Json.parseObjectOrNull("""{"id":"x","status":"cancelled","start":{"date":"2026-12-02"}}""")!!))
        assertNull(Gcal.parseRemote(Json.parseObjectOrNull("""{"id":"x","summary":"날짜 없음"}""")!!))
    }

    @Test
    fun `생일 같은 읽기전용 일정은 eventType 을 새기고 PATCH 대상에서 뺀다`() {
        val local = TestDocs.event(
            id = "ev_b",
            date = "2026-12-02",
            title = "김철수 생일",
            googleEventId = "g_b",
            googleUpdated = "2026-11-01T00:00:00.000Z",
        )
        val remote = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g_b","summary":"김철수 생일","eventType":"birthday","start":{"date":"2026-12-02"},
                   "end":{"date":"2026-12-03"},"updated":"2026-11-01T00:00:00.000Z"}""",
            )!!,
        )!!
        val plan = Gcal.plan(listOf(local), listOf(remote), dirty = setOf("ev_b"))
        assertTrue(plan.pushes.isEmpty())
        assertEquals(1, plan.ignored.size)
        assertEquals("birthday", plan.ignored.first().eventType)
        assertEquals(1, plan.types.size)

        val (applied, result) = Gcal.applyPlan(listOf(local), plan)
        assertEquals(1, result.ignored)
        assertEquals("birthday", applied.first().gcalEventType)
    }

    @Test
    fun `새 일정은 대기열에 있을 때만 만든다`() {
        val local = TestDocs.event(id = "ev_new", date = "2026-12-02")
        assertTrue(Gcal.plan(listOf(local), emptyList(), dirty = emptySet()).creates.isEmpty())
        val plan = Gcal.plan(listOf(local), emptyList(), dirty = setOf("ev_new"))
        assertEquals(1, plan.pushes.size)
        assertEquals("POST", plan.pushes.first().method)
    }

    @Test
    fun `구글에 이미 있는 일정은 secretaryId 로 찾아 연결한다`() {
        val local = TestDocs.event(id = "ev_1", date = "2026-12-02", title = "점검")
        val remote = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g_1","summary":"점검","start":{"date":"2026-12-02"},"end":{"date":"2026-12-03"},
                   "extendedProperties":{"private":{"kind":"work","secretaryId":"ev_1"}},"updated":"2026-11-01T00:00:00.000Z"}""",
            )!!,
        )!!
        val plan = Gcal.plan(listOf(local), listOf(remote), dirty = setOf("ev_1"))
        assertEquals(1, plan.links.size)
        assertEquals("g_1", plan.links.first().gid)
        assertEquals(1, plan.pushes.size)
        assertEquals("PATCH", plan.pushes.first().method)
        // 중복 생성은 없다
        assertTrue(plan.creates.isEmpty())

        val (applied, result) = Gcal.applyPlan(listOf(local), plan)
        assertEquals(1, result.linked)
        assertEquals("g_1", applied.first().googleEventId)
    }

    @Test
    fun `수정한 일정은 서명이 달라 PATCH 한다`() {
        val original = TestDocs.event(id = "ev_1", date = "2026-12-02", title = "점검", googleEventId = "g_1")
        val linked = original.copy(googleSig = original.signature, googleUpdated = "2026-11-01T00:00:00.000Z")
        val edited = linked.copy(title = "점검(변경)")

        val remote = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g_1","summary":"점검","start":{"date":"2026-12-02"},"end":{"date":"2026-12-03"},
                   "updated":"2026-11-01T00:00:00.000Z"}""",
            )!!,
        )!!
        val unchanged = Gcal.plan(listOf(linked), listOf(remote), dirty = emptySet())
        assertTrue(unchanged.pushes.isEmpty())
        assertEquals(1, unchanged.kept.size)

        val plan = Gcal.plan(listOf(edited), listOf(remote), dirty = emptySet())
        assertEquals(1, plan.pushes.size)
        assertEquals("PATCH", plan.pushes.first().method)
    }

    @Test
    fun `구글에서 지운 일정은 이 기기에서도 지운다`() {
        val local = TestDocs.event(
            id = "ev_1",
            date = "2026-12-02",
            googleEventId = "g_1",
            googleUpdated = "2026-11-01T00:00:00.000Z",
            googleSig = TestDocs.event(id = "ev_1", date = "2026-12-02").signature,
        )
        val plan = Gcal.plan(listOf(local), emptyList(), dirty = emptySet(), todayKey = "2026-12-02")
        assertEquals(listOf("ev_1"), plan.deletes)
        val (applied, result) = Gcal.applyPlan(listOf(local), plan)
        assertEquals(0, applied.size)
        assertEquals(1, result.deleted)
    }

    @Test
    fun `우리가 만든 시리즈의 구글 회차는 사본을 만들지 않는다`() {
        val master = TestDocs.event(id = "ev_m", date = "2026-12-02", rrule = "FREQ=WEEKLY;BYDAY=WE;COUNT=3", googleEventId = "g_series")
        val occurrence = TestDocs.event(id = "ev_o", date = "2026-12-09", localSeries = true, recurring = "ev_m")
        val remoteInstance = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g_occ","summary":"주간 회의","recurringEventId":"g_series","start":{"date":"2026-12-09"},
                   "end":{"date":"2026-12-10"},"updated":"2026-11-01T00:00:00.000Z"}""",
            )!!,
        )!!
        val plan = Gcal.plan(listOf(master, occurrence), listOf(remoteInstance), dirty = emptySet())
        assertTrue(plan.creates.isEmpty())
        assertTrue(plan.pushes.isEmpty())
    }

    @Test
    fun `새 구글 일정은 로컬에 만들고 연결 정보를 새긴다`() {
        val remote = Gcal.parseRemote(
            Json.parseObjectOrNull(
                """{"id":"g_new","summary":"구글에서 만든 일정","start":{"date":"2026-12-06"},
                   "end":{"date":"2026-12-07"},"extendedProperties":{"private":{"kind":"personal"}},
                   "updated":"2026-12-01T00:00:00.000Z"}""",
            )!!,
        )!!
        val plan = Gcal.plan(emptyList(), listOf(remote), dirty = emptySet())
        assertEquals(1, plan.creates.size)
        val (applied, result) = Gcal.applyPlan(emptyList(), plan, now = "2026-12-02T00:00:00.000Z")
        assertEquals(1, result.created)
        val event = applied.first()
        assertEquals("g_new", event.googleEventId)
        assertEquals("구글에서 만든 일정", event.title)
        assertEquals(EventKind.PERSONAL, event.kind)
        assertEquals("2026-12-01T00:00:00.000Z", event.googleUpdated)
        assertTrue(event.googleSig.isNotEmpty())
    }

    @Test
    fun `올린 뒤에는 응답의 id 와 updated 로 서명을 새긴다`() {
        val event = TestDocs.event(id = "ev_1", date = "2026-12-02", rrule = "FREQ=DAILY;COUNT=3")
        val marked = Gcal.markPushed(
            event,
            Json.parseObjectOrNull("""{"id":"g_1","updated":"2026-12-02T01:00:00.000Z"}"""),
        )
        assertEquals("g_1", marked.googleEventId)
        assertEquals("2026-12-02T01:00:00.000Z", marked.googleUpdated)
        assertEquals(marked.signature, marked.googleSig)
        assertEquals("FREQ=DAILY;COUNT=3", marked.googleRruleSig)
    }

    @Test
    fun `구글 오류 사유를 화면 문구로 바꾼다`() {
        val rate = """{"error":{"code":403,"message":"Rate Limit Exceeded","errors":[{"reason":"rateLimitExceeded"}]}}"""
        assertTrue(Gcal.errorText(403, rate).contains("한도"))
        assertTrue(Gcal.errorText(403, rate).contains("Rate Limit Exceeded"))

        val forbidden = """{"error":{"code":403,"message":"Forbidden","errors":[{"reason":"forbidden"}]}}"""
        assertTrue(Gcal.errorText(403, forbidden).contains("거부"))

        val bad = """{"error":{"code":400,"message":"Invalid start time","errors":[{"reason":"invalid"}]}}"""
        assertTrue(Gcal.errorText(400, bad).contains("Invalid start time"))
        assertTrue(Gcal.errorText(0, null, offline = true).contains("인터넷"))
        assertTrue(Gcal.errorText(401, null).contains("다시 연결"))
    }

    @Test
    fun `다시 보내도 안 되는 4xx 만 영구 실패로 본다`() {
        assertTrue(Gcal.isPermanentFailure(400, "{}"))
        assertTrue(Gcal.isPermanentFailure(404, "{}"))
        assertTrue(Gcal.isPermanentFailure(403, """{"error":{"errors":[{"reason":"forbidden"}]}}"""))
        assertFalse(Gcal.isPermanentFailure(429, "{}"))
        assertFalse(Gcal.isPermanentFailure(401, "{}"))
        assertFalse(Gcal.isPermanentFailure(403, """{"error":{"errors":[{"reason":"rateLimitExceeded"}]}}"""))
        assertFalse(Gcal.isPermanentFailure(500, "{}"))
    }

    @Test
    fun `동기화 범위는 지난 60일에서 앞으로 366일`() {
        val win = Gcal.window("2026-12-02")
        assertEquals("2026-10-03", win.from)
        assertEquals("2027-12-03", win.to)
        assertTrue(win.timeMin.startsWith("2026-10-03T00:00:00"))
        assertTrue(win.timeMax.startsWith("2027-12-03T23:59:59"))
    }

    @Test
    fun `구글에 아직 없는 일정만 센다`() {
        val list = listOf(
            TestDocs.event(id = "a", googleEventId = "g"),
            TestDocs.event(id = "b"),
            TestDocs.event(id = "c", localSeries = true, recurring = "m"),
        )
        assertEquals(listOf("b"), Gcal.unlinked(list).map { it.id })
    }

    @Test
    fun `같은 secretaryId 가 둘이면 이미 연결된 짝을 빼앗지 않는다`() {
        val local = listOf(
            TestDocs.event(id = "ev_1", date = "2026-12-02", title = "점검"),
            TestDocs.event(id = "ev_other", date = "2026-12-03", title = "다른 일정", googleEventId = "G_a"),
        )
        val rows = listOf(
            Gcal.RemoteEvent(
                id = "G_a", title = "점검", memo = "", date = "2026-12-02", time = "", endDate = "",
                allDay = true, kind = EventKind.WORK, secretaryId = "ev_1",
                updated = "2026-12-01T00:00:00.000Z", recurring = "", eventType = "",
            ),
            Gcal.RemoteEvent(
                id = "G_b", title = "점검", memo = "", date = "2026-12-02", time = "", endDate = "",
                allDay = true, kind = EventKind.WORK, secretaryId = "ev_1",
                updated = "2026-12-02T00:00:00.000Z", recurring = "", eventType = "",
            ),
        )
        val plan = Gcal.plan(local, rows, dirty = setOf("ev_1"))
        // v1.2.3(F2): bySecret 를 목록으로 두고 아직 짝이 없는 행을 고른다.
        assertEquals(listOf("ev_1" to "G_b"), plan.links.map { it.id to it.gid })
        assertTrue(plan.creates.isEmpty())
    }

    @Test
    fun `본문은 제목이 비면 제목 없음으로 올린다`() {
        val body = Gcal.body(TestDocs.event(id = "a", title = "  "))
        // 정규화에서 제목이 비면 일정이 되지 않으므로 직접 만든 값으로 확인한다
        assertEquals("(제목 없음)", Gcal.body(TestDocs.event(id = "a", title = "")).string("summary"))
        assertNotNull(body)
    }

    private fun plain(
        id: String,
        date: String = "2026-12-02",
        title: String = "점검",
        secretary: String = "",
        recurring: String = "",
    ) = Gcal.RemoteEvent(
        id = id, title = title, memo = "", date = date, time = "", endDate = "",
        allDay = true, kind = EventKind.WORK, secretaryId = secretary,
        updated = "2026-12-01T00:00:00.000Z", recurring = recurring, eventType = "",
    )

    @Test
    fun `PATCH 404 뒤에는 같은 내용의 구글 일정에 다시 붙는다`() {
        val event = TestDocs.event(id = "ev_1", date = "2026-12-02", title = "점검")
        // ① secretaryId 가 같은 사본을 우선
        assertEquals(
            "G_sec",
            Gcal.alternateGid(event, listOf(plain("G_other", title = "다른 일정"), plain("G_sec", secretary = "ev_1")), emptySet()),
        )
        // ② 없으면 같은 날·분류·제목
        assertEquals("G_twin", Gcal.alternateGid(event, listOf(plain("G_other", title = "다른 일정"), plain("G_twin")), emptySet()))
        // ③ 이미 다른 일정과 짝이 맞은 id 는 쓰지 않는다
        assertEquals("", Gcal.alternateGid(event, listOf(plain("G_twin")), setOf("G_twin")))
        // ④ 내용이 다르면 새로 만든다
        assertEquals("", Gcal.alternateGid(event, listOf(plain("G_other", date = "2026-12-09")), emptySet()))
    }

    @Test
    fun `반복 머리로 다시 붙을 때는 남의 시리즈 회차가 아니라 부모 시리즈에 붙는다`() {
        val master = TestDocs.event(
            id = "ev_m", date = "2026-12-05", title = "근무",
            rrule = "FREQ=WEEKLY;BYDAY=SA", googleEventId = "G1",
        )
        val rows = listOf(plain("G2_1205", date = "2026-12-05", title = "근무", recurring = "G2"))
        assertEquals("G2", Gcal.alternateGid(master, rows, emptySet()))
        // 이미 다른 머리가 쓰는 시리즈면 붙지 않는다
        assertEquals("", Gcal.alternateGid(master, rows, setOf("G2")))
    }
}
