package com.couplediary.ourtwo.widget

import com.couplediary.ourtwo.core.json.Json
import com.couplediary.ourtwo.core.json.JsonValue

/**
 * 위젯을 눌러 앱이 열렸을 때, 웹앱에 무엇을 해 달라고 할지 정한다.
 *
 * 위젯의 날짜 칸·`+`·연월 글자·D-day 카드는 각각 다른 extra 를 달고
 * [com.couplediary.ourtwo.MainActivity] 를 연다. 그 extra 를 브리지가 읽을 수 있는 JSON 한 줄로 바꿔
 * `CoupleDroid.onWidgetRequest` 에 넘긴다.
 *  - 날짜 칸 → `{"type":"day","date":"2026-12-10"}` — 일정 탭의 그 날짜로 이동
 *  - `+` → `{"type":"add","date":"..."}` — 새 일정 추가 시트를 그 날짜로 연다
 *  - 연월 글자 → `{"type":"calendar"}` — 일정 탭을 연다
 *  - D-day 위젯 → `{"type":"dday"}` — 앱 위쪽 `우리의 D-DAY` 자리로 스크롤
 *  - `↻` → `{"type":"sync"}` — 지금 동기화(위젯을 직접 눌렀을 때만)
 *  - 위젯 `설정`(길게 누르기 → 설정 · 새 위젯 추가) → `{"type":"settings","section":"dday"}`
 *    — 앱 `⚙ 설정` 에서 그 위젯 카드로 바로 데려간다.
 */
object WidgetRequests {

    const val TYPE_DAY = "day"
    const val TYPE_ADD = "add"
    const val TYPE_CALENDAR = "calendar"
    const val TYPE_DDAY = "dday"
    const val TYPE_SYNC = "sync"
    const val TYPE_SETTINGS = "settings"

    /** 설정으로 데려갈 위젯 — `month` / `dday` 만 받는다(그 밖의 값은 무시). */
    const val SECTION_MONTH = "month"
    const val SECTION_DDAY = "dday"

    fun of(
        day: String? = null,
        add: Boolean = false,
        calendar: Boolean = false,
        dday: Boolean = false,
        sync: Boolean = false,
        settings: String? = null,
    ): String? { 
        val section = settings.orEmpty().trim().lowercase()
            .takeIf { it == SECTION_MONTH || it == SECTION_DDAY }
        val key = WidgetDates.parseDateOrNull(day)
        return when {
            add -> Json.encode(
                JsonValue.Obj.of(
                    "type" to JsonValue.of(TYPE_ADD),
                    "date" to JsonValue.of(key.orEmpty()),
                ),
            )

            key != null -> Json.encode(
                JsonValue.Obj.of(
                    "type" to JsonValue.of(TYPE_DAY),
                    "date" to JsonValue.of(key),
                ),
            )

            calendar -> Json.encode(JsonValue.Obj.of("type" to JsonValue.of(TYPE_CALENDAR)))
            dday -> Json.encode(JsonValue.Obj.of("type" to JsonValue.of(TYPE_DDAY)))
            sync -> Json.encode(JsonValue.Obj.of("type" to JsonValue.of(TYPE_SYNC)))
            section != null -> Json.encode(
                JsonValue.Obj.of(
                    "type" to JsonValue.of(TYPE_SETTINGS),
                    "section" to JsonValue.of(section),
                ),
            )

            else -> null
        }
    }
}
