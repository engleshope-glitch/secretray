package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue

/**
 * JSON 백업 내보내기/가져오기 (v1.2.13).
 *
 * 파일 모양:
 * ```json
 * {
 *   "format": "calendar-backup",
 *   "version": 1,
 *   "exportedAt": "2026-12-16T08:20:00.000Z",
 *   "events": [ ... 일정 문서와 같은 모양 ... ],
 *   "eventCategories": [ ... 분류 문서와 같은 모양 ... ]
 * }
 * ```
 *
 * 가져오기는 **합치기**다 — 이 기기에 없는 id 의 일정·분류만 더하고,
 * 이미 있는 것은 건드리지 않는다(기존 데이터를 덮어쓰지 않는다).
 * 클라우드 문서(`secretary_state.data`)의 다른 영역(할 일·메모 등)은 이 파일과 무관하다.
 */
object Backup {

    const val FORMAT = "calendar-backup"
    const val VERSION = 1

    data class Data(
        val events: List<Event>,
        val categories: List<EventCategory>,
    )

    data class MergeResult(
        val events: List<Event>,
        val categories: List<EventCategory>,
        val addedEvents: Int,
        val skippedEvents: Int,
        val addedCategories: Int,
    ) {
        val changed: Boolean get() = addedEvents > 0 || addedCategories > 0
    }

    fun export(
        events: List<Event>,
        categories: List<EventCategory>,
        now: String = Events.nowIso(),
    ): String {
        val evArr = JsonValue.Arr()
        for (e in Events.sort(events).take(Events.MAX_COUNT)) evArr.add(e.toJson())
        val root = JsonValue.Obj.of(
            "format" to JsonValue.Str(FORMAT),
            "version" to JsonValue.Num(VERSION.toString()),
            "exportedAt" to JsonValue.Str(now),
            Events.KEY_EVENTS to evArr,
            Categories.KEY to Categories.toJson(categories),
        )
        return Json.encode(root)
    }

    /** 백업 JSON → 일정·분류. 읽을 수 없거나 `events` 배열이 없으면 null. */
    fun parse(text: String): Data? {
        val root = try {
            Json.parse(text.trim()) as? JsonValue.Obj
        } catch (e: Exception) {
            null
        } ?: return null
        val arr = root.arr(Events.KEY_EVENTS) ?: return null
        val events = ArrayList<Event>()
        val seen = HashSet<String>()
        for (item in arr.items) {
            if (events.size >= Events.MAX_COUNT) break
            val obj = item as? JsonValue.Obj ?: continue
            val event = Events.fromJson(obj) ?: continue
            if (!seen.add(event.id)) continue
            events.add(event)
        }
        val categories = Categories.stored(root)
        return Data(events = Events.sort(events), categories = categories)
    }

    /**
     * 지금 데이터에 백업을 합친다.
     * - 같은 id 의 일정은 건너뛴다(이미 있는 데이터 우선).
     * - 없는 분류 id 는 더한다 — 기본 세 분류·지운 분류·같은 이름·최대 개수는 거른다.
     * - 일정이 쓰는 모르는 분류는 [Categories.ensureKnown] 으로 이름을 붙여 준다.
     */
    fun merge(
        currentEvents: List<Event>,
        currentCategories: List<EventCategory>,
        backup: Data,
    ): MergeResult {
        val ids = currentEvents.mapTo(HashSet()) { it.id }
        val addedEvents = ArrayList<Event>()
        var skipped = 0
        for (e in backup.events) {
            if (ids.contains(e.id)) {
                skipped++
                continue
            }
            if (currentEvents.size + addedEvents.size >= Events.MAX_COUNT) {
                skipped++
                continue
            }
            ids.add(e.id)
            addedEvents.add(e)
        }

        val existing = LinkedHashMap<String, EventCategory>()
        for (c in currentCategories) existing[c.id] = c
        val addedCats = ArrayList<EventCategory>()
        var custom = Categories.customCount(currentCategories)
        for (c in backup.categories) {
            if (c.deleted || Categories.isBuiltIn(c.id)) continue
            if (existing.containsKey(c.id)) continue
            if (Categories.isDuplicate(c.name, Categories.live(currentCategories) + addedCats)) continue
            if (custom >= Categories.MAX_CUSTOM) continue
            existing[c.id] = c
            addedCats.add(c)
            custom++
        }

        val events = Events.sort(currentEvents + addedEvents)
        val categories = Categories.ensureKnown(Categories.normalize(currentCategories + addedCats), events)
        val beforeIds = Categories.live(currentCategories).mapTo(HashSet()) { it.id }
        val addedCategories = Categories.live(categories).count { !beforeIds.contains(it.id) }

        return MergeResult(
            events = events,
            categories = categories,
            addedEvents = addedEvents.size,
            skippedEvents = skipped,
            addedCategories = addedCategories,
        )
    }
}
