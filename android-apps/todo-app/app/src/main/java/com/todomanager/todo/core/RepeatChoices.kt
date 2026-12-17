package com.todomanager.todo.core

import java.time.LocalDate

/**
 * `⏰` 창(반복 · 알림)의 **반복 선택지** — v1.0.17 부터 **없음 · 요일별 · 매월** 셋뿐이다.
 *
 * 김진현님 지시(2026-12-17, 단톡방 id 594)
 * `"이거 반복을 요일별로 할꺼면 매일 격일 매주는 빼자 매월만 넣고 어차피 요일 고르면 매일 격일 매주는 정해지니까"`:
 *
 * - `매일` = 요일별에서 **월~일 일곱 칸 모두** → 화면·목록에는 그대로 `매일` 로 보인다([TodoDue.weekdayLabel]).
 * - `매주` = 요일별에서 **한 칸만** → `월` · `수` 처럼 그 요일로 보인다.
 * - `매월` 은 요일로 나타낼 수 없어 칩 하나로 남긴다.
 *
 * 저장값([TodoRepeat])은 그대로 둔다 — 예전 판이 적어 둔 `daily`·`weekly`·`everyOtherDay` 할 일도
 * 읽고 다음 회차를 계산하며([TodoDue.nextRepeatDate]), 이 창으로 편집할 때만 아래처럼 옮겨 보여 준다.
 * 옮긴 뒤에도 사람이 보는 뜻(매일·매주 그 요일)과 다음 회차 날짜는 같다.
 *
 * | 저장된 값 | 창을 열면 |
 * | --- | --- |
 * | `daily` | 요일별 + 월~일 모두 (목록에는 `매일`) |
 * | `weekly` | 요일별 + 마감일의 요일 하나 |
 * | `weekdays` | 요일별 + 저장된 요일(`days`, 없으면 마감일의 요일) |
 * | `monthly` | 매월 |
 * | `none` | 없음 |
 * | `everyOtherDay` | **그대로 격일** — 요일로 나타낼 수 없어 칩을 켜지 않고 안내만 하며, 건드리지 않으면 그대로 저장된다 |
 */
object RepeatChoices {

    /** 창에 서는 반복 칩 — 이 순서대로 `없음 · 요일별 · 매월`. */
    val OPTIONS: List<TodoRepeat> = listOf(
        TodoRepeat.NONE,
        TodoRepeat.WEEKDAYS,
        TodoRepeat.MONTHLY,
    )

    /** 요일별의 일곱 칸(월=1 … 일=7) 전부 — 고르면 `매일` 이다. */
    val ALL_DAYS: Set<Int> = TodoDue.DAY_NAMES.keys.toSet()

    /** 창에 칩이 있는 반복인가. `격일`(`everyOtherDay`)처럼 예전 저장값만 칩이 없다. */
    fun hasChip(repeat: TodoRepeat): Boolean = repeat in OPTIONS

    /** 반복 칩에 보이는 이름 — `없음` 하나만 다르고 나머지는 주기 이름 그대로(`요일별` · `매월`). */
    fun label(repeat: TodoRepeat): String =
        if (repeat == TodoRepeat.NONE) "없음" else repeat.label()

    /**
     * 편집할 [due] 를 창의 처음 상태로 옮긴다 — [date] 는 창이 고른 마감일이다.
     * 반복이 없으면 `없음` + 빈 요일. 옮긴 결과는 [TodoDue.days] 규칙(요일별에서만 요일)을 지킨다.
     */
    fun from(due: TodoDue?, date: LocalDate): Pick {
        if (due == null) return Pick(TodoRepeat.NONE, emptySet())
        return when (due.repeat) {
            TodoRepeat.NONE, TodoRepeat.MONTHLY ->
                Pick(due.repeat, emptySet())

            TodoRepeat.DAILY ->
                Pick(TodoRepeat.WEEKDAYS, ALL_DAYS)

            TodoRepeat.WEEKLY ->
                Pick(TodoRepeat.WEEKDAYS, setOf(date.dayOfWeek.value))

            TodoRepeat.WEEKDAYS ->
                Pick(TodoRepeat.WEEKDAYS, due.days.ifEmpty { setOf(date.dayOfWeek.value) })

            // 옮길 칩이 없다 — 건드리지 않으면 격일 그대로 저장된다.
            TodoRepeat.EVERY_OTHER_DAY ->
                Pick(TodoRepeat.EVERY_OTHER_DAY, emptySet())
        }
    }

    /**
     * 창에서 고른 (반복 · 요일) — [TodoDue] 로 저장할 때 쓰는 값.
     * `요일별` 이 아니면 요일은 비운다(문서에 `days` 를 남기지 않는다).
     */
    data class Pick(val repeat: TodoRepeat, val days: Set<Int>) {

        /** 요일별의 실제 되풀이 요일 — 비어 있으면 [date] 의 요일 하나(창의 규칙과 같다). */
        fun daysOr(date: LocalDate): Set<Int> =
            if (repeat == TodoRepeat.WEEKDAYS) days.ifEmpty { setOf(date.dayOfWeek.value) } else emptySet()

        /** 이 선택으로 만든 마감 — 마감 시각·알림은 [base] 것을 그대로 둔다. */
        fun applyTo(base: TodoDue): TodoDue = base.copy(
            repeat = repeat,
            days = daysOr(base.date),
        )
    }
}
