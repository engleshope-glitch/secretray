package com.todomanager.todo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/**
 * v1.0.14 — 시작일·종료일이 함께 쓰는 달력 한 달 계산.
 *
 *   · 줄은 일요일에서 시작하고 7칸씩 끊긴다
 *   · 그 달이 아닌 칸은 null(앞은 1일 전까지, 뒤는 마지막 날 뒤)
 *   · 날짜는 빠짐없이 한 번씩 들어간다
 */
class TodoCalendarTest {

    @Test
    fun `2026년 12월 - 1일은 화요일이라 앞에 두 칸이 빈다`() {
        val g = TodoCalendar.grid(YearMonth.of(2026, 12))
        assertEquals(0, g.size % TodoCalendar.COLUMNS)
        assertNull(g[0])
        assertNull(g[1])
        assertEquals(LocalDate.of(2026, 12, 1), g[2])
        assertEquals(31, g.count { it != null })
        // 12월 17일은 목요일 → 5번째 칸(일=0)
        assertEquals(4, TodoCalendar.column(LocalDate.of(2026, 12, 17)))
    }

    @Test
    fun `1일이 일요일인 달은 앞 빈칸이 없다`() {
        val g = TodoCalendar.grid(YearMonth.of(2026, 2))
        assertEquals(LocalDate.of(2026, 2, 1), g[0])
        assertEquals(28, g.count { it != null })
        assertEquals(28, TodoCalendar.grid(YearMonth.of(2026, 2)).size)
    }

    @Test
    fun `윤년 2월은 29일까지 든다`() {
        val g = TodoCalendar.grid(YearMonth.of(2028, 2))
        assertEquals(29, g.count { it != null })
        assertTrue(g.contains(LocalDate.of(2028, 2, 29)))
        assertTrue(g.contains(LocalDate.of(2028, 2, 28)))
    }

    @Test
    fun `날짜는 하루도 빠지거나 겹치지 않는다`() {
        for (year in 2025..2027) {
            for (month in 1..12) {
                val ym = YearMonth.of(year, month)
                val dates = TodoCalendar.grid(ym).filterNotNull()
                assertEquals(ym.lengthOfMonth(), dates.size)
                assertEquals(dates.distinct().size, dates.size)
                assertEquals(ym.atDay(1), dates.first())
                assertEquals(ym.atEndOfMonth(), dates.last())
            }
        }
    }

    @Test
    fun `줄은 늘 일곱 칸이고 일요일에서 시작한다`() {
        val rows = TodoCalendar.rows(YearMonth.of(2026, 12))
        for (row in rows) assertEquals(TodoCalendar.COLUMNS, row.size)
        // 첫 줄의 첫 날짜가 화요일 자리(세 번째)에 앉는다
        assertEquals(LocalDate.of(2026, 12, 1), rows.first()[2])
    }
}
