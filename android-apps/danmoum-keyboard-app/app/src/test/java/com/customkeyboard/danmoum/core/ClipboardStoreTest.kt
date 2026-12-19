package com.customkeyboard.danmoum.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardStoreTest {

    @Test
    fun `최근 항목은 최신이 맨 앞에 온다`() {
        val store = ClipboardStore()
        store.addHistory("첫번째", 1L)
        store.addHistory("두번째", 2L)
        store.addHistory("세번째", 3L)
        assertEquals(listOf("세번째", "두번째", "첫번째"), store.history().map { it.text })
        assertEquals(listOf(3L, 2L, 1L), store.history().map { it.time })
    }

    @Test
    fun `공백뿐인 항목은 기록하지 않는다`() {
        val store = ClipboardStore()
        assertFalse(store.addHistory("", 1L))
        assertFalse(store.addHistory("   \n ", 1L))
        assertEquals(0, store.historyCount())
    }

    @Test
    fun `같은 내용을 다시 복사하면 맨 앞으로 올라오고 중복하지 않는다`() {
        val store = ClipboardStore()
        store.addHistory("A", 1L)
        store.addHistory("B", 2L)
        store.addHistory("C", 3L)
        assertTrue(store.addHistory("A", 4L))
        assertEquals(listOf("A", "C", "B"), store.history().map { it.text })
        assertEquals(4L, store.history().first().time)
        assertEquals(3, store.historyCount())
    }

    @Test
    fun `최대 50건만 보관한다`() {
        val store = ClipboardStore()
        for (i in 0 until 55) store.addHistory("항목$i", i.toLong())
        assertEquals(50, store.historyCount())
        assertEquals("항목54", store.history().first().text)
        assertEquals("항목5", store.history().last().text)
        assertFalse(store.history().any { it.text == "항목4" })
    }

    @Test
    fun `긴 텍스트는 최대 길이로 자른다`() {
        val store = ClipboardStore(maxTextLength = 10)
        store.addHistory("0123456789ABCDEF", 1L)
        assertEquals("0123456789", store.history().first().text)
    }

    @Test
    fun `항목 삭제와 전체 삭제`() {
        val store = ClipboardStore()
        store.addHistory("A", 1L)
        store.addHistory("B", 2L)
        store.addHistory("C", 3L)
        assertTrue(store.removeHistoryAt(1))
        assertEquals(listOf("C", "A"), store.history().map { it.text })
        assertFalse(store.removeHistoryAt(99))
        assertTrue(store.clearHistory())
        assertEquals(0, store.historyCount())
        assertFalse(store.clearHistory())
    }

    @Test
    fun `고정 문구 추가와 중복 방지`() {
        val store = ClipboardStore()
        assertTrue(store.pin("감사합니다"))
        assertFalse(store.pin("감사합니다"))
        assertTrue(store.pin("계좌번호 123"))
        assertEquals(listOf("계좌번호 123", "감사합니다"), store.pinned())
        assertTrue(store.isPinned("감사합니다"))
        assertFalse(store.isPinned("없는 문구"))
    }

    @Test
    fun `고정 문구 삭제와 수정`() {
        val store = ClipboardStore()
        store.pin("A")
        store.pin("B")
        store.pin("C")
        assertTrue(store.unpin("B"))
        assertFalse(store.unpin("B"))
        assertEquals(listOf("C", "A"), store.pinned())

        assertTrue(store.updatePinnedAt(0, "C-수정"))
        assertEquals(listOf("C-수정", "A"), store.pinned())

        // 수정 결과가 다른 고정 문구와 겹치면 중복을 정리한다.
        assertTrue(store.updatePinnedAt(0, "A"))
        assertEquals(listOf("A"), store.pinned())

        assertTrue(store.unpinAt(0))
        assertEquals(0, store.pinnedCount())
        assertFalse(store.unpinAt(0))
        assertFalse(store.updatePinnedAt(0, "X"))
    }

    @Test
    fun `빈 고정 문구는 추가하지 않는다`() {
        val store = ClipboardStore()
        assertFalse(store.pin("  "))
        assertEquals(0, store.pinnedCount())
    }

    @Test
    fun `히스토리 직렬화 왕복 - 한글 줄바꿈 이모지 특수문자`() {
        val store = ClipboardStore()
        val samples = listOf(
            "안녕하세요\n두 번째 줄",
            "emoji 😀✅❤️",
            "a.b.c|d/e\\f",
            "  앞뒤 공백  ",
            "따옴표 \"와 '와 `",
        )
        samples.forEachIndexed { i, s -> store.addHistory(s, 1000L + i * 12345L) }
        val encoded = store.encodeHistory()
        assertTrue(encoded.contains("\n").not() || encoded.split('\n').size == samples.size)

        val loaded = ClipboardStore()
        loaded.loadHistory(encoded)
        assertEquals(store.history().map { it.text }, loaded.history().map { it.text })
        assertEquals(store.history().map { it.time }, loaded.history().map { it.time })
    }

    @Test
    fun `고정 문구 직렬화 왕복`() {
        val store = ClipboardStore()
        store.pin("첫째\n줄바꿈")
        store.pin("😀 이모지")
        store.pin("계좌: 110-123-456789")
        val loaded = ClipboardStore()
        loaded.loadPinned(store.encodePinned())
        assertEquals(store.pinned(), loaded.pinned())
    }

    @Test
    fun `잘못된 저장 문자열은 무시한다`() {
        val store = ClipboardStore()
        store.loadHistory("not-a-valid-line\n\n@@@.###\nzz.%%%")
        assertEquals(0, store.historyCount())
        store.loadPinned("%%%\n@@@")
        assertEquals(0, store.pinnedCount())
    }

    @Test
    fun `빈 저장 문자열은 빈 목록`() {
        val store = ClipboardStore()
        store.loadHistory("")
        store.loadPinned("")
        assertEquals(0, store.historyCount())
        assertEquals(0, store.pinnedCount())
    }
}
