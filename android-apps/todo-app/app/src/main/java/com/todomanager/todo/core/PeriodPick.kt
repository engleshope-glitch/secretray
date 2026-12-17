package com.todomanager.todo.core

import java.time.LocalDate

/**
 * 기간 체크박스의 규칙(v1.0.14) — `☐ 시작일` · `☐ 종료일` 이 **어떻게 값이 되는지**를 한곳에 둔다.
 *
 * 화면(빠른 입력·수정 시트)이 이 함수만 부르므로, 체크·해제·날짜 고르기가 실제로 어떤 값을
 * 남기는지 단위 테스트로 지킬 수 있다. 네 가지가 모두 자연스럽게 되어야 한다:
 *
 * ```
 * 둘 다 해제 → 시작일 없음 · 종료일 없음
 * 시작일만   → 시작일=today · 종료일 없음
 * 종료일만   → 시작일 없음 · 종료일=today
 * 둘 다      → 시작일=today · 종료일=today
 * ```
 *
 * - 체크하면 **오늘**로 정해지고, 이미 값이 있으면 그 날을 그대로 둔다(체크를 껐다 켜도 날짜가 튀지 않게).
 * - 체크를 끄면 그 날짜를 **지운다**(저장할 때도 빠진다).
 * - 종료일의 날짜를 바꿔도 **시간·반복·알림은 그대로** 남는다.
 */
object PeriodPick {

    /** 시작일 체크박스 — 켜면 오늘(이미 있으면 그 날), 끄면 null. */
    fun startOnToggle(checked: Boolean, current: LocalDate?, today: LocalDate): LocalDate? =
        if (checked) current ?: today else null

    /** 종료일 체크박스 — 켜면 오늘(이미 있으면 그 날), 끄면 null. */
    fun dueOnToggle(checked: Boolean, current: TodoDue?, today: LocalDate): TodoDue? =
        if (checked) current ?: TodoDue(date = today) else null

    /** 종료일 **날짜만** 바꾼다 — 시간·반복·알림은 그대로. */
    fun dueOnPick(current: TodoDue?, date: LocalDate): TodoDue =
        current?.copy(date = date) ?: TodoDue(date = date)

    /** 저장할 때 넘길 시작일 — 체크가 꺼져 있으면 null. */
    fun savedStart(checked: Boolean, date: LocalDate?): LocalDate? = if (checked) date else null

    /** 저장할 때 넘길 종료일 — 체크가 꺼져 있으면 null. */
    fun savedDue(checked: Boolean, due: TodoDue?): TodoDue? = if (checked) due else null
}
