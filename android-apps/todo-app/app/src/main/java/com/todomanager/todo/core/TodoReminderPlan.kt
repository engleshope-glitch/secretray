package com.todomanager.todo.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 반복 할 일의 **다음 회차** 만들기·되돌리기.
 *
 * 반복은 "완료할 때 다음 회차를 새로 만든다"로 처리한다. 마감일을 뒤로 미는 방식보다
 * **끝낸 회차가 기록으로 남고**, 다음 회차가 새 할 일이라 알림·정렬·위젯이 그대로 동작한다.
 *
 * 회차끼리 이어지는 표시는 `todos[].series`(이어 주는 id)다. 처음 만든 할 일은 `series` 가 비어 있고
 * (자기 id 가 곧 계열 id), 자동으로 만들어진 다음 회차는 원래 id 를 `series` 에 적어 둔다.
 * 그래서 완료를 **되돌리면** 방금 만든 다음 회차를 정확히 찾아 거둘 수 있다(중복 회차 방지).
 */
object TodoRepeatPlan {

    /** 한 번에 건너뛸 수 있는 회차 상한(오래된 반복을 오늘에서 맞출 때의 안전장치). */
    const val MAX_STEPS = 400

    /**
     * [today] **뒤**의 첫 회차 날짜로 맞춘 마감.
     * 반복이 없거나, 마감이 없으면 null.
     *
     * 오늘보다 한참 지난 반복(예: 3일 밀린 매일 할 일)도 오늘 이후로 건너뛴다 —
     * 완료하자마자 또 지난 회차가 생기지 않게. `격일`은 **처음 마감일 기준 이틀 간격**을 지키고,
     * `요일별`은 고른 요일 중 오늘 뒤에 처음 오는 날로 간다([TodoDue.nextRepeatDate]).
     */
    fun nextDue(due: TodoDue, today: LocalDate): TodoDue? {
        if (!due.repeat.repeats) return null
        var next = due.nextRepeatDate(due.date) ?: return null
        var steps = 0
        while (!next.isAfter(today) && steps < MAX_STEPS) {
            next = due.nextRepeatDate(next) ?: return null
            steps++
        }
        if (!next.isAfter(today)) return null
        return due.copy(date = next)
    }

    /**
     * [todo] 를 완료했을 때 새로 만들 **다음 회차 할 일**. 반복이 아니면 null.
     *
     * 제목·분류·📌 고정·알림 설정은 그대로 두고, id·적은 시각만 새로 준다.
     * (마감일·반복·알림은 [nextDue] 로 다음 날짜에 맞춰 옮긴다.)
     */
    fun nextOccurrence(
        todo: Todo,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Todo? {
        val due = todo.due ?: return null
        if (!due.repeat.repeats) return null
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val next = nextDue(due, today) ?: return null
        return todo.copy(
            id = Todos.newId(nowMillis),
            done = false,
            createdAt = Todos.nowIso(nowMillis),
            due = next,
            series = todo.series.ifEmpty { todo.id },
        )
    }

    /**
     * 완료를 **되돌릴 때** 자동으로 만들었던 다음 회차를 목록에서 거둔다
     * (같은 계열·같은 다음 날짜·같은 제목이고 아직 안 끝난 것만).
     */
    fun revokeGenerated(
        list: List<Todo>,
        completed: Todo,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Todo> {
        val due = completed.due ?: return list
        if (!due.repeat.repeats) return list
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val next = nextDue(due, today) ?: return list
        val series = completed.series.ifEmpty { completed.id }
        return list.filterNot { other ->
            other.id != completed.id &&
                !other.done &&
                other.series == series &&
                other.due?.date == next.date &&
                other.text == completed.text
        }
    }
}

/**
 * 마감 알림을 **언제 울릴지** 정하는 순수 계산.
 *
 * 안드로이드 `AlarmManager` 를 부르는 쪽(reminder/TodoReminders.kt)은 이 결과만 예약한다.
 * 그래서 "10분 전"·"그날 09:00"·하루 종일 마감의 기준이 단위 테스트로 그대로 검증된다.
 */
object TodoReminderPlan {

    /**
     * 알림 시각. 알림 설정이 없으면 null.
     * 하루 종일 마감은 그날 09:00([TodoDue.at])을 기준으로 센다.
     */
    fun triggerAt(due: TodoDue, zone: ZoneId = ZoneId.systemDefault()): Instant? {
        val remind = due.remind ?: return null
        val at = when (remind) {
            is TodoRemind.Before -> due.at().minusMinutes(remind.minutes.toLong())
            is TodoRemind.At -> due.date.atTime(remind.time)
        }
        return at.atZone(zone).toInstant()
    }

    /** 예약할 시각(밀리초) — 이미 지났으면 null(지난 알림은 울리지 않는다). */
    fun triggerMillis(
        due: TodoDue?,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (due == null) return null
        val at = triggerAt(due, zone) ?: return null
        val millis = at.toEpochMilli()
        return if (millis > nowMillis) millis else null
    }

    /** 알림 본문에 붙는 마감 설명 — `오늘 14:30 마감` · `내일 마감` · `기한이 지났어요`. */
    fun phrase(due: TodoDue, nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (DueFormat.isOverdue(due, nowMillis, zone)) return "기한이 지났어요"
        val days = DueFormat.daysLeft(due, nowMillis, zone)
        val when_ = when {
            days == 0L -> if (due.allDay) "오늘" else "오늘 " + DueFormat.clock(due.time!!)
            days == 1L -> "내일"
            days in 2..7 -> "${days}일 뒤"
            else -> DueFormat.short(due.date)
        }
        if (due.allDay) return "$when_ 마감"
        val clock = DueFormat.clock(due.time!!)
        return if (days == 0L) "$when_ 마감" else "$when_ $clock 마감"
    }

    /** 알림 제목 — `마감 알림`. */
    const val TITLE = "마감 알림"
}
