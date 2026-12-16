package com.memomanager.memo.core

import com.memomanager.memo.core.json.JsonValue
import kotlin.random.Random

/**
 * 분류 한 건 — 기본 분류(`work` 업무 · `personal` 개인)와 사용자가 만든 분류.
 *
 * 기본 분류는 **코드가 기준**이다(문서에 쓰지 않는다 — 웹과 이름이 어긋나지 않게).
 * 사용자가 만든 분류만 문서 `data.memoKinds[]` 에 `{id, name, color, emoji, createdAt, updatedAt, deleted?}`
 * 로 저장한다. `deleted` 는 다른 기기와 동기화할 때 삭제를 알리는 표시(tombstone)다.
 */
data class MemoKindDef(
    val id: String,
    val name: String,
    val color: MemoColor = MemoColor.YELLOW,
    val emoji: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val deleted: Boolean = false,
) {
    val builtIn: Boolean get() = MemoKinds.isBuiltIn(id)

    /** 배지에 쓰는 이름 — 이모지를 골랐으면 앞에 붙인다. */
    val label: String get() = if (emoji.isBlank()) name else "$emoji $name"

    /** 저장 문서에 넣을 모양. 비어 있는 선택 값은 키를 만들지 않는다. */
    fun toJson(): JsonValue.Obj {
        val out = JsonValue.Obj.of(
            "id" to JsonValue.Str(id),
            "name" to JsonValue.Str(name),
            "color" to JsonValue.Str(color.wire),
        )
        if (emoji.isNotBlank()) out.put("emoji", JsonValue.Str(emoji))
        out.put("createdAt", JsonValue.Str(createdAt))
        out.put("updatedAt", JsonValue.Str(updatedAt))
        if (deleted) out.put("deleted", JsonValue.Bool(true))
        return out
    }
}

/**
 * 분류 목록 — 기본 2종 + 사용자가 만든 분류.
 *
 * 웹 `일정수첩` 은 메모의 `kind` 로 `work`/`personal` 만 알고, 문서 최상위의 모르는 키는
 * 저장할 때 버린다. 그래서 **기본 분류는 문서에 쓰지 않고**(웹과 같은 `work`/`personal` 키 유지),
 * 맞춤 분류만 `memoKinds` 에 덧붙인다. 웹에서 메모를 고치면 그 메모의 `kind` 는 `work` 가 되지만
 * `work`/`personal` 자체는 언제나 그대로 읽힌다.
 */
object MemoKinds {

    const val WORK = "work"
    const val PERSONAL = "personal"

    /** 문서에서 분류 목록을 담는 키. */
    const val KEY = "memoKinds"

    /** 사용자가 만들 수 있는 분류 수(기본 2종은 빼고). */
    const val MAX_KINDS = 20

    /** 분류 이름 한도. */
    const val MAX_NAME = 12

    /** 분류를 지울 때 메모가 옮겨 갈 기본 분류. */
    const val FALLBACK = PERSONAL

    /** 이모지 한도(조합 이모지까지 들어가도록 넉넉히). */
    const val MAX_EMOJI = 8

    /** 기본 분류 — 업무는 인디고, 개인은 초록 계열로 화면에서 칠한다. */
    val defaults: List<MemoKindDef> = listOf(
        MemoKindDef(id = WORK, name = "업무", color = MemoColor.SKY),
        MemoKindDef(id = PERSONAL, name = "개인", color = MemoColor.MINT),
    )

    fun isBuiltIn(id: String?): Boolean = id == WORK || id == PERSONAL

    fun defaultOf(id: String?): MemoKindDef? = defaults.firstOrNull { it.id == id }

    /** 문서에 저장된 맞춤 분류(삭제 표시 포함). 기본 분류는 코드가 기준이라 건너뛴다. */
    fun parse(doc: JsonValue.Obj?): List<MemoKindDef> {
        val arr = doc?.arr(KEY) ?: return emptyList()
        val out = LinkedHashMap<String, MemoKindDef>()
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val def = fromJson(obj) ?: continue
            if (def.builtIn) continue
            out[def.id] = def
        }
        return out.values.take(MAX_KINDS)
    }

    fun fromJson(obj: JsonValue.Obj): MemoKindDef? {
        val id = cleanId(obj.string("id")) ?: return null
        val name = cleanName(obj.string("name"))
        if (name.isEmpty()) return null
        val created = Memos.isoOr(obj.string("createdAt"), Memos.nowIso())
        return MemoKindDef(
            id = id,
            name = name,
            color = MemoColor.of(obj.string("color")),
            emoji = cleanEmoji(obj.string("emoji")),
            createdAt = created,
            updatedAt = Memos.isoOr(obj.string("updatedAt"), created),
            deleted = (obj["deleted"] as? JsonValue.Bool)?.value == true,
        )
    }

    fun toArray(list: List<MemoKindDef>): JsonValue.Arr {
        val arr = JsonValue.Arr()
        for (def in list.filter { !it.builtIn }.take(MAX_KINDS)) arr.add(def.toJson())
        return arr
    }

    /**
     * 화면에 보여 줄 분류 — 기본 2종이 항상 먼저, 그다음 사용자가 만든 분류(삭제 표시 제외).
     * [memos] 를 주면 목록에 없는 분류 id 를 쓰는 메모도 이름을 살려 보여 준다.
     */
    fun visible(stored: List<MemoKindDef>, memos: List<Memo> = emptyList()): List<MemoKindDef> {
        val out = LinkedHashMap<String, MemoKindDef>()
        for (def in defaults) out[def.id] = def
        for (def in stored) {
            if (def.builtIn || def.deleted) continue
            out[def.id] = def
        }
        for (memo in memos) {
            val id = memo.kind
            if (id.isBlank() || out.containsKey(id) || stored.any { it.id == id }) continue
            out[id] = MemoKindDef(
                id = id,
                name = cleanName(memo.kindName).ifEmpty { "기타" },
                color = MemoColor.of(null),
                createdAt = memo.createdAt,
                updatedAt = memo.updatedAt,
            )
        }
        return out.values.toList()
    }

    fun labelOf(id: String, kinds: List<MemoKindDef>): String =
        kinds.firstOrNull { it.id == id }?.name ?: (if (isBuiltIn(id)) defaultOf(id)?.name ?: id else "기타")

    fun defOf(id: String, kinds: List<MemoKindDef>): MemoKindDef? = kinds.firstOrNull { it.id == id }

    /** 이모지·이름 정리. 이름은 한 줄·[MAX_NAME] 자, 이모지는 [MAX_EMOJI] 자. */
    fun cleanName(raw: String?): String = Memos.cleanTitle(raw).take(MAX_NAME).trim()

    fun cleanEmoji(raw: String?): String {
        val v = raw?.replace("\n", "")?.trim().orEmpty()
        return if (v.length > MAX_EMOJI) v.substring(0, MAX_EMOJI) else v
    }

    private fun cleanId(raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 40) return null
        return v
    }

    private val seq = java.util.concurrent.atomic.AtomicInteger(0)

    /** `k_` + base36 시각 + 일련번호 + 임의 문자(메모 id 와 같은 방식). */
    fun newId(nowMillis: Long = System.currentTimeMillis()): String {
        val n = seq.incrementAndGet()
        val rand = Random.nextInt(0, 36 * 36 * 36)
        return "k_" + nowMillis.toString(36) + n.toString(36) + rand.toString(36).padStart(3, '0')
    }

    /** 같은 이름(대소문자·앞뒤 공백 무시)이 이미 있는가. */
    fun isDuplicate(name: String, defs: List<MemoKindDef>, exceptId: String? = null): Boolean {
        val v = cleanName(name)
        if (v.isEmpty()) return false
        return defs.any { it.id != exceptId && !it.deleted && it.name.equals(v, ignoreCase = true) }
    }

    /** 아직 쓸 수 있는 분류 수(삭제 표시는 세지 않는다). */
    fun customCount(stored: List<MemoKindDef>): Int = stored.count { !it.builtIn && !it.deleted }

    /**
     * 분류 추가 — 이름·이모지·색을 검사해 새 목록을 만든다.
     * 이름이 비었거나 같은 이름이 있거나 [MAX_KINDS] 를 넘으면 null.
     */
    fun add(
        stored: List<MemoKindDef>,
        name: String,
        emoji: String,
        color: MemoColor,
        now: String = Memos.nowIso(),
    ): List<MemoKindDef>? {
        val v = cleanName(name)
        if (v.isEmpty()) return null
        if (customCount(stored) >= MAX_KINDS) return null
        val defs = defaults + stored.filter { !it.builtIn }
        if (isDuplicate(v, defs)) return null
        val def = MemoKindDef(
            id = newId(),
            name = v,
            color = color,
            emoji = cleanEmoji(emoji),
            createdAt = now,
            updatedAt = now,
        )
        return stored + def
    }

    /** 분류 손질 결과 — 바뀐 분류 목록과 (필요하면) 옮겨진 메모 목록. */
    data class Change(val kinds: List<MemoKindDef>, val memos: List<Memo>)

    /** 이름·이모지·색 바꾸기. 기본 분류·삭제된 분류·빈 이름·중복 이름은 null. */
    fun rename(
        stored: List<MemoKindDef>,
        memos: List<Memo>,
        id: String,
        name: String,
        emoji: String,
        color: MemoColor,
        now: String = Memos.nowIso(),
    ): Change? {
        if (isBuiltIn(id)) return null
        val def = stored.firstOrNull { it.id == id && !it.deleted } ?: return null
        val v = cleanName(name)
        if (v.isEmpty()) return null
        if (isDuplicate(v, defaults + stored, exceptId = id)) return null
        val next = def.copy(
            name = v,
            emoji = cleanEmoji(emoji),
            color = color,
            updatedAt = now,
        )
        val kinds = stored.map { if (it.id == id) next else it }
        // 메모가 든 분류 이름 사본만 새 이름으로 맞춘다(수정 시각은 건드리지 않는다).
        val moved = memos.map { if (it.kind == id) it.copy(kindName = next.name) else it }
        return Change(kinds, moved)
    }

    /**
     * 분류 지우기 — 그 분류의 메모를 기본 분류([FALLBACK] `개인`)로 **옮긴 뒤** 지운다.
     * 메모는 하나도 사라지지 않는다. 기본 분류는 지울 수 없다(null).
     */
    fun remove(
        stored: List<MemoKindDef>,
        memos: List<Memo>,
        id: String,
        now: String = Memos.nowIso(),
    ): Change? {
        if (isBuiltIn(id)) return null
        val def = stored.firstOrNull { it.id == id && !it.deleted } ?: return null
        val kinds = stored.map {
            if (it.id == id) def.copy(deleted = true, updatedAt = now) else it
        }
        val moved = memos.map {
            if (it.kind == id) {
                it.copy(kind = FALLBACK, kindName = "", updatedAt = now)
            } else {
                it
            }
        }
        return Change(kinds, moved)
    }

    /**
     * 두 기기의 분류 목록 합치기(동기화).
     *
     * id 로 합집합을 만들고 같은 id 는 `updatedAt` 이 더 새로운 쪽을 남긴다(삭제 표시 포함).
     * 원격 순서를 먼저 두어 다른 기기에서 정한 순서를 존중하고, 이 기기에만 있는 분류를 뒤에 붙인다.
     */
    fun merge(local: List<MemoKindDef>, remote: List<MemoKindDef>): List<MemoKindDef> {
        val out = LinkedHashMap<String, MemoKindDef>()
        for (def in remote) {
            if (def.builtIn) continue
            out[def.id] = def
        }
        for (def in local) {
            if (def.builtIn) continue
            val prev = out[def.id]
            out[def.id] = when {
                prev == null -> def
                MemoDocument.isAfter(def.updatedAt, prev.updatedAt) -> def
                else -> prev
            }
        }
        return out.values.take(MAX_KINDS)
    }

    /** 문서의 분류 목록과 메모를 함께 읽어 화면에 쓸 분류 목록을 만든다. */
    fun forDocument(doc: JsonValue.Obj?): List<MemoKindDef> {
        val stored = parse(doc)
        return visible(stored, Memos.fromDocument(doc))
    }
}
