package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.18.1 — 반복 일정 회차별 수정·삭제와 공용 `exdates` 규약 테스트.
 *
 * 웹 일정수첩 v1.48 · DesktopCalendar v1.0.45 와 같은 `exdates`(`YYYY-MM-DD` 문자열 배열, 정렬·중복 제거)를
 * 머리 일정에 두고, `이 회차만 삭제/수정` 은 그 날짜를 `exdates` 에 넣는다. 머리 날짜를 빼면 머리를 다음 회차로
 * 옮기고 COUNT 를 줄인다(웹 v1.48 과 같은 규칙 — `exdates` 에 머리 날짜는 들어가지 않는다).
 */
class RepeatScopeTest {

    private val now = "2026-12-02T00:00:00.000Z"

    private fun master(count: Int = 4): Event = TestDocs.event(
        id = "ev_m",
        date = "2026-12-02",
        time = "10:00",
        title = "주간 회의",
        kind = EventKind.WORK,
        rrule = Rrule.build(
            RepeatSpec(mode = RepeatMode.WEEKLY, weekdays = listOf(3), end = RepeatEnd.COUNT, count = count),
            "2026-12-02",
            "10:00",
        ),
    )

    private fun series(count: Int = 4): List<Event> =
        Series.generate(listOf(master(count)), master(count), now)

    private fun masterAt(list: List<Event>) = list.first { it.id == "ev_m" }

    // ------------------------------ exdates 규약 ------------------------------

    @Test
    fun `exdates 는 정렬하고 중복과 잘못된 날짜를 거른다`() {
        assertEquals(
            listOf("2026-12-09", "2026-12-16"),
            Events.normalizeExdates(listOf("2026-12-16", "2026-12-09", "2026-12-16", "아무말", "2026-13-40", " ")),
        )
        assertEquals(emptyList<String>(), Events.normalizeExdates(null))
    }

    @Test
    fun `머리의 exdates 는 JSON 으로 저장하고 다시 읽는다`() {
        val m = master().copy(exdates = listOf("2026-12-16", "2026-12-09", "2026-12-09"))
        val json = m.toJson()
        val arr = json.arr("exdates")!!
        assertEquals(listOf("2026-12-09", "2026-12-16"), arr.items.map { (it as JsonValue.Str).value })

        val back = Events.fromJson(Json.parseObjectOrNull(Json.encode(json))!!, now)!!
        assertEquals(listOf("2026-12-09", "2026-12-16"), back.exdates)
        // 다시 써도 같은 exdates
        assertEquals(listOf("2026-12-09", "2026-12-16"), back.toJson().arr("exdates")!!.items.map { (it as JsonValue.Str).value })
    }

    @Test
    fun `exdates 가 없으면 예전 저장 모양 그대로 쓴다`() {
        val json = master().toJson()
        assertNull(json["exdates"])
        assertTrue(Events.fromJson(Json.parseObjectOrNull(Json.encode(json))!!, now)!!.exdates.isEmpty())
    }

    @Test
    fun `머리가 아닌 일정의 exdates 는 무시한다`() {
        val plain = """{"id":"ev_1","date":"2026-12-02","title":"보통","rrule":"","exdates":["2026-12-02"]}"""
        val e = Events.fromJson(Json.parseObjectOrNull(plain)!!, now)!!
        assertTrue(e.exdates.isEmpty())
        assertFalse(e.isExcludedInstance)
    }

    @Test
    fun `쉼표로 이은 exdates 문자열도 받는다`() {
        val raw = """{"id":"ev_m","date":"2026-12-02","title":"회의","rrule":"FREQ=WEEKLY;BYDAY=WE","exdates":"2026-12-16, 2026-12-09"}"""
        val e = Events.fromJson(Json.parseObjectOrNull(raw)!!, now)!!
        assertEquals(listOf("2026-12-09", "2026-12-16"), e.exdates)
    }

    @Test
    fun `머리 날짜가 exdates 에 적혀 있어도 머리는 그대로 보인다`() {
        // 웹 일정수첩 v1.48 · DesktopCalendar v1.0.45 와 같이 머리는 exdates 에 자기 날짜가 있어도 그대로 그린다
        val m = master().copy(exdates = listOf("2026-12-02"))
        val list = Series.generate(listOf(m), m, now)
        assertFalse(m.isExcludedInstance)
        assertEquals(list.size, Events.display(list).size)
        assertTrue(Events.display(list).any { it.id == "ev_m" })
        // 엄청나게 회차를 만들 때도 머리 날짜는 한 자리로 세지 않는다(회차는 2회차부터)
        assertEquals(listOf("2026-12-02", "2026-12-09", "2026-12-16", "2026-12-23"), Events.sort(list).map { it.date })
    }

    // ------------------------------ 회차 생성 · 채우기 ------------------------------

    @Test
    fun `exdates 에 든 날짜에는 회차를 만들지 않는다`() {
        val m = master().copy(exdates = listOf("2026-12-16"))
        val list = Series.generate(listOf(m), m, now)
        assertEquals(listOf("2026-12-02", "2026-12-09", "2026-12-23"), Events.sort(list).map { it.date })
        assertFalse(list.any { it.localSeries && it.date == "2026-12-16" })
    }

    @Test
    fun `COUNT 는 제외 날짜도 한 자리로 센다`() {
        // COUNT=4, 12-02·12-09·12-16·12-23 중 12-16 제외 → 보이는 회차는 3개뿐(뒤로 밀려 4개가 되지 않는다)
        val m = master().copy(exdates = listOf("2026-12-16"))
        val list = Series.generate(listOf(m), m, now)
        assertEquals(listOf("2026-12-02", "2026-12-09", "2026-12-23"), Events.sort(list).map { it.date })
    }

    @Test
    fun `topUp 은 exdates 날짜를 건너뛰고 남아 있던 옛 회차도 치운다`() {
        val m = master().copy(exdates = listOf("2026-12-16"))
        val stale = series(4) // exdates 없이 만든 회차들 (12-16 포함)
        assertTrue(stale.any { it.localSeries && it.date == "2026-12-16" })
        val list = stale.map { if (it.id == "ev_m") m else it }
        val topped = Series.topUp(list, now)
        assertEquals(listOf("2026-12-02", "2026-12-09", "2026-12-23"), Events.sort(topped).map { it.date })
        // 다시 불러도 12-16 은 살아나지 않는다
        assertFalse(Series.topUp(topped, now).any { it.date == "2026-12-16" })
    }

    // ------------------------------ 이 회차만 삭제 ------------------------------

    @Test
    fun `회차를 이 회차만 삭제하면 머리 exdates 에 날짜가 들어가고 그 회차만 빠진다`() {
        val list = series(4)
        val target = list.first { it.localSeries && it.date == "2026-12-16" }
        val outcome = Series.excludeDate(list, "ev_m", target.date, now) as Series.Exclusion.Occurrence
        assertEquals("2026-12-16", outcome.dateKey)
        assertEquals(target.id, outcome.removed.id)
        assertEquals(listOf("2026-12-02", "2026-12-09", "2026-12-23"), Events.sort(outcome.list).map { it.date })
        assertEquals(listOf("2026-12-16"), masterAt(outcome.list).exdates)
        // 다시 채워도 12-16 은 살아나지 않는다
        assertFalse(Series.topUp(outcome.list, now).any { it.date == "2026-12-16" })
    }

    @Test
    fun `머리 날짜를 이 회차만 삭제하면 머리가 다음 회차로 옮겨가고 COUNT 가 준다`() {
        val list = series(4) // 12-02(머리), 12-09, 12-16, 12-23 · COUNT=4
        val outcome = Series.excludeDate(list, "ev_m", "2026-12-02", now)
        assertTrue(outcome is Series.Exclusion.HeadMoved)
        val moved = outcome as Series.Exclusion.HeadMoved
        assertEquals("2026-12-02", moved.oldDate)
        assertEquals("2026-12-09", moved.nextDate)

        val m = masterAt(moved.list)
        assertEquals("2026-12-09", m.date)
        assertEquals("FREQ=WEEKLY;BYDAY=WE;COUNT=3", m.rrule)
        // 웹·데스크톱과 같이 exdates 에 머리 날짜를 남기지 않는다
        assertTrue(m.exdates.isEmpty())
        assertFalse(m.isExcludedInstance)
        // 12-09(머리) · 12-16 · 12-23 — 12-02 는 사라졌다
        assertEquals(listOf("2026-12-09", "2026-12-16", "2026-12-23"), Events.sort(moved.list).map { it.date })
        assertEquals(listOf("2026-12-16", "2026-12-23"), moved.list.filter { it.localSeries }.map { it.date }.sorted())
        // 되살아나지 않는다
        assertEquals(3, Series.topUp(moved.list, now).size)
    }

    @Test
    fun `머리 날짜를 빼고 남는 회차가 하나면 머리가 단일 일정이 된다`() {
        val list = series(2) // 12-02(머리), 12-09 · COUNT=2
        val outcome = Series.excludeDate(list, "ev_m", "2026-12-02", now)
        assertTrue(outcome is Series.Exclusion.HeadBecameSingle)
        val single = outcome as Series.Exclusion.HeadBecameSingle
        val m = masterAt(single.list)
        assertEquals("2026-12-09", m.date)
        assertEquals("", m.rrule)
        assertTrue(m.exdates.isEmpty())
        assertEquals(1, single.list.size)
        assertFalse(m.isLocalSeriesMember())
    }

    @Test
    fun `머리 날짜를 빼고 남는 회차가 없으면 HeadEmpty`() {
        val m = master(2).copy(exdates = listOf("2026-12-09"))
        val list = Series.generate(listOf(m), m, now) // 12-02만 남음
        assertEquals(listOf("2026-12-02"), list.map { it.date })
        val outcome = Series.excludeDate(list, "ev_m", "2026-12-02", now)
        assertTrue(outcome is Series.Exclusion.HeadEmpty)
    }

    @Test
    fun `구글 시리즈 회차처럼 로컬 머리가 없으면 이 회차만 다룰 수 없다`() {
        val google = TestDocs.event(id = "g_1", date = "2026-12-09", recurring = "gseries", googleRecurringId = "gseries")
        val google2 = TestDocs.event(id = "g_2", date = "2026-12-16", recurring = "gseries", googleRecurringId = "gseries")
        val list = listOf(google, google2)
        assertFalse(Series.canSingle(list, "g_1"))
        assertNull(Series.excludeDate(list, "gseries", "2026-12-09", now))
        assertNull(Series.editSingle(list, "g_1", now) { it })
        // 시리즈 머리와 로컬 회차
        val s = series(4)
        assertTrue(Series.canSingle(s, "ev_m"))
        assertTrue(Series.canSingle(s, s.first { it.localSeries }.id))
        assertFalse(Series.canSingle(listOf(TestDocs.event(id = "ev_1")), "ev_1"))
    }

    // ------------------------------ 이 회차만 수정 ------------------------------

    @Test
    fun `이 회차만 수정하면 원래 회차는 exdates 로 빠지고 새 단일 일정이 생긴다`() {
        val list = series(4)
        val target = list.first { it.localSeries && it.date == "2026-12-16" }
        val outcome = Series.editSingle(list, target.id, now) { src ->
            src.edited(title = "주간 회의 (특별)", memo = "이번 주만 장소 변경")
        }!!
        assertEquals("2026-12-16", outcome.originalDate)
        assertFalse(outcome.headMoved)
        assertFalse(outcome.becameSingle)
        val created = outcome.created
        assertTrue(created.id != target.id)
        assertEquals("주간 회의 (특별)", created.title)
        assertEquals("2026-12-16", created.date)
        assertEquals("10:00", created.time)
        assertEquals("이번 주만 장소 변경", created.memo)
        assertFalse(created.localSeries)
        assertEquals("", created.recurring)
        assertEquals("", created.googleRecurringId)
        assertEquals("", created.rrule)
        assertTrue(created.exdates.isEmpty())
        assertEquals("", created.googleEventId)
        assertEquals(now, created.createdAt)
        // 목록: 머리 + 남은 회차 2 + 새 단일 일정
        assertEquals(listOf("2026-12-16"), masterAt(outcome.list).exdates)
        assertFalse(outcome.list.any { it.id == target.id })
        assertEquals(
            listOf("2026-12-02", "2026-12-09", "2026-12-23"),
            outcome.list.filter { it.localSeries || it.id == "ev_m" }.map { it.date }.sorted(),
        )
        // topUp 해도 원래 회차가 되살아나지 않고 새 단일 일정이 남는다
        val topped = Series.topUp(outcome.list, now)
        assertEquals(1, topped.count { it.date == "2026-12-16" })
        assertEquals(created.id, topped.first { it.date == "2026-12-16" }.id)
    }

    @Test
    fun `머리 날짜를 이 회차만 수정하면 머리는 다음 회차로 가고 원래 날짜에 새 단일 일정이 생긴다`() {
        val list = series(4)
        val outcome = Series.editSingle(list, "ev_m", now) { src -> src.edited(title = "첫 회차만 다르게") }!!
        assertTrue(outcome.headMoved)
        assertFalse(outcome.becameSingle)
        val m = masterAt(outcome.list)
        assertEquals("2026-12-09", m.date)
        assertEquals("FREQ=WEEKLY;BYDAY=WE;COUNT=3", m.rrule)
        assertTrue(m.exdates.isEmpty())
        val created = outcome.created
        assertTrue(created.id != "ev_m")
        assertEquals("2026-12-02", created.date)
        assertEquals("첫 회차만 다르게", created.title)
        assertEquals("", created.rrule)
        assertFalse(created.localSeries)
        // 12-02(새 단일) · 12-09(머리) · 12-16 · 12-23
        assertEquals(listOf("2026-12-02", "2026-12-09", "2026-12-16", "2026-12-23"), Events.sort(outcome.list).map { it.date })
        assertEquals(listOf("2026-12-16", "2026-12-23"), outcome.list.filter { it.localSeries }.map { it.date }.sorted())
    }

    @Test
    fun `머리 날짜를 이 회차만 수정했는데 남는 회차가 하나면 반복이 끝난다`() {
        val list = series(2) // 12-02(머리), 12-09 · COUNT=2
        val outcome = Series.editSingle(list, "ev_m", now) { src -> src.edited(title = "마지막 하나") }!!
        assertTrue(outcome.headMoved)
        assertFalse(outcome.becameSingle)
        val m = masterAt(outcome.list)
        assertEquals("2026-12-09", m.date)
        assertEquals("", m.rrule) // HeadBecameSingle 로 머리가 단일이 됐다
        assertEquals(listOf("2026-12-02", "2026-12-09"), Events.sort(outcome.list).map { it.date })
        assertEquals("마지막 하나", outcome.created.title)
    }

    @Test
    fun `머리 날짜를 빼고 남는 회차가 없으면 머리 자신이 일반 일정으로 바뀐다`() {
        val m = master(2).copy(exdates = listOf("2026-12-09"))
        val list = Series.generate(listOf(m), m, now) // 12-02 만
        val outcome = Series.editSingle(list, "ev_m", now) { src -> src.edited(title = "이제 반복 아님") }!!
        assertTrue(outcome.becameSingle)
        assertEquals("ev_m", outcome.created.id)
        assertEquals("이제 반복 아님", outcome.created.title)
        val converted = masterAt(outcome.list)
        assertEquals("", converted.rrule)
        assertTrue(converted.exdates.isEmpty())
        assertFalse(converted.localSeries)
        assertEquals(1, outcome.list.size)
    }

    // ------------------------------ exdates 정리 · 구글 서명 ------------------------------

    @Test
    fun `반복 규칙이 바뀌면 새 반복에 있는 제외 날짜만 남긴다`() {
        val m = master(4).copy(exdates = listOf("2026-12-16", "2027-06-09"))
        // 주간 → 매일, 시작 날짜 그대로: 12-16 은 여전히 반복에 있고 2027-06-09 도 매일 반복 안에 있다
        val pruned = Series.pruneExdates(m)
        assertEquals(listOf("2026-12-16"), pruned.exdates) // 2027-06-09 는 COUNT=4 의 4회차 밖
        // 반복을 끄면 exdates 도 사라진다
        assertTrue(Series.pruneExdates(m.copy(rrule = "")).exdates.isEmpty())
        // 날짜를 옮기면 머리 날짜는 exdates 에 남지 않는다
        val moved = Series.pruneExdates(master(4).copy(date = "2026-12-02", exdates = listOf("2026-12-02")))
        assertTrue(moved.exdates.isEmpty())
    }

    @Test
    fun `구글 반복 서명은 exdates 가 있을 때만 달라진다`() {
        val m = master(4)
        assertEquals("FREQ=WEEKLY;BYDAY=WE;COUNT=4", Rrule.googleSig(m))
        assertEquals("FREQ=WEEKLY;BYDAY=WE;COUNT=4|EX:2026-12-16", Rrule.googleSig(m.copy(exdates = listOf("2026-12-16"))))
        assertEquals("", Rrule.googleSig(m.copy(localSeries = true)))
        assertEquals("", Rrule.googleSig(TestDocs.event()))
    }

    // ------------------------------ 특수 RRULE ------------------------------

    @Test
    fun `우리 편집기가 다시 만들 수 있는 RRULE 만 지원으로 본다`() {
        assertTrue(Rrule.isSupported("FREQ=WEEKLY;BYDAY=WE;COUNT=4"))
        assertTrue(Rrule.isSupported("FREQ=WEEKLY;INTERVAL=2;BYDAY=TU"))
        assertTrue(Rrule.isSupported("FREQ=DAILY"))
        assertTrue(Rrule.isSupported("FREQ=MONTHLY;BYMONTHDAY=2"))
        assertTrue(Rrule.isSupported("FREQ=YEARLY;UNTIL=20270301"))

        assertFalse(Rrule.isSupported("FREQ=WEEKLY;BYDAY=2SU"))       // 셋째 주 일요일 같은 위치 요일
        assertFalse(Rrule.isSupported("FREQ=DAILY;INTERVAL=2"))        // 편집기는 격주만 만든다
        assertFalse(Rrule.isSupported("FREQ=MONTHLY;BYSETPOS=-1;BYDAY=FR"))
        assertFalse(Rrule.isSupported("FREQ=WEEKLY;WKST=SU"))
        assertFalse(Rrule.isSupported("FREQ=HOURLY;COUNT=3"))
    }

    @Test
    fun `특수 RRULE 은 원문을 보존하고 시리즈를 잘못 펼치지 않는다`() {
        val raw = """{"id":"ev_x","date":"2026-12-02","title":"구글 반복","rrule":"FREQ=WEEKLY;BYDAY=2SU;COUNT=6"}"""
        val e = Events.fromJson(Json.parseObjectOrNull(raw)!!, now)!!
        assertEquals("FREQ=WEEKLY;BYDAY=2SU;COUNT=6", e.rrule)
        assertTrue(Rrule.isSpecial(e.rrule))
        // 다시 써도 원문 그대로
        assertEquals("FREQ=WEEKLY;BYDAY=2SU;COUNT=6", e.toJson().string("rrule"))
        // 펼치지 않는다(편집기 잠금 대상)
        assertEquals(listOf(e), Series.generate(listOf(e), e, now))
        assertEquals(listOf(e), Series.topUp(listOf(e), now))
        // 특수 규칙에는 이 회차만 삭제·수정을 할 수 없다(제외 날짜를 안전하게 다룰 수 없다)
        assertNull(Series.excludeDate(listOf(e), "ev_x", "2026-12-02", now))

        // FREQ=HOURLY 도 원문 보존(cleanRrule 는 여전히 거른다)
        val hourly = """{"id":"ev_h","date":"2026-12-02","title":"매시","rrule":"FREQ=HOURLY;COUNT=3"}"""
        val h = Events.fromJson(Json.parseObjectOrNull(hourly)!!, now)!!
        assertEquals("FREQ=HOURLY;COUNT=3", h.rrule)
        assertEquals("", Events.cleanRrule("FREQ=HOURLY;COUNT=3"))
    }

    @Test
    fun `특수 RRULE 이 아닌 보통 반복은 그대로 저장한다`() {
        val e = Events.fromJson(Json.parseObjectOrNull(Json.encode(master().toJson()))!!, now)!!
        assertEquals("FREQ=WEEKLY;BYDAY=WE;COUNT=4", e.rrule)
        assertFalse(Rrule.isSpecial(e.rrule))
    }
}

private fun Event.isLocalSeriesMember(): Boolean = localSeries || recurring.isNotEmpty()
