package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.JsonValue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * 분류 색 — 앱(Compose)과 홈 위젯(RemoteViews)이 **같은 값**을 쓰도록 여기 한 곳에 둔다.
 *
 * `argb(dark)` 가 그대로 칠할 `0xAARRGGBB` 다. **색 id(`wire`)와 대표색은 일정수첩 v1.30 ·
 * DesktopCalendar v1.0.21 과 100% 같다** — 색은 클라우드 문서 `eventCategories[].color` 에 **id** 로
 * 오가므로, 어느 앱에서 고르든 세 앱이 같은 색으로 그린다(v1.2.12).
 *
 * v1.2.11 까지의 여섯 색(업무 파랑 · 개인 초록 · 기념일 장미 · 보라 · 황토 · 청록)은 **id 가 그대로**이고,
 * v1.2.12 에서 열여덟 색(빨강 · 산호 · 주황 · 노랑 · 라임 · 민트 · 숲초록 · 물빛 · 하늘 · 남보라 ·
 * 남색 · 자보라 · 자두 · 자홍 · 분홍 · 갈색 · 회청 · 회색)을 더해 **스물네 색**이 되었다.
 * 기존 분류(`work`=`blue`, `personal`=`green`, `anniversary`=`rose` …)는 id 로 이어지므로
 * 이름·색을 다시 고르지 않아도 그대로 남는다. 사용자가 만든 분류는 앞에서부터 아직 쓰지 않은 색을 받는다.
 */
enum class CategoryColor(val wire: String, val label: String) {
    BLUE("blue", "파랑"),
    GREEN("green", "초록"),
    ROSE("rose", "장미"),
    VIOLET("violet", "보라"),
    AMBER("amber", "황토"),
    TEAL("teal", "청록"),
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

    companion object {

        /** 새 분류에 색을 고르지 않았을 때 차례로 쓰는 순서. */
        val DEFAULT_ORDER: List<CategoryColor> = entries.toList()

        /** 저장된 문자열 → 색. 모르는 값이면 [index] 순서로 팔레트를 돌려 배정한다. */
        fun of(raw: String?, index: Int = 0): CategoryColor =
            entries.firstOrNull { it.wire == raw?.trim()?.lowercase() }
                ?: DEFAULT_ORDER[((index % DEFAULT_ORDER.size) + DEFAULT_ORDER.size) % DEFAULT_ORDER.size]

        /**
         * 대표색(라이트) — 일정수첩 v1.30 · DesktopCalendar v1.0.21 과 같은 값.
         * `res/values/colors.xml` 의 widget_work·widget_personal·widget_anniversary 도 같은 계열이다.
         */
        private val LIGHT = intArrayOf(
            0xFF5A689A.toInt(), // blue    파랑 — 업무
            0xFF487A68.toInt(), // green   초록 — 개인
            0xFF9A4A60.toInt(), // rose    장미 — 기념일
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

        /** `res/values-night/colors.xml` 과 같은 계열(다크) — 라이트 색의 밝은 파스텔 톤. */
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
    }
}

/**
 * 일정 분류 한 가지 — 문서 `eventCategories[]` 의 원소와 1:1 대응한다.
 *
 * 기본 세 분류는 일정수첩 웹과 같은 id `work`(업무) · `personal`(개인) · `anniversary`(기념일) 이고,
 * 사용자가 더한 분류는 `cat_...` id 를 쓴다. **id 는 저장·동기화의 열쇠라 절대 바뀌지 않고**,
 * 이름·이모지·색만 고칠 수 있다. 그래서 이름을 `회사` 로 바꿔도 기존 일정(`kind: "work"`)이 그대로 남는다.
 *
 * ```json
 * { "id": "work", "name": "업무", "emoji": "💼", "color": "blue",
 *   "createdAt": "...", "updatedAt": "..." }
 * ```
 *
 * 지운 분류는 목록에서 빼지 않고 `deleted: true`(tombstone)로 남긴다. 다른 기기가 예전 목록을
 * 올려도 지운 분류가 되살아나지 않게 하기 위해서다.
 */
data class EventCategory(
    val id: String,
    val name: String,
    /** 앞에 붙는 이모지(선택). 비어 있으면 이름만 보여 준다. */
    val emoji: String = "",
    val color: CategoryColor = CategoryColor.BLUE,
    val createdAt: String = "",
    /** 마지막으로 이름·색을 고친 시각(동기화에서 어느 쪽이 최신인지 가른다). */
    val updatedAt: String = "",
    /** 지운 분류 표시(tombstone). 화면·탭에는 나오지 않는다. */
    val deleted: Boolean = false,
) {
    /** 기본 제공 분류(`업무`·`개인`·`기념일`)인가 — id 가 고정이라 지울 수 없다. */
    val isBuiltIn: Boolean get() = Categories.isBuiltIn(id)

    /** 탭·배지에 보여 줄 글자 — `💼 업무`. */
    fun label(): String = if (emoji.isBlank()) name else "$emoji $name"

    /** 배지처럼 좁은 곳에 쓰는 글자 — 이름만. */
    fun shortLabel(): String = name

    fun toJson(): JsonValue.Obj {
        val out = JsonValue.Obj.of(
            "id" to JsonValue.Str(id),
            "name" to JsonValue.Str(name),
            "emoji" to JsonValue.Str(emoji),
            "color" to JsonValue.Str(color.wire),
            "createdAt" to JsonValue.Str(createdAt),
            "updatedAt" to JsonValue.Str(updatedAt),
        )
        if (deleted) out.put("deleted", JsonValue.Bool(true))
        return out
    }
}

/**
 * 분류 목록 — 문서의 `eventCategories` 키와 1:1 대응한다.
 *
 * - 저장된 목록이 없으면 **기본 세 분류(업무·개인·기념일)** 다. v1.1.5 이하에서 올라온 문서나
 *   구버전 웹이 만든 문서에도 이 기본값이 그대로 붙어 화면이 비지 않는다.
 * - 기본 세 분류는 id 가 고정이고 지울 수 없다. 사용자가 더한 분류는 최대 [MAX_CUSTOM] 개다.
 * - 웹과의 호환: 일정의 `kind` 는 `work`/`personal`/`anniversary` 를 그대로 쓰고, 이 앱이 더한 분류는
 *   `kind: "cat_..."` 로 저장된다. 모르는 kind 를 만나면 [ensureKnown] 이 그 id 를 이름으로 하는
 *   분류를 더해 **화면에서 사라지지 않게** 한다(값은 그대로 다시 저장한다).
 */
object Categories {

    /** 문서 안의 키 — `events` 와 같은 영역(`meta.domains.events`)에 속한다. */
    const val KEY = "eventCategories"

    const val WORK = "work"
    const val PERSONAL = "personal"
    const val ANNIVERSARY = "anniversary"

    /** 사용자가 더할 수 있는 분류 수(기본 세 분류와 지운 표시는 세지 않는다). */
    const val MAX_CUSTOM = 20

    /** 지워진 표시(tombstone)를 남겨 두는 최대 개수 — 넘치면 오래된 것부터 버린다. */
    const val MAX_TOMBSTONES = 40

    const val MAX_NAME = 12
    const val MAX_EMOJI = 8

    val DEFAULTS: List<EventCategory> = listOf(
        EventCategory(WORK, "업무", "💼", CategoryColor.BLUE),
        EventCategory(PERSONAL, "개인", "🏠", CategoryColor.GREEN),
        EventCategory(ANNIVERSARY, "기념일", "🎉", CategoryColor.ROSE),
    )

    fun defaults(): List<EventCategory> = DEFAULTS

    fun isBuiltIn(id: String?): Boolean = id == WORK || id == PERSONAL || id == ANNIVERSARY

    fun defaultOf(id: String?): EventCategory? = DEFAULTS.firstOrNull { it.id == id }

    /**
     * 문서에 적힌 분류(지운 표시 포함). 읽을 수 없는 원소는 건너뛰고, 기본 세 분류는
     * 문서에 없더라도 언제나 앞에 채운다(저장된 이름·색이 있으면 그것을 쓴다).
     */
    fun stored(doc: JsonValue.Obj?): List<EventCategory> {
        val arr = doc?.arr(KEY) ?: return DEFAULTS
        val parsed = ArrayList<EventCategory>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            parsed.add(parse(obj) ?: continue)
        }
        return normalize(parsed)
    }

    /** 문서에 분류 목록이 **실제로 적혀 있는지**(구버전 저장분과 구분). */
    fun hasStored(doc: JsonValue.Obj?): Boolean = doc?.arr(KEY) != null

    /** 화면·탭·배지에 쓰는 분류 — 기본 세 분류가 앞, 그다음 사용자가 더한 분류. 지운 표시는 뺀다. */
    fun fromDocument(doc: JsonValue.Obj?): List<EventCategory> = live(stored(doc))

    /** 지운 표시를 뺀 목록. */
    fun live(list: List<EventCategory>): List<EventCategory> = list.filter { !it.deleted }

    /** 지운 표시(tombstone)만. */
    fun tombstones(list: List<EventCategory>): List<EventCategory> = list.filter { it.deleted }

    /** 사용자가 더한(기본이 아닌) 분류 수. */
    fun customCount(list: List<EventCategory>): Int = list.count { !it.isBuiltIn && !it.deleted }

    private fun parse(obj: JsonValue.Obj): EventCategory? {
        val id = cleanId(obj.string("id")) ?: return null
        val fallback = defaultOf(id)
        val name = cleanName(obj.string("name")).ifEmpty { fallback?.name ?: id }
        val emoji = obj.string("emoji")?.let { cleanEmoji(it) } ?: fallback?.emoji.orEmpty()
        val created = Events.isoOr(obj.string("createdAt"), "")
        return EventCategory(
            id = id,
            name = name,
            emoji = emoji,
            color = CategoryColor.of(obj.string("color"), index = paletteIndexFor(id)),
            createdAt = created,
            updatedAt = Events.isoOr(obj.string("updatedAt"), created),
            // 기본 세 분류는 지울 수 없으므로 문서에 deleted 가 있어도 무시한다.
            deleted = !isBuiltIn(id) && (obj["deleted"] as? JsonValue.Bool)?.value == true,
        )
    }

    fun toJson(list: List<EventCategory>): JsonValue.Arr {
        val arr = JsonValue.Arr()
        for (c in normalize(list)) arr.add(c.toJson())
        return arr
    }

    /**
     * 기본 세 분류를 앞에 세우고, id 중복·빈 id·너무 많은 개수를 정리한다.
     * 같은 id 가 두 번 오면 **앞의 것**을 남긴다(순서가 곧 탭 순서).
     */
    fun normalize(list: List<EventCategory>): List<EventCategory> {
        val byId = LinkedHashMap<String, EventCategory>()
        for (c in list) {
            val id = cleanId(c.id) ?: continue
            if (byId.containsKey(id)) continue
            val fallback = defaultOf(id)
            val name = cleanName(c.name).ifEmpty { fallback?.name.orEmpty() }
            if (name.isEmpty()) continue
            byId[id] = c.copy(
                id = id,
                name = name,
                emoji = cleanEmoji(c.emoji),
                createdAt = Events.isoOr(c.createdAt, "2026-01-01T00:00:00.000Z"),
                updatedAt = Events.isoOr(c.updatedAt, ""),
                deleted = c.deleted && !isBuiltIn(id),
            )
        }
        val out = ArrayList<EventCategory>(byId.size)
        for (def in DEFAULTS) out.add(byId.remove(def.id) ?: def)
        var custom = 0
        var tombstones = 0
        for (c in byId.values) {
            if (c.deleted) {
                if (tombstones >= MAX_TOMBSTONES) continue
                tombstones++
            } else {
                if (custom >= MAX_CUSTOM) continue
                custom++
            }
            out.add(c)
        }
        return out
    }

    /**
     * 일정에 쓰인 `kind` 중 목록에 없는 것을 "이름 = id" 인 분류로 더한다.
     * 다른 기기·웹이 모르는 분류로 적어 둔 일정이 화면에서 사라지지 않게 하기 위해서다.
     * 지운 표시가 있는 id 는 되살리지 않는다.
     */
    fun ensureKnown(list: List<EventCategory>, events: List<Event>): List<EventCategory> {
        val known = list.mapTo(HashSet()) { it.id }
        val removed = list.filter { it.deleted }.mapTo(HashSet()) { it.id }
        val added = ArrayList<EventCategory>()
        for (event in events) {
            val id = event.kind.wire
            if (id.isBlank() || known.contains(id) || removed.contains(id)) continue
            if (customCount(list) + added.size >= MAX_CUSTOM) break
            known.add(id)
            added.add(
                EventCategory(
                    id = id,
                    name = id.take(MAX_NAME),
                    emoji = "",
                    color = CategoryColor.of(null, list.size + added.size),
                ),
            )
        }
        return if (added.isEmpty()) list else normalize(list + added)
    }

    /** id 로 찾고, 없으면 `이름 = id` 인 임시 분류를 돌려준다(화면이 비지 않게). */
    fun resolve(list: List<EventCategory>, id: String): EventCategory =
        find(list, id) ?: run {
            val key = cleanId(id).orEmpty()
            EventCategory(
                id = key.ifEmpty { WORK },
                name = key.take(MAX_NAME).ifEmpty { "업무" },
                emoji = "",
                color = CategoryColor.of(null, list.size),
            )
        }

    fun find(list: List<EventCategory>, id: String): EventCategory? =
        list.firstOrNull { it.id == id && !it.deleted }

    /** 분류 이름 — 없으면 id 를 그대로 보여 준다. */
    fun nameOf(list: List<EventCategory>, kind: EventKind): String = resolve(list, kind.wire).name

    /** 탭·배지 글자 — `💼 업무`. */
    fun labelOf(list: List<EventCategory>, kind: EventKind): String = resolve(list, kind.wire).label()

    /** 새 분류 — 이름이 비었거나 개수가 꽉 찼거나 같은 이름이 있으면 null. */
    fun create(
        name: String,
        emoji: String = "",
        color: CategoryColor? = null,
        existing: List<EventCategory> = emptyList(),
        now: String = Events.nowIso(),
    ): EventCategory? {
        val cleaned = cleanName(name)
        if (cleaned.isEmpty()) return null
        if (customCount(existing) >= MAX_CUSTOM) return null
        if (isDuplicate(cleaned, existing)) return null
        return EventCategory(
            id = newId(),
            name = cleaned,
            emoji = cleanEmoji(emoji),
            color = color ?: nextColor(existing),
            createdAt = now,
            updatedAt = now,
        )
    }

    /** 같은 이름(대소문자·앞뒤 공백 무시)이 이미 있는가. */
    fun isDuplicate(name: String, list: List<EventCategory>, exceptId: String? = null): Boolean {
        val v = cleanName(name)
        if (v.isEmpty()) return false
        return list.any { !it.deleted && it.id != exceptId && it.name.equals(v, ignoreCase = true) }
    }

    /** 아직 쓰지 않은 팔레트 색. 모두 쓰고 있으면 순서대로 돌려 쓴다. */
    fun nextColor(existing: List<EventCategory>): CategoryColor {
        val used = existing.filter { !it.deleted }.mapTo(HashSet()) { it.color }
        return CategoryColor.DEFAULT_ORDER.firstOrNull { !used.contains(it) }
            ?: CategoryColor.DEFAULT_ORDER[existing.size % CategoryColor.DEFAULT_ORDER.size]
    }

    /** [id] 분류를 지울 때 일정을 옮겨 둘 분류 — `개인`(지우는 분류가 아니면), 아니면 첫 분류. */
    fun fallbackFor(list: List<EventCategory>, id: String): EventCategory? =
        list.firstOrNull { it.id == PERSONAL && it.id != id && !it.deleted }
            ?: list.firstOrNull { it.id != id && !it.deleted }

    /**
     * 두 기기의 분류 목록 합치기(동기화).
     *
     * id 로 합집합을 만들고 같은 id 는 `updatedAt` 이 더 새로운 쪽을 남긴다(지운 표시 포함).
     * **지운 표시는 어느 쪽에 있든 이긴다** — 예전 목록을 올린 기기가 있어도 지운 분류가 되살아나지 않는다.
     *
     * 순서(배열 순서)는 **더 최근에 고친 쪽**([orderStamp] 가 큰 쪽)을 먼저 두고, 다른 쪽에만 있는
     * 분류를 뒤에 붙인다. v1.2.3 까지는 늘 원격 순서를 먼저 두었는데, 그러면 이 기기에서 탭 순서를
     * 바꾼 직후 첫 동기화에서 **예전 원격 순서로 되돌아갔다**. 순서를 바꾼 쪽이 `updatedAt` 을 올리므로
     * ([CategoryEdits.reorder]) 그것으로 최신 순서를 가린다. 두 쪽 시각이 같으면 지금까지처럼 원격을 따른다.
     */
    fun merge(local: List<EventCategory>, remote: List<EventCategory>): List<EventCategory> {
        val tombstoned = HashSet<String>()
        for (c in local + remote) if (c.deleted) tombstoned.add(c.id)
        val localById = LinkedHashMap<String, EventCategory>().apply { for (c in local) put(c.id, c) }
        val remoteById = LinkedHashMap<String, EventCategory>().apply { for (c in remote) put(c.id, c) }
        val chosen = LinkedHashMap<String, EventCategory>()
        for ((id, r) in remoteById) {
            val l = localById[id]
            chosen[id] = when {
                l == null -> r
                Events.isAfter(l.updatedAt, r.updatedAt) -> l
                else -> r
            }
        }
        for ((id, l) in localById) if (!chosen.containsKey(id)) chosen[id] = l

        val localFirst = Events.isAfter(orderStamp(local), orderStamp(remote))
        val primary = if (localFirst) local else remote
        val secondary = if (localFirst) remote else local
        val order = ArrayList<String>(chosen.size)
        for (c in primary) if (chosen.containsKey(c.id) && !order.contains(c.id)) order.add(c.id)
        for (c in secondary) if (chosen.containsKey(c.id) && !order.contains(c.id)) order.add(c.id)

        val merged = order.mapNotNull { id ->
            chosen[id]?.let { if (tombstoned.contains(id)) it.copy(deleted = true) else it }
        }
        return normalize(merged)
    }

    /**
     * 그 목록을 마지막으로 고친 시각 — [merge] 에서 **어느 쪽 배열 순서를 따를지** 가르는 데 쓴다.
     * 지운 표시(tombstone)는 순서에 나오지 않으므로 빼고 본다.
     */
    private fun orderStamp(list: List<EventCategory>): String =
        list.filter { !it.deleted }.maxOfOrNull { it.updatedAt.orEmpty() }.orEmpty()

    /**
     * 원격 문서·이 기기 문서로 올릴 분류 목록을 만든다.
     *
     * - 원격에 `eventCategories` 가 없으면(구버전 앱·웹이 저장) **이 기기 목록을 그대로 쓴다.**
     * - 있으면 [merge] 로 합친다(이 기기의 지운 표시가 살아난다).
     */
    fun mergeDocuments(local: JsonValue.Obj?, remote: JsonValue.Obj?): List<EventCategory> {
        val localList = stored(local)
        if (!hasStored(remote)) return normalize(localList)
        return merge(localList, stored(remote))
    }

    /**
     * 문서에 분류 목록을 써 넣은 새 문서. `meta.domains.events` 를 [stamp] 로 표시해
     * 일정 목록과 같은 영역으로 묶는다(다른 영역은 건드리지 않는다).
     */
    fun withCategories(doc: JsonValue.Obj?, list: List<EventCategory>, stamp: String): JsonValue.Obj {
        val out = doc?.deepCopy() ?: EventDocument.empty(stamp)
        out.put(KEY, toJson(list))
        val meta = out.obj("meta")?.deepCopy() ?: JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(stamp),
            "updatedAt" to JsonValue.Str(stamp),
        )
        val domains = meta.obj("domains")?.deepCopy() ?: JsonValue.Obj()
        domains.put(EventDocument.DOMAIN_EVENTS, JsonValue.Str(stamp))
        meta.put("domains", domains)
        if (EventDocument.isAfter(stamp, meta.string("updatedAt"))) meta.put("updatedAt", JsonValue.Str(stamp))
        out.put("meta", meta)
        return out
    }

    /** 문서에서 읽은 분류 목록을 일정에 맞춰(모르는 kind 를 더해) 화면용으로 만든다. */
    fun forDocument(doc: JsonValue.Obj?): List<EventCategory> =
        ensureKnown(fromDocument(doc), Events.fromDocument(doc))

    /**
     * 지운 분류(tombstone)의 id 를 쓰는 일정을 `개인` 으로 옮긴 문서.
     *
     * 분류를 지울 때는 이 기기의 일정을 옮기지만, 지우기 전 목록을 올린 다른 기기의 일정이나
     * 동기화 중에 내려온 일정은 예전 id 를 들고 올 수 있다. 그런 일정이 화면에서 `cat_...` 이름으로
     * 보이지 않게, 내려받은 문서를 받아들일 때 한 번 정리한다. 바뀔 것이 없으면 원본을 그대로 돌려준다.
     */
    fun healTombstoned(doc: JsonValue.Obj, now: String = Events.nowIso()): JsonValue.Obj {
        val dead = tombstones(stored(doc)).mapTo(HashSet()) { it.id }
        if (dead.isEmpty()) return doc
        val events = Events.fromDocument(doc)
        if (events.none { dead.contains(it.kind.wire) }) return doc
        val healed = events.map {
            if (dead.contains(it.kind.wire)) it.copy(kind = EventKind(PERSONAL)) else it
        }
        return EventDocument.withEvents(doc, healed, now)
    }

    // ------------------------------ 정리 도우미 ------------------------------

    fun cleanName(raw: String?): String {
        val cleaned = Events.clean(raw, MAX_NAME)
        return cleaned.replace('\n', ' ').trim()
    }

    fun cleanEmoji(raw: String?): String {
        if (raw == null) return ""
        val s = raw.filter { it.code >= 0x20 && it != '\n' && it != '\t' }.trim()
        return if (s.length > MAX_EMOJI) s.substring(0, MAX_EMOJI) else s
    }

    fun cleanId(raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 40) return null
        if (!v.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return null
        return v
    }

    private fun paletteIndexFor(id: String): Int {
        val builtIn = DEFAULTS.indexOfFirst { it.id == id }
        if (builtIn >= 0) return builtIn
        return (id.hashCode() and 0x7FFFFFFF) % CategoryColor.DEFAULT_ORDER.size
    }

    private val seq = AtomicInteger(0)

    /** `cat_` + base36 시각 + 일련번호 + 임의 문자 — 일정 id(`ev_...`)와 같은 모양. */
    fun newId(nowMillis: Long = System.currentTimeMillis()): String {
        val n = seq.incrementAndGet()
        val rand = Random.nextInt(0, 36 * 36)
        return "cat_" + nowMillis.toString(36) + n.toString(36) + rand.toString(36).padStart(2, '0')
    }
}

/**
 * 분류 더하기·이름 수정·삭제를 **문서 위에서** 하는 순수 함수들.
 *
 * 저장소(Repository)는 이 결과를 그대로 기기에 저장하고 클라우드에 올린다.
 * 모든 함수는 원본 문서를 건드리지 않고 새 문서를 돌려주며,
 * `events`·`eventCategories` 밖의 영역(할 일·메모·설정 …)은 값도 키 순서도 그대로 둔다.
 */
object CategoryEdits {

    data class Outcome(
        /** 바뀐 문서. */
        val doc: JsonValue.Obj,
        /** 바뀐 뒤의 분류 목록(지운 표시 포함). */
        val categories: List<EventCategory>,
        /** 삭제 때 `개인` 으로 옮긴 일정 수. */
        val moved: Int = 0,
        /** 옮긴 일정 id(구글에 다시 올릴 목록). */
        val movedIds: List<String> = emptyList(),
        /** 삭제한 분류(되돌리기 안내용). */
        val removed: EventCategory? = null,
    ) {
        /** 화면·탭에 쓸 분류(지운 표시 제외). */
        val live: List<EventCategory> get() = Categories.live(categories)
    }

    /** 분류 더하기 — 이름이 비었거나 개수가 꽉 찼거나 같은 이름이 있으면 null. */
    fun add(
        doc: JsonValue.Obj?,
        name: String,
        emoji: String = "",
        color: CategoryColor? = null,
        now: String = Events.nowIso(),
    ): Outcome? {
        val existing = Categories.stored(doc)
        val created = Categories.create(name, emoji, color, existing, now) ?: return null
        val list = Categories.normalize(existing + created)
        return Outcome(categories = list, doc = Categories.withCategories(doc, list, now))
    }

    /** 이름·이모지·색 고치기 — id 는 그대로라 그 분류의 일정이 그대로 남는다. */
    fun update(
        doc: JsonValue.Obj?,
        id: String,
        name: String,
        emoji: String,
        color: CategoryColor,
        now: String = Events.nowIso(),
    ): Outcome? {
        val existing = Categories.stored(doc)
        val index = existing.indexOfFirst { it.id == id && !it.deleted }
        if (index < 0) return null
        val cleaned = Categories.cleanName(name)
        if (cleaned.isEmpty()) return null
        if (Categories.isDuplicate(cleaned, existing, exceptId = id)) return null
        val updated = existing.toMutableList().apply {
            this[index] = this[index].copy(
                name = cleaned,
                emoji = Categories.cleanEmoji(emoji),
                color = color,
                updatedAt = now,
            )
        }
        val list = Categories.normalize(updated)
        return Outcome(categories = list, doc = Categories.withCategories(doc, list, now))
    }

    /**
     * 분류 지우기 — **일정은 지우지 않고** `개인`([Categories.PERSONAL])으로 옮긴다.
     *
     * 기본 세 분류와 마지막 남은 분류는 지울 수 없다(null).
     * 지운 분류는 `deleted: true` tombstone 으로 남겨 다른 기기에서 되살아나지 않게 한다.
     */
    fun delete(doc: JsonValue.Obj?, id: String, now: String = Events.nowIso()): Outcome? {
        if (Categories.isBuiltIn(id)) return null
        val existing = Categories.stored(doc)
        val removed = existing.firstOrNull { it.id == id && !it.deleted } ?: return null
        val target = Categories.fallbackFor(existing, id) ?: return null
        val list = existing.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it }

        val events = Events.fromDocument(doc)
        val movedIds = ArrayList<String>()
        val remapped = events.map { event ->
            if (event.kind.wire == id) {
                movedIds.add(event.id)
                event.copy(kind = EventKind(target.id))
            } else {
                event
            }
        }
        val withEvents = EventDocument.withEvents(doc, remapped, now)
        val out = Categories.withCategories(withEvents, list, now)
        return Outcome(
            doc = out,
            categories = Categories.normalize(list),
            moved = movedIds.size,
            movedIds = movedIds,
            removed = removed,
        )
    }

    /**
     * 분류 순서 바꾸기(탭 순서). 기본 세 분류는 앞에 고정되고, 빠뜨린 분류는 뒤에 붙는다.
     *
     * 순서는 **배열 순서**로만 저장한다(일정수첩 웹도 배열 순서를 그대로 읽고 쓴다).
     * 웹은 분류 원소를 아는 필드(id·name·emoji·color·createdAt·updatedAt·deleted)로 다시 만들기 때문에,
     * `order` 같은 숫자 필드를 더하면 웹이 저장할 때 사라져 두 곳의 기준이 갈린다.
     *
     * 자리가 실제로 바뀐 분류만 `updatedAt` 을 [now] 로 올린다 — 그래야 클라우드에 올릴 때
     * [Categories.merge] 가 이 기기의 순서를 더 최근 것으로 알아보고 유지한다.
     * 순서가 그대로면 null(저장·동기화를 하지 않는다).
     */
    fun reorder(doc: JsonValue.Obj?, orderedIds: List<String>, now: String = Events.nowIso()): Outcome? {
        val existing = Categories.stored(doc)
        val before = Categories.live(existing).map { it.id }
        val byId = existing.associateBy { it.id }
        val ordered = ArrayList<EventCategory>(existing.size)
        for (id in orderedIds) byId[id]?.let { if (ordered.none { c -> c.id == id }) ordered.add(it) }
        for (c in existing) if (ordered.none { it.id == c.id }) ordered.add(c)
        val list = Categories.normalize(ordered)
        val after = Categories.live(list).map { it.id }
        if (after == before) return null
        val moved = list.map { c ->
            val old = before.indexOf(c.id)
            if (old >= 0 && after.indexOf(c.id) != old) c.copy(updatedAt = now) else c
        }
        return Outcome(categories = moved, doc = Categories.withCategories(doc, moved, now))
    }
}
