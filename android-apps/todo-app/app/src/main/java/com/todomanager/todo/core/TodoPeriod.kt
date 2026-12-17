package com.todomanager.todo.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * 할 일 **기간**(시작일~종료일) 표기 — 목록·위젯·달력이 같은 글자를 쓴다(v1.0.13).
 *
 * 김진현님 요청(2026-12-17) — 할 일에 시작일·종료일을 넣을 수 있고, 넷 다 된다:
 * **시작일만 · 종료일만 · 둘 다 · 둘 다 없음(기본)**. 그래서 기간을 한 줄로 적을 때
 * 어느 쪽이 비었는지가 글자에 드러나야 한다(일정수첩 웹 v1.36 과 같은 규칙).
 *
 * ```
 * 시작일만   →  `12.18~`          (그날부터, 끝은 정하지 않음)
 * 둘 다      →  `12.18~12.20`
 * 종료일만   →  `~12.20`          (그날까지 — 시각이 있으면 `~12.20 14:30`)
 * 둘 다 없음 →  ""
 * ```
 *
 * v1.0.14 — 종료일만 있는 할 일도 **기간 모양(`~12.20`)으로** 적습니다. 예전에는 마감 배지
 * (`오늘 14:30`·`D-2`·`12.20`)가 그 몫을 했는데, 그러면 같은 종료일이 어떤 할 일에서는
 * `D-2`, 어떤 할 일에서는 `12.18~12.20` 으로 보여 **기간이 있는지 없는지가 한눈에 갈리지 않았습니다**.
 * 지금은 목록·위젯 모두 `12.18~` · `12.18~12.20` · `~12.20` 세 모양으로만 보이고,
 * 오늘·기한 지남처럼 급한 마감은 그 옆에 마감 배지가 함께 붙습니다.
 */
object TodoPeriod {

    /**
     * 목록·위젯의 기간 배지 글자 — `12.18~12.20` · `12.18~` · `~12.20`. 기간이 없으면 `""`.
     *
     * 종료일만 있으면 `~` 를 앞에 붙여 "그날까지"임을 드러내고, 시각이 있으면 함께 적는다
     * (`~12.20 14:30`). 종료일이 오늘·기한 지남이면 화면이 마감 배지를 옆에 더 붙인다.
     */
    fun label(start: LocalDate?, due: TodoDue?): String {
        if (start == null) {
            val end = due ?: return ""
            val day = "~" + DueFormat.short(end.date)
            return if (end.allDay) day else day + " " + DueFormat.clock(end.time!!)
        }
        return DueFormat.short(start) + "~" + (due?.let { DueFormat.short(it.date) } ?: "")
    }

    /** 기간을 말로 푼 한 줄 — `12.18~12.20 · 3일` · `시작 12.18~` · `마감 12.20`. */
    fun text(start: LocalDate?, due: TodoDue?): String {
        if (start != null && due != null) {
            val span = ChronoUnit.DAYS.between(start, due.date) + 1
            return DueFormat.short(start) + "~" + DueFormat.short(due.date) +
                if (span > 1) " · ${span}일" else ""
        }
        if (start != null) return "시작 " + DueFormat.short(start) + "~"
        if (due != null) return "마감 " + DueFormat.short(due.date)
        return ""
    }

    /** 오늘 [date] 가 기간 안에 있는가 — 시작일·종료일 중 하나만 있으면 그 하루가 기준. */
    fun coversDay(start: LocalDate?, due: TodoDue?, date: LocalDate): Boolean {
        if (start == null && due == null) return false
        val from = start ?: due!!.date
        val to = due?.date ?: start!!
        val lo = if (from.isAfter(to)) to else from
        val hi = if (from.isAfter(to)) from else to
        return !date.isBefore(lo) && !date.isAfter(hi)
    }

    /** 기간의 종료일이 오늘보다 앞섰는가(끝난 일은 빨갛게 보이지 않는다 — 부르는 쪽이 done 을 본다). */
    fun isLate(start: LocalDate?, due: TodoDue?, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val end = due?.date ?: start ?: return false
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        /* 하루 종일 마감은 날짜가 지나야 지난 것으로 본다(DueFormat.isOverdue 와 같은 규칙) */
        if (due != null && !due.allDay) return due.instant(zone).toEpochMilli() < nowMillis
        return end.isBefore(today)
    }

    /** 오늘이 기간 안(시작일 포함, 종료일 포함)인가. */
    fun isRunning(start: LocalDate?, due: TodoDue?, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return coversDay(start, due, today)
    }

    /** 기간 배지의 성격 — 화면이 색을 고르는 기준. */
    fun tone(start: LocalDate?, due: TodoDue?, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): DueTone {
        if (isLate(start, due, nowMillis, zone)) return DueTone.OVERDUE
        if (isRunning(start, due, nowMillis, zone)) return DueTone.TODAY
        val begin = start ?: due?.date
        if (begin != null) {
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            val days = ChronoUnit.DAYS.between(today, begin)
            return when {
                days <= 1 -> DueTone.TOMORROW
                days <= 3 -> DueTone.SOON
                else -> DueTone.LATER
            }
        }
        return DueTone.LATER
    }

    /**
     * 위젯·목록이 한 칸에 적는 글자 — 기간 배지가 있으면 그것, 없으면 마감 배지(v1.0.14).
     *
     * 시작일·종료일 중 하나라도 있으면 기간 모양(`12.18~`·`12.18~12.20`·`~12.20`)을 쓰고,
     * 둘 다 없을 때만 마감 배지(`오늘 14:30`·`D-2`)를 쓴다.
     */
    fun badge(todo: Todo, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val label = label(todo.startDate, todo.due)
        if (label.isNotEmpty()) return label
        return DueFormat.badge(todo.due, nowMillis, zone)
    }

    /** 기간 전체를 사람이 읽는 문장 — `2026.12.18 (금) ~ 2026.12.20 (일) · 3일`. */
    fun summary(start: LocalDate?, due: TodoDue?): String {
        if (start != null && due != null) {
            val span = ChronoUnit.DAYS.between(start, due.date) + 1
            return DueFormat.full(start) + " ~ " + DueFormat.full(due.date) + (if (span > 1) " · ${span}일" else "")
        }
        if (start != null) return DueFormat.full(start) + " 부터"
        if (due != null) return DueFormat.full(due.date) + " 마감"
        return ""
    }

    /** 저장 문서에 쓸 시작일 문자열 — 없으면 null. */
    fun parseStart(raw: String?): LocalDate? = TodoDue.parseDate(raw)

    /** 화면·테스트가 쓰는 짧은 날짜 `12.18` — DueFormat 과 같은 규칙. */
    fun short(date: LocalDate): String = String.format(Locale.US, "%02d.%02d", date.monthValue, date.dayOfMonth)
}
