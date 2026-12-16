package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `전체` 보기의 분류 섹션 나누기와 탭 개수. */
class TodoSectionsTest {

    private val now = "2026-12-03T01:00:00.000Z"

    private val categories = Categories.defaults() +
        TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET, now)

    private val todos = listOf(
        Todo("td_w1", "견적서", Categories.WORK, pinned = true, createdAt = "2026-12-01T01:00:00.000Z"),
        Todo("td_w2", "회의록", Categories.WORK, createdAt = "2026-12-01T02:00:00.000Z"),
        Todo("td_w3", "끝난 업무", Categories.WORK, done = true, createdAt = "2026-12-01T03:00:00.000Z"),
        Todo("td_p1", "장보기", Categories.PERSONAL, createdAt = "2026-12-01T04:00:00.000Z"),
        Todo("td_s1", "세제", "cat_shop", createdAt = "2026-12-01T05:00:00.000Z"),
        Todo("td_x1", "모르는 분류", "cat_ghost", createdAt = "2026-12-01T06:00:00.000Z"),
    )

    @Test
    fun `전체는 분류 순서대로 나누고 끝난 일은 묶음에서 뺀다`() {
        val sections = TodoSections.of(todos, TodoFilter.All, categories)
        assertEquals(listOf("work", "personal", "cat_shop", "cat_ghost"), sections.map { it.category.id })
        assertEquals(listOf("td_w1", "td_w2"), sections[0].todos.map { it.id }) // 📌 먼저
        assertEquals(1, sections[0].done)
        assertEquals(2, sections[0].remaining)
        assertEquals(listOf("td_p1"), sections[1].todos.map { it.id })
        assertEquals(listOf("td_s1"), sections[2].todos.map { it.id })
        assertTrue(sections.none { section -> section.todos.any { it.done } })
    }

    @Test
    fun `분류 탭은 그 분류 하나만 비어 있어도 돌려준다`() {
        val empty = TodoCategory("cat_empty", "빈 분류", "", CategoryColor.TEAL, now)
        val sections = TodoSections.of(todos, TodoFilter.Category("cat_empty"), categories + empty)
        assertEquals(1, sections.size)
        assertEquals("빈 분류", sections[0].category.name)
        assertTrue(sections[0].isEmpty)
    }

    @Test
    fun `분류 탭은 다른 분류의 할 일을 섞지 않는다`() {
        val sections = TodoSections.of(todos, TodoFilter.Category(Categories.PERSONAL), categories)
        assertEquals(listOf("td_p1"), sections.single().todos.map { it.id })
    }

    @Test
    fun `지운 분류를 가리키는 탭은 이름을 id 로 보여 준다`() {
        val sections = TodoSections.of(todos, TodoFilter.Category("cat_gone"), categories)
        assertEquals("cat_gone", sections.single().category.name)
        assertTrue(sections.single().isEmpty)
    }

    @Test
    fun `탭마다 남은 개수를 따로 센다`() {
        val counts = Todos.counts(todos)
        assertEquals(5, counts.all) // 끝난 1개는 뺀다
        assertEquals(5, counts.of(TodoFilter.All))
        assertEquals(2, counts.byKind[Categories.WORK])
        assertEquals(1, counts.byKind[Categories.PERSONAL])
        assertEquals(1, counts.byKind["cat_shop"])
        assertEquals(1, counts.of(TodoFilter.Category("cat_shop")))
        assertEquals(0, counts.of(TodoFilter.Category("cat_none")))
        assertEquals(1, counts.done)
        assertEquals(1, counts.pinned)
    }

    @Test
    fun `필터는 사용자가 만든 분류도 그대로 거른다`() {
        assertEquals(
            listOf("td_s1"),
            Todos.filter(todos, TodoFilter.Category("cat_shop")).map { it.id },
        )
        assertTrue(Todos.filter(todos, TodoFilter.Category("cat_none")).isEmpty())
        assertFalse(Todos.filter(todos, TodoFilter.All).isEmpty())
    }
}
