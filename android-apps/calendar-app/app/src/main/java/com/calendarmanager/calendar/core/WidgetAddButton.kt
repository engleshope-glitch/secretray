package com.calendarmanager.calendar.core

/**
 * 월간 위젯 `+`(새 일정) 클릭의 **신원** — v1.2.8.
 *
 * `PendingIntent` 는 `(만든 앱, requestCode, Intent.filterEquals)` 로 구분되고 `filterEquals` 는
 * **extras 를 보지 않는다**. `+` 인텐트는 `MainActivity` 를 여는 빈 인텐트(탭·날짜 없음)라서,
 * 같은 위젯의 `연월` 클릭(`openCalendar`, 역시 `MainActivity`)과 extras 만 다르다. 그대로 두면 둘이
 * 같은 `PendingIntent` 로 합쳐져 마지막에 만든 쪽 extras 가 모든 클릭에 쓰일 수 있다.
 *
 * 그래서 위젯 하나마다
 * 1. 다른 클릭과 겹치지 않는 **requestCode**([requestCode])와
 * 2. `calwidget://add/{appWidgetId}` **data URI**([dataUri])
 *
 * 를 함께 준다([WidgetTabRequests]·[WidgetMonthNav] 와 같은 규칙). 안드로이드 클래스에 기대지 않는
 * 순수 계산이라 단위 테스트로 고유성을 그대로 확인한다.
 */
object WidgetAddButton {

    /**
     * `+` 클릭 요청 번호의 시작 값.
     *
     * 다른 클릭들의 구간과 겹치지 않게 떨어뜨린다 —
     * `연월` 400+id · `‹›`/`↻` 301000·302000·303000+id · `오늘` 404000+id ·
     * 날짜 칸 10000+ · 분류 탭 5000+ · 이 값 1500+.
     */
    const val REQUEST_BASE = 1500

    /** `+` 클릭 data URI — 위젯마다 다르다. */
    fun dataUri(appWidgetId: Int): String = "calwidget://add/$appWidgetId"

    /** `+` 클릭 요청 번호 — 위젯 id 하위 10비트를 써서 0~1023 이 서로 겹치지 않는다. */
    fun requestCode(appWidgetId: Int): Int = REQUEST_BASE + (appWidgetId and 0x03FF)
}
