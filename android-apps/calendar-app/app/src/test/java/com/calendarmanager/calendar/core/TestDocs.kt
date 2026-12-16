package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue

/** 테스트에서 함께 쓰는 문서 모양 — 일정수첩 v1.12 실제 저장본을 줄인 것. */
object TestDocs {

    /** 다른 영역(할 일·메모·참고 메모·설정)이 값·표기 그대로 남는지 확인하는 원격 문서. */
    val REMOTE_JSON: String = """
        {
          "version": 1,
          "meta": {
            "createdAt": "2026-01-05T01:02:03.004Z",
            "updatedAt": "2026-12-01T10:00:00.000Z",
            "welcomeDismissed": true,
            "domains": {
              "events": "2026-12-01T10:00:00.000Z",
              "todos": "2026-11-30T09:00:00.000Z",
              "memos": "2026-11-29T12:00:00.000Z"
            }
          },
          "events": [
            { "id": "ev_1", "date": "2026-12-03", "time": "14:30", "endDate": "", "title": "현장 점검",
              "kind": "work", "memo": "안전모 챙기기", "important": true, "done": false,
              "recurring": "", "googleRecurringId": "", "createdAt": "2026-11-01T00:00:00.000Z",
              "googleEventId": "g_1", "googleUpdated": "2026-11-20T05:00:00.000Z", "googleSig": "",
              "rrule": "", "localSeries": false, "googleRruleSig": "", "gcalEventType": "" },
            { "id": "ev_2", "date": "2026-12-10", "time": "", "endDate": "2026-12-12", "title": "출장",
              "kind": "personal", "memo": "", "important": false, "done": false,
              "recurring": "", "googleRecurringId": "", "createdAt": "2026-11-02T00:00:00.000Z",
              "googleEventId": "", "googleUpdated": "", "googleSig": "",
              "rrule": "", "localSeries": false, "googleRruleSig": "", "gcalEventType": "",
              "unknownField": { "keep": 1.50 } }
          ],
          "todos": [
            { "id": "td_1", "text": "견적서 보내기", "kind": "work", "pinned": true, "done": false,
              "createdAt": "2026-11-05T00:00:00.000Z", "dueDate": "2026-12-04" }
          ],
          "notes": { "free": "그대로 두어야 하는 값", "n": 1.50, "arr": [1, 2.0, "3"] },
          "memos": [
            { "id": "mm_1", "text": "포스트잇", "kind": "personal", "color": "yellow",
              "createdAt": "2026-11-10T01:00:00.000Z" }
          ],
          "settings": {
            "theme": "auto",
            "google": { "clientId": "123456789-abc.apps.googleusercontent.com", "connected": true }
          }
        }
    """.trimIndent()

    fun remote(): JsonValue.Obj = Json.parseObjectOrNull(REMOTE_JSON)!!

    fun empty(): JsonValue.Obj = JsonValue.Obj.of(
        "version" to JsonValue.Num("1"),
        "meta" to JsonValue.Obj.of(
            "createdAt" to JsonValue.Str("2026-12-02T00:00:00.000Z"),
            "updatedAt" to JsonValue.Str("2026-12-02T00:00:00.000Z"),
        ),
        "events" to JsonValue.Arr(),
    )

    fun event(
        id: String = "ev_t",
        date: String = "2026-12-02",
        time: String = "",
        endDate: String = "",
        title: String = "테스트 일정",
        kind: EventKind = EventKind.WORK,
        memo: String = "",
        important: Boolean = false,
        done: Boolean = false,
        recurring: String = "",
        googleRecurringId: String = "",
        createdAt: String = "2026-12-01T00:00:00.000Z",
        googleEventId: String = "",
        googleUpdated: String = "",
        googleSig: String = "",
        rrule: String = "",
        localSeries: Boolean = false,
        googleRruleSig: String = "",
        gcalEventType: String = "",
        reminder: Int = Reminders.NONE,
        extras: Map<String, JsonValue> = emptyMap(),
    ): Event = Event(
        id = id,
        date = date,
        time = time,
        endDate = endDate,
        title = title,
        kind = kind,
        memo = memo,
        important = important,
        done = done,
        recurring = recurring,
        googleRecurringId = googleRecurringId,
        createdAt = createdAt,
        googleEventId = googleEventId,
        googleUpdated = googleUpdated,
        googleSig = googleSig,
        rrule = rrule,
        localSeries = localSeries,
        googleRruleSig = googleRruleSig,
        gcalEventType = gcalEventType,
        reminder = reminder,
        extras = extras,
    )
}
