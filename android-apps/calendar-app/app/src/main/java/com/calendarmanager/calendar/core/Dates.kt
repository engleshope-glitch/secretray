package com.calendarmanager.calendar.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * 일정수첩(v1.12)이 쓰는 날짜·시간 표기를 그대로 옮긴 도우미.
 *
 * - 날짜 키: `yyyy-MM-dd` (문자열 비교가 곧 날짜 비교)
 * - 여러 날 일정: `date`(시작) ~ `endDate`(끝, **포함**). endDate 가 없으면 그날 하루.
 * - 시간: `HH:mm` 24시간. 비어 있으면 종일 일정.
 * - 달력은 일요일 시작 6주(42칸).
 */
object Dates {

    private val DATE_KEY: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.US).withResolverStyle(ResolverStyle.STRICT)
    private val TIME_KEY: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    private val WEEKDAY_KO = arrayOf("일", "월", "화", "수", "목", "금", "토")

    fun dateKey(date: LocalDate): String = DATE_KEY.format(date)

    /** 엄격한 `yyyy-MM-dd` 만 받는다(2026-02-30 같은 날짜는 null). */
    fun parseDateKey(raw: String?): LocalDate? {
        if (raw == null) return null
        val s = raw.trim()
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s)) return null
        return try {
            LocalDate.parse(s, DATE_KEY)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    fun todayKey(): String = dateKey(LocalDate.now())

    /**
     * 오늘 날짜의 `일` 숫자(1~31) — v1.2.6 위젯 `오늘` 버튼이 `오늘` 글자 대신 이 숫자를 보여 준다.
     * 위젯을 다시 그릴 때마다 새로 읽으므로 날이 바뀌면 자동으로 바뀐다.
     */
    fun todayDayOfMonth(): Int = LocalDate.now().dayOfMonth

    fun dayDiff(fromKey: String, toKey: String): Int? {
        val a = parseDateKey(fromKey) ?: return null
        val b = parseDateKey(toKey) ?: return null
        return (b.toEpochDay() - a.toEpochDay()).toInt()
    }

    fun addDays(dateKey: String, days: Int): String {
        val d = parseDateKey(dateKey) ?: return ""
        return dateKey(d.plusDays(days.toLong()))
    }

    /** 요일 숫자 0=일 … 6=토 (웹 `getDay()` 와 같다). */
    fun weekdayIndex(dateKey: String): Int {
        val d = parseDateKey(dateKey) ?: return -1
        return d.dayOfWeek.value % 7
    }

    fun weekdayKo(dateKey: String): String {
        val idx = weekdayIndex(dateKey)
        return if (idx < 0) "" else WEEKDAY_KO[idx]
    }

    fun weekdayKo(date: LocalDate): String = WEEKDAY_KO[date.dayOfWeek.value % 7]

    fun isTime(raw: String?): Boolean {
        if (raw == null) return false
        return Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(raw)
    }

    fun parseTime(raw: String?): LocalTime? {
        if (!isTime(raw)) return null
        return try {
            LocalTime.parse(raw!!, TIME_KEY)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    fun timeKey(hour: Int, minute: Int): String = String.format(Locale.US, "%02d:%02d", hour, minute)

    /** `오후 2:30` — 웹 `sFormatTime` 과 같다. */
    fun formatTime(hhmm: String?): String {
        val t = parseTime(hhmm) ?: return ""
        val h = t.hour
        val ap = if (h < 12) "오전" else "오후"
        var h12 = h % 12
        if (h12 == 0) h12 = 12
        return "$ap $h12:${String.format(Locale.US, "%02d", t.minute)}"
    }

    /** `12.02 (수)` — 웹 `sFormatShortDay` 와 같다. */
    fun formatShortDay(dateKey: String): String {
        val d = parseDateKey(dateKey) ?: return dateKey
        return String.format(Locale.US, "%d.%02d (%s)", d.monthValue, d.dayOfMonth, weekdayKo(d))
    }

    /** `2026년 12월 2일 수요일` */
    fun formatDateKo(dateKey: String): String {
        val d = parseDateKey(dateKey) ?: return dateKey
        return "${d.year}년 ${d.monthValue}월 ${d.dayOfMonth}일 ${weekdayKo(d)}요일"
    }

    fun monthKey(dateKey: String): String {
        val d = parseDateKey(dateKey) ?: return ""
        return String.format(Locale.US, "%04d-%02d", d.year, d.monthValue)
    }

    fun monthKey(date: LocalDate): String = String.format(Locale.US, "%04d-%02d", date.year, date.monthValue)

    fun monthLabel(monthKey: String): String {
        val d = parseDateKey("$monthKey-01") ?: return monthKey
        return "${d.year}년 ${d.monthValue}월"
    }

    fun monthStart(monthKey: String): String = "$monthKey-01"

    /** 다음 달/이전 달 키. */
    fun shiftMonth(monthKey: String, delta: Int): String {
        val d = parseDateKey("$monthKey-01") ?: return monthKey
        return monthKey(d.plusMonths(delta.toLong()))
    }

    /** `D-DAY` / `D-3` / `D+2` */
    fun ddayLabel(dateKey: String, todayKey: String = todayKey()): String {
        val diff = dayDiff(todayKey, dateKey) ?: return ""
        return when {
            diff == 0 -> "D-DAY"
            diff > 0 -> "D-$diff"
            else -> "D+${-diff}"
        }
    }

    /** 오늘로부터 며칠 뒤인지(음수는 지남). */
    fun daysFromToday(dateKey: String, todayKey: String = todayKey()): Int? = dayDiff(todayKey, dateKey)

    fun isWeekendSun(dateKey: String): Boolean = weekdayIndex(dateKey) == 0

    fun isWeekendSat(dateKey: String): Boolean = weekdayIndex(dateKey) == 6

    fun dayOfWeek(dateKey: String): DayOfWeek? = parseDateKey(dateKey)?.dayOfWeek

    /** 일요일 시작 6주(42칸) 달력 — 웹 `sCalendarCells` 와 같다. */
    fun calendarCells(monthKey: String): List<CalendarCell> {
        val first = parseDateKey("$monthKey-01") ?: return emptyList()
        // 그 달 1일이 속한 주의 일요일
        val start = first.minusDays((first.dayOfWeek.value % 7).toLong())
        val cells = ArrayList<CalendarCell>(42)
        for (i in 0 until 42) {
            val cur = start.plusDays(i.toLong())
            cells.add(
                CalendarCell(
                    key = dateKey(cur),
                    day = cur.dayOfMonth,
                    month = cur.monthValue,
                    sun = cur.dayOfWeek.value % 7 == 0,
                    sat = cur.dayOfWeek.value % 7 == 6,
                    out = cur.monthValue != first.monthValue,
                ),
            )
        }
        return cells
    }

    data class CalendarCell(
        val key: String,
        val day: Int,
        val month: Int,
        val sun: Boolean,
        val sat: Boolean,
        /** 이 달이 아닌 칸(앞뒤 달). */
        val out: Boolean,
    )
}
