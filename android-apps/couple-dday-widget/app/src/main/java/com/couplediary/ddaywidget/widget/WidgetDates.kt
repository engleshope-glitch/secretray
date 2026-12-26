package com.couplediary.ddaywidget.widget

import java.time.LocalDate
import java.time.YearMonth

/**
 * 위젯이 쓰는 날짜 계산 — 웹앱(`CoupleCore`)의 규칙을 그대로 옮겼다.
 *
 * 웹앱 달력과 같은 칸에 같은 일정이 걸리도록, 주는 **일요일 시작**이고
 * 달력은 그 달이 걸치는 주 수(5주 또는 6주)만큼만 그린다. 위젯에는 6주 칸이 늘 있으므로
 * [monthWeeks] 가 0 개인 주는 화면에서 숨긴다.
 */
object WidgetDates {

    /** `2026-12-06` 형식의 오늘(기기 시간대). */
    fun today(now: LocalDate = LocalDate.now()): String = key(now)

    fun key(date: LocalDate): String =
        "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)

    /** `2026-12` — 달 이동·저장에 쓰는 달 키. */
    fun monthKey(year: Int, month: Int): String = "%04d-%02d".format(year, month)

    fun parseMonthKey(key: String?): Pair<Int, Int>? {
        val text = key.orEmpty().trim()
        val m = Regex("^(\\d{4})-(\\d{2})$").find(text) ?: return null
        val y = m.groupValues[1].toIntOrNull() ?: return null
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        if (mo !in 1..12) return null
        return y to mo
    }

    fun parseDate(text: String?): LocalDate? {
        val k = text.orEmpty().trim()
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(k) ?: return null
        val y = m.groupValues[1].toIntOrNull() ?: return null
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        val d = m.groupValues[3].toIntOrNull() ?: return null
        return try {
            LocalDate.of(y, mo, d)
        } catch (e: Exception) {
            null
        }
    }

    fun parseDateOrNull(text: String?): String? = parseDate(text)?.let { key(it) }

    fun shiftMonth(year: Int, month: Int, delta: Int): Pair<Int, Int> {
        val total = year * 12 + (month - 1) + delta
        return (total / 12) to (total % 12 + 1)
    }

    fun label(year: Int, month: Int): String = "${year}년 ${month}월"

    /** 달의 1일이 무슨 요일인지(0=일요일). */
    fun firstDow(year: Int, month: Int): Int {
        val first = YearMonth.of(year, month).atDay(1)
        return first.dayOfWeek.value % 7
    }

    fun daysInMonth(year: Int, month: Int): Int = YearMonth.of(year, month).lengthOfMonth()

    /** 그 달이 걸치는 주 수(5~6). 웹앱과 같은 규칙. */
    fun weekCount(year: Int, month: Int): Int {
        val cells = firstDow(year, month) + daysInMonth(year, month)
        val weeks = (cells + 6) / 7
        return if (weeks < 5) 5 else weeks
    }

    /**
     * 달력 한 칸. [key] 는 `2026-12-06`, [dayOfMonth] 는 숫자, [inMonth] 는 이번 달인지,
     * [dow] 는 0(일)~6(토).
     */
    data class GridDay(
        val key: String,
        val dayOfMonth: Int,
        val inMonth: Boolean,
        val dow: Int,
    )

    /** 일요일 시작 격자 — [weeks] 주 × 7칸. 이번 달 앞뒤로 다른 달의 날짜가 섞인다. */
    fun grid(year: Int, month: Int, weeks: Int = weekCount(year, month)): List<List<GridDay>> {
        val first = YearMonth.of(year, month).atDay(1)
        val start = first.minusDays(firstDow(year, month).toLong())
        val out = ArrayList<List<GridDay>>(weeks)
        for (w in 0 until weeks) {
            val row = ArrayList<GridDay>(7)
            for (d in 0 until 7) {
                val date = start.plusDays((w * 7 + d).toLong())
                row.add(
                    GridDay(
                        key = key(date),
                        dayOfMonth = date.dayOfMonth,
                        inMonth = date.year == year && date.monthValue == month,
                        dow = date.dayOfWeek.value % 7,
                    ),
                )
            }
            out.add(row)
        }
        return out
    }
}
