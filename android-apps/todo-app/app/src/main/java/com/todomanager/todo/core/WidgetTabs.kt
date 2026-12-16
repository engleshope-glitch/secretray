package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue

/**
 * 홈 화면 위젯이 지금 보여 주는 범위(`전체` / 한 분류)를 **위젯마다 따로** 기억한다.
 *
 * 홈 화면에 위젯을 두 개 놓고 하나는 `업무`, 하나는 `개인` 으로 둘 수 있게 하기 위해서다.
 * 저장은 JSON 한 줄(`{"12":"kind:work"}`)로 하고, 키는 `AppWidgetManager` 가 주는 위젯 id 다.
 *
 * 안드로이드 클래스에 기대지 않는 순수 로직이라 단위 테스트로 저장·전환·정리를 그대로 확인한다.
 * 저장된 분류가 나중에 **지워졌으면** 그 위젯은 `전체` 로 돌아간다(빈 화면이 되지 않게).
 */
object WidgetTabs {

    /** 기기 저장(SharedPreferences) 키. */
    const val KEY = "widget_tabs.v1"

    data class State(val byWidget: Map<Int, TodoFilter> = emptyMap()) {

        /** [appWidgetId] 위젯이 보여 줄 범위 — 없거나 지워진 분류면 `전체`. */
        fun filterFor(appWidgetId: Int, categories: List<TodoCategory>): TodoFilter {
            val stored = byWidget[appWidgetId] ?: return TodoFilter.All
            return if (stored is TodoFilter.Category && Categories.find(categories, stored.id) == null) {
                TodoFilter.All
            } else {
                stored
            }
        }

        /** 그 위젯에 범위를 기억시킨 새 상태. 같은 값이면 같은 상태(불필요한 저장 없음). */
        fun withTab(appWidgetId: Int, filter: TodoFilter): State {
            if (byWidget[appWidgetId] == filter) return this
            return State(byWidget + (appWidgetId to filter))
        }

        /** 위젯을 홈 화면에서 지웠을 때 그 위젯의 기억을 지운다. */
        fun without(appWidgetId: Int): State {
            if (!byWidget.containsKey(appWidgetId)) return this
            return State(byWidget - appWidgetId)
        }

        fun without(appWidgetIds: IntArray): State =
            appWidgetIds.fold(this) { acc, id -> acc.without(id) }

        val size: Int get() = byWidget.size
    }

    /** 위젯 탭에 놓을 순서 — `전체` 다음에 분류 목록 순서대로. */
    fun tabs(categories: List<TodoCategory>): List<TodoFilter> =
        listOf(TodoFilter.All) + categories.map { TodoFilter.Category(it.id) }

    /** 저장된 문자열 → 상태. 읽을 수 없으면 빈 상태(모든 위젯 `전체`). */
    fun decode(raw: String?): State {
        val obj = Json.parseObjectOrNull(raw) ?: return State()
        val map = LinkedHashMap<Int, TodoFilter>()
        for ((key, value) in obj.entries) {
            val id = key.trim().toIntOrNull() ?: continue
            val wire = (value as? JsonValue.Str)?.value ?: continue
            map[id] = TodoFilter.of(wire)
        }
        return State(map)
    }

    /** 상태 → 저장 문자열. 비어 있으면 `{}`. */
    fun encode(state: State): String {
        val obj = JsonValue.Obj()
        for ((id, filter) in state.byWidget.toSortedMap()) {
            obj.put(id.toString(), JsonValue.Str(filter.wire))
        }
        return Json.encode(obj)
    }
}
