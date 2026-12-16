package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 할 일 검색 (`TodoSearch`) — v1.0.8 에서 새로 생긴 기능의 규칙을 고정한다.
 *
 * 화면(`TodoApp` 의 검색줄)은 이 규칙만 믿고 그리므로, 여기서 깨지면 곧 기능이 깨진다.
 *  - 완료 여부와 상관없이 찾기(완료 포함/제외)
 *  - 제목(본문)·메모(다른 판이 덧붙인 필드)·분류 이름
 *  - 여러 낱말 AND · 대소문자 · 띄어쓰기 · 초성
 *  - 결과 순서(본문 → 메모 → 분류, 그 안은 📌 고정·최근 순)
 */
class TodoSearchTest {

    private val now = "2026-12-03T01:00:00.000Z"

    private val categories = Categories.defaults() +
        TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET, now)

    private fun todo(
        id: String,
        text: String,
        kind: String = Categories.WORK,
        done: Boolean = false,
        pinned: Boolean = false,
        created: String = "2026-12-01T01:00:00.000Z",
        extras: Map<String, JsonValue> = emptyMap(),
    ) = Todo(
        id = id,
        text = text,
        kind = kind,
        pinned = pinned,
        done = done,
        createdAt = created,
        extras = extras,
    )

    // ------------------------------ 빈 검색어 ------------------------------

    @Test
    fun `빈 검색어는 아무것도 찾지 않는다`() {
        val list = listOf(todo("td_1", "견적서 보내기"), todo("td_2", "장보기"))
        assertTrue(TodoSearch.results(list, categories, "").isEmpty())
        assertTrue(TodoSearch.results(list, categories, "   \n ").isEmpty())
        assertTrue(TodoSearch.tokens("  \n ").isEmpty())
        assertFalse(TodoSearch.matches(list[0], categories, " "))
    }

    // ------------------------------ 제목 ------------------------------

    @Test
    fun `제목에서 대소문자와 상관없이 찾는다`() {
        val list = listOf(todo("td_1", "Send QUOTE to supplier"))
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "quote").map { it.todo.id })
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "QUOTE").map { it.todo.id })
        assertTrue(TodoSearch.results(list, categories, "invoice").isEmpty())
    }

    @Test
    fun `띄어쓰기가 달라도 찾는다`() {
        val list = listOf(todo("td_1", "장 보기"), todo("td_2", "장보기 목록 정리"))
        assertEquals(
            listOf("td_2", "td_1"),
            TodoSearch.results(list, categories, "장보기").map { it.todo.id },
        )
    }

    @Test
    fun `여러 낱말은 모두 만족해야 한다`() {
        val list = listOf(todo("td_1", "견적서 보내기"), todo("td_2", "회의록 정리"))
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "견적 보내기").map { it.todo.id })
        assertTrue(TodoSearch.results(list, categories, "견적 회의").isEmpty())
        // 낱말 순서는 상관없다.
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "보내기 견적").map { it.todo.id })
    }

    @Test
    fun `여러 줄로 적은 본문도 메모처럼 찾는다`() {
        val list = listOf(todo("td_1", "지붕 자재 발주\n현장 담당자에게 전화"))
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "담당자").map { it.todo.id })
        assertEquals(TodoSearch.Field.TEXT, TodoSearch.results(list, categories, "담당자").single().field)
    }

    // ------------------------------ 메모(추가 필드) ------------------------------

    @Test
    fun `다른 판이 덧붙인 메모 필드도 찾는다`() {
        val list = listOf(
            todo(
                "td_1",
                "자재 발주",
                extras = mapOf("memo" to JsonValue.Str("오후 3시까지 연락")),
            ),
        )
        val hit = TodoSearch.results(list, categories, "연락").single()
        assertEquals("td_1", hit.todo.id)
        assertEquals(TodoSearch.Field.MEMO, hit.field)
    }

    @Test
    fun `태그 배열과 마감일 숫자도 찾는다`() {
        val list = listOf(
            todo(
                "td_1",
                "자재 발주",
                extras = mapOf(
                    "tags" to JsonValue.Arr().add(JsonValue.Str("급함")).add(JsonValue.Str("현장")),
                    "dueDate" to JsonValue.Str("2026-12-04"),
                    "seq" to JsonValue.Num("42"),
                ),
            ),
        )
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "급함").map { it.todo.id })
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "12-04").map { it.todo.id })
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "42").map { it.todo.id })
    }

    // ------------------------------ 분류 ------------------------------

    @Test
    fun `분류 이름으로도 찾는다`() {
        val list = listOf(todo("td_1", "세제", kind = "cat_shop"))
        val hit = TodoSearch.results(list, categories, "쇼핑").single()
        assertEquals(TodoSearch.Field.CATEGORY, hit.field)
        assertEquals("쇼핑", hit.category.name)
        // 이모지로도 찾는다.
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "🛍").map { it.todo.id })
    }

    @Test
    fun `본문에서 걸린 일이 분류에서만 걸린 일보다 먼저`() {
        val list = listOf(
            todo("td_shop", "세제", kind = "cat_shop", created = "2026-12-02T01:00:00.000Z"),
            todo("td_text", "쇼핑 목록 정리", created = "2026-12-01T01:00:00.000Z"),
        )
        val hits = TodoSearch.results(list, categories, "쇼핑")
        assertEquals(listOf("td_text", "td_shop"), hits.map { it.todo.id })
        assertEquals(listOf(TodoSearch.Field.TEXT, TodoSearch.Field.CATEGORY), hits.map { it.field })
    }

    @Test
    fun `분류 이름이 걸려도 본문 검색이 먼저다`() {
        val list = listOf(todo("td_1", "업무 일지 쓰기"))
        assertEquals(TodoSearch.Field.TEXT, TodoSearch.results(list, categories, "업무").single().field)
    }

    // ------------------------------ 완료 여부 ------------------------------

    @Test
    fun `완료한 일도 기본으로 찾고 완료 포함을 끄면 빠진다`() {
        val list = listOf(
            todo("td_1", "견적서 보내기"),
            todo("td_2", "견적서 확인", done = true),
        )
        val withDone = TodoSearch.results(list, categories, "견적")
        assertEquals(listOf("td_1", "td_2"), withDone.map { it.todo.id })
        assertTrue(withDone.single { it.todo.id == "td_2" }.todo.done)

        val withoutDone = TodoSearch.results(list, categories, "견적", includeDone = false)
        assertEquals(listOf("td_1"), withoutDone.map { it.todo.id })
        assertEquals(1, TodoSearch.count(list, categories, "견적", includeDone = false))
    }

    // ------------------------------ 초성 ------------------------------

    @Test
    fun `초성으로 찾는다`() {
        val list = listOf(todo("td_1", "견적서 보내기"), todo("td_2", "회의록 정리"))
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "ㄱㅈ").map { it.todo.id })
        assertEquals(listOf("td_1"), TodoSearch.results(list, categories, "ㄱㅈㅅ").map { it.todo.id })
        assertEquals(listOf("td_2"), TodoSearch.results(list, categories, "ㅎㅇㄹ").map { it.todo.id })
        assertTrue(TodoSearch.results(list, categories, "ㅂㅂㅂ").isEmpty())
    }

    @Test
    fun `초성 검색어 판별과 초성 뽑기`() {
        assertTrue(TodoSearch.isChosungQuery("ㄱㅈ"))
        assertTrue(TodoSearch.isChosungQuery("ㅋ"))
        assertFalse(TodoSearch.isChosungQuery("가"))
        assertFalse(TodoSearch.isChosungQuery("ㄱㅏ"))
        assertFalse(TodoSearch.isChosungQuery(""))
        assertEquals("ㄱㅈㅅㅂㄴㄱ", TodoSearch.chosungOf("견적서 보내기"))
        assertEquals("ㄱㅈ", TodoSearch.chosungOf("A견적-1"))
    }

    // ------------------------------ 다듬기 ------------------------------

    @Test
    fun `검색어는 앞뒤 공백과 줄바꿈을 다듬고 길이를 제한한다`() {
        assertEquals("견적 보내기", TodoSearch.clean("  견적 \n\t 보내기  "))
        assertEquals("", TodoSearch.clean(null))
        val long = "가".repeat(100)
        assertEquals(TodoSearch.MAX_QUERY, TodoSearch.clean(long).length)
        assertEquals(listOf("견적", "보내기"), TodoSearch.tokens(" 견적   보내기 "))
    }

    @Test
    fun `낱말 수는 상한까지만 받는다`() {
        val many = (1..20).joinToString(" ") { "말$it" }
        assertEquals(TodoSearch.MAX_TOKENS, TodoSearch.tokens(many).size)
    }

    // ------------------------------ 순서 ------------------------------

    @Test
    fun `같은 무리 안에서는 고정이 먼저, 최근 것이 위`() {
        val list = listOf(
            todo("td_old", "견적서 정리", created = "2026-11-01T01:00:00.000Z"),
            todo("td_pin", "견적서 발송", pinned = true, created = "2026-11-02T01:00:00.000Z"),
            todo("td_new", "견적서 확인", created = "2026-11-03T01:00:00.000Z"),
        )
        assertEquals(listOf("td_pin", "td_new", "td_old"), TodoSearch.results(list, categories, "견적").map { it.todo.id })
    }

    @Test
    fun `없는 분류의 할 일도 id 이름으로 찾고 배지를 채워 준다`() {
        val list = listOf(todo("td_1", "모르는 분류 일", kind = "cat_ghost"))
        val hit = TodoSearch.results(list, categories, "cat_ghost").single()
        assertEquals("cat_ghost", hit.category.id)
        assertEquals(TodoSearch.Field.CATEGORY, hit.field)
    }
}
