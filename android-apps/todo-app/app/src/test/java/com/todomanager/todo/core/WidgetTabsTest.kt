package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 위젯마다 따로 기억하는 탭 상태 — 저장·전환·정리와 지워진 분류 처리. */
class WidgetTabsTest {

    private val now = "2026-12-03T01:00:00.000Z"
    private val categories = Categories.defaults() +
        TodoCategory("cat_shop", "쇼핑", "🛍", CategoryColor.VIOLET, now)

    @Test
    fun `탭 순서는 전체 다음 분류 목록`() {
        val tabs = WidgetTabs.tabs(categories)
        assertEquals(4, tabs.size)
        assertEquals(TodoFilter.All, tabs[0])
        assertEquals(TodoFilter.Category("work"), tabs[1])
        assertEquals(TodoFilter.Category("personal"), tabs[2])
        assertEquals(TodoFilter.Category("cat_shop"), tabs[3])
    }

    @Test
    fun `처음에는 모든 위젯이 전체`() {
        val state = WidgetTabs.State()
        assertEquals(TodoFilter.All, state.filterFor(12, categories))
        assertEquals(TodoFilter.All, state.filterFor(99, categories))
    }

    @Test
    fun `위젯마다 탭을 따로 기억한다`() {
        var state = WidgetTabs.State()
        state = state.withTab(12, TodoFilter.Category("work"))
        state = state.withTab(13, TodoFilter.Category("cat_shop"))
        assertEquals(TodoFilter.Category("work"), state.filterFor(12, categories))
        assertEquals(TodoFilter.Category("cat_shop"), state.filterFor(13, categories))
        assertEquals(TodoFilter.All, state.filterFor(14, categories))
        assertEquals(2, state.size)
    }

    @Test
    fun `같은 탭을 다시 고르면 상태가 그대로다`() {
        val state = WidgetTabs.State().withTab(12, TodoFilter.Category("work"))
        assertTrue(state === state.withTab(12, TodoFilter.Category("work")))
    }

    @Test
    fun `분류가 지워지면 그 위젯은 전체로 돌아간다`() {
        val state = WidgetTabs.State().withTab(12, TodoFilter.Category("cat_shop"))
        assertEquals(TodoFilter.Category("cat_shop"), state.filterFor(12, categories))
        // 다른 기기에서 쇼핑 분류가 사라진 문서를 받은 경우.
        val remaining = Categories.defaults()
        assertEquals(TodoFilter.All, state.filterFor(12, remaining))
    }

    @Test
    fun `위젯을 지우면 그 위젯의 기억만 지운다`() {
        val state = WidgetTabs.State()
            .withTab(12, TodoFilter.Category("work"))
            .withTab(13, TodoFilter.Category("personal"))
        val after = state.without(intArrayOf(12))
        assertEquals(1, after.size)
        assertEquals(TodoFilter.All, after.filterFor(12, categories))
        assertEquals(TodoFilter.Category("personal"), after.filterFor(13, categories))
    }

    @Test
    fun `저장 문자열로 왕복해도 위젯별 탭이 남는다`() {
        val state = WidgetTabs.State()
            .withTab(12, TodoFilter.Category("work"))
            .withTab(31, TodoFilter.Category("cat_shop"))
            .withTab(40, TodoFilter.All)
        val encoded = WidgetTabs.encode(state)
        val decoded = WidgetTabs.decode(encoded)
        assertEquals(TodoFilter.Category("work"), decoded.filterFor(12, categories))
        assertEquals(TodoFilter.Category("cat_shop"), decoded.filterFor(31, categories))
        assertEquals(3, decoded.size)
        // 다시 저장해도 같은 문자열(순서 고정).
        assertEquals(encoded, WidgetTabs.encode(decoded))
    }

    @Test
    fun `저장 문자열이 없거나 깨졌으면 전체`() {
        assertEquals(0, WidgetTabs.decode(null).size)
        assertEquals(0, WidgetTabs.decode("").size)
        assertEquals(0, WidgetTabs.decode("이건 json 이 아님").size)
        // 위젯 id 가 아닌 키는 건너뛰고, 모르는 범위는 전체로 읽는다.
        val partly = WidgetTabs.decode("""{"abc":"kind:work","7":"이상한값"}""")
        assertEquals(1, partly.size)
        assertEquals(TodoFilter.All, partly.filterFor(7, categories))
    }

    @Test
    fun `탭 문자열도 왕복한다`() {
        assertEquals(TodoFilter.All, TodoFilter.of(null))
        assertEquals(TodoFilter.All, TodoFilter.of("all"))
        assertEquals(TodoFilter.All, TodoFilter.of("ALL"))
        assertEquals(TodoFilter.Category("work"), TodoFilter.of("kind:work"))
        assertEquals(TodoFilter.Category("cat_shop"), TodoFilter.of("kind:cat_shop"))
        // v1.0.4 이하 저장값.
        assertEquals(TodoFilter.Category("work"), TodoFilter.of("WORK"))
        assertEquals(TodoFilter.Category("personal"), TodoFilter.of("personal"))
        assertEquals(TodoFilter.All, TodoFilter.of(""))
        assertFalse(TodoFilter.of("kind:work") == TodoFilter.All)
        assertTrue(TodoFilter.Category("work").matches(Todo("td_1", "a", "work", createdAt = now)))
        assertFalse(TodoFilter.Category("personal").matches(Todo("td_1", "a", "work", createdAt = now)))
        assertTrue(TodoFilter.All.matches(Todo("td_1", "a", "cat_shop", createdAt = now)))
    }
}
