package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoSessionSeedTest {

    private val now = "2026-12-02T09:00:00.000Z"

    @Test
    fun `그 계정 문서가 있으면 그것으로 시작한다`() {
        val account = TestDocs.localDocument()
        val seed = TodoSessionSeed.forLogin(account, TestDocs.sample(), now)
        assertEquals(Json.encode(account), Json.encode(seed.doc))
        assertFalse(seed.mergeDevice)
    }

    @Test
    fun `처음 로그인하면 이 기기 할 일을 씨앗으로 삼는다`() {
        val device = TestDocs.localDocument()
        val seed = TodoSessionSeed.forLogin(null, device, now)
        assertTrue(seed.mergeDevice)
        assertEquals(2, Todos.fromDocument(seed.doc).size)
        assertEquals(now, TodoDocument.ownStamp(seed.doc))
    }

    @Test
    fun `기기 할 일이 없으면 빈 문서로 시작한다`() {
        val seed = TodoSessionSeed.forLogin(null, TestDocs.empty(), now)
        assertFalse(seed.mergeDevice)
        assertTrue(TodoDocument.hasNoTodos(seed.doc))
    }

    @Test
    fun `씨앗 문서에는 다른 영역을 만들지 않는다`() {
        val seed = TodoSessionSeed.forLogin(null, TestDocs.localDocument(), now)
        assertEquals(setOf("version", "meta", "todos"), seed.doc.keys)
    }

    @Test
    fun `로그아웃 상태 문서가 없어도 빈 문서로 시작한다`() {
        val seed = TodoSessionSeed.forLogin(null, null, now)
        assertFalse(seed.mergeDevice)
        assertEquals(0, Todos.fromDocument(seed.doc).size)
    }

    @Test
    fun `기기에 만든 분류도 씨앗 문서로 옮긴다`() {
        val device = Categories.withCategories(
            TestDocs.localDocument(),
            Categories.defaults() + TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET),
            now,
        )
        val seed = TodoSessionSeed.forLogin(null, device, now)
        assertTrue(seed.mergeDevice)
        assertEquals(3, Categories.fromDocument(seed.doc).size)
        assertEquals("쇼핑", Categories.fromDocument(seed.doc).last().name)
        assertEquals(2, Todos.fromDocument(seed.doc).size)
    }

    @Test
    fun `로그아웃 상태에서 지운 할 일도 씨앗에 함께 옮긴다`() {
        val device = TodoTrash.put(
            TestDocs.localDocument(),
            listOf(
                TrashedTodo(
                    Todo(id = "td_trash", text = "지운 일", createdAt = "2026-12-01T00:00:00.000Z"),
                    deletedAt = "2026-12-02T05:00:00.000Z",
                ),
            ),
        )
        val seed = TodoSessionSeed.forLogin(null, device, now)
        assertTrue(seed.mergeDevice)
        assertEquals(2, Todos.fromDocument(seed.doc).size)
        assertEquals(listOf("td_trash"), TodoTrash.fromDocument(seed.doc).map { it.id })
    }

    @Test
    fun `보관함만 있는 기기도 씨앗으로 삼는다`() {
        val device = TodoTrash.put(
            TestDocs.empty(),
            listOf(
                TrashedTodo(
                    Todo(id = "td_trash", text = "지운 일", createdAt = "2026-12-01T00:00:00.000Z"),
                    deletedAt = "2026-12-02T05:00:00.000Z",
                ),
            ),
        )
        val seed = TodoSessionSeed.forLogin(null, device, now)
        assertTrue(seed.mergeDevice)
        assertEquals(listOf("td_trash"), TodoTrash.fromDocument(seed.doc).map { it.id })
    }
}
