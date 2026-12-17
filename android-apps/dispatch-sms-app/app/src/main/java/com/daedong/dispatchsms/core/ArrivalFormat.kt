package com.daedong.dispatchsms.core

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * 도착시간 표기.
 * 예) 2026-12-08 07:30 → "12/08(화) 오전 7시 30분"
 *     정각이면 분을 붙이지 않습니다. → "12/08(화) 오전 7시"
 */
object ArrivalFormat {

    private val WEEKDAYS = listOf("월", "화", "수", "목", "금", "토", "일")

    fun weekdayKo(date: LocalDate): String = WEEKDAYS[date.dayOfWeek.value - 1]

    fun monthDay(date: LocalDate): String =
        String.format(Locale.KOREA, "%02d/%02d", date.monthValue, date.dayOfMonth)

    /** 24시간 → 12시간(0시는 오전 12시, 12시는 오후 12시). */
    fun hour12(hour: Int): Int = when {
        hour <= 0 -> 12
        hour <= 12 -> hour
        else -> hour - 12
    }

    fun ampm(hour: Int): String = if (hour < 12) "오전" else "오후"

    fun formatTime(hour: Int, minute: Int): String {
        val base = "${ampm(hour)} ${hour12(hour)}시"
        return if (minute > 0) "$base ${minute}분" else base
    }

    /** "12/08(화) 오전 7시 30분" */
    fun format(date: LocalDate, hour: Int, minute: Int): String =
        "${formatDateLabel(date)} ${formatTime(hour, minute)}"

    /** "12/08(화)" */
    fun formatDateLabel(date: LocalDate): String = "${monthDay(date)}(${weekdayKo(date)})"

    /** "2026-12-07" 저장값을 날짜로. 잘못된 값이면 null. */
    fun parseDate(text: String?): LocalDate? {
        if (text.isNullOrBlank()) return null
        return try {
            LocalDate.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    fun textOrNull(date: LocalDate?): String = date?.toString() ?: ""

    /**
     * 도착시간 칸에 실제로 쓸 글자.
     * `당착`처럼 직접 적은 글자가 있으면 그것을, 없으면 날짜·시·분으로 만든
     * `12/08(화) 오전 7시 30분`을 돌려줍니다. 날짜도 없고 직접 적은 글자도 없으면 빈 글자입니다.
     */
    fun display(arrivalText: String, date: String?, hour: Int, minute: Int): String {
        val typed = arrivalText.trim()
        if (typed.isNotEmpty()) return typed
        val parsed = parseDate(date) ?: return ""
        return format(parsed, hour, minute)
    }

    /** 직접 적은 도착시간이 그 `당착` 인지. */
    fun isImmediate(arrivalText: String): Boolean =
        arrivalText.trim() == Defaults.ARRIVAL_IMMEDIATE

    /** 빠른 날짜 선택 한 칸. [label] 은 `오늘`·`내일`·`모레`. */
    data class QuickDate(val label: String, val date: LocalDate)

    /**
     * 도착시간 카드 위에 놓는 빠른 날짜(오늘·내일·모레).
     * 대부분 내일 배차라, 달력을 열지 않고 한 번에 고를 수 있게 합니다.
     */
    fun quickDates(today: LocalDate = LocalDate.now()): List<QuickDate> = listOf(
        QuickDate("오늘", today),
        QuickDate("내일", today.plusDays(1)),
        QuickDate("모레", today.plusDays(2)),
    )

    /** 빠른 날짜 칩에 보이는 글자: `내일(목)`. */
    fun quickDateLabel(item: QuickDate): String = "${item.label}(${weekdayKo(item.date)})"
}
