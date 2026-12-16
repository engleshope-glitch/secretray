package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.JsonValue

/**
 * `secretary_state.data`(jsonb) 문서를 다루는 순수 함수들.
 *
 * 문서 모양은 일정수첩 v1.12 그대로다.
 *
 * ```json
 * {
 *   "version": 1,
 *   "meta": { "createdAt": "...", "updatedAt": "...",
 *             "domains": { "events": "...", "todos": "...", ... } },
 *   "events": [...], "todos": [...], "notes": ..., "memos": [...],
 *   "ai": [...], "shortcuts": [...], "settings": { "theme": "auto", "google": {...} }
 * }
 * ```
 *
 * 이 앱은 `events` 영역만 책임진다. 문서를 고칠 때는 언제나
 * **원격 문서를 깊은 복사한 뒤 `events`(과 `meta.domains.events`)만 바꾼다.**
 * 할 일·메모·포스트잇·AI·바로가기·설정은 값도 키 순서도 그대로 남는다.
 */
object EventDocument {

    const val DOMAIN_EVENTS = "events"

    fun empty(now: String): JsonValue.Obj = JsonValue.Obj.of(
        "version" to JsonValue.Num("1"),
        "meta" to JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(now),
            "updatedAt" to JsonValue.Str(now),
        ),
        DOMAIN_EVENTS to JsonValue.Arr(),
    )

    /** `meta.domains[key]` 에 실제로 적힌 시각(없으면 ""). 문서 시각으로 대신하지 않는다. */
    fun ownStamp(doc: JsonValue.Obj?, key: String = DOMAIN_EVENTS): String {
        val raw = doc?.obj("meta")?.obj("domains")?.string(key)
        return raw?.takeIf { Events.parseMillis(it) != null } ?: ""
    }

    /** 그 영역의 기준 시각 — 표시가 없으면 문서 수정 시각(예전 저장분과 같은 기준). */
    fun effectiveStamp(doc: JsonValue.Obj?, key: String = DOMAIN_EVENTS): String {
        val own = ownStamp(doc, key)
        if (own.isNotEmpty()) return own
        return doc?.obj("meta")?.string("updatedAt").orEmpty()
    }

    fun updatedAt(doc: JsonValue.Obj?): String = doc?.obj("meta")?.string("updatedAt").orEmpty()

    fun isAfter(a: String?, b: String?): Boolean = Events.isAfter(a, b)

    /**
     * 문서에 일정 목록을 써 넣은 새 문서를 만든다(원본은 건드리지 않는다).
     * - 다른 키·값·키 순서는 그대로.
     * - `events` 만 [events] 로 바꾼다(최대 3000개).
     * - `meta.domains.events` 를 [stamp] 로 표시한다. 다른 영역의 시각은 그대로.
     * - `meta.updatedAt` 은 뒤로 가지 않게만 올린다.
     */
    fun withEvents(
        doc: JsonValue.Obj?,
        events: List<Event>,
        stamp: String,
        now: String = stamp,
    ): JsonValue.Obj {
        val out = doc?.deepCopy() ?: empty(now)
        val arr = JsonValue.Arr()
        for (e in events.take(Events.MAX_COUNT)) arr.add(e.toJson())
        out.put(DOMAIN_EVENTS, arr)

        val meta = out.obj("meta")?.deepCopy() ?: JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(now),
            "updatedAt" to JsonValue.Str(now),
        )
        val domains = meta.obj("domains")?.deepCopy() ?: JsonValue.Obj()
        domains.put(DOMAIN_EVENTS, JsonValue.Str(stamp))
        meta.put("domains", domains)
        if (isAfter(stamp, meta.string("updatedAt"))) meta.put("updatedAt", JsonValue.Str(stamp))
        out.put("meta", meta)
        return out
    }

    /** 일정이 하나도 없는 문서인가(첫 설치에서 원격을 받아야 하는지 판단). */
    fun hasNoEvents(doc: JsonValue.Obj?): Boolean = Events.fromDocument(doc).isEmpty()
}
