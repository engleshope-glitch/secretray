package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoTest {

    @Test
    fun `본문 정리는 웹 sClean 과 같다`() {
        assertEquals("줄1\n줄2", Todos.cleanText("  줄1\r\n줄2  "))
        assertEquals("a\nb", Todos.cleanText("a\r\nb"))
        assertEquals("가\t나", Todos.cleanText("가\t나"))
        // 제어 문자 제거(줄바꿈·탭은 남긴다)
        assertEquals("ab", Todos.cleanText("a\u0000b\u0007"))
        // 줄 끝 공백 제거 + 앞뒤 공백 제거
        assertEquals("첫째\n 둘째", Todos.cleanText("  첫째   \n 둘째 "))
        assertEquals("", Todos.cleanText(null))
        assertEquals("", Todos.cleanText("   "))
    }

    @Test
    fun `본문은 200자까지만 남긴다`() {
        val long = "가".repeat(260)
        assertEquals(200, Todos.cleanText(long).length)
        assertEquals(Todos.MAX_TEXT, Todos.MAX_TEXT)
    }

    @Test
    fun `분류는 personal 만 개인이고 나머지는 업무`() {
        assertEquals(Categories.PERSONAL, TodoKinds.of("personal"))
        assertEquals(Categories.WORK, TodoKinds.of("work"))
        assertEquals(Categories.WORK, TodoKinds.of(""))
        assertEquals(Categories.WORK, TodoKinds.of(null))
        assertEquals(Categories.WORK, TodoKinds.of("WORK")) // 웹은 소문자만 인정
    }

    @Test
    fun `저장 모양은 웹과 같은 키 순서를 쓴다`() {
        val todo = Todo(
            id = "td_1",
            text = "견적서 보내기",
            kind = Categories.PERSONAL,
            pinned = true,
            done = false,
            createdAt = "2026-12-02T09:00:00.000Z",
        )
        assertEquals(
            """{"id":"td_1","text":"견적서 보내기","kind":"personal","pinned":true,"done":false,"createdAt":"2026-12-02T09:00:00.000Z"}""",
            Json.encode(todo.toJson()),
        )
    }

    @Test
    fun `모르는 필드는 지우지 않고 뒤에 붙인다`() {
        val obj = Json.parse(
            """{"id":"td_1","text":"a","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-12-02T09:00:00.000Z","doneAt":"2026-12-04T01:00:00.000Z","x":{"n":1.50}}""",
        ) as JsonValue.Obj
        val todo = Todos.fromJson(obj)!!
        assertEquals("2026-12-04T01:00:00.000Z", todo.extras["doneAt"]?.let { (it as JsonValue.Str).value })
        assertEquals(
            """{"id":"td_1","text":"a","kind":"work","pinned":false,"done":false,""" +
                """"createdAt":"2026-12-02T09:00:00.000Z","doneAt":"2026-12-04T01:00:00.000Z","x":{"n":1.50}}""",
            Json.encode(todo.toJson()),
        )
    }

    @Test
    fun `문서에서 읽을 때 빈 본문은 건너뛴다`() {
        val doc = Json.parseObjectOrNull(
            """{"todos":[{"id":"td_1","text":"  "},{"id":"td_2","text":"남는 일"},{"text":"id 없음"}]}""",
        )!!
        val list = Todos.fromDocument(doc)
        assertEquals(2, list.size)
        assertEquals("td_2", list[0].id)
        assertTrue(list[1].id.startsWith("td_"))
    }

    @Test
    fun `읽을 수 없는 시각은 지금 시각으로 채운다`() {
        val obj = Json.parseObjectOrNull("""{"text":"a","createdAt":"어제쯤"}""")!!
        val todo = Todos.fromJson(obj)!!
        assertNotNull(Todos.parseMillis(todo.createdAt))
    }

    @Test
    fun `정렬은 안 끝난 일 먼저 고정 먼저 최근 먼저`() {
        val a = Todo("td_a", "고정", Categories.WORK, pinned = true, done = false, createdAt = "2026-12-02T10:00:00.000Z")
        val b = Todo("td_b", "보통1", Categories.WORK, pinned = false, done = false, createdAt = "2026-12-02T11:00:00.000Z")
        val c = Todo("td_c", "끝난 일", Categories.WORK, pinned = true, done = true, createdAt = "2026-12-02T12:00:00.000Z")
        val d = Todo("td_d", "보통2", Categories.PERSONAL, pinned = false, done = false, createdAt = "2026-12-02T11:00:00.000Z")
        val sorted = Todos.sort(listOf(b, c, d, a))
        assertEquals(listOf("td_a", "td_d", "td_b", "td_c"), sorted.map { it.id })
    }

    @Test
    fun `같은 시각이면 id 내림차순`() {
        val a = Todo("td_a", "1", createdAt = "2026-12-02T10:00:00.000Z")
        val b = Todo("td_b", "2", createdAt = "2026-12-02T10:00:00.000Z")
        assertEquals(listOf("td_b", "td_a"), Todos.sort(listOf(a, b)).map { it.id })
    }

    @Test
    fun `필터와 개수는 끝난 일을 빼고 센다`() {
        val list = listOf(
            Todo("td_1", "업무1", Categories.WORK, pinned = true, done = false, createdAt = "2026-12-02T01:00:00.000Z"),
            Todo("td_2", "업무2", Categories.WORK, pinned = false, done = true, createdAt = "2026-12-02T02:00:00.000Z"),
            Todo("td_3", "개인1", Categories.PERSONAL, pinned = false, done = false, createdAt = "2026-12-02T03:00:00.000Z"),
        )
        val counts = Todos.counts(list)
        assertEquals(2, counts.all)
        assertEquals(1, counts.work())
        assertEquals(1, counts.personal())
        assertEquals(1, counts.done)
        assertEquals(1, counts.pinned)

        assertEquals(3, Todos.filter(list, TodoFilter.All).size)
        assertEquals(listOf("td_1", "td_2"), Todos.filter(list, TodoFilter.Category(Categories.WORK)).map { it.id })
        assertEquals(listOf("td_3"), Todos.filter(list, TodoFilter.Category(Categories.PERSONAL)).map { it.id })
        assertEquals(listOf("td_1", "td_3"), Todos.remaining(list).map { it.id })
    }

    @Test
    fun `완료를 켜고 끄는 것은 done 만 바꾼다`() {
        val todo = Todo("td_1", "a", Categories.WORK, pinned = true, done = false, createdAt = "2026-12-02T01:00:00.000Z")
        val done = todo.withDone(true)
        assertTrue(done.done)
        assertEquals(todo.createdAt, done.createdAt)
        assertEquals(todo.text, done.text)
        assertEquals(todo.extras, done.extras)
        assertFalse(done.withDone(false).done)
    }

    @Test
    fun `시각은 항상 밀리초 3자리 UTC 로 쓴다`() {
        val iso = Todos.toIso(1_766_000_000_123L)
        assertEquals("2025-12-17T19:33:20.123Z", iso)
        assertEquals(1_766_000_000_123L, Todos.parseMillis(iso))
        assertEquals(1_766_000_000_000L, Todos.parseMillis("2025-12-17T19:33:20Z"))
        assertEquals(1_766_000_000_000L, Todos.parseMillis("2025-12-18T04:33:20+09:00"))
        assertNull(Todos.parseMillis("어제"))
        assertNull(Todos.parseMillis(null))
    }

    @Test
    fun `id 는 td_ 로 시작하고 겹치지 않는다`() {
        val ids = HashSet<String>()
        repeat(500) {
            val id = Todos.newId()
            assertTrue(id.startsWith("td_"))
            assertTrue(id.length <= 60)
            ids.add(id)
        }
        assertEquals(500, ids.size)
    }

    @Test
    fun `문서는 1000개까지만 읽는다`() {
        val arr = JsonValue.Arr()
        repeat(1005) { i -> arr.add(JsonValue.Obj.of("id" to JsonValue.Str("td_$i"), "text" to JsonValue.Str("일 $i"))) }
        val doc = JsonValue.Obj.of("todos" to arr)
        assertEquals(Todos.MAX_COUNT, Todos.fromDocument(doc).size)
    }

    @Test
    fun `편집은 내용 분류 고정만 바꾼다`() {
        val todo = Todo("td_1", "a", Categories.WORK, pinned = false, done = false, createdAt = "2026-12-02T01:00:00.000Z")
        val edited = todo.edited("b", Categories.PERSONAL, true)
        assertEquals("b", edited.text)
        assertEquals(Categories.PERSONAL, edited.kind)
        assertTrue(edited.pinned)
        assertFalse(edited.done)
        assertEquals(todo.createdAt, edited.createdAt)
    }
}
