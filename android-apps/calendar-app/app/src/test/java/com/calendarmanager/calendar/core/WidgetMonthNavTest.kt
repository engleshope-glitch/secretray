package com.calendarmanager.calendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 월간 위젯 `오늘` 버튼 — v1.1.9.
 *
 * 다른 달을 보다가 `오늘` 을 누르면 그 위젯이 오늘이 속한 달로 돌아온다.
 * 클릭 → 저장된 달 읽기 → `오늘` 달로 저장 → 다시 그리기 까지를 순수 로직으로 따라간다.
 */
class WidgetMonthNavTest {

    private val today = "2026-12-03"

    /** 위젯 기억(`widget_month.v1.*`)을 흉내 낸 저장소 — 구현은 `CalendarPrefs` 가 한다. */
    private class Store(var value: String?) {
        fun read(): String? = value
        fun write(month: String) {
            value = month
        }
    }

    @Test
    fun `오늘 버튼을 누르면 이번 달로 돌아온다`() {
        val store = Store("2026-09") // 9월을 보던 중

        assertTrue(WidgetMonthNav.isOtherMonth(store.read()!!, today))
        store.write(WidgetMonthNav.backToToday(today))

        assertEquals("2026-12", store.read())
        assertEquals(Dates.monthKey(today), store.read())
        assertFalse(WidgetMonthNav.isOtherMonth(store.read()!!, today))
    }

    @Test
    fun `이번 달을 보고 있으면 오늘 버튼을 눌러도 그대로다`() {
        val store = Store("2026-12")
        store.write(WidgetMonthNav.backToToday(today))
        assertEquals("2026-12", store.read())
        assertFalse(WidgetMonthNav.isOtherMonth("2026-12", today))
    }

    @Test
    fun `달 넘김은 보던 달에서 이어지고 처음에는 이번 달에서 시작한다`() {
        assertEquals("2027-01", WidgetMonthNav.shift(null, 1, today))
        assertEquals("2026-11", WidgetMonthNav.shift("", -1, today))
        assertEquals("2027-01", WidgetMonthNav.shift("2026-12", 1, today))
        assertEquals("2026-11", WidgetMonthNav.shift("2026-12", -1, today))
        // 1월에서 이전 달 → 지난해 12월
        assertEquals("2025-12", WidgetMonthNav.shift("2026-01", -1, today))
    }

    @Test
    fun `오늘 버튼 클릭 요청은 위젯마다 고유하다`() {
        val a = WidgetMonthNav.requestCode(12, 404)
        val b = WidgetMonthNav.requestCode(13, 404)
        assertNotEquals(a, b)
        // 탭(5000번대·3000번대) · 달 넘김(301~303) 과 겹치지 않는다
        assertTrue(a !in 3000..3999 && a !in 5000..5999)
        // data URI 도 위젯마다 다르다 — PendingIntent 는 extras 를 보지 않으므로 둘 다 필요하다
        assertNotEquals(WidgetMonthNav.dataUri(12), WidgetMonthNav.dataUri(13))
        assertEquals("calwidget://today/12", WidgetMonthNav.dataUri(12))
    }

    @Test
    fun `오늘 달의 이름은 오늘이 속한 연월이다`() {
        assertEquals("2026-12", WidgetMonthNav.thisMonth(today))
        assertEquals("2027-01", WidgetMonthNav.thisMonth("2027-01-01"))
        assertEquals("2026-02", WidgetMonthNav.thisMonth("2026-02-28"))
    }
}
