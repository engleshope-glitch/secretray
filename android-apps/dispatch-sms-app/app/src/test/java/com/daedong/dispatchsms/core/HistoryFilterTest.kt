package com.daedong.dispatchsms.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HistoryFilterTest {

    private val zone: ZoneId = ZoneId.of("Asia/Seoul")
    private val today: LocalDate = LocalDate.of(2026, 12, 17)

    private fun at(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        id: String,
        date: Long,
        address: String = "",
        vehicle: String = "",
        message: String = "본문",
    ): HistoryEntry = HistoryEntry(
        id = id,
        createdAt = date,
        templateId = Defaults.TEMPLATE_ID,
        templateName = Defaults.TEMPLATE_NAME,
        address = address,
        vehicle = vehicle,
        message = message,
    )

    private fun sample(): List<HistoryEntry> = listOf(
        entry("a", at(2026, 12, 16), address = "경기도 안산시 상록구 사동 1342", vehicle = "5톤 2대"),
        entry("b", at(2026, 12, 3), address = "서울시 송파구 문정동", vehicle = "1톤 1대"),
        entry("c", at(2026, 11, 28), address = "경기도 안산시 단원구", vehicle = "2.5톤 1대"),
        entry("d", at(2025, 12, 30), address = "인천시 남동구", vehicle = "11톤 1대"),
    )

    @Test
    fun `한글 초성을 뽑는다`() {
        assertEquals("ㅇㅅ", Hangul.chosung("안산"))
        assertEquals("ㄱㄱㄷ ㅇㅅㅅ", Hangul.chosung("경기도 안산시"))
        assertEquals("5ㅌ 2ㄷ", Hangul.chosung("5톤 2대"))
        assertEquals("ABC", Hangul.chosung("ABC"))
    }

    @Test
    fun `자음이 든 검색어만 초성 검색으로 본다`() {
        assertTrue(Hangul.isChosungQuery("ㅇㅅ"))
        assertTrue(Hangul.isChosungQuery("5ㅌ"))
        assertFalse(Hangul.isChosungQuery("안산"))
        assertFalse(Hangul.isChosungQuery("5톤"))
        assertFalse(Hangul.isChosungQuery(""))
        assertFalse(Hangul.isChosungQuery("1234"))
    }

    @Test
    fun `초성으로 주소와 차량을 찾는다`() {
        assertTrue(Hangul.matches("경기도 안산시 상록구 사동 1342", "ㅇㅅ"))
        assertTrue(Hangul.matches("경기도 안산시 상록구 사동 1342", "ㄱㄱㄷ"))
        assertTrue(Hangul.matches("5톤 2대", "5ㅌ"))
        // 단어의 첫소리와만 맞춰 본다(중간 글자에서 새지 않게).
        assertFalse(Hangul.matches("서울시 송파구", "ㅇㅅ"))
        assertTrue(Hangul.matches("서울시 송파구", "ㅅㅍ"))
        assertTrue(Hangul.matches("아무 글자", ""))
    }

    @Test
    fun `내역 검색이 초성도 받는다`() {
        val history = sample()
        assertEquals(listOf("a", "c"), HistoryOps.search(history, "ㅇㅅ").map { it.id })
        assertEquals(listOf("a"), HistoryOps.search(history, "5ㅌ").map { it.id })
        assertEquals(listOf("b"), HistoryOps.search(history, "ㅅㅍ").map { it.id })
        assertEquals(0, HistoryOps.search(history, "ㅎㅎㅎ").size)
    }

    @Test
    fun `글자 그대로 검색하는 예전 방식도 그대로다`() {
        val history = sample()
        assertEquals(listOf("a", "c"), HistoryOps.search(history, "안산").map { it.id })
        assertEquals(listOf("b"), HistoryOps.search(history, "송파").map { it.id })
    }

    @Test
    fun `내역을 달별로 묶어 최신 달부터 센다`() {
        val months = HistoryOps.months(sample(), today, zone)
        assertEquals(listOf("2026-12", "2026-11", "2025-12"), months.map { it.key })
        assertEquals(listOf(2, 1, 1), months.map { it.count })
        assertEquals(listOf("12월", "11월", "2025년 12월"), months.map { it.label })
    }

    @Test
    fun `달을 고르면 그 달 내역만 남는다`() {
        val history = sample()
        assertEquals(listOf("a", "b"), HistoryOps.filter(history, "", "2026-12", zone).map { it.id })
        assertEquals(listOf("c"), HistoryOps.filter(history, "", "2026-11", zone).map { it.id })
        assertEquals(listOf("d"), HistoryOps.filter(history, "", "2025-12", zone).map { it.id })
        assertEquals(4, HistoryOps.filter(history, "", "", zone).size)
    }

    @Test
    fun `달과 검색어를 함께 건다`() {
        val history = sample()
        assertEquals(listOf("a"), HistoryOps.filter(history, "안산", "2026-12", zone).map { it.id })
        assertEquals(listOf("c"), HistoryOps.filter(history, "ㅇㅅ", "2026-11", zone).map { it.id })
        assertEquals(0, HistoryOps.filter(history, "송파", "2026-11", zone).size)
    }

    @Test
    fun `내역이 없으면 달 목록도 비어 있다`() {
        assertTrue(HistoryOps.months(emptyList(), today, zone).isEmpty())
        assertTrue(HistoryOps.filter(emptyList(), "안산", "2026-12", zone).isEmpty())
    }

    @Test
    fun `만든 시각이 없는 내역은 달 묶음에서 빠진다`() {
        val history = listOf(entry("x", 0L))
        assertTrue(HistoryOps.months(history, today, zone).isEmpty())
        assertEquals(1, HistoryOps.filter(history, "", "", zone).size)
        assertEquals(0, HistoryOps.filter(history, "", "2026-12", zone).size)
    }

    @Test
    fun `해가 바뀌어도 달 이름이 겹치지 않는다`() {
        val nextYear = HistoryOps.months(sample(), LocalDate.of(2027, 1, 2), zone)
        assertEquals("2026년 12월", nextYear.first().label)
        assertEquals("2025년 12월", nextYear.last().label)
    }
}
