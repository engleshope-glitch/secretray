package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** v1.0.12 마감(`due`) — 저장 모양·해석·배지·예전 저장분 호환. */
class TodoDueTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")

    private fun millis(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    // ------------------------------ 저장 모양 ------------------------------

    @Test
    fun `날짜만 있는 마감은 date 키 하나`() {
        val due = TodoDue(LocalDate.of(2026, 12, 20))
        assertEquals("""{"date":"2026-12-20"}""", Json.encode(due.toJson()))
    }

    @Test
    fun `시간·반복·알림이 있으면 키가 늘어난다`() {
        val due = TodoDue(
            date = LocalDate.of(2026, 12, 20),
            time = LocalTime.of(14, 30),
            repeat = TodoRepeat.WEEKLY,
            remind = TodoRemind.Before(60),
        )
        assertEquals(
            """{"date":"2026-12-20","time":"14:30","repeat":"weekly","remind":{"before":60}}""",
            Json.encode(due.toJson()),
        )
    }

    @Test
    fun `그날 09시 알림은 at 으로 적는다`() {
        val due = TodoDue(
            date = LocalDate.of(2026, 12, 20),
            remind = TodoRemind.At(LocalTime.of(9, 0)),
        )
        assertEquals("""{"date":"2026-12-20","remind":{"at":"09:00"}}""", Json.encode(due.toJson()))
    }

    @Test
    fun `저장한 마감을 그대로 다시 읽는다`() {
        val due = TodoDue(
            date = LocalDate.of(2026, 12, 20),
            time = LocalTime.of(7, 5),
            repeat = TodoRepeat.MONTHLY,
            remind = TodoRemind.Before(1440),
        )
        assertEquals(due, TodoDue.fromJson(due.toJson()))
    }

    // ------------------------------ v1.0.15 격일 · 요일별 ------------------------------

    @Test
    fun `요일별은 repeat 옆에 days 배열로 적는다`() {
        val due = TodoDue(
            date = LocalDate.of(2026, 12, 16),
            time = LocalTime.of(9, 0),
            repeat = TodoRepeat.WEEKDAYS,
            days = setOf(5, 1, 3),
        )
        assertEquals(
            """{"date":"2026-12-16","time":"09:00","repeat":"weekdays","days":[1,3,5]}""",
            Json.encode(due.toJson()),
        )
        assertEquals(due, TodoDue.fromJson(due.toJson()))
    }

    @Test
    fun `격일은 repeat 한 글자만 늘어난다`() {
        val due = TodoDue(LocalDate.of(2026, 12, 16), repeat = TodoRepeat.EVERY_OTHER_DAY)
        assertEquals("""{"date":"2026-12-16","repeat":"everyOtherDay"}""", Json.encode(due.toJson()))
        assertEquals(due, TodoDue.fromJson(due.toJson()))
    }

    @Test
    fun `요일별이 아니면 days 키를 쓰지 않고, 읽을 때 버린다`() {
        // 매주인데 days 가 남아 있는 문서(다른 앱이 옮긴 경우)는 다시 쓸 때 정리된다.
        val raw = Json.parse(
            """{"date":"2026-12-16","repeat":"weekly","days":[1,3]}""",
        )
        val due = TodoDue.fromJson(raw)!!
        assertEquals(TodoRepeat.WEEKLY, due.repeat)
        assertEquals(setOf(1, 3), due.days) // 읽어는 두고
        assertEquals(emptySet<Int>(), due.repeatDays()) // 반복 계산에는 쓰지 않는다
        assertEquals("""{"date":"2026-12-16","repeat":"weekly"}""", Json.encode(due.toJson()))
    }

    @Test
    fun `범위 밖 요일·모르는 모양은 버리고 마감은 살린다`() {
        val raw = Json.parse(
            """{"date":"2026-12-16","repeat":"weekdays","days":[0,1,3,"5",9,"월"]}""",
        )
        assertEquals(setOf(1, 3, 5), TodoDue.fromJson(raw)?.days)
        val broken = Json.parse("""{"date":"2026-12-16","repeat":"weekdays","days":"mon"}""")
        assertEquals(emptySet<Int>(), TodoDue.fromJson(broken)?.days)
    }

    @Test
    fun `다른 판이 글자 하나로 적은 날짜도 읽는다`() {
        assertEquals(
            TodoDue(LocalDate.of(2026, 12, 4)),
            TodoDue.fromJson(JsonValue.Str("2026-12-04")),
        )
        assertEquals(
            TodoDue(LocalDate.of(2026, 12, 4), LocalTime.of(14, 30)),
            TodoDue.fromJson(JsonValue.Str("2026-12-04T14:30")),
        )
        assertEquals(
            TodoDue(LocalDate.of(2026, 12, 4), LocalTime.of(9, 0)),
            TodoDue.fromJson(JsonValue.Str("2026-12-04 09:00")),
        )
    }

    @Test
    fun `모르는 반복·깨진 값은 마감 없음으로 읽는다`() {
        assertNull(TodoDue.fromJson(null))
        assertNull(TodoDue.fromJson(JsonValue.Num("7")))
        assertNull(TodoDue.fromJson(JsonValue.Str("다음 주")))
        assertNull(TodoDue.fromJson(JsonValue.Str("2026-13-40")))
        assertNull(TodoDue.fromJson(JsonValue.Obj.of("time" to JsonValue.Str("09:00"))))
        // 모르는 반복 이름은 `반복 없음` 으로 — 마감 자체는 살린다.
        val due = TodoDue.fromJson(
            JsonValue.Obj.of(
                "date" to JsonValue.Str("2026-12-20"),
                "repeat" to JsonValue.Str("hourly"),
            ),
        )
        assertEquals(TodoRepeat.NONE, due?.repeat)
    }

    // ------------------------------ 화면 기억(와이어) ------------------------------

    @Test
    fun `화면 기억 문자열로 왕복한다`() {
        val timed = TodoDue(
            date = LocalDate.of(2026, 12, 20),
            time = LocalTime.of(14, 30),
            repeat = TodoRepeat.WEEKLY,
            remind = TodoRemind.Before(60),
        )
        assertEquals(timed, TodoDue.ofWire(timed.wire()))
        val allDay = TodoDue(LocalDate.of(2026, 12, 24), remind = TodoRemind.At(LocalTime.of(9, 0)))
        assertEquals(allDay, TodoDue.ofWire(allDay.wire()))
        val plain = TodoDue(LocalDate.of(2026, 1, 2))
        assertEquals(plain, TodoDue.ofWire(plain.wire()))
        // v1.0.15 — 요일별은 고른 요일까지 함께 기억한다.
        val weekdays = TodoDue(
            date = LocalDate.of(2026, 12, 16),
            time = LocalTime.of(18, 0),
            repeat = TodoRepeat.WEEKDAYS,
            remind = TodoRemind.Before(10),
            days = setOf(1, 3, 5),
        )
        assertEquals(weekdays, TodoDue.ofWire(weekdays.wire()))
        val everyOther = TodoDue(LocalDate.of(2026, 12, 16), repeat = TodoRepeat.EVERY_OTHER_DAY)
        assertEquals(everyOther, TodoDue.ofWire(everyOther.wire()))
    }

    @Test
    fun `빈 문자열·깨진 기억 문자열은 마감 없음`() {
        assertNull(TodoDue.ofWire(""))
        assertNull(TodoDue.ofWire(null))
        assertNull(TodoDue.ofWire("깨짐|14:30"))
        // 날짜가 멀쩡하면 읽지 못한 시각만 떨어진다(마감 자체는 살린다).
        assertEquals(TodoDue(LocalDate.of(2026, 12, 20)), TodoDue.ofWire("2026-12-20|99:99"))
    }

    // ------------------------------ 배지 ------------------------------

    private val today = LocalDate.of(2026, 12, 16)

    @Test
    fun `배지 - 오늘·내일·D-2·기한 지남`() {
        val now = millis(2026, 12, 16, 10, 0)
        assertEquals("오늘", DueFormat.badge(TodoDue(today), now, zone))
        assertEquals("오늘 14:30", DueFormat.badge(TodoDue(today, LocalTime.of(14, 30)), now, zone))
        assertEquals("내일", DueFormat.badge(TodoDue(today.plusDays(1)), now, zone))
        assertEquals("D-2", DueFormat.badge(TodoDue(today.plusDays(2)), now, zone))
        assertEquals("D-6", DueFormat.badge(TodoDue(today.plusDays(6)), now, zone))
        assertEquals("12.30", DueFormat.badge(TodoDue(today.plusDays(14)), now, zone))
        assertEquals("2027.2.1", DueFormat.badge(TodoDue(LocalDate.of(2027, 2, 1)), now, zone))
        assertEquals("기한 지남", DueFormat.badge(TodoDue(today.minusDays(1)), now, zone))
        assertEquals("", DueFormat.badge(null, now, zone))
    }

    @Test
    fun `하루 종일 마감은 그날 밤까지 오늘이다`() {
        val lateNight = millis(2026, 12, 16, 23, 30)
        val due = TodoDue(today)
        assertFalse(DueFormat.isOverdue(due, lateNight, zone))
        assertEquals(DueTone.TODAY, DueFormat.tone(due, lateNight, zone))
        // 날이 바뀌면 지난 것이 된다.
        assertTrue(DueFormat.isOverdue(due, millis(2026, 12, 17, 0, 5), zone))
    }

    @Test
    fun `시간 마감은 그 시각이 지나면 기한 지남`() {
        val due = TodoDue(today, LocalTime.of(14, 30))
        assertFalse(DueFormat.isOverdue(due, millis(2026, 12, 16, 14, 29), zone))
        assertFalse(DueFormat.isOverdue(due, millis(2026, 12, 16, 14, 30), zone)) // 마감 분에는 아직 오늘
        assertTrue(DueFormat.isOverdue(due, millis(2026, 12, 16, 14, 31), zone))
        assertEquals(DueTone.OVERDUE, DueFormat.tone(due, millis(2026, 12, 16, 15, 0), zone))
    }

    @Test
    fun `배지 색 기준 - 오늘·내일·3일 안·그 뒤`() {
        val now = millis(2026, 12, 16, 10, 0)
        assertEquals(DueTone.TODAY, DueFormat.tone(TodoDue(today), now, zone))
        assertEquals(DueTone.TOMORROW, DueFormat.tone(TodoDue(today.plusDays(1)), now, zone))
        assertEquals(DueTone.SOON, DueFormat.tone(TodoDue(today.plusDays(3)), now, zone))
        assertEquals(DueTone.LATER, DueFormat.tone(TodoDue(today.plusDays(4)), now, zone))
    }

    @Test
    fun `수정 시트 요약 - 날짜·시간·반복·알림`() {
        val due = TodoDue(
            date = LocalDate.of(2026, 12, 20),
            time = LocalTime.of(14, 30),
            repeat = TodoRepeat.WEEKLY,
            remind = TodoRemind.Before(60),
        )
        assertEquals("2026.12.20 (일) 14:30 · 매주 · 1시간 전", DueFormat.summary(due))
        assertEquals("2026.12.20 (일) 하루 종일", DueFormat.summary(TodoDue(LocalDate.of(2026, 12, 20))))
        assertEquals("3일 전", TodoRemind.Before(4320).label())
        // v1.0.15 — 요일별은 고른 요일 이름이 들어간다.
        assertEquals(
            "2026.12.16 (수) 09:00 · 월·수·금",
            DueFormat.summary(
                TodoDue(
                    date = LocalDate.of(2026, 12, 16),
                    time = LocalTime.of(9, 0),
                    repeat = TodoRepeat.WEEKDAYS,
                    days = setOf(1, 3, 5),
                ),
            ),
        )
    }

    @Test
    fun `배지 앞 반복 꼬리표 - 없으면 빈 문자열`() {
        assertEquals("", DueFormat.repeatTag(null))
        assertEquals("", DueFormat.repeatTag(TodoDue(today)))
        assertEquals("매일 · ", DueFormat.repeatTag(TodoDue(today, repeat = TodoRepeat.DAILY)))
        assertEquals("격일 · ", DueFormat.repeatTag(TodoDue(today, repeat = TodoRepeat.EVERY_OTHER_DAY)))
        assertEquals(
            "월·수·금 · ",
            DueFormat.repeatTag(TodoDue(today, repeat = TodoRepeat.WEEKDAYS, days = setOf(1, 3, 5))),
        )
    }

    @Test
    fun `요일 이름`() {
        assertEquals("일", DueFormat.weekday(LocalDate.of(2026, 12, 20)))
        assertEquals("월", DueFormat.weekday(LocalDate.of(2026, 12, 21)))
        assertEquals("토", DueFormat.weekday(LocalDate.of(2026, 12, 26)))
    }

    // ------------------------------ 할 일 문서와의 호환 ------------------------------

    @Test
    fun `할 일 JSON 왕복 - 마감·계열 그대로`() {        val due = TodoDue(
            date = LocalDate.of(2026, 12, 20),
            time = LocalTime.of(14, 30),
            repeat = TodoRepeat.DAILY,
            remind = TodoRemind.Before(10),
        )
        val todo = Todo(
            id = "td_a1",
            text = "약 먹기",
            kind = "personal",
            pinned = true,
            createdAt = "2026-12-16T01:00:00.000Z",
            due = due,
            series = "td_a1",
        )
        val back = Todos.fromJson(todo.toJson())!!
        assertEquals(due, back.due)
        assertEquals("td_a1", back.series)
        assertEquals(todo, back)
        assertEquals(Json.encode(todo.toJson()), Json.encode(back.toJson()))
    }

    @Test
    fun `마감 없는 예전 할 일은 새 키를 만들지 않는다`() {
        val raw = Json.parse(
            """{"id":"td_old","text":"예전 일","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-11-01T00:00:00.000Z"}""",
        ) as JsonValue.Obj
        val todo = Todos.fromJson(raw)!!
        assertNull(todo.due)
        assertEquals("", todo.series)
        assertNull(todo.startDate)
        val out = todo.toJson()
        assertFalse(out.contains("due"))
        assertFalse(out.contains("series"))
        assertFalse(out.contains("startDate"))
    }

    @Test
    fun `바탕화면 달력의 dueDate 는 종료일로 읽고 due 하나로 모은다`() {
        val raw = Json.parse(
            """{"id":"td_old","text":"예전 일","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-11-01T00:00:00.000Z","dueDate":"2026-12-04"}""",
        ) as JsonValue.Obj
        val todo = Todos.fromJson(raw)!!
        assertEquals(LocalDate.of(2026, 12, 4), todo.due?.date)
        val out = todo.toJson()
        assertEquals("2026-12-04", out.obj("due")?.string("date"))
        // 옛 키는 다시 쓰지 않는다(같은 값이 두 곳에 남지 않게)
        assertNull(out.string("dueDate"))
    }

    @Test
    fun `읽지 못한 due 값은 지우지 않고 그대로 보존한다`() {
        val raw = Json.parse(
            """{"id":"td_x","text":"새 판이 적은 일","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-11-01T00:00:00.000Z","due":{"when":"next sprint"}}""",
        ) as JsonValue.Obj
        val todo = Todos.fromJson(raw)!!
        assertNull(todo.due)
        assertEquals(Json.encode(todo.toJson()), Json.encode(raw))
    }

    @Test
    fun `보관함으로 옮겨도 마감이 남는다`() {
        val due = TodoDue(LocalDate.of(2026, 12, 20), LocalTime.of(9, 0), TodoRepeat.WEEKLY)
        val todo = Todo(
            id = "td_b1",
            text = "주간 보고",
            createdAt = "2026-12-16T01:00:00.000Z",
            due = due,
        )
        val trash = TodoTrash.add(emptyList(), todo, "2026-12-16T02:00:00.000Z")
        val restored = TodoTrash.find(trash, "td_b1")!!.todo
        assertEquals(due, restored.due)
        // 저장 문서를 거쳐도 그대로다.
        val doc = TodoTrash.put(TodoDocument.empty("2026-12-16T02:00:00.000Z"), trash)
        assertEquals(due, TodoTrash.fromDocument(doc).first().todo.due)
    }
}
