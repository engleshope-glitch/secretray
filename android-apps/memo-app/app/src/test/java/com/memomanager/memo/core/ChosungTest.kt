package com.memomanager.memo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.0 초성 검색의 바탕 — 자음 낱말 가리기, 음절의 첫소리, 초성 줄과 원문 위치.
 */
class ChosungTest {

    @Test
    fun `자음만 있는 낱말을 가려낸다`() {
        assertTrue(Chosung.isJamo("ㅇㅈ"))
        assertTrue(Chosung.isJamo("ㄱ"))
        assertTrue(Chosung.isJamo("ㅆㅂ"))
        assertFalse(Chosung.isJamo(""))
        assertFalse(Chosung.isJamo("일ㅈ"))
        assertFalse(Chosung.isJamo("ㅇㅈa"))
        assertFalse(Chosung.isJamo("일정"))
    }

    @Test
    fun `한글 음절의 첫소리를 읽는다`() {
        assertEquals('ㅇ', Chosung.initialOf('일'))
        assertEquals('ㅈ', Chosung.initialOf('정'))
        assertEquals('ㄲ', Chosung.initialOf('까'))
        assertEquals('ㅎ', Chosung.initialOf('힣'))
        assertNull(Chosung.initialOf('A'))
        assertNull(Chosung.initialOf('1'))
        assertNull(Chosung.initialOf(' '))
    }

    @Test
    fun `초성 줄과 원문 위치가 글자마다 맞는다`() {
        val mapped = Chosung.map("일정 관리")
        assertEquals("ㅇㅈ ㄱㄹ", mapped.initials)
        assertEquals(listOf(0, 1, 2, 3, 4), mapped.origin.toList())
    }

    @Test
    fun `초성으로 찾은 글자 범위를 원문 그대로 돌려준다`() {
        assertEquals(listOf(0..1), Chosung.ranges("일정 정리", "ㅇㅈ"))
        assertEquals(listOf(3..4), Chosung.ranges("일정 정리", "ㅈㄹ"))
        assertEquals(emptyList<IntRange>(), Chosung.ranges("일정 정리", "ㄱㄱ"))
    }

    @Test
    fun `띄어쓰기를 건너뛰는 초성은 붙여 쓴 글에서만 걸린다`() {
        assertTrue(Chosung.contains("일정 관리", "ㄱㄹ"))
        assertFalse(Chosung.contains("일정 관리", "ㅈㄱ"))
        assertTrue(Chosung.contains("일정관리", "ㅈㄱ"))
    }

    @Test
    fun `한글이 아닌 글자는 그 글자 그대로 둔다`() {
        assertEquals("Aㅂ", Chosung.map("A방").initials)
        assertTrue(Chosung.contains("A방", "ㅂ"))
        assertFalse(Chosung.contains("A방", "Aㅂ"))
    }

    @Test
    fun `자음이 아닌 낱말은 초성으로 보지 않는다`() {
        assertFalse(Chosung.contains("일정", "일"))
        assertEquals(emptyList<IntRange>(), Chosung.ranges("일정", "ㅇㅈㅁ"))
        assertEquals(emptyList<IntRange>(), Chosung.ranges("", "ㅇ"))
    }
}
