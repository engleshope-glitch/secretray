package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoDocumentTest {

    private val stamp = "2026-12-02T09:00:00.000Z"

    @Test
    fun `할 일을 써 넣어도 다른 영역은 바이트까지 같다`() {
        val remote = TestDocs.sample()
        val out = TodoDocument.withTodos(remote, TestDocs.localTodos(), stamp)
        for (key in remote.keys) {
            if (key == "todos" || key == "meta") continue
            assertEquals("다른 영역이 바뀌었습니다: $key", Json.encode(remote[key]!!), Json.encode(out[key]!!))
        }
        assertEquals(
            TodoSync.otherDomainsFingerprint(remote),
            TodoSync.otherDomainsFingerprint(out),
        )
    }

    @Test
    fun `할 일 영역 시각만 새로 찍는다`() {
        val remote = TestDocs.sample()
        val out = TodoDocument.withTodos(remote, TestDocs.localTodos(), stamp)
        val before = remote.obj("meta")!!.obj("domains")!!
        val after = out.obj("meta")!!.obj("domains")!!
        assertEquals(stamp, after.string("todos"))
        for (key in before.keys) {
            if (key == "todos") continue
            assertEquals(Json.encode(before[key]!!), Json.encode(after[key]!!))
        }
    }

    @Test
    fun `문서의 createdAt 과 다른 meta 값은 그대로`() {
        val remote = TestDocs.sample()
        val out = TodoDocument.withTodos(remote, TestDocs.localTodos(), stamp)
        val before = remote.obj("meta")!!
        val after = out.obj("meta")!!
        assertEquals("2026-01-05T01:02:03.004Z", after.string("createdAt"))
        assertEquals(Json.encode(before["welcomeDismissed"]!!), Json.encode(after["welcomeDismissed"]!!))
    }

    @Test
    fun `원본 문서는 그대로 남는다`() {
        val remote = TestDocs.sample()
        val before = Json.encode(remote)
        TodoDocument.withTodos(remote, TestDocs.localTodos(), stamp)
        assertEquals(before, Json.encode(remote))
    }

    @Test
    fun `문서 시각은 뒤로 가지 않는다`() {
        val remote = TestDocs.sample()
        val out = TodoDocument.withTodos(remote, TestDocs.localTodos(), "2026-11-01T00:00:00.000Z")
        assertEquals("2026-12-01T10:00:00.000Z", out.obj("meta")!!.string("updatedAt"))
    }

    @Test
    fun `빈 문서는 version meta todos 만 든다`() {
        val doc = TodoDocument.empty(stamp)
        assertEquals(listOf("version", "meta", "todos"), doc.keys.toList())
        assertEquals(0, doc.arr("todos")!!.size)
        // 새 문서에는 영역 시각 표시가 없다 → 기준 시각은 문서 시각.
        assertEquals("", TodoDocument.ownStamp(doc))
        assertEquals(stamp, TodoDocument.effectiveStamp(doc))
        assertTrue(TodoDocument.hasNoTodos(doc))
    }

    @Test
    fun `영역 시각은 적힌 값만 쓰고 없으면 문서 시각`() {
        val remote = TestDocs.sample()
        assertEquals("2026-11-30T09:00:00.000Z", TodoDocument.ownStamp(remote))
        assertEquals("2026-11-30T09:00:00.000Z", TodoDocument.effectiveStamp(remote))

        val noStamp = remote.deepCopy()
        noStamp.obj("meta")!!.obj("domains")!!.remove("todos")
        assertEquals("", TodoDocument.ownStamp(noStamp))
        assertEquals("2026-12-01T10:00:00.000Z", TodoDocument.effectiveStamp(noStamp))
    }

    @Test
    fun `읽을 수 없는 영역 시각은 없는 것으로 본다`() {
        val doc = TestDocs.sample()
        doc.obj("meta")!!.obj("domains")!!.put("todos", JsonValue.Str("어제"))
        assertEquals("", TodoDocument.ownStamp(doc))
    }

    @Test
    fun `시각 비교는 읽을 수 있으면 시간으로`() {
        assertTrue(TodoDocument.isAfter("2026-12-02T09:00:00.000Z", "2026-12-02T08:59:59.999Z"))
        assertFalse(TodoDocument.isAfter("2026-12-02T08:00:00.000Z", "2026-12-02T09:00:00.000Z"))
        assertTrue(TodoDocument.isAfter("2026-12-02T09:00:00.000Z", null))
        assertFalse(TodoDocument.isAfter(null, "2026-12-02T09:00:00.000Z"))
    }

    @Test
    fun `다른 영역이 없던 문서에 할 일 키를 더한다`() {
        val bare = JsonValue.Obj.of(
            "version" to JsonValue.Num("1"),
            "meta" to JsonValue.Obj.of("createdAt" to JsonValue.Str(stamp)),
        )
        val out = TodoDocument.withTodos(bare, TestDocs.localTodos(), stamp)
        assertEquals(listOf("version", "meta", "todos"), out.keys.toList())
        assertEquals(stamp, out.obj("meta")!!.string("updatedAt"))
        assertNotEquals(0, out.arr("todos")!!.size)
    }

    @Test
    fun `1000개까지만 쓴다`() {
        val many = (1..1005).map { i ->
            Todo("td_$i", "일 $i", createdAt = stamp)
        }
        val out = TodoDocument.withTodos(TestDocs.empty(), many, stamp)
        assertEquals(Todos.MAX_COUNT, out.arr("todos")!!.size)
    }
}
