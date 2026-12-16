package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoTrashTest {

    private fun todo(id: String, text: String = "할 일 $id"): Todo = Todo(
        id = id,
        text = text,
        kind = Categories.WORK,
        createdAt = "2026-12-01T00:00:00.000Z",
    )

    private fun trashed(id: String, deletedAt: String, text: String = "할 일 $id"): TrashedTodo =
        TrashedTodo(todo(id, text), deletedAt)

    @Test
    fun `보관함 원소는 할 일 모양에 deletedAt 을 더한 것이다`() {
        val json = trashed("td_a", "2026-12-10T05:00:00.000Z", "견적서 보내기").toJson()
        assertEquals("td_a", json.string("id"))
        assertEquals("견적서 보내기", json.string("text"))
        assertEquals("work", json.string("kind"))
        assertEquals("2026-12-10T05:00:00.000Z", json.string("deletedAt"))
        assertEquals("deletedAt", json.keys.last())
    }

    @Test
    fun `문서에서 읽으면 최근에 지운 것이 먼저다`() {
        val doc = TodoTrash.put(
            TestDocs.empty(),
            listOf(
                trashed("td_old", "2026-12-01T00:00:00.000Z"),
                trashed("td_new", "2026-12-09T00:00:00.000Z"),
                trashed("td_mid", "2026-12-05T00:00:00.000Z"),
            ),
        )
        assertEquals(listOf("td_new", "td_mid", "td_old"), TodoTrash.fromDocument(doc).map { it.id })
    }

    @Test
    fun `보관함에 넣어도 목록은 그대로다`() {
        val doc = TodoTrash.put(TestDocs.localDocument(), listOf(trashed("td_local1", "2026-12-10T00:00:00.000Z")))
        assertEquals(listOf("td_local1", "td_local2"), Todos.fromDocument(doc).map { it.id })
        assertEquals(listOf("td_local1"), TodoTrash.fromDocument(doc).map { it.id })
    }

    @Test
    fun `보관함을 써도 다른 영역은 바이트까지 같다`() {
        val remote = TestDocs.sample()
        val out = TodoTrash.put(remote, listOf(trashed("td_x", "2026-12-10T00:00:00.000Z")))
        for (key in remote.keys) {
            if (key == TodoTrash.KEY) continue
            assertEquals("다른 영역이 바뀌었습니다: $key", Json.encode(remote[key]!!), Json.encode(out[key]!!))
        }
        assertFalse(remote.contains(TodoTrash.KEY))
    }

    @Test
    fun `되살린 할 일에는 deletedAt 이 남지 않는다`() {
        // 웹·다른 앱이 보관함 원소를 읽어도 묶인 필드가 할 일 본문에 섞이지 않게.
        val entry = TrashedTodo(
            todo = Todo(
                id = "td_a",
                text = "장보기",
                extras = mapOf("deletedAt" to JsonValue.Str("2026-12-10T00:00:00.000Z")),
                createdAt = "2026-12-01T00:00:00.000Z",
            ),
            deletedAt = "2026-12-10T00:00:00.000Z",
        )
        val read = TodoTrash.fromDocument(TodoTrash.put(TestDocs.empty(), listOf(entry))).first()
        assertFalse(read.todo.extras.containsKey("deletedAt"))
        assertFalse(read.todo.toJson().contains("deletedAt"))
        assertEquals("2026-12-10T00:00:00.000Z", read.deletedAt)
    }

    @Test
    fun `이 앱이 모르는 필드는 보관함에서도 보존한다`() {
        val withExtras = Todo(
            id = "td_a",
            text = "장보기",
            extras = mapOf("dueDate" to JsonValue.Str("2026-12-20")),
            createdAt = "2026-12-01T00:00:00.000Z",
        )
        val doc = TodoTrash.put(TestDocs.empty(), listOf(TrashedTodo(withExtras, "2026-12-10T00:00:00.000Z")))
        val read = TodoTrash.fromDocument(doc).first()
        assertEquals("2026-12-20", read.todo.extras["dueDate"]?.let { (it as JsonValue.Str).value })
    }

    @Test
    fun `같은 할 일을 두 번 지우면 한 줄만 남는다`() {
        val first = TodoTrash.add(emptyList(), todo("td_a"), "2026-12-09T00:00:00.000Z")
        val second = TodoTrash.add(first, todo("td_a"), "2026-12-10T00:00:00.000Z")
        assertEquals(1, second.size)
        assertEquals("2026-12-10T00:00:00.000Z", second[0].deletedAt)
    }

    @Test
    fun `보관함은 최대 개수까지만 남긴다`() {
        var list = emptyList<TrashedTodo>()
        for (i in 0 until TodoTrash.MAX + 5) {
            list = TodoTrash.add(list, todo("td_$i"), Todos.toIso(1_000_000L * i))
        }
        assertEquals(TodoTrash.MAX, list.size)
        assertEquals("td_${TodoTrash.MAX + 4}", list.first().id)
        assertTrue(list.none { it.id == "td_0" })
    }

    @Test
    fun `복구·영구 삭제는 id 로 찾고 뺀다`() {
        val list = listOf(trashed("td_a", "2026-12-09T00:00:00.000Z"), trashed("td_b", "2026-12-08T00:00:00.000Z"))
        assertEquals("td_b", TodoTrash.find(list, "td_b")?.id)
        assertNull(TodoTrash.find(list, "td_z"))
        assertEquals(listOf("td_a"), TodoTrash.remove(list, "td_b").map { it.id })
        assertEquals(setOf("td_a", "td_b"), TodoTrash.ids(list))
    }

    @Test
    fun `두 보관함을 id 로 합치고 더 늦게 지운 쪽을 남긴다`() {
        val a = listOf(trashed("td_a", "2026-12-01T00:00:00.000Z"), trashed("td_b", "2026-12-02T00:00:00.000Z"))
        val b = listOf(trashed("td_b", "2026-12-09T00:00:00.000Z"), trashed("td_c", "2026-12-03T00:00:00.000Z"))
        assertEquals(listOf("td_b", "td_c", "td_a"), TodoTrash.merge(a, b).map { it.id })
    }

    @Test
    fun `목록에 다시 들어간 할 일은 보관함에서 뺀다`() {
        val live = listOf(todo("td_a"), todo("td_b"))
        val trash = listOf(trashed("td_a", "2026-12-01T00:00:00.000Z"), trashed("td_c", "2026-12-02T00:00:00.000Z"))
        assertEquals(listOf("td_c"), TodoTrash.withoutLive(trash, live).map { it.id })
    }

    @Test
    fun `키가 없는 예전 저장분에는 보관함 키를 만들지 않는다`() {
        val doc = TestDocs.sample()
        assertFalse(doc.contains(TodoTrash.KEY))
        assertEquals(emptyList<TrashedTodo>(), TodoTrash.fromDocument(doc))
        assertTrue(TodoTrash.put(doc, emptyList()).contains(TodoTrash.KEY))
    }

    @Test
    fun `삭제 일시는 사람이 읽는 표기로 보여 준다`() {
        val label = TodoTrash.deletedLabel(
            "2026-12-10T03:04:00.000Z",
            nowMillis = Todos.parseMillis("2026-12-10T05:00:00.000Z")!!,
            zone = java.time.ZoneId.of("Asia/Seoul"),
        )
        assertEquals("오늘 12:04", label)
    }

    @Test
    fun `중복 id 와 깨진 원소는 건너뛴다`() {
        val doc = JsonValue.Obj.of(
            "todos" to JsonValue.Arr(),
            TodoTrash.KEY to JsonValue.Arr(
                mutableListOf(
                    trashed("td_a", "2026-12-02T00:00:00.000Z").toJson(),
                    trashed("td_a", "2026-12-03T00:00:00.000Z").toJson(),
                    JsonValue.Str("깨진 값"),
                    JsonValue.Obj.of(
                        "id" to JsonValue.Str("td_b"),
                        "text" to JsonValue.Str(""),
                        "deletedAt" to JsonValue.Str("2026-12-01T00:00:00.000Z"),
                    ),
                ),
            ),
        )
        assertEquals(listOf("td_a"), TodoTrash.fromDocument(doc).map { it.id })
    }
}
