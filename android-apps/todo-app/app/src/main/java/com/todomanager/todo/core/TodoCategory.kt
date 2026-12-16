package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * 분류 색 — 앱(Compose)과 홈 위젯(RemoteViews)이 **같은 값**을 쓰도록 여기 한 곳에 둔다.
 *
 * **색 id(`wire`)와 대표색이 일정수첩 v1.30 · 일정관리 v1.2.12 · DesktopCalendar v1.0.21 과
 * 100% 같다.** 색은 클라우드 문서 `todoCategories[].color` 에 **id** 로 오가므로, 어느 앱에서
 * 고르든 네 앱이 같은 색으로 그린다(v1.0.10).
 *
 * v1.0.9 까지의 여섯 색(파랑·초록·장미·보라·황토·청록)은 **id 와 자리가 그대로**이고, v1.0.10 에서
 * 열여덟 색(빨강·산호·주황·노랑·라임·민트·숲초록·물빛·하늘·남보라·남색·자보라·자두·자홍·분홍·갈색·회청·회색)을
 * 더해 **스물네 색**이 되었다. 저장된 분류는 id 로 이어지므로 이름·색을 다시 고르지 않아도 그대로 남는다.
 *
 * 선언 순서가 곧 **색 고르기 그리드의 순서**다(6칸씩 4줄, 좁은 화면에서는 4칸씩 6줄). 새 분류에 색을
 * 고르지 않으면 이 순서대로 아직 쓰지 않은 색을 준다.
 *
 * 각 색은 라이트 배경(`#FCFCFD`)에서 4.0:1 이상, 다크 배경(`#1C1C21`)에서 5.0:1 이상의 대비를 갖는다 —
 * `TodoCategoryTest` 가 지킨다.
 */
enum class CategoryColor(val wire: String, val label: String) {
    // ── v1.0.9 까지의 여섯 색 — id 그대로 ──
    BLUE("blue", "파랑"),
    GREEN("green", "초록"),
    ROSE("rose", "장미"),
    VIOLET("violet", "보라"),
    AMBER("amber", "황토"),
    TEAL("teal", "청록"),
    // ── v1.0.10 의 열여덟 색 ──
    RED("red", "빨강"),
    CORAL("coral", "산호"),
    ORANGE("orange", "주황"),
    YELLOW("yellow", "노랑"),
    LIME("lime", "라임"),
    MINT("mint", "민트"),
    FOREST("forest", "숲초록"),
    AQUA("aqua", "물빛"),
    SKY("sky", "하늘"),
    INDIGO("indigo", "남보라"),
    NAVY("navy", "남색"),
    PURPLE("purple", "자보라"),
    PLUM("plum", "자두"),
    MAGENTA("magenta", "자홍"),
    PINK("pink", "분홍"),
    BROWN("brown", "갈색"),
    SLATE("slate", "회청"),
    GRAY("gray", "회색"),
    ;

    /** 그 색을 칠할 ARGB — 다크 배경이면 밝은 톤. */
    fun argb(dark: Boolean = false): Int = if (dark) DARK[ordinal] else LIGHT[ordinal]

    /** 이 색 위에 올릴 체크 표시 색 — 밝으면 검정, 어두우면 흰색. */
    fun onColorArgb(dark: Boolean = false): Int = if (TodoCategoryColors.supportsDarkText(argb(dark))) {
        0xFF1B1B1F.toInt()
    } else {
        0xFFFFFFFF.toInt()
    }

    companion object {

        /** 스물네 색 전체 — 선언 순서가 곧 색 고르기 그리드 순서다. */
        val PALETTE: List<CategoryColor> = entries.toList()

        /** 새 분류에 색을 고르지 않았을 때 차례로 쓰는 순서(= 팔레트 순서). */
        val ASSIGN_ORDER: List<CategoryColor> = PALETTE

        /**
         * 대표색(라이트) — 일정수첩 v1.30 · 일정관리 v1.2.12 · DesktopCalendar v1.0.21 과 **같은 값**.
         * `res/values/colors.xml` 의 widget_work 도 같은 계열이다.
         */
        private val LIGHT = intArrayOf(
            0xFF5A689A.toInt(), // blue    파랑
            0xFF487A68.toInt(), // green   초록 — 업무
            0xFF9A4A60.toInt(), // rose    장미
            0xFF6C5A98.toInt(), // violet  보라
            0xFF966E2E.toInt(), // amber   황토
            0xFF2C6C78.toInt(), // teal    청록
            0xFFC0392B.toInt(), // red     빨강
            0xFFBC563A.toInt(), // coral   산호
            0xFFAC6019.toInt(), // orange  주황
            0xFF8D7017.toInt(), // yellow  노랑
            0xFF637C1F.toInt(), // lime    라임
            0xFF2C8267.toInt(), // mint    민트
            0xFF2E7A4E.toInt(), // forest  숲초록
            0xFF237E84.toInt(), // aqua    물빛
            0xFF3976BE.toInt(), // sky     하늘
            0xFF4A4EA8.toInt(), // indigo  남보라
            0xFF2B3A6B.toInt(), // navy    남색
            0xFF7A4AA8.toInt(), // purple  자보라
            0xFF8E3F86.toInt(), // plum    자두
            0xFFA83A99.toInt(), // magenta 자홍
            0xFFB8437E.toInt(), // pink    분홍
            0xFF8A5A34.toInt(), // brown   갈색
            0xFF5A667A.toInt(), // slate   회청
            0xFF70747B.toInt(), // gray    회색
        )

        /** 다크 톤 — 라이트 색의 밝은 파스텔(다크 카드 위 글자·동그라미). 위와 같은 순서. */
        private val DARK = intArrayOf(
            0xFFB5BDD9.toInt(), // blue
            0xFFB5D9CC.toInt(), // green
            0xFFDEAFBC.toInt(), // rose
            0xFFBFB5D9.toInt(), // violet
            0xFFDECCAF.toInt(), // amber
            0xFFAFD7DE.toInt(), // teal
            0xFFDEB4AF.toInt(), // red
            0xFFDEB9AF.toInt(), // coral
            0xFFDEC6AF.toInt(), // orange
            0xFFD8C897.toInt(), // yellow
            0xFFC6D897.toInt(), // lime
            0xFFAFDED0.toInt(), // mint
            0xFFAFDEC3.toInt(), // forest
            0xFFAFDCDE.toInt(), // aqua
            0xFFAFC5DE.toInt(), // sky
            0xFFAFB1DE.toInt(), // indigo
            0xFFAFBADE.toInt(), // navy
            0xFFC7AFDE.toInt(), // purple
            0xFFDEAFDA.toInt(), // plum
            0xFFDEAFD8.toInt(), // magenta
            0xFFDEAFC7.toInt(), // pink
            0xFFDEC4AF.toInt(), // brown
            0xFFBCC4D1.toInt(), // slate
            0xFFC4C6CA.toInt(), // gray
        )

        /** 색 고르기 그리드의 줄 — 대화상자 폭에 맞춰 8·6·4칸 중 고른다. */
        fun rows(columns: Int): List<List<CategoryColor>> = if (columns <= 0) {
            listOf(PALETTE)
        } else {
            PALETTE.chunked(columns)
        }

        /** 저장된 문자열 → 색. 모르는 값이면 [index] 순서로 팔레트를 돌려 배정한다. */
        fun of(raw: String?, index: Int = 0): CategoryColor {
            val key = raw?.trim()?.lowercase()
            return entries.firstOrNull { it.wire == key }
                ?: PALETTE[((index % PALETTE.size) + PALETTE.size) % PALETTE.size]
        }
    }
}

/** 색 계산 도우미 — 새 의존성 없이 밝기만 본다(테스트에서도 같은 함수를 쓴다). */
internal object TodoCategoryColors {

    /** 상대 휘도(WCAG). */
    fun luminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val s = (c and 0xFF) / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(argb shr 16) + 0.7152 * channel(argb shr 8) + 0.0722 * channel(argb)
    }

    /** 두 색의 대비비(1.0 ~ 21.0). */
    fun contrast(one: Int, other: Int): Double {
        val a = luminance(one)
        val b = luminance(other)
        val hi = if (a > b) a else b
        val lo = if (a > b) b else a
        return (hi + 0.05) / (lo + 0.05)
    }

    /** 이 색 위에 **어두운 글자**가 잘 보이는가(대비 4.5:1 이상). */
    fun supportsDarkText(argb: Int): Boolean = contrast(argb, 0xFF1B1B1F.toInt()) >= 4.5
}

/**
 * 사용자가 정한 할 일 분류 한 가지.
 *
 * 기본 두 가지는 일정수첩 웹과 같은 id `work`(업무) · `personal`(개인) 이고, 사용자가 더한 분류는
 * `cat_...` id 를 쓴다. **id 는 저장·동기화의 열쇠라 절대 바뀌지 않고**, 이름·이모지·색만 고칠 수 있다.
 * 그래서 이름을 `회사` 로 바꿔도 기존 할 일(`kind: "work"`)이 그대로 남는다.
 *
 * ```json
 * { "id": "work", "name": "업무", "emoji": "💼", "color": "green", "createdAt": "..." }
 * ```
 */
data class TodoCategory(
    val id: String,
    val name: String,
    /** 앞에 붙는 이모지(선택). 비어 있으면 이름만 보여 준다. */
    val emoji: String = "",
    val color: CategoryColor = CategoryColor.GREEN,
    val createdAt: String = "",
) {
    /** 기본 제공 분류(`업무`·`개인`)인가 — 이것도 이름·이모지·색은 고칠 수 있다. */
    val isBuiltIn: Boolean get() = id == Categories.WORK || id == Categories.PERSONAL

    /** 탭·배지에 보여 줄 글자 — `💼 업무`. */
    fun label(): String = if (emoji.isBlank()) name else "$emoji $name"

    /** 배지처럼 좁은 곳에 쓰는 글자 — 이름만. */
    fun shortLabel(): String = name

    fun toJson(): JsonValue.Obj = JsonValue.Obj.of(
        "id" to JsonValue.Str(id),
        "name" to JsonValue.Str(name),
        "emoji" to JsonValue.Str(emoji),
        "color" to JsonValue.Str(color.wire),
        "createdAt" to JsonValue.Str(createdAt),
    )
}

/**
 * 분류 목록 — 문서의 `todoCategories` 키와 1:1 대응한다.
 *
 * - 저장된 목록이 없으면 **기본 두 분류(업무·개인)** 이다. v1.0.4 이하에서 올라온 문서,
 *   일정수첩 웹이 만든 문서에도 이 기본값이 그대로 붙어 화면이 비지 않는다.
 * - 목록은 언제나 1개 이상이고 최대 [MAX] 개다.
 * - 웹과의 호환: 할 일의 `kind` 는 그대로 `work`/`personal` 이고, 이 앱이 더한 분류는
 *   `kind: "cat_..."` 로 저장된다. 웹은 모르는 kind 를 `work` 로 읽으므로(기존 규칙)
 *   웹 화면에서는 업무로 보이고, 이 앱으로 다시 받으면 원래 분류로 돌아온다.
 */
object Categories {

    /** 문서 안의 키 — `todos` 와 같은 영역(`meta.domains.todos`)에 속한다. */
    const val KEY = "todoCategories"

    const val WORK = "work"
    const val PERSONAL = "personal"

    /** 한 계정이 가질 수 있는 분류 수(탭이 지나치게 늘지 않게). */
    const val MAX = 12

    const val MAX_NAME = 12
    const val MAX_EMOJI = 8

    val DEFAULTS: List<TodoCategory> = listOf(
        TodoCategory(WORK, "업무", "💼", CategoryColor.GREEN),
        TodoCategory(PERSONAL, "개인", "🏠", CategoryColor.BLUE),
    )

    fun defaults(): List<TodoCategory> = DEFAULTS

    /** 문서에 저장된 분류 목록(없거나 읽을 수 없으면 기본값). */
    fun fromDocument(doc: JsonValue.Obj?): List<TodoCategory> {
        val arr = doc?.arr(KEY) ?: return DEFAULTS
        val parsed = ArrayList<TodoCategory>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            parsed.add(parse(obj) ?: continue)
        }
        val normalized = normalize(parsed)
        return if (normalized.isEmpty()) DEFAULTS else normalized
    }

    /** 문서에 분류 목록이 **실제로 적혀 있는지**(예전 저장분과 구분). */
    fun hasStored(doc: JsonValue.Obj?): Boolean = doc?.arr(KEY) != null

    private fun parse(obj: JsonValue.Obj): TodoCategory? {
        val id = cleanId(obj.string("id")) ?: return null
        val name = cleanName(obj.string("name"))
        val fallbackName = DEFAULTS.firstOrNull { it.id == id }?.name
        val finalName = name.ifEmpty { fallbackName ?: return null }
        // 이모지를 지운 분류는 지운 그대로 둔다(키가 아예 없을 때만 기본 이모지).
        val emoji = obj.string("emoji")?.let { cleanEmoji(it) }
            ?: DEFAULTS.firstOrNull { it.id == id }?.emoji.orEmpty()
        return TodoCategory(
            id = id,
            name = finalName,
            emoji = emoji,
            color = CategoryColor.of(obj.string("color"), index = paletteIndexFor(id)),
            createdAt = Todos.isoOr(obj.string("createdAt"), ""),
        )
    }

    fun toJson(list: List<TodoCategory>): JsonValue.Arr {
        val arr = JsonValue.Arr()
        for (c in list) arr.add(c.toJson())
        return arr
    }

    /**
     * id 중복·빈 이름·너무 많은 개수를 정리한다.
     * 같은 id 가 두 번 오면 **앞의 것**을 남긴다(순서가 곧 탭 순서).
     */
    fun normalize(list: List<TodoCategory>): List<TodoCategory> {
        val out = ArrayList<TodoCategory>(list.size)
        val seen = HashSet<String>()
        for (c in list) {
            if (out.size >= MAX) break
            val id = cleanId(c.id) ?: continue
            if (!seen.add(id)) continue
            val fallbackName = DEFAULTS.firstOrNull { it.id == id }?.name
            val cleanedName = cleanName(c.name)
            val name: String = if (cleanedName.isNotEmpty()) cleanedName else (fallbackName ?: continue)
            val emoji = cleanEmoji(c.emoji)
            out.add(
                c.copy(
                    id = id,
                    name = name,
                    emoji = emoji,
                    color = c.color,
                    createdAt = Todos.isoOr(c.createdAt, "2026-01-01T00:00:00.000Z"),
                ),
            )
        }
        return out
    }

    /**
     * 할 일에 쓰인 `kind` 중 목록에 없는 것을 "이름 = id" 인 분류로 더한다.
     * 다른 기기·웹이 모르는 분류로 적어 둔 할 일이 화면에서 사라지지 않게 하기 위해서다.
     */
    fun ensureKnown(list: List<TodoCategory>, todos: List<Todo>): List<TodoCategory> {
        val known = list.mapTo(HashSet()) { it.id }
        val added = ArrayList<TodoCategory>()
        for (todo in todos) {
            val kind = todo.kind
            if (kind.isBlank() || known.contains(kind)) continue
            if (list.size + added.size >= MAX) break
            known.add(kind)
            added.add(
                TodoCategory(
                    id = cleanId(kind) ?: continue,
                    name = kind.take(MAX_NAME),
                    emoji = "",
                    color = CategoryColor.of(null, list.size + added.size),
                ),
            )
        }
        return if (added.isEmpty()) list else list + added
    }

    /** id 로 찾고, 없으면 `이름 = id` 인 임시 분류를 돌려준다(화면이 비지 않게). */
    fun resolve(list: List<TodoCategory>, id: String): TodoCategory =
        list.firstOrNull { it.id == id } ?: TodoCategory(
            id = id.ifBlank { WORK },
            name = id.ifBlank { "업무" },
            color = CategoryColor.of(null, list.size),
        )

    fun find(list: List<TodoCategory>, id: String): TodoCategory? = list.firstOrNull { it.id == id }

    /** 새 분류 — 이름이 비었거나 개수가 꽉 찼으면 null. 색을 고르지 않았으면 안 쓴 색을 준다. */
    fun create(
        name: String,
        emoji: String = "",
        color: CategoryColor? = null,
        existing: List<TodoCategory> = emptyList(),
        now: String = Todos.nowIso(),
    ): TodoCategory? {
        val cleaned = cleanName(name)
        if (cleaned.isEmpty()) return null
        if (existing.size >= MAX) return null
        return TodoCategory(
            id = newId(),
            name = cleaned,
            emoji = cleanEmoji(emoji),
            color = color ?: nextColor(existing),
            createdAt = now,
        )
    }

    /** 아직 쓰지 않은 팔레트 색. 모두 쓰고 있으면 순서대로 돌려 쓴다. */
    fun nextColor(existing: List<TodoCategory>): CategoryColor {
        val used = existing.mapTo(HashSet()) { it.color }
        return CategoryColor.ASSIGN_ORDER.firstOrNull { !used.contains(it) }
            ?: CategoryColor.ASSIGN_ORDER[existing.size % CategoryColor.ASSIGN_ORDER.size]
    }

    /** [id] 분류를 지울 때 할 일을 옮겨 둘 분류 — `개인`(있으면), 아니면 첫 분류. */
    fun fallbackFor(list: List<TodoCategory>, id: String): TodoCategory? =
        list.firstOrNull { it.id == PERSONAL && it.id != id }
            ?: list.firstOrNull { it.id != id }

    /**
     * 처음 로그인해 원격과 맞물릴 때 분류 목록을 합친다.
     * 원격 순서·이름을 먼저 두고, 이 기기에만 있는 분류를 뒤에 더한다(원격을 지우지 않는다).
     */
    fun merge(remote: List<TodoCategory>, local: List<TodoCategory>): List<TodoCategory> {
        val remoteIds = remote.mapTo(HashSet()) { it.id }
        val merged = remote.toMutableList()
        for (c in local) {
            if (merged.size >= MAX) break
            if (remoteIds.contains(c.id)) continue
            merged.add(c)
        }
        return normalize(merged)
    }

    /**
     * 문서에 분류 목록을 써 넣은 새 문서. `meta.domains.todos` 를 [stamp] 로 표시해
     * 할 일 목록과 같은 영역으로 묶는다(다른 영역은 건드리지 않는다).
     */
    fun withCategories(doc: JsonValue.Obj?, list: List<TodoCategory>, stamp: String): JsonValue.Obj {
        val out = doc?.deepCopy() ?: TodoDocument.empty(stamp)
        out.put(KEY, toJson(normalize(list)))
        val meta = out.obj("meta")?.deepCopy() ?: JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(stamp),
            "updatedAt" to JsonValue.Str(stamp),
        )
        val domains = meta.obj("domains")?.deepCopy() ?: JsonValue.Obj()
        domains.put(TodoDocument.DOMAIN_TODOS, JsonValue.Str(stamp))
        meta.put("domains", domains)
        if (TodoDocument.isAfter(stamp, meta.string("updatedAt"))) meta.put("updatedAt", JsonValue.Str(stamp))
        out.put("meta", meta)
        return out
    }

    /** 목록에서 [filter] 가 가리키는 분류(전체면 null). */
    fun ofFilter(list: List<TodoCategory>, filter: TodoFilter): TodoCategory? =
        (filter as? TodoFilter.Category)?.let { find(list, it.id) }

    /** 탭에 쓸 이름 — 전체는 `전체`, 분류는 `💼 업무`. */
    fun labelFor(list: List<TodoCategory>, filter: TodoFilter): String =
        ofFilter(list, filter)?.label() ?: "전체"

    // ------------------------------ 정리 도우미 ------------------------------

    fun cleanName(raw: String?): String {
        val cleaned = Todos.cleanText(raw, MAX_NAME)
        return cleaned.replace('\n', ' ').trim()
    }

    fun cleanEmoji(raw: String?): String {
        if (raw == null) return ""
        val s = raw.filter { it.code >= 0x20 && it != '\n' && it != '\t' }.trim()
        return if (s.length > MAX_EMOJI) s.substring(0, MAX_EMOJI) else s
    }

    private fun cleanId(raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 40) return null
        if (!v.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return null
        return v
    }

    private fun paletteIndexFor(id: String): Int {
        val builtIn = DEFAULTS.indexOfFirst { it.id == id }
        if (builtIn >= 0) return builtIn
        return (id.hashCode() and 0x7FFFFFFF) % CategoryColor.ASSIGN_ORDER.size
    }

    private val seq = AtomicInteger(0)

    /** `cat_` + base36 시각 + 일련번호 + 임의 문자 — 할 일 id(`td_...`)와 같은 모양. */
    fun newId(nowMillis: Long = System.currentTimeMillis()): String {
        val n = seq.incrementAndGet()
        val rand = Random.nextInt(0, 36 * 36)
        return "cat_" + nowMillis.toString(36) + n.toString(36) + rand.toString(36).padStart(2, '0')
    }
}
