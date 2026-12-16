package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue

/**
 * 분류 추가·이름 수정·삭제를 **문서 위에서** 하는 순수 함수들.
 *
 * 저장소(Repository)는 이 결과를 그대로 기기에 저장하고 클라우드에 올린다.
 * 모든 함수는 원본 문서를 건드리지 않고 새 문서를 돌려주며,
 * `todos`·`todoCategories` 밖의 영역(일정·메모·설정 …)은 값도 키 순서도 그대로 둔다.
 */
object CategoryEdits {

    data class Outcome(
        /** 바뀐 문서. */
        val doc: JsonValue.Obj,
        /** 바뀐 뒤의 분류 목록. */
        val categories: List<TodoCategory>,
        /** 삭제 때 다른 분류로 옮긴 할 일 개수. */
        val moved: Int = 0,
        /** 삭제한 분류(되돌리기 안내용). */
        val removed: TodoCategory? = null,
    )

    /** 분류 더하기 — 이름이 비었거나 [Categories.MAX] 개면 null. */
    fun add(
        doc: JsonValue.Obj?,
        name: String,
        emoji: String = "",
        color: CategoryColor? = null,
        now: String = Todos.nowIso(),
    ): Outcome? {
        val existing = Categories.fromDocument(doc)
        val created = Categories.create(name, emoji, color, existing, now) ?: return null
        val list = existing + created
        return Outcome(categories = list, doc = Categories.withCategories(doc, list, now))
    }

    /** 이름·이모지·색 고치기 — id 는 그대로라 그 분류의 할 일이 그대로 남는다. */
    fun update(
        doc: JsonValue.Obj?,
        id: String,
        name: String,
        emoji: String,
        color: CategoryColor,
        now: String = Todos.nowIso(),
    ): Outcome? {
        val existing = Categories.fromDocument(doc)
        val index = existing.indexOfFirst { it.id == id }
        if (index < 0) return null
        val cleaned = Categories.cleanName(name)
        if (cleaned.isEmpty()) return null
        val updated = existing.toMutableList().apply {
            this[index] = this[index].copy(
                name = cleaned,
                emoji = Categories.cleanEmoji(emoji),
                color = color,
            )
        }
        return Outcome(categories = updated, doc = Categories.withCategories(doc, updated, now))
    }

    /**
     * 분류 지우기 — **할 일은 지우지 않고** 다른 분류로 옮긴다.
     *
     * 옮겨 갈 곳은 [moveToId] 가 지금 목록에 있으면 그곳, 아니면 [Categories.fallbackFor]
     * (`개인`, 없으면 첫 분류)다. 마지막 하나는 지울 수 없다(null).
     */
    fun delete(
        doc: JsonValue.Obj?,
        id: String,
        moveToId: String? = null,
        now: String = Todos.nowIso(),
    ): Outcome? {
        val existing = Categories.fromDocument(doc)
        if (existing.size <= 1) return null
        val removed = existing.firstOrNull { it.id == id } ?: return null
        val target = moveToId?.let { m -> existing.firstOrNull { it.id == m && it.id != id } }
            ?: Categories.fallbackFor(existing, id)
            ?: return null
        val list = existing.filterNot { it.id == id }

        val todos = Todos.fromDocument(doc)
        var moved = 0
        val remapped = todos.map { todo ->
            if (todo.kind == id) {
                moved++
                todo.copy(kind = target.id)
            } else {
                todo
            }
        }
        val withTodos = TodoDocument.withTodos(doc, remapped, now)
        val out = Categories.withCategories(withTodos, list, now)
        return Outcome(doc = out, categories = list, moved = moved, removed = removed)
    }

    /** 분류 순서 바꾸기(탭 순서). 목록에 없는 id 는 무시한다. */
    fun reorder(doc: JsonValue.Obj?, orderedIds: List<String>, now: String = Todos.nowIso()): Outcome? {
        val existing = Categories.fromDocument(doc)
        val byId = existing.associateBy { it.id }
        val ordered = orderedIds.mapNotNull { byId[it] }.toMutableList()
        for (c in existing) if (ordered.none { it.id == c.id }) ordered.add(c)
        if (ordered.size != existing.size) return null
        val normalized = Categories.normalize(ordered)
        return Outcome(categories = normalized, doc = Categories.withCategories(doc, normalized, now))
    }
}

/**
 * `전체` 보기에서 분류별로 나눈 묶음 — 화면이 그대로 그린다.
 *
 * `전체` 는 분류 순서대로 묶고(빈 분류는 빼고), 분류 탭은 그 분류 하나만 묶는다.
 * 한 묶음 안의 순서는 [Todos.sort] 그대로 — 📌 고정 먼저, 최근 것 위.
 * 끝난 일은 묶음에 넣지 않는다(화면 아래 `완료 n` 구역에서 따로 보여 준다).
 */
object TodoSections {

    data class Section(
        val category: TodoCategory,
        /** 아직 안 끝난 할 일 — 📌 고정 먼저. */
        val todos: List<Todo>,
        /** 그 분류의 끝난 일 개수(참고용). */
        val done: Int,
    ) {
        val remaining: Int get() = todos.size
        val isEmpty: Boolean get() = todos.isEmpty()
    }

    /**
     * 아직 안 끝난 [list] 를 [filter] 에 맞춰 묶는다.
     * `전체` 면 비어 있지 않은 분류만, 분류 탭이면 그 분류 하나(비어 있어도 하나)를 돌려준다.
     */
    fun of(
        list: List<Todo>,
        filter: TodoFilter,
        categories: List<TodoCategory>,
        sort: TodoSort = TodoSort.RECENT,
    ): List<Section> {
        val known = Categories.ensureKnown(categories, list)
        val undone = Todos.sort(list, sort).filter { !it.done }
        return when (filter) {
            TodoFilter.All -> known.mapNotNull { category ->
                val items = undone.filter { it.kind == category.id }
                if (items.isEmpty()) null else Section(
                    category = category,
                    todos = items,
                    done = list.count { it.done && it.kind == category.id },
                )
            }

            is TodoFilter.Category -> listOf(
                Section(
                    category = Categories.resolve(known, filter.id),
                    todos = undone.filter { it.kind == filter.id },
                    done = list.count { it.done && it.kind == filter.id },
                ),
            )
        }
    }
}
