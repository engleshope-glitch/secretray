package com.calendarmanager.calendar.core

/**
 * 월간 달력 위젯의 달 이동 — v1.1.9.
 *
 * `‹` `›` 로 달을 넘기고, 새로 붙은 **`오늘`** 버튼으로 오늘이 속한 달로 돌아온다.
 * 위젯마다 보던 달을 기억하므로(`widget_month.v1.*`), `오늘` 은 **그 위젯만** 이번 달로 되돌린다.
 *
 * 안드로이드 클래스에 기대지 않는 순수 계산이라 단위 테스트로 그대로 검증한다.
 */
object WidgetMonthNav {

    /** `오늘` 버튼이 보여 줄 달 — 오늘이 속한 달(`2026-12`). */
    fun thisMonth(todayKey: String = Dates.todayKey()): String = Dates.monthKey(todayKey)

    /** 지금 보는 달이 이번 달이 아닌가 — `오늘` 버튼을 강조할지 정한다. */
    fun isOtherMonth(month: String, todayKey: String = Dates.todayKey()): Boolean =
        month != thisMonth(todayKey)

    /** `‹`/`›` 를 눌렀을 때 보여 줄 달. 저장된 달이 없으면 이번 달에서 시작한다. */
    fun shift(current: String?, delta: Int, todayKey: String = Dates.todayKey()): String =
        Dates.shiftMonth(current?.takeIf { it.isNotEmpty() } ?: thisMonth(todayKey), delta)

    /** `오늘` 을 눌렀을 때 보여 줄 달. */
    fun backToToday(todayKey: String = Dates.todayKey()): String = thisMonth(todayKey)

    /**
     * `오늘` 버튼 클릭 `PendingIntent` 의 data URI.
     *
     * `PendingIntent` 동일성은 extras 를 보지 않으므로, 위젯·동작마다 **고유한 requestCode + data URI** 를
     * 함께 준다([WidgetTabRequests] 와 같은 규칙). 그래야 위젯이 여러 개여도 서로 덮어쓰지 않는다.
     */
    fun dataUri(appWidgetId: Int): String = "calwidget://today/$appWidgetId"

    /** `오늘` 버튼 클릭 요청 번호 — 위젯 id 하위 10비트를 써서 0~1023 이 서로 겹치지 않는다. */
    fun requestCode(appWidgetId: Int, base: Int): Int = base + (appWidgetId and 0x03FF)
}
