package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * 기본 분류의 id — 일정수첩 웹이 쓰는 `work`(업무)·`personal`(개인)과 같은 값.
 * 사용자가 더한 분류는 `cat_...` id 를 쓰고, 이름·색은 [Categories] 가 들고 있다.
 */
object TodoKinds {
    const val WORK = Categories.WORK
    const val PERSONAL = Categories.PERSONAL

    /** 저장된 `kind` 문자열을 다듬는다. 비었거나 너무 길면 업무. */
    fun of(raw: String?): String {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 40) return WORK
        if (!v.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return WORK
        // 웹·이 앱 모두 소문자 id 를 쓴다(`WORK` 같은 표기가 섞여도 같은 분류로 본다).
        return v.lowercase()
    }
}

/**
 * 할 일 한 건 — `secretary_state.data.todos[]` 의 원소와 1:1 대응한다.
 *
 * 일정수첩 v1.12 가 실제로 쓰는 필드는 다음 6개다(`0-index.html` 의 `sAddTodo`·`sNormalizeData` 확인).
 *
 * ```json
 * { "id": "td_...", "text": "...", "kind": "work"|"personal",
 *   "pinned": false, "done": false, "createdAt": "2026-12-02T09:00:00.000Z" }
 * ```
 *
 * v1.0.12 부터 이 앱은 **마감(`due`)·반복·알림**을 위해 키 두 개를 더 쓴다.
 * - `due`   : `{ "date": "2026-12-20", "time": "14:30", "repeat": "weekly", "remind": { "before": 60 } }`
 *   ([TodoDue]) — 없으면 마감이 없는 할 일이라 키를 쓰지 않는다. 이 `due.date` 가 곧 **종료일**이다.
 *   v1.0.15 부터 `repeat` 에 `everyOtherDay`(격일)·`weekdays`(요일별)가 더해지고, `요일별` 은 `days`(`[1,3,5]`, 월=1 … 일=7)를 쓴다.
 * - `series`: 반복 회차를 이어 주는 id — 반복이 아니면 키를 쓰지 않는다.
 *
 * v1.0.13 부터 **시작일**을 쓸 수 있다(김진현님 요청, 2026-12-17 — 일정수첩 웹 v1.36 · 바탕화면 달력 v1.0.34 와 같은 키).
 * - `startDate`: `"2026-12-18"` — 없으면 시작일 없는 할 일이라 키를 쓰지 않는다.
 * - 시작일만 · 종료일만 · 둘 다 · 둘 다 없음 네 가지가 모두 되고, 기본은 **둘 다 없음**이다.
 *
 * `dueDate`·`doneAt`·`updatedAt` 은 이 앱에 없다. 다만 나중에 다른 기기·다른 버전이 덧붙인
 * 필드를 지우지 않도록, 읽을 때 모르는 키는 [extras] 에 그대로 담아 다시 쓸 때 뒤에 붙인다.
 * (바탕화면 달력 v1.0.33 이하가 적은 `dueDate` 는 읽을 때 `due` 의 종료일로 보고, 고칠 때는 `due.date` 하나로 모은다.)
 */
data class Todo(
    val id: String,
    val text: String,
    /** 분류 id — `work`·`personal` 또는 사용자가 만든 `cat_...`. */
    val kind: String = TodoKinds.WORK,
    val pinned: Boolean = false,
    val done: Boolean = false,
    val createdAt: String,
    /** 마감·반복·알림(v1.0.12). 없으면 마감 없는 할 일. `due.date` 가 종료일이다. */
    val due: TodoDue? = null,
    /** 반복 회차를 이어 주는 id — 자동으로 만들어진 다음 회차에만 채워진다. */
    val series: String = "",
    /** 시작일(v1.0.13) — 없으면 시작일 없는 할 일. */
    val startDate: LocalDate? = null,
    /** 이 앱이 모르는 필드(있으면 값·순서 그대로 보존). */
    val extras: Map<String, JsonValue> = emptyMap(),
) {
    val repeats: Boolean get() = due?.repeat?.repeats == true

    /** 시작일과 종료일이 모두 있는가(기간 할 일). */
    val hasPeriod: Boolean get() = startDate != null || due != null

    /** 저장 문서에 넣을 정식 모양(키 순서도 웹과 같게). */
    fun toJson(): JsonValue.Obj {
        val out = JsonValue.Obj.of(
            "id" to JsonValue.Str(id),
            "text" to JsonValue.Str(text),
            "kind" to JsonValue.Str(kind),
            "pinned" to JsonValue.Bool(pinned),
            "done" to JsonValue.Bool(done),
            "createdAt" to JsonValue.Str(createdAt),
        )
        /* v1.0.13: 시작일은 due 앞에 쓴다(웹 v1.36 과 키 순서를 맞춘다) */
        startDate?.let { out.put(KEY_START, JsonValue.Str(it.toString())) }
        due?.let { out.put(KEY_DUE, it.toJson()) }
        if (series.isNotEmpty()) out.put(KEY_SERIES, JsonValue.Str(series))
        for ((key, value) in extras) {
            // 읽지 못한 `due`·`series` 는 extras 에 남아 있으므로 그때는 그대로 다시 쓴다.
            if (key == KEY_DUE && due != null) continue
            if (key == KEY_SERIES && series.isNotEmpty()) continue
            if (key == KEY_START && startDate != null) continue
            if (Todos.CANONICAL_KEYS.contains(key) && key != KEY_DUE && key != KEY_SERIES && key != KEY_START) continue
            out.put(key, value.deepCopy())
        }
        return out
    }

    /** 내용·분류·고정·기간(시작일·마감)을 바꾼다(완료 상태와 적은 시각은 그대로). */
    fun edited(
        text: String,
        kind: String = this.kind,
        pinned: Boolean = this.pinned,
        due: TodoDue? = this.due,
        startDate: LocalDate? = this.startDate,
    ): Todo = copy(text = text, kind = kind, pinned = pinned, due = due, startDate = startDate)

    /** 완료를 켜고 끈다. */
    fun withDone(value: Boolean): Todo = copy(done = value)

    companion object {
        const val KEY_DUE = "due"
        const val KEY_SERIES = "series"
        /** 시작일 키 — 일정수첩 웹 v1.36 · 바탕화면 달력 v1.0.34 와 같은 이름. */
        const val KEY_START = "startDate"
    }
}

object Todos {

    const val MAX_TEXT = 200
    const val MAX_COUNT = 1000

    /** 이 앱이 직접 읽고 쓰는 필드 이름(이 밖의 키는 extras 로 보존). */
    val CANONICAL_KEYS: Set<String> = setOf(
        "id",
        "text",
        "kind",
        "pinned",
        "done",
        "createdAt",
        Todo.KEY_DUE,
        Todo.KEY_SERIES,
        Todo.KEY_START,
        /* v1.0.13: 바탕화면 달력 v1.0.33 이하가 적은 종료일 — 읽어서 due 로 옮긴다 */
        "dueDate",
        "endDate",
    )

    private val ISO_MILLIS: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).withZone(ZoneOffset.UTC)

    /** `new Date().toISOString()` 와 같은 모양(항상 밀리초 3자리, UTC, Z). */
    fun toIso(millis: Long): String = ISO_MILLIS.format(Instant.ofEpochMilli(millis))

    fun nowIso(nowMillis: Long = System.currentTimeMillis()): String = toIso(nowMillis)

    /** 여러 표기를 받아 밀리초로. 읽을 수 없으면 null. */
    fun parseMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        runCatching { return Instant.parse(s).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli() }
        runCatching { return LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }
        return null
    }

    /** 읽을 수 있는 시각은 표준 ISO 로 다듬고, 아니면 [fallback]. */
    fun isoOr(raw: String?, fallback: String): String {
        val ms = parseMillis(raw) ?: return fallback
        return toIso(ms)
    }

    /**
     * 본문 정리 — 일정수첩 `sClean` 과 같은 규칙.
     * CRLF → LF, 제어 문자 제거, 줄 끝 공백 제거, 앞뒤 공백 제거, 길이 제한(200자).
     */
    fun cleanText(raw: String?, max: Int = MAX_TEXT): String {
        if (raw == null) return ""
        var s = raw.replace("\r\n", "\n").replace('\r', '\n')
        s = s.filter { ch -> ch.code >= 0x20 || ch == '\n' || ch == '\t' }
        s = s.split('\n').joinToString("\n") { it.trimEnd(' ', '\t') }
        s = s.trim()
        if (max > 0 && s.length > max) s = s.substring(0, max)
        return s
    }

    /** 문서에서 읽은 할 일 목록(읽기 전용). 본문이 빈 원소는 건너뛴다. */
    fun fromDocument(doc: JsonValue.Obj?): List<Todo> {
        val arr = doc?.arr(KEY_TODOS) ?: return emptyList()
        val out = ArrayList<Todo>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            if (out.size >= MAX_COUNT) break
            out.add(fromJson(obj) ?: continue)
        }
        return out
    }

    /** 저장 문서의 한 원소를 할 일로. 본문이 비면 null(웹의 정규화와 같은 규칙). */
    fun fromJson(obj: JsonValue.Obj): Todo? {
        val text = cleanText(obj.string("text"))
        if (text.isEmpty()) return null
        val id = cleanId(obj.string("id")) ?: newId()
        val created = isoOr(obj.string("createdAt"), nowIso())
        var due = TodoDue.fromJson(obj[Todo.KEY_DUE])
        val series = cleanSeries(obj.string(Todo.KEY_SERIES))
        /* v1.0.13: 종료일이 `due` 없이 `dueDate`·`endDate` 로만 적혀 있으면(바탕화면 달력 v1.0.33 이하)
           그것을 due 의 종료일로 읽는다 — 고칠 때 `due.date` 하나로 모인다. */
        if (due == null) {
            val legacy = TodoDue.parseDate(obj.string("dueDate")) ?: TodoDue.parseDate(obj.string("endDate"))
            if (legacy != null) due = TodoDue(date = legacy)
        }
        val start = TodoDue.parseDate(obj.string(Todo.KEY_START))
        val extras = LinkedHashMap<String, JsonValue>()
        for ((key, value) in obj.entries) {
            // 이 앱이 읽지 못한 `due`·`series`·`startDate` 값은 지우지 않고 extras 로 보존한다.
            if (key == Todo.KEY_DUE && due == null) {
                extras[key] = value.deepCopy()
                continue
            }
            if (key == Todo.KEY_SERIES && series.isEmpty()) {
                extras[key] = value.deepCopy()
                continue
            }
            if (key == Todo.KEY_START && start == null) {
                extras[key] = value.deepCopy()
                continue
            }
            // 종료일을 `due` 로 읽었으면 옛 키는 다시 쓰지 않는다(같은 값이 두 곳에 남지 않게).
            if ((key == "dueDate" || key == "endDate") && due != null) continue
            if (!CANONICAL_KEYS.contains(key)) extras[key] = value.deepCopy()
        }
        return Todo(
            id = id,
            text = text,
            kind = TodoKinds.of(obj.string("kind")),
            pinned = (obj["pinned"] as? JsonValue.Bool)?.value == true,
            done = (obj["done"] as? JsonValue.Bool)?.value == true,
            createdAt = created,
            due = due,
            series = series,
            startDate = start,
            extras = extras,
        )
    }

    private fun cleanId(raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 60) return null
        return v
    }

    /** 회차 계열 id — id 와 같은 규칙(비었거나 너무 길면 없는 것으로 본다). */
    private fun cleanSeries(raw: String?): String = cleanId(raw) ?: ""

    /** 웹 `sUid('td')` 와 같은 모양: td_ + base36 시각 + 일련번호 + 임의 문자. */
    private val seq = java.util.concurrent.atomic.AtomicInteger(0)
    fun newId(nowMillis: Long = System.currentTimeMillis()): String {
        val n = seq.incrementAndGet()
        val rand = Random.nextInt(0, 36 * 36 * 36)
        return "td_" + nowMillis.toString(36) + n.toString(36) + rand.toString(36).padStart(3, '0')
    }

    /**
     * 목록 순서.
     * - [TodoSort.RECENT] — 웹 `sSortTodos` 와 같은 순서.
     *   1) 안 끝난 일이 먼저 2) 📌 고정이 먼저 3) 새로 적은 것이 위 4) id 내림차순.
     * - [TodoSort.DUE] — 마감이 가까운 것이 위(마감 없는 일은 뒤), 그 안에서는 📌 고정·최근 순.
     */
    fun sort(list: List<Todo>, sort: TodoSort = TodoSort.RECENT): List<Todo> = when (sort) {
        TodoSort.RECENT -> list.sortedWith(
            compareBy<Todo> { it.done }
                .thenByDescending { it.pinned }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id },
        )

        TodoSort.DUE -> list.sortedWith(
            compareBy<Todo> { it.done }
                .thenByDescending { it.pinned }
                .thenBy { it.due?.date?.toEpochDay() ?: Long.MAX_VALUE }
                .thenBy { it.due?.let { due -> due.at().toLocalTime().toSecondOfDay().toLong() } ?: Long.MAX_VALUE }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id },
        )
    }

    fun filter(list: List<Todo>, filter: TodoFilter, sort: TodoSort = TodoSort.RECENT): List<Todo> =
        sort(list).filter { filter.matches(it) }

    /** 아직 안 끝난 일만(위젯이 보여 주는 목록). */
    fun remaining(list: List<Todo>): List<Todo> = sort(list).filter { !it.done }

    fun counts(list: List<Todo>): TodoCounts {
        val byKind = LinkedHashMap<String, Int>()
        var all = 0
        var done = 0
        var pinned = 0
        for (t in list) {
            if (t.done) {
                done++
                continue
            }
            all++
            byKind[t.kind] = (byKind[t.kind] ?: 0) + 1
            if (t.pinned) pinned++
        }
        return TodoCounts(all = all, done = done, pinned = pinned, byKind = byKind)
    }

    /** 날짜 표시 `12.02`. */
    fun shortStamp(createdAt: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val ms = parseMillis(createdAt) ?: return ""
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        return String.format(Locale.US, "%02d.%02d", d.monthValue, d.dayOfMonth)
    }

    /** 날짜 표시 `2026.12.02`. */
    fun fullStamp(createdAt: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val ms = parseMillis(createdAt) ?: return ""
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        return String.format(Locale.US, "%04d.%02d.%02d", d.year, d.monthValue, d.dayOfMonth)
    }

    /** `오늘 14:03` 처럼 사람이 읽기 쉬운 시각(마지막 동기화 표시용). */
    fun friendlyTime(iso: String?, nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val ms = parseMillis(iso) ?: return "-"
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val hm = String.format(Locale.US, "%02d:%02d", d.hour, d.minute)
        return when {
            d.toLocalDate() == now.toLocalDate() -> "오늘 $hm"
            d.toLocalDate() == now.toLocalDate().minusDays(1) -> "어제 $hm"
            d.year == now.year -> String.format(Locale.US, "%d.%02d.%02d %s", d.year, d.monthValue, d.dayOfMonth, hm)
            else -> String.format(Locale.US, "%04d.%02d.%02d %s", d.year, d.monthValue, d.dayOfMonth, hm)
        }
    }

    fun relativeAge(iso: String?, nowMillis: Long = System.currentTimeMillis()): String {
        val ms = parseMillis(iso) ?: return ""
        val diff = abs(nowMillis - ms)
        val minutes = diff / 60_000
        return when {
            minutes < 1 -> "방금"
            minutes < 60 -> "${minutes}분 전"
            minutes < 60 * 24 -> "${minutes / 60}시간 전"
            else -> "${minutes / (60 * 24)}일 전"
        }
    }

    const val KEY_TODOS = "todos"
}

/**
 * 화면·위젯이 보는 범위 — `전체` 또는 한 분류.
 * 분류는 사용자가 만드는 것이라 개수가 정해져 있지 않아 enum 대신 값으로 둔다.
 * 저장·인텐트에는 [wire] 문자열(`all` · `kind:work` · `kind:cat_...`)을 쓴다.
 */
sealed interface TodoFilter {

    data object All : TodoFilter

    data class Category(val id: String) : TodoFilter

    val wire: String
        get() = when (this) {
            All -> "all"
            is Category -> "kind:$id"
        }

    fun matches(todo: Todo): Boolean = when (this) {
        All -> true
        is Category -> todo.kind == id
    }

    companion object {
        const val ALL_WIRE = "all"
        const val KIND_PREFIX = "kind:"

        /** 저장된 문자열 → 범위. v1.0.4 이하의 `ALL`·`WORK`·`PERSONAL` 도 읽는다. */
        fun of(raw: String?): TodoFilter {
            val v = raw?.trim().orEmpty()
            if (v.isEmpty()) return All
            if (v.equals("all", ignoreCase = true) || v.equals("전체", ignoreCase = true)) return All
            if (v.startsWith(KIND_PREFIX, ignoreCase = true)) {
                val id = v.substring(KIND_PREFIX.length).trim()
                return if (id.isEmpty()) All else Category(id)
            }
            if (v.equals("WORK", ignoreCase = true)) return Category(Categories.WORK)
            if (v.equals("PERSONAL", ignoreCase = true)) return Category(Categories.PERSONAL)
            // 분류 id 문자열 그대로 저장된 경우(`work`·`personal`·`cat_...`).
            return if (v.length <= 40) Category(v) else All
        }
    }
}

/**
 * 목록 순서 — 화면 위쪽의 `최근순 / 마감순` 칩이 고른다(기기에 기억).
 * 값은 저장·인텐트에 쓰는 짧은 문자열([wire])이다.
 */
enum class TodoSort(val wire: String) {
    /** 새로 적은 것이 위(기본 — 웹과 같은 순서). */
    RECENT("recent"),

    /** 마감이 가까운 것이 위(마감 없는 일은 뒤). */
    DUE("due"),
    ;

    companion object {
        fun of(raw: String?): TodoSort =
            if (raw?.trim()?.lowercase() == DUE.wire) DUE else RECENT
    }
}

/** 목록에 보여 줄 개수 — [all] 은 아직 안 끝난 일의 합(웹 `sTodoCounts` 와 같다). */
data class TodoCounts(
    val all: Int,
    val done: Int,
    val pinned: Int,
    /** 분류 id 별 아직 안 끝난 일 개수. */
    val byKind: Map<String, Int> = emptyMap(),
) {
    fun of(filter: TodoFilter): Int = when (filter) {
        TodoFilter.All -> all
        is TodoFilter.Category -> byKind[filter.id] ?: 0
    }

    fun work(): Int = byKind[Categories.WORK] ?: 0

    fun personal(): Int = byKind[Categories.PERSONAL] ?: 0
}
