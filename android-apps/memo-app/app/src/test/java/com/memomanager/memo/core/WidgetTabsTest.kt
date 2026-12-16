package com.memomanager.memo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.0.8 — 위젯마다 따로 기억하는 분류 탭: 순서·저장·전환·정리와 지워진 분류 처리. */
class WidgetTabsTest {

    private val now = "2026-12-03T01:00:00.000Z"
    private val kinds = MemoKinds.defaults + MemoKindDef(
        id = "k_shop",
        name = "쇼핑",
        color = MemoColor.PINK,
        emoji = "🛒",
        createdAt = now,
        updatedAt = now,
    )

    @Test
    fun `탭 순서는 전체 다음 분류 목록`() {
        val tabs = WidgetTabs.tabs(kinds)
        assertEquals(4, tabs.size)
        assertEquals(MemoFilter.ALL, tabs[0])
        assertEquals(MemoFilter.kind("work"), tabs[1])
        assertEquals(MemoFilter.kind("personal"), tabs[2])
        assertEquals(MemoFilter.kind("k_shop"), tabs[3])
    }

    @Test
    fun `처음에는 모든 위젯이 전체`() {
        val state = WidgetTabs.State()
        assertEquals(MemoFilter.ALL, state.filterFor(12, kinds))
        assertEquals(MemoFilter.ALL, state.filterFor(99, kinds))
    }

    @Test
    fun `위젯마다 탭을 따로 기억한다`() {
        var state = WidgetTabs.State()
        state = state.withTab(12, MemoFilter.kind("work"))
        state = state.withTab(13, MemoFilter.kind("k_shop"))
        assertEquals(MemoFilter.kind("work"), state.filterFor(12, kinds))
        assertEquals(MemoFilter.kind("k_shop"), state.filterFor(13, kinds))
        assertEquals(MemoFilter.ALL, state.filterFor(14, kinds))
        assertEquals(2, state.size)
    }

    @Test
    fun `같은 탭을 다시 고르면 상태가 그대로다`() {
        val state = WidgetTabs.State().withTab(12, MemoFilter.kind("work"))
        assertTrue(state === state.withTab(12, MemoFilter.kind("work")))
    }

    @Test
    fun `분류가 지워지면 그 위젯은 전체로 돌아간다`() {
        val state = WidgetTabs.State().withTab(12, MemoFilter.kind("k_shop"))
        assertEquals(MemoFilter.kind("k_shop"), state.filterFor(12, kinds))
        // 다른 기기에서 쇼핑 분류가 사라진 문서를 받은 경우.
        val remaining = MemoKinds.defaults
        assertEquals(MemoFilter.ALL, state.filterFor(12, remaining))
    }

    @Test
    fun `위젯을 지우면 그 위젯의 기억만 지운다`() {
        val state = WidgetTabs.State()
            .withTab(12, MemoFilter.kind("work"))
            .withTab(13, MemoFilter.kind("personal"))
        val after = state.without(intArrayOf(12))
        assertEquals(1, after.size)
        assertEquals(MemoFilter.ALL, after.filterFor(12, kinds))
        assertEquals(MemoFilter.kind("personal"), after.filterFor(13, kinds))
    }

    @Test
    fun `저장 문자열로 왕복해도 위젯별 탭이 남는다`() {
        val state = WidgetTabs.State()
            .withTab(12, MemoFilter.kind("work"))
            .withTab(31, MemoFilter.kind("k_shop"))
            .withTab(40, MemoFilter.ALL)
        val encoded = WidgetTabs.encode(state)
        val decoded = WidgetTabs.decode(encoded)
        assertEquals(MemoFilter.kind("work"), decoded.filterFor(12, kinds))
        assertEquals(MemoFilter.kind("k_shop"), decoded.filterFor(31, kinds))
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
        val partly = WidgetTabs.decode("""{"abc":"work","7":"이상한값"}""")
        assertEquals(1, partly.size)
        assertEquals(MemoFilter.ALL, partly.filterFor(7, kinds))
    }

    @Test
    fun `분류 저장값도 v1_0_7 화면 필터와 호환된다`() {
        assertEquals("all", MemoFilter.store(MemoFilter.ALL))
        assertEquals("work", MemoFilter.store(MemoFilter.kind("work")))
        assertEquals("k_shop", MemoFilter.store(MemoFilter.kind("k_shop")))
        assertEquals(MemoFilter.ALL, MemoFilter.of("all"))
        assertEquals(MemoFilter.ALL, MemoFilter.of("ALL"))
        assertEquals(MemoFilter.kind("work"), MemoFilter.of("WORK"))
        assertEquals(MemoFilter.kind("personal"), MemoFilter.of("PERSONAL"))
        assertEquals(MemoFilter.kind("k_shop"), MemoFilter.of("k_shop"))
        assertFalse(MemoFilter.of("work") == MemoFilter.ALL)
        assertTrue(MemoFilter.of(null).isAll)
    }
}
