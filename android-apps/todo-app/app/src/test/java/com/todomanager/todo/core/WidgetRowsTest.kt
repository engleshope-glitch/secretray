package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 홈 화면 위젯이 그리는 목록과, 위젯 체크박스가 부르는 완료 처리의 순수 로직. */
class WidgetRowsTest {

    private val now = "2026-12-02T09:00:00.000Z"

    @Test
    fun `위젯은 안 끝난 일만 고정 먼저 최근 것 위로 그린다`() {
        val doc = TestDocs.sample()
        val snapshot = WidgetRows.snapshot(doc, maxRows = 5)
        assertEquals(1, snapshot.remaining)
        assertEquals(1, snapshot.done)
        assertEquals(listOf("td_remote1"), snapshot.rows.map { it.id })
        assertEquals(0, snapshot.overflow)
        assertFalse(snapshot.isEmpty)
    }

    @Test
    fun `줄 수보다 많으면 자르고 남은 개수를 알려 준다`() {
        val todos = (1..8).map { i ->
            Todo(
                "td_$i",
                "일 $i",
                pinned = i == 3,
                createdAt = "2026-12-02T0$i:00:00.000Z",
            )
        }
        val doc = TodoDocument.withTodos(TestDocs.empty(), todos, now)
        val snapshot = WidgetRows.snapshot(doc, maxRows = 5)
        assertEquals(8, snapshot.remaining)
        assertEquals(5, snapshot.rows.size)
        assertEquals(3, snapshot.overflow)
        assertEquals("td_3", snapshot.rows.first().id) // 📌 고정이 먼저
    }

    @Test
    fun `남은 일이 없으면 빈 위젯`() {
        val todos = listOf(Todo("td_1", "끝난 일", done = true, createdAt = now))
        val snapshot = WidgetRows.snapshot(TodoDocument.withTodos(TestDocs.empty(), todos, now), 5)
        assertTrue(snapshot.isEmpty)
        assertTrue(snapshot.rows.isEmpty())
        assertEquals(1, snapshot.done)
    }

    @Test
    fun `문서가 없어도 빈 위젯을 그린다`() {
        val snapshot = WidgetRows.snapshot(null, 5)
        assertTrue(snapshot.isEmpty)
        assertEquals(0, snapshot.remaining)
    }

    @Test
    fun `위젯에서 완료하면 done 이 켜지고 영역 시각이 새로 찍힌다`() {
        val doc = TestDocs.sample()
        val result = TodoQuickAction.complete(doc, "td_remote1", now)!!
        assertTrue(result.changed)
        assertTrue(result.todo.done)
        val after = Todos.fromDocument(result.doc).first { it.id == "td_remote1" }
        assertTrue(after.done)
        assertEquals("견적서 보내기", after.text)
        assertEquals(now, TodoDocument.ownStamp(result.doc))
        // 문서 시각도 뒤로 가지 않고 새 시각이 된다.
        assertTrue(TodoDocument.isAfter(result.doc.obj("meta")!!.string("updatedAt"), "2026-12-01T10:00:00.000Z"))
    }

    @Test
    fun `위젯 완료는 다른 영역과 다른 할 일을 건드리지 않는다`() {
        val doc = TestDocs.sample()
        val before = TodoDocument.ownStamp(doc, "events")
        val result = TodoQuickAction.complete(doc, "td_remote1", now)!!
        assertEquals(before, TodoDocument.ownStamp(result.doc, "events"))
        assertEquals(
            TodoSync.otherDomainsFingerprint(doc),
            TodoSync.otherDomainsFingerprint(result.doc),
        )
        // 함께 있던 다른 할 일은 손대지 않는다(모르는 필드 포함).
        val other = Todos.fromDocument(result.doc).first { it.id == "td_remote2" }
        assertTrue(other.done)
        assertEquals("주말에 장보기", other.text)
    }

    @Test
    fun `위젯 완료는 모르는 필드를 지우지 않는다`() {
        val result = TodoQuickAction.complete(TestDocs.sample(), "td_remote1", now)!!
        val first = result.doc.arr("todos")!!.items.first() as JsonValue.Obj
        // v1.0.13: 바탕화면 달력이 적은 dueDate 는 종료일(due.date)로 모인다.
        assertEquals("2026-12-04", first.obj("due")?.string("date"))
        assertEquals("2026-11-28T00:00:00.000Z", first.string("updatedAt"))
        assertTrue(first["doneAt"] is JsonValue.Null)
        assertTrue(first["done"] is JsonValue.Bool && (first["done"] as JsonValue.Bool).value)
    }

    @Test
    fun `이미 완료였으면 아무것도 바꾸지 않는다`() {
        val doc = TestDocs.sample()
        val result = TodoQuickAction.complete(doc, "td_remote2", now)!!
        assertFalse(result.changed)
        assertEquals(Json.encode(doc), Json.encode(result.doc))
        assertTrue(result.todo.done)
    }

    @Test
    fun `없는 id 면 null`() {
        assertNull(TodoQuickAction.complete(TestDocs.sample(), "td_nope", now))
        assertNull(TodoQuickAction.complete(null, "td_1", now))
    }

    @Test
    fun `위젯 완료를 두 번 해도 결과가 같다`() {
        val once = TodoQuickAction.complete(TestDocs.sample(), "td_remote1", now)!!
        val twice = TodoQuickAction.complete(once.doc, "td_remote1", now)!!
        assertFalse(twice.changed)
        assertEquals(Json.encode(once.doc), Json.encode(twice.doc))
        assertNotNull(TodoQuickAction.complete(once.doc, "td_remote1", now))
    }

    @Test
    fun `위젯 완료 문서는 그대로 올려도 다른 영역이 안전하다`() {
        val remote = TestDocs.sample()
        val completed = TodoQuickAction.complete(remote, "td_remote1", now)!!.doc
        val upload = TodoSync.buildUpload(completed, remote, now, now)
        assertTrue(TodoSync.changedOtherDomains(remote, upload).isEmpty())
        val sent = Todos.fromDocument(upload).first { it.id == "td_remote1" }
        assertTrue(sent.done)
        assertEquals(now, TodoDocument.ownStamp(upload))
    }

    @Test
    fun `탭을 고르면 그 분류의 할 일만 그린다`() {
        val todos = listOf(
            Todo("td_w1", "업무1", Categories.WORK, createdAt = "2026-12-02T01:00:00.000Z"),
            Todo("td_w2", "업무2", Categories.WORK, createdAt = "2026-12-02T02:00:00.000Z"),
            Todo("td_w3", "끝난 업무", Categories.WORK, done = true, createdAt = "2026-12-02T03:00:00.000Z"),
            Todo("td_p1", "개인1", Categories.PERSONAL, createdAt = "2026-12-02T04:00:00.000Z"),
            Todo("td_s1", "쇼핑1", "cat_shop", pinned = true, createdAt = "2026-12-02T05:00:00.000Z"),
        )
        val doc = TodoDocument.withTodos(TestDocs.empty(), todos, now)

        val work = WidgetRows.snapshot(doc, maxRows = 4, filter = TodoFilter.Category(Categories.WORK))
        assertEquals(listOf("td_w2", "td_w1"), work.rows.map { it.id }) // 최근 것 위
        assertEquals(2, work.remaining)
        assertEquals(1, work.done)
        assertEquals(0, work.overflow)

        val shop = WidgetRows.snapshot(doc, maxRows = 4, filter = TodoFilter.Category("cat_shop"))
        assertEquals(listOf("td_s1"), shop.rows.map { it.id })
        assertEquals(1, shop.remaining)
        assertEquals(0, shop.done)

        val all = WidgetRows.snapshot(doc, maxRows = 4)
        assertEquals(4, all.remaining)
        assertEquals(4, all.rows.size)
    }

    @Test
    fun `없는 분류 탭은 비어 있고 원래 목록은 그대로다`() {
        val doc = TodoDocument.withTodos(TestDocs.empty(), TestDocs.localTodos(), now)
        val empty = WidgetRows.snapshot(doc, 4, TodoFilter.Category("cat_none"))
        assertTrue(empty.isEmpty)
        assertTrue(empty.rows.isEmpty())
        assertEquals(2, WidgetRows.snapshot(doc, 4, TodoFilter.All).remaining)
    }
}
