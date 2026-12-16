package com.couplediary.ourtwo.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 위젯 → 앱 요청(날짜 칸·`+`·연월·`↻`)이 웹에 넘길 JSON 으로 바뀌는지. */
class WidgetRequestsTest {

    @Test
    fun `날짜 칸은 그 날짜로 일정 탭을 연다`() {
        assertEquals("""{"type":"day","date":"2026-12-10"}""", WidgetRequests.of(day = "2026-12-10"))
    }

    @Test
    fun `플러스는 그 날짜로 새 일정 시트를 연다`() {
        assertEquals("""{"type":"add","date":"2026-12-10"}""", WidgetRequests.of(day = "2026-12-10", add = true))
        assertEquals("""{"type":"add","date":""}""", WidgetRequests.of(add = true))
    }

    @Test
    fun `연월 글자는 일정 탭만 연다`() {
        assertEquals("""{"type":"calendar"}""", WidgetRequests.of(calendar = true))
    }

    @Test
    fun `새로고침은 지금 동기화다`() {
        assertEquals("""{"type":"sync"}""", WidgetRequests.of(sync = true))
    }

    @Test
    fun `D-day 위젯은 앱의 D-day 자리로 간다`() {
        assertEquals("""{"type":"dday"}""", WidgetRequests.of(dday = true))
    }

    @Test
    fun `아무 것도 없으면 요청을 만들지 않는다`() {
        assertNull(WidgetRequests.of())
        assertNull(WidgetRequests.of(day = "2026-02-30"))
        assertNull(WidgetRequests.of(day = ""))
    }

    @Test
    fun `날짜가 이상하면 add 여도 날짜를 비운다`() {
        assertEquals("""{"type":"add","date":""}""", WidgetRequests.of(day = "12/10", add = true))
    }

    @Test
    fun `JSON 은 날짜를 그대로 담는다`() {
        val json = WidgetRequests.of(day = "2027-01-02")!!
        assertTrue(json.contains("2027-01-02"))
        assertTrue(json.startsWith("{"))
        assertTrue(json.endsWith("}"))
    }
}
