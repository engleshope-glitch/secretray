package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * 할 일 백업 — JSON 내보내기/가져오기 (v1.0.19).
 *
 * 파일 모양:
 * ```json
 * {
 *   "format": "todo-backup",
 *   "version": 1,
 *   "exportedAt": "2026-12-18T15:00:00.000Z",
 *   "todos": [ ... 저장 문서의 todos[] 와 같은 모양 ... ],
 *   "todoCategories": [ ... 저장 문서의 todoCategories[] 와 같은 모양 ... ],
 *   "todoTrash": [ ... 보관함(지운 할 일) ... ]
 * }
 * ```
 *
 * 가져오기는 **합치기**다 — 이 기기에 없는 할 일·분류·보관함 항목만 더하고,
 * 이미 있는 것은 건드리지 않는다(기존 데이터를 덮어쓰거나 지우지 않는다).
 * 클라우드 문서(`secretary_state.data`)의 다른 영역(일정·메모 등)은 이 파일과 무관하다.
 *
 * 모든 함수는 순수 코틀린이라 단위 테스트로 규칙을 고정한다.
 */
object TodoBackup {

    const val FORMAT = "todo-backup"
    const val VERSION = 1

    /** 백업 파일에서 읽은 내용. */
    data class Data(
        val todos: List<Todo>,
        val categories: List<TodoCategory>,
        val trash: List<TrashedTodo>,
    )

    /** 지금 데이터에 백업을 합친 결과 — 화면은 더한 개수를 안내에 쓴다. */
    data class MergeResult(
        val todos: List<Todo>,
        val categories: List<TodoCategory>,
        val trash: List<TrashedTodo>,
        val addedTodos: Int,
        val skippedTodos: Int,
        val addedCategories: Int,
        val addedTrash: Int,
    ) {
        val changed: Boolean get() = addedTodos > 0 || addedCategories > 0 || addedTrash > 0
    }

    // ------------------------------ 내보내기 ------------------------------

    /** 할 일·분류·보관함을 JSON 한 장으로. [now] 는 `exportedAt` 에 적는다. */
    fun export(
        todos: List<Todo>,
        categories: List<TodoCategory>,
        trash: List<TrashedTodo>,
        now: String = Todos.nowIso(),
    ): String {
        val todoArr = JsonValue.Arr()
        for (todo in Todos.sort(todos).take(Todos.MAX_COUNT)) todoArr.add(todo.toJson())
        val root = JsonValue.Obj.of(
            "format" to JsonValue.Str(FORMAT),
            "version" to JsonValue.Num(VERSION.toString()),
            "exportedAt" to JsonValue.Str(now),
            Todos.KEY_TODOS to todoArr,
            Categories.KEY to Categories.toJson(categories),
            TodoTrash.KEY to TodoTrash.toArray(trash),
        )
        return Json.encode(root)
    }

    /** 백업 JSON → 할 일·분류·보관함. 읽을 수 없거나 `todos` 배열이 없으면 null. */
    fun parse(text: String?): Data? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val root = try {
            Json.parse(raw) as? JsonValue.Obj
        } catch (e: Exception) {
            null
        } ?: return null
        val arr = root.arr(Todos.KEY_TODOS) ?: return null

        val todos = ArrayList<Todo>()
        val seen = HashSet<String>()
        for (item in arr.items) {
            if (todos.size >= Todos.MAX_COUNT) break
            val obj = item as? JsonValue.Obj ?: continue
            val todo = Todos.fromJson(obj) ?: continue
            if (!seen.add(todo.id)) continue
            todos.add(todo)
        }
        return Data(
            todos = Todos.sort(todos),
            categories = parseCategories(root),
            trash = TodoTrash.fromDocument(root),
        )
    }

    /** 백업의 `todoCategories` — 없으면 빈 목록(기본 분류를 더하지 않는다). */
    private fun parseCategories(root: JsonValue.Obj): List<TodoCategory> {
        val arr = root.arr(Categories.KEY) ?: return emptyList()
        val parsed = ArrayList<TodoCategory>()
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val id = obj.string("id")?.trim().orEmpty()
            if (id.isEmpty() || id.length > 40) continue
            if (!id.all { it.isLetterOrDigit() || it == '_' || it == '-' }) continue
            val cleanedName = Categories.cleanName(obj.string("name"))
            val fallbackName = Categories.DEFAULTS.firstOrNull { it.id == id }?.name
            val finalName = if (cleanedName.isNotEmpty()) cleanedName else fallbackName ?: continue
            val emoji = obj.string("emoji")?.let { Categories.cleanEmoji(it) }
                ?: Categories.DEFAULTS.firstOrNull { it.id == id }?.emoji.orEmpty()
            parsed.add(
                TodoCategory(
                    id = id,
                    name = finalName,
                    emoji = emoji,
                    color = CategoryColor.of(obj.string("color"), index = parsed.size),
                    createdAt = Todos.isoOr(obj.string("createdAt"), "2026-01-01T00:00:00.000Z"),
                ),
            )
        }
        return Categories.normalize(parsed)
    }

    // ------------------------------ 가져오기(합치기) ------------------------------

    /**
     * 지금 데이터에 백업을 합친다.
     *
     * - **할 일** — 이 기기 목록·보관함에 이미 있는 id 는 건너뛴다(같은 할 일이 두 줄이 되지 않게).
     *   [Todos.MAX_COUNT] 를 넘는 만큼은 더하지 않는다.
     * - **분류** — 기본 분류·이미 있는 id·같은 이름은 거르고, [Categories.MAX] 까지만.
     * - **보관함** — 합친 뒤 목록에 들어간 할 일은 빼고, 없는 id 만 [TodoTrash.MAX] 까지 더한다.
     */
    fun merge(
        currentTodos: List<Todo>,
        currentCategories: List<TodoCategory>,
        currentTrash: List<TrashedTodo>,
        backup: Data,
    ): MergeResult {
        val liveIds = currentTodos.mapTo(HashSet()) { it.id }
        val trashedIds = currentTrash.mapTo(HashSet()) { it.id }

        val addedTodos = ArrayList<Todo>()
        var skipped = 0
        for (todo in backup.todos) {
            if (todo.id in liveIds || todo.id in trashedIds) {
                skipped++
                continue
            }
            if (currentTodos.size + addedTodos.size >= Todos.MAX_COUNT) {
                skipped++
                continue
            }
            liveIds.add(todo.id)
            addedTodos.add(todo)
        }
        val todos = Todos.sort(currentTodos + addedTodos)

        val existing = LinkedHashMap<String, TodoCategory>()
        for (c in currentCategories) existing[c.id] = c
        val addedCats = ArrayList<TodoCategory>()
        var addedCategories = 0
        for (c in backup.categories) {
            if (Categories.DEFAULTS.any { it.id == c.id }) continue
            if (existing.containsKey(c.id)) continue
            if (existing.size + addedCats.size >= Categories.MAX) break
            if (existing.values.any { it.name == c.name } || addedCats.any { it.name == c.name }) continue
            existing[c.id] = c
            addedCats.add(c)
            addedCategories++
        }
        val categories = Categories.ensureKnown(Categories.normalize(currentCategories + addedCats), todos)

        val mergedLive = todos.mapTo(HashSet()) { it.id }
        val trash = ArrayList(currentTrash)
        var addedTrash = 0
        for (entry in backup.trash) {
            if (entry.id in mergedLive) continue
            if (trash.any { it.id == entry.id }) continue
            if (trash.size >= TodoTrash.MAX) break
            trash.add(entry)
            addedTrash++
        }

        return MergeResult(
            todos = todos,
            categories = categories,
            trash = TodoTrash.sorted(trash),
            addedTodos = addedTodos.size,
            skippedTodos = skipped,
            addedCategories = addedCategories,
            addedTrash = addedTrash,
        )
    }

    /** 백업 파일 이름에 쓸 `2026-12-18` — 기기 시간대 기준. */
    fun fileStamp(now: String = Todos.nowIso(), zone: ZoneId = ZoneId.systemDefault()): String {
        val millis = Todos.parseMillis(now) ?: System.currentTimeMillis()
        val date = Instant.ofEpochMilli(millis).atZone(zone)
        return String.format(Locale.US, "%04d-%02d-%02d", date.year, date.monthValue, date.dayOfMonth)
    }
}
