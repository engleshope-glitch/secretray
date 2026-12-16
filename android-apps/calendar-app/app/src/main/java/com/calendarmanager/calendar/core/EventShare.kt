package com.calendarmanager.calendar.core

/**
 * 일정을 다른 사람·다른 앱으로 글 공유할 때 쓰는 글 (v1.2.13).
 *
 * 예)
 * ```
 * ★ 현장 점검
 * 📅 2026년 12월 17일 목요일
 * 🕒 오후 3:00
 * 🏷 💼 업무
 * 📝 안전모 챙기기
 * ```
 */
object EventShare {

    fun text(event: Event, categoryLabel: String): String {
        val sb = StringBuilder()
        if (event.important) sb.append("★ ")
        sb.append(event.title).append('\n')

        sb.append("📅 ").append(Dates.formatDateKo(event.date))
        if (event.isMultiDay) sb.append(" ~ ").append(Dates.formatDateKo(event.endKey))
        sb.append('\n')

        sb.append("🕒 ").append(if (event.isTimed) Dates.formatTime(event.time) else "종일").append('\n')

        if (categoryLabel.isNotBlank()) sb.append("🏷 ").append(categoryLabel).append('\n')
        if (event.memo.isNotBlank()) sb.append("📝 ").append(event.memo.replace("\n", " / ")).append('\n')
        if (event.rrule.isNotEmpty()) sb.append("🔁 반복\n")
        return sb.toString().trimEnd()
    }
}
