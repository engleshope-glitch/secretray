package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * v1.2.20 잠금화면 배경 — 날짜 계산 · 연도 진행률 · 3개월 점 달력 · D-Day · 할 일 2×2 · 설정.
 */
class LockscreenTest {

    // ------------------------------ 연도 진행률 ------------------------------

    @Test
    fun `연도 진행률은 12월 28일에 99퍼센트와 3일 남음이다`() {
        val p = LockscreenYear.progress("2026-12-28")!!
        assertEquals(2026, p.year)
        assertEquals(362, p.dayOfYear)
        assertEquals(365, p.daysInYear)
        assertEquals(99, p.percent)
        assertEquals(3, p.daysLeft)
        assertEquals("12. 28.", p.todayText)
        assertEquals("3일 남음", p.remainingText)
    }

    @Test
    fun `연도의 마지막 날은 100퍼센트 마지막 날이다`() {
        val p = LockscreenYear.progress(LocalDate.of(2026, 12, 31))!!
        assertEquals(100, p.percent)
        assertEquals(0, p.daysLeft)
        assertEquals("마지막 날", p.remainingText)
        assertEquals("12. 31.", p.todayText)
    }

    @Test
    fun `윤년은 366일로 나눈다`() {
        assertEquals(366, LockscreenYear.progress(LocalDate.of(2024, 12, 31))!!.daysInYear)
        val first = LockscreenYear.progress(LocalDate.of(2026, 1, 1))!!
        assertEquals(1, first.dayOfYear)
        assertEquals(0, first.percent)
        assertEquals(364, first.daysLeft)
        assertEquals(17, LockscreenYear.progress(LocalDate.of(2024, 3, 1))!!.percent) // 61/366 = 16.67 → 17
    }

    @Test
    fun `잘못된 날짜는 null 이다`() {
        assertNull(LockscreenYear.progress("2026-02-30"))
        assertNull(LockscreenYear.progress(""))
    }

    // ------------------------------ 3개월 점 달력 ------------------------------

    @Test
    fun `전월 당월 익월 세 달의 라벨과 순서를 만든다`() {
        val months = LockscreenDots.months(LocalDate.of(2026, 12, 28))
        assertEquals(listOf("11월", "12월", "1월"), months.map { it.label })
        assertEquals(listOf("2026-11", "2026-12", "2027-01"), months.map { it.monthKey })
        assertEquals(listOf(false, true, false), months.map { it.isCurrent })
    }

    @Test
    fun `11월 2026은 일요일 시작 5줄이고 30일까지다`() {
        val nov = LockscreenDots.months(LocalDate.of(2026, 12, 28))[0]
        assertEquals(5, nov.weeks.size)
        assertTrue(nov.weeks.all { it.size == 7 })
        assertEquals(1, nov.weeks[0][0]!!.day)
        assertEquals(29, nov.weeks[4][0]!!.day)
        assertEquals(30, nov.weeks[4][1]!!.day)
        assertNull(nov.weeks[4][2])
        // 지난달은 모두 지난 날(밝은 점)
        assertTrue(nov.weeks.flatMap { it }.filterNotNull().all { it.state == DotState.PAST })
    }

    @Test
    fun `12월 2026은 화요일 시작이고 어제 오늘 내일의 점 상태가 갈린다`() {
        val dec = LockscreenDots.months(LocalDate.of(2026, 12, 28))[1]
        assertEquals(5, dec.weeks.size)
        assertNull(dec.weeks[0][0])
        assertNull(dec.weeks[0][1])
        assertEquals(1, dec.weeks[0][2]!!.day)
        assertEquals(31, dec.weeks[4][4]!!.day)
        assertNull(dec.weeks[4][5])
        assertEquals(DotState.PAST, dec.weeks[4][0]!!.state) // 27일
        assertEquals(DotState.TODAY, dec.weeks[4][1]!!.state) // 28일
        assertEquals(DotState.FUTURE, dec.weeks[4][2]!!.state) // 29일
        assertEquals("2026-12-28", dec.weeks[4][1]!!.dateKey)
        assertEquals(1, dec.weeks.flatMap { it }.filterNotNull().count { it.state == DotState.TODAY })
    }

    @Test
    fun `1월 2027은 금요일 시작 6줄이고 모두 앞날이다`() {
        val jan = LockscreenDots.months(LocalDate.of(2026, 12, 28))[2]
        assertEquals(6, jan.weeks.size)
        assertEquals(1, jan.weeks[0][5]!!.day)
        assertEquals(31, jan.weeks[5][0]!!.day)
        assertNull(jan.weeks[5][1])
        assertTrue(jan.weeks.flatMap { it }.filterNotNull().all { it.state == DotState.FUTURE })
    }

    // ------------------------------ D-Day ------------------------------

    private fun ev(
        id: String,
        date: String,
        title: String = "일정",
        endDate: String = "",
        kind: EventKind = EventKind.WORK,
        important: Boolean = false,
        done: Boolean = false,
    ) = Event(
        id = id, date = date, endDate = endDate, title = title, kind = kind,
        important = important, done = done, createdAt = "2026-12-01T00:00:00.000Z",
    )

    @Test
    fun `D 표기는 0이면 D-Day 양수면 D-N 음수면 D+N`() {
        assertEquals("D-Day", LockscreenDdayPicker.ddayText(0))
        assertEquals("D-3", LockscreenDdayPicker.ddayText(3))
        assertEquals("D+4", LockscreenDdayPicker.ddayText(-4))
    }

    @Test
    fun `기념일이나 중요 일정 중 가장 가까운 한 건을 고른다`() {
        val events = listOf(
            ev("a", "2027-01-10", "신년 모임", kind = EventKind.ANNIVERSARY),
            ev("b", "2026-12-29", "발표", kind = EventKind.WORK, important = true),
            ev("c", "2026-12-27", "그냥 모임", kind = EventKind.PERSONAL), // 기념일도 중요도 아님
            ev("d", "2026-12-30", "끝난 기념일", kind = EventKind.ANNIVERSARY, done = true),
        )
        val pick = LockscreenDdayPicker.pick(events, "2026-12-28")!!
        assertEquals("b", pick.eventId)
        assertEquals("D-1", pick.label)
        assertEquals("12. 29.", pick.subtitle)
        assertEquals(1, pick.diffDays)
    }

    @Test
    fun `진행 중인 여러 날 D-Day 는 시작일 기준 D+N 과 기간 부제를 보여 준다`() {
        val events = listOf(
            ev("trip", "2026-12-24", "미국 여행", endDate="2026-12-28", kind = EventKind.ANNIVERSARY),
            ev("far", "2027-02-01", "먼 기념일", kind = EventKind.ANNIVERSARY),
        )
        val pick = LockscreenDdayPicker.pick(events, "2026-12-28")!!
        assertEquals("trip", pick.eventId)
        assertEquals("D+4", pick.label)
        assertEquals("12. 24. ~ 12. 28.", pick.subtitle)
    }

    @Test
    fun `오늘 시작하는 기념일은 D-Day 와 오늘 날짜 부제다`() {
        val pick = LockscreenDdayPicker.pick(
            listOf(ev("t", "2026-12-28", "생일", kind = EventKind.ANNIVERSARY)),
            "2026-12-28",
        )!!
        assertEquals("D-Day", pick.label)
        assertEquals("오늘 12. 28.", pick.subtitle)
    }

    @Test
    fun `끝난 D-Day 는 30일 안에서만 가장 최근 것을 보여 준다`() {
        val recent = ev("r", "2026-12-01", "최근 기념일", kind = EventKind.ANNIVERSARY)
        val old = ev("o", "2026-10-01", "오래된 기념일", kind = EventKind.ANNIVERSARY)
        val pick = LockscreenDdayPicker.pick(listOf(recent, old), "2026-12-28")!!
        assertEquals("r", pick.eventId)
        assertEquals("D+27", pick.label)
        assertNull(LockscreenDdayPicker.pick(listOf(old), "2026-12-28"))
        assertNull(LockscreenDdayPicker.pick(emptyList(), "2026-12-28"))
    }

    // ------------------------------ 할 일 읽기 · 2×2 ------------------------------

    private val todosJson = """
        {
          "version": 1,
          "events": [],
          "todos": [
            { "id": "td1", "text": "견적서 보내기", "kind": "work", "pinned": true, "done": false,
              "createdAt": "2026-12-01T00:00:00.000Z", "due": { "date": "2027-01-05" } },
            { "id": "td2", "text": "내일 마감 보고서", "kind": "work", "pinned": true, "done": false,
              "createdAt": "2026-12-02T00:00:00.000Z", "due": { "date": "2027-01-01", "time": "14:30" } },
            { "id": "td3", "text": "장보기", "kind": "personal", "pinned": false, "done": false,
              "createdAt": "2026-12-03T00:00:00.000Z", "dueDate": "2026-12-31" },
            { "id": "td4", "text": "책 읽기", "kind": "personal", "pinned": false, "done": false,
              "createdAt": "2026-12-04T00:00:00.000Z" },
            { "id": "td5", "text": "끝난 일", "kind": "work", "pinned": true, "done": true,
              "createdAt": "2026-12-05T00:00:00.000Z" },
            { "id": "td6", "text": "중요 표시만", "kind": "work", "pinned": false, "done": false,
              "createdAt": "2026-12-06T00:00:00.000Z", "important": true },
            { "id": "td7", "text": "   ", "kind": "work", "pinned": false, "done": false },
            { "id": "td8", "text": "옛 문자열 마감", "kind": "work", "pinned": false, "done": false,
              "due": "2026-12-30" }
          ]
        }
    """.trimIndent()

    @Test
    fun `문서의 todos 를 읽어 끝난 일과 빈 제목을 거른다`() {
        val doc = Json.parseObjectOrNull(todosJson)!!
        val todos = LockscreenTodos.fromDocument(doc)
        assertEquals(listOf("td1", "td2", "td3", "td4", "td6", "td8"), todos.map { it.id })
        assertEquals("2027-01-01", todos.first { it.id == "td2" }.dueDate)
        assertEquals("2026-12-31", todos.first { it.id == "td3" }.dueDate) // 옛 dueDate 키
        assertEquals("2026-12-30", todos.first { it.id == "td8" }.dueDate) // 문자열 due
        assertTrue(todos.first { it.id == "td1" }.pinned)
        assertTrue(todos.first { it.id == "td6" }.importantFlag)
        assertTrue(LockscreenTodos.fromDocument(JsonValue.Obj()).isEmpty())
    }

    @Test
    fun `중요는 고정 중요표시 급함은 마감이 지났거나 이틀 안이다`() {
        val doc = Json.parseObjectOrNull(todosJson)!!
        val todos = LockscreenTodos.fromDocument(doc)
        val today = "2026-12-31"
        val t1 = todos.first { it.id == "td1" } // 고정, 1/5 마감(5일 뒤)
        assertTrue(t1.isImportant)
        assertFalse(t1.isUrgent(today))
        val t2 = todos.first { it.id == "td2" } // 고정, 1/1 마감(1일 뒤)
        assertTrue(t2.isImportant)
        assertTrue(t2.isUrgent(today))
        val t3 = todos.first { it.id == "td3" } // 오늘 마감
        assertTrue(t3.isUrgent(today))
        val t8 = todos.first { it.id == "td8" } // 어제 마감(지남)
        assertTrue(t8.isUrgent(today))
        val t4 = todos.first { it.id == "td4" } // 마감 없음
        assertFalse(t4.isUrgent(today))
        // 경계: 오늘부터 2일 뒤(모레)는 급함, 3일 뒤는 아님
        assertTrue(LockscreenTodo("x", "a", dueDate = "2027-01-02").isUrgent(today))
        assertFalse(LockscreenTodo("x", "a", dueDate = "2027-01-03").isUrgent(today))
        assertTrue(LockscreenTodo("x", "a", urgentFlag = true).isUrgent(today))
    }

    @Test
    fun `2x2 매트릭스는 네 칸으로 나누고 마감이 가까운 순으로 정렬한다`() {
        val todos = LockscreenTodos.fromDocument(Json.parseObjectOrNull(todosJson)!!)
        val m = LockscreenEisenhower.matrix(todos, "2026-12-31")
        assertEquals(4, m.quadrants.size)
        assertEquals(listOf("중요 + 급함", "중요", "급함", "둘 다 아님"), m.quadrants.map { it.label })
        assertEquals(listOf("td2"), m.quadrants[0].items.map { it.id })
        // 중요: td1(1/5 마감) → td6(마감 없음)
        assertEquals(listOf("td1", "td6"), m.quadrants[1].items.map { it.id })
        // 급함: td8(어제 마감) → td3(오늘 마감)
        assertEquals(listOf("td8", "td3"), m.quadrants[2].items.map { it.id })
        assertEquals(listOf("td4"), m.quadrants[3].items.map { it.id })
        assertEquals(6, m.total)
    }

    // ------------------------------ 설정 ------------------------------

    @Test
    fun `설정은 JSON 으로 저장하고 그대로 읽는다`() {
        val s = LockscreenSettings(
            autoUpdate = true,
            mode = LockscreenMode.DOT_MONTHS,
            topMarginPct = 38,
            cardOpacityPct = 90,
            background = LockscreenBackground.PHOTO,
            photoUri = "content://media/picker/0/photo%201",
            showDday = false,
            showProgress = true,
            showWeek = false,
            showTodos = true,
        )
        assertEquals(s, LockscreenSettings.decode(s.encode()))
    }

    @Test
    fun `설정 기본값과 범위 보정`() {
        val d = LockscreenSettings.decode(null)
        assertEquals(LockscreenSettings.DEFAULT, d)
        assertFalse(d.autoUpdate)
        assertEquals(LockscreenMode.YEAR_BAR, d.mode)
        assertEquals(34, d.topMarginPct)
        assertEquals(82, d.cardOpacityPct)
        assertEquals(LockscreenBackground.DARK, d.effectiveBackground)
        assertEquals(d, LockscreenSettings.decode("not json"))
        val clamped = LockscreenSettings(topMarginPct = 5, cardOpacityPct = 300).normalized()
        assertEquals(LockscreenSettings.TOP_MIN, clamped.topMarginPct)
        assertEquals(LockscreenSettings.OPACITY_MAX, clamped.cardOpacityPct)
        assertEquals(LockscreenSettings.TOP_MAX, LockscreenSettings(topMarginPct = 99).normalized().topMarginPct)
        assertEquals(LockscreenSettings.OPACITY_MIN, LockscreenSettings(cardOpacityPct = 1).normalized().cardOpacityPct)
        // 사진을 고르지 않았으면 사진 배경이어도 기본 다크로 그린다
        val noPhoto = LockscreenSettings(background = LockscreenBackground.PHOTO, photoUri = " ")
        assertEquals(LockscreenBackground.DARK, noPhoto.effectiveBackground)
    }

    // ------------------------------ 자동 업데이트 시각 ------------------------------

    @Test
    fun `자동 업데이트는 다음 0시 1분까지 기다린다`() {
        val zone = ZoneId.of("Asia/Seoul")
        val night = ZonedDateTime.of(2026, 12, 31, 23, 59, 30, 0, zone).toInstant().toEpochMilli()
        assertEquals(90_000L, LockscreenSchedule.initialDelayMillis(night, zone))
        val before = ZonedDateTime.of(2026, 12, 31, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(61 * 60_000L, LockscreenSchedule.initialDelayMillis(before, zone))
        // 0시 1분을 지난 직후 — 오늘 0시 1분은 이미 지났으니 내일로 잡되, 최소 1분은 기다린다
        val justAfter = ZonedDateTime.of(2027, 1, 1, 0, 0, 30, 0, zone).toInstant().toEpochMilli()
        assertEquals(60_000L, LockscreenSchedule.initialDelayMillis(justAfter, zone))
    }
}
