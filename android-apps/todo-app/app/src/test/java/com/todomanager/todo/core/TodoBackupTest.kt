package com.todomanager.todo.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.19 백업 — JSON 내보내기/읽기/합치기.
 */
class TodoBackupTest {

    private val at = "2026-12-18T00:00:00.000Z"
    private val seoul = ZoneId.of("Asia/Seoul")

    private fun todo(
        id: String,
        text: String = "할 일 $id",
        kind: String = Categories.WORK,
        pinned: Boolean = false,
        done: Boolean = false,
        created: String = at,
        due: TodoDue? = null,
        startDate: LocalDate? = null,
    ) = Todo(
        id = id,
        text = text,
        kind = kind,
        pinned = pinned,
        done = done,
        createdAt = created,
        due = due,
        startDate = startDate,
    )

    private fun category(id: String, name: String, emoji: String = "", color: CategoryColor = CategoryColor.VIOLET) =
        TodoCategory(id = id, name = name, emoji = emoji, color = color, createdAt = at)

    private fun trashed(todo: Todo, deletedAt: String = at) = TrashedTodo(todo, deletedAt)

    // ------------------------------ 내보내기 · 읽기 ------------------------------

    @Test
    fun `내보낸 JSON을 그대로 다시 읽는다`() {
        val json = TodoBackup.export(
            todos = listOf(
                todo("td_1", text = "견적서 보내기", pinned = true, due = TodoDue(LocalDate.of(2026, 12, 20), LocalTime.of(14, 30))),
                todo("td_2", text = "장보기", kind = Categories.PERSONAL, startDate = LocalDate.of(2026, 12, 18)),
            ),
            categories = Categories.DEFAULTS + category("cat_shop", "쇼핑", "🛍"),
            trash = listOf(trashed(todo("td_3", text = "지운 할 일"), "2026-12-10T00:00:00.000Z")),
            now = at,
        )
        assertTrue(json.contains("\"format\":\"todo-backup\""))
        assertTrue(json.contains("\"exportedAt\":\"$at\""))

        val data = TodoBackup.parse(json)!!
        assertEquals(listOf("td_1", "td_2"), data.todos.map { it.id }.sorted())
        val one = data.todos.first { it.id == "td_1" }
        assertEquals("견적서 보내기", one.text)
        assertTrue(one.pinned)
        assertEquals(LocalDate.of(2026, 12, 20), one.due?.date)
        assertEquals(LocalTime.of(14, 30), one.due?.time)
        val two = data.todos.first { it.id == "td_2" }
        assertEquals(Categories.PERSONAL, two.kind)
        assertEquals(LocalDate.of(2026, 12, 18), two.startDate)
        assertTrue(data.categories.any { it.id == "cat_shop" && it.name == "쇼핑" })
        assertEquals(listOf("td_3"), data.trash.map { it.id })
        assertEquals("2026-12-10T00:00:00.000Z", data.trash[0].deletedAt)
    }

    @Test
    fun `읽을 수 없는 파일은 null`() {
        assertNull(TodoBackup.parse(null))
        assertNull(TodoBackup.parse(""))
        assertNull(TodoBackup.parse("   "))
        assertNull(TodoBackup.parse("{"))
        assertNull(TodoBackup.parse("{\"events\":[]}"))
        assertNull(TodoBackup.parse("[1,2,3]"))
    }

    @Test
    fun `할 일 배열만 있으면 백업으로 읽는다`() {
        val data = TodoBackup.parse("""{"todos":[{"id":"td_1","text":"한 줄 할 일","createdAt":"$at"}]}""")!!
        assertEquals(1, data.todos.size)
        assertEquals("한 줄 할 일", data.todos[0].text)
        assertTrue(data.categories.isEmpty())
        assertTrue(data.trash.isEmpty())
    }

    // ------------------------------ 합치기 ------------------------------

    @Test
    fun `가져오기는 없는 할 일만 더한다`() {
        val result = TodoBackup.merge(
            currentTodos = listOf(todo("td_1", text = "이미 있음")),
            currentCategories = Categories.DEFAULTS,
            currentTrash = emptyList(),
            backup = TodoBackup.Data(
                todos = listOf(todo("td_1", text = "이미 있음"), todo("td_2", text = "새 할 일")),
                categories = emptyList(),
                trash = emptyList(),
            ),
        )
        assertEquals(listOf("td_1", "td_2"), result.todos.map { it.id }.sorted())
        assertEquals(1, result.addedTodos)
        assertEquals(1, result.skippedTodos)
        assertTrue(result.changed)
    }

    @Test
    fun `보관함에 있는 할 일을 목록으로 되살리지 않는다`() {
        val result = TodoBackup.merge(
            currentTodos = emptyList(),
            currentCategories = Categories.DEFAULTS,
            currentTrash = listOf(trashed(todo("td_1", text = "지운 할 일"))),
            backup = TodoBackup.Data(
                todos = listOf(todo("td_1", text = "지운 할 일")),
                categories = emptyList(),
                trash = emptyList(),
            ),
        )
        assertTrue(result.todos.isEmpty())
        assertEquals(0, result.addedTodos)
        assertEquals(1, result.skippedTodos)
        assertEquals(1, result.trash.size)
    }

    @Test
    fun `보관함 항목도 없는 것만 더한다`() {
        val result = TodoBackup.merge(
            currentTodos = emptyList(),
            currentCategories = Categories.DEFAULTS,
            currentTrash = listOf(trashed(todo("td_1", text = "지운 할 일"))),
            backup = TodoBackup.Data(
                todos = emptyList(),
                categories = emptyList(),
                trash = listOf(
                    trashed(todo("td_1", text = "지운 할 일")),
                    trashed(todo("td_2", text = "다른 지운 할 일")),
                ),
            ),
        )
        assertEquals(2, result.trash.size)
        assertEquals(1, result.addedTrash)
    }

    @Test
    fun `같은 이름이나 기본 분류는 더하지 않는다`() {
        val result = TodoBackup.merge(
            currentTodos = emptyList(),
            currentCategories = Categories.DEFAULTS + category("cat_1", "쇼핑"),
            currentTrash = emptyList(),
            backup = TodoBackup.Data(
                todos = emptyList(),
                categories = listOf(
                    Categories.DEFAULTS[0], // 기본 업무 — 거른다
                    category("cat_1", "쇼핑"), // 같은 id
                    category("cat_2", "쇼핑"), // 같은 이름
                    category("cat_3", "운동"), // 더해야 함
                ),
                trash = emptyList(),
            ),
        )
        assertEquals("cat_3", result.categories.last().id)
        assertEquals(1, result.addedCategories)
        assertTrue(result.categories.any { it.id == "cat_1" })
    }

    @Test
    fun `새 할 일이 든 분류를 함께 더한다`() {
        val backup = TodoBackup.Data(
            todos = listOf(todo("td_1", text = "등산", kind = "cat_9")),
            categories = listOf(category("cat_9", "운동")),
            trash = emptyList(),
        )
        val json = TodoBackup.export(backup.todos, backup.categories, backup.trash, now = at)
        val parsed = TodoBackup.parse(json)!!
        val result = TodoBackup.merge(emptyList(), Categories.DEFAULTS, emptyList(), parsed)
        assertEquals(1, result.addedTodos)
        assertEquals(1, result.addedCategories)
        assertEquals("cat_9", result.todos[0].kind)
        assertTrue(result.categories.any { it.id == "cat_9" && it.name == "운동" })
    }

    @Test
    fun `더할 것이 없으면 changed 가 아니다`() {
        val current = listOf(todo("td_1", text = "하나"))
        val result = TodoBackup.merge(
            currentTodos = current,
            currentCategories = Categories.DEFAULTS,
            currentTrash = emptyList(),
            backup = TodoBackup.Data(todos = current, categories = Categories.DEFAULTS, trash = emptyList()),
        )
        assertFalse(result.changed)
        assertEquals(1, result.skippedTodos)
    }

    @Test
    fun `백업 파일 이름 날짜는 기기 시간대 기준`() {
        val evening = "2026-12-17T20:00:00.000Z" // 서울에서는 12월 18일 새벽
        assertEquals("2026-12-18", TodoBackup.fileStamp(evening, seoul))
        assertEquals("2026-12-17", TodoBackup.fileStamp(evening, ZoneId.of("UTC")))
    }
}
