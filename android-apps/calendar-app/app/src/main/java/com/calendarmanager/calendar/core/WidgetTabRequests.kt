package com.calendarmanager.calendar.core

/**
 * 위젯 분류 탭 클릭용 `PendingIntent` 의 **신원** — v1.1.8.
 *
 * `PendingIntent` 는 `(만든 앱, requestCode, Intent.filterEquals)` 로 구분된다.
 * `filterEquals` 는 **extras 를 보지 않으므로**(action·data·type·component·categories 만 본다)
 * 탭마다 넣는 `EXTRA_FILTER` 만 다르면 같은 `PendingIntent` 로 합쳐져, 마지막에 만든 탭의 값이
 * 모든 탭 클릭에 쓰이는 사고가 난다. 그래서 탭마다
 *
 * 1. `(appWidgetId, 탭 순번)` 으로 **고유한 requestCode** 를 주고,
 * 2. 분류 id 가 들어간 **고유한 data URI**(`calwidget://tab/{appWidgetId}/{categoryId}`)를 붙인다.
 *
 * 두 가지를 함께 두면 분류 순서가 바뀌거나 위젯이 여러 개여도 서로 덮어쓰지 않는다.
 * 안드로이드 클래스에 기대지 않는 순수 계산이라 단위 테스트로 고유성을 그대로 확인한다.
 */
object WidgetTabRequests {

    /** `calwidget://tab/{appWidgetId}/{categoryId}` — `전체` 는 `all`. */
    fun dataUri(appWidgetId: Int, filter: EventFilter): String =
        "calwidget://tab/$appWidgetId/${filter.id.ifEmpty { ALL_SEGMENT }}"

    /**
     * 탭 클릭 요청 번호.
     *
     * @param appWidgetId 위젯 id(안드로이드가 주는 값)
     * @param tabIndex 그 위젯 탭 목록에서의 순번(`전체`=0). 분류가 늘거나 줄어도 서로 겹치지 않는다.
     * @param base 위젯 종류별 시작 번호(오늘 일정 3000 · 월간 달력 5000).
     */
    fun requestCode(appWidgetId: Int, tabIndex: Int, base: Int): Int {
        val widget = appWidgetId and 0x03FF // 위젯 id 하위 10비트
        val tab = tabIndex.coerceIn(0, 0x3F) // 탭 최대 64개(분류 상한보다 넉넉하다)
        return base + widget * 64 + tab
    }

    /** `전체` 탭의 data URI 조각. */
    const val ALL_SEGMENT = "all"
}
