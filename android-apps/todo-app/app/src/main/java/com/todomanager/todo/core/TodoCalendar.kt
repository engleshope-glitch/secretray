package com.todomanager.todo.core

import java.time.LocalDate
import java.time.YearMonth

/**
 * 달력 한 달을 **일~토 7칸**짜리 줄로 펼치는 계산(v1.0.14).
 *
 * 시작일·종료일이 **같은 달력**을 쓰므로(김진현 님 요청) 그리는 규칙은 여기 한 곳에 둡니다.
 * 화면([com.todomanager.todo.ui.TodoDateDialog])은 이 줄을 그대로 그리고, 시험은 날짜가
 * 빠지거나 겹치지 않는지를 여기서 확인합니다.
 *
 * ```
 * 2026년 12월
 * 일  월  화  수  목  금  토
 *          1   2   3   4   5
 *  6   7   8   9  10  11  12
 * 13  14  15  16 [17] 18  19
 * ...
 * ```
 *
 * - 줄은 **일요일에서 시작**합니다(한국 달력 관례).
 * - 그 달이 아닌 칸은 `null` 이고, 마지막 줄은 7칸을 채우려고 빈 칸으로 끝납니다.
 */
object TodoCalendar {

    /** 한 줄의 칸 수(일~토). */
    const val COLUMNS = 7

    /** 요일 머리글 — 일요일부터. */
    val WEEKDAYS: List<String> = listOf("일", "월", "화", "수", "목", "금", "토")

    /**
     * [month] 한 달을 7칸씩 끊어 놓은 칸 목록.
     *
     * 1일 앞의 빈 칸은 `null`, 날짜가 아닌 칸도 `null` 입니다. 길이는 늘 7의 배수입니다.
     */
    fun grid(month: YearMonth): List<LocalDate?> {
        // DayOfWeek.value 는 월=1 … 일=7 이므로 `% 7` 로 바꾸면 일=0 … 토=6 이 된다.
        val lead = month.atDay(1).dayOfWeek.value % COLUMNS
        val cells = ArrayList<LocalDate?>(6 * COLUMNS)
        repeat(lead) { cells.add(null) }
        for (day in 1..month.lengthOfMonth()) cells.add(month.atDay(day))
        while (cells.size % COLUMNS != 0) cells.add(null)
        return cells
    }

    /** [grid] 를 한 줄씩 끊은 목록 — 화면이 `Column` 안에 `Row` 로 그린다. */
    fun rows(month: YearMonth): List<List<LocalDate?>> = grid(month).chunked(COLUMNS)

    /** 이 날짜가 일요일(0)~토요일(6) 중 어디인가 — 주말 색을 고를 때 쓴다. */
    fun column(date: LocalDate): Int = date.dayOfWeek.value % COLUMNS
}
