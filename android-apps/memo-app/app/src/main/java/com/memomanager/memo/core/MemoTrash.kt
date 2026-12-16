package com.memomanager.memo.core

import com.memomanager.memo.core.json.JsonValue

/**
 * 보관함(휴지통)에 들어간 메모 한 건 — 메모 자체와 **지운 시각**([deletedAt])을 함께 남긴다.
 *
 * 저장 문서에서 `memos[]` 와 나란히 놓이는 `memoTrash[]` 의 원소다.
 * 메모의 필드·키 순서는 `memos[]` 와 같고, 끝에 `deletedAt` 만 덧붙인다.
 */
data class TrashedMemo(
    val memo: Memo,
    val deletedAt: String,
) {
    val id: String get() = memo.id

    /** 저장 문서 원소 — 메모와 같은 모양 + `deletedAt`. */
    fun toJson(): JsonValue.Obj = memo.toJson().put("deletedAt", JsonValue.Str(deletedAt))
}

/**
 * 보관함(휴지통) 영역 — `secretary_state.data.memoTrash`.
 *
 * v1.0.12 부터 메모를 지우면 목록(`memos[]`)에서 빼지 않고 여기로 옮긴다. 그래서
 * - 앱 목록·검색·홈 화면 위젯은 `memos[]` 만 읽으므로 지운 메모가 **보이지 않고**,
 * - `memoTrash[]` 는 같은 메모 영역의 일부라 `meta.domains.memos` 시각 하나로 함께 동기화된다.
 *   (새 영역 시각 키를 만들지 않는다 — 일정수첩 `meta.domains` 는 아는 영역만 남기기 때문.)
 *
 * 일정수첩(웹)은 이 키를 아직 모르므로 문서를 저장할 때 `memoTrash` 를 떨어뜨린다.
 * 그래서 [MemoSync.trashAfterPull] 이 "원격에 키가 없으면 이 기기 보관함을 살린다"로 받아 낸다.
 */
object MemoTrash {

    /** 저장 문서의 키 이름. */
    const val KEY = "memoTrash"

    /** 보관함에 둘 수 있는 최대 개수(메모 목록과 같은 한도). 넘치면 오래된 것부터 버린다. */
    const val MAX = Memos.MAX_COUNT

    /** 문서에서 읽은 보관함(최근에 지운 것이 먼저). 잘못된 원소·중복 id 는 건너뛴다. */
    fun fromDocument(doc: JsonValue.Obj?): List<TrashedMemo> {
        val arr = doc?.arr(KEY) ?: return emptyList()
        val out = ArrayList<TrashedMemo>(arr.size)
        val seen = HashSet<String>()
        for (item in arr.items) {
            if (out.size >= MAX) break
            val obj = item as? JsonValue.Obj ?: continue
            val memo = Memos.fromJson(obj) ?: continue
            if (!seen.add(memo.id)) continue
            val deletedAt = Memos.isoOr(obj.string("deletedAt"), memo.updatedAt)
            out.add(TrashedMemo(memo, deletedAt))
        }
        return sorted(out)
    }

    fun toArray(list: List<TrashedMemo>): JsonValue.Arr {
        val arr = JsonValue.Arr()
        for (entry in sorted(list).take(MAX)) arr.add(entry.toJson())
        return arr
    }

    /**
     * 문서에 보관함을 써 넣은 새 문서(원본은 건드리지 않는다).
     *
     * 다른 키·값·키 순서는 그대로 두고 `memoTrash` 만 바꾼다. 빈 목록이면 `[]` 로 남긴다 —
     * "보관함을 비웠다"는 사실이 클라우드까지 가야 다른 기기에서도 되살아나지 않는다.
     */
    fun put(doc: JsonValue.Obj?, list: List<TrashedMemo>): JsonValue.Obj {
        val out = doc?.deepCopy() ?: JsonValue.Obj.of(
            "version" to JsonValue.Num("1"),
            "meta" to JsonValue.Obj(),
        )
        out.put(KEY, toArray(list))
        return out
    }

    /** 최근에 지운 것이 먼저. 지운 시각이 같으면 id 내림차순(새 메모가 위). */
    fun sorted(list: List<TrashedMemo>): List<TrashedMemo> = list.sortedWith(
        compareByDescending<TrashedMemo> { Memos.parseMillis(it.deletedAt) ?: 0L }
            .thenByDescending { it.deletedAt }
            .thenByDescending { it.id },
    )

    /**
     * 보관함에 한 건 더한다. 같은 id 가 이미 있으면 지운 시각만 새 값으로 바꾼다
     * (같은 메모를 두 번 지워도 두 줄이 되지 않는다).
     */
    fun add(list: List<TrashedMemo>, memo: Memo, deletedAt: String): List<TrashedMemo> {
        val next = list.filterNot { it.id == memo.id } + TrashedMemo(memo, deletedAt)
        return sorted(next).take(MAX)
    }

    fun remove(list: List<TrashedMemo>, id: String): List<TrashedMemo> = list.filterNot { it.id == id }

    fun find(list: List<TrashedMemo>, id: String): TrashedMemo? = list.firstOrNull { it.id == id }

    /** 보관함에 있는 id 들. */
    fun ids(list: List<TrashedMemo>): Set<String> = list.mapTo(LinkedHashSet()) { it.id }

    /**
     * 두 보관함을 id 로 합친다(올릴 문서 만들 때).
     *
     * 같은 id 는 **더 늦게 지운 쪽**을 남기고, 한쪽에만 있는 항목은 그대로 살린다.
     * 어느 기기에서 지웠든 보관함에서 사라지지 않게 하기 위해서다.
     */
    fun merge(a: List<TrashedMemo>, b: List<TrashedMemo>): List<TrashedMemo> {
        val byId = LinkedHashMap<String, TrashedMemo>()
        for (entry in a + b) {
            val current = byId[entry.id]
            if (current == null) {
                byId[entry.id] = entry
                continue
            }
            if (MemoDocument.isAfter(entry.deletedAt, current.deletedAt)) byId[entry.id] = entry
        }
        return sorted(byId.values.toList()).take(MAX)
    }

    /**
     * 목록에 다시 들어간 메모는 보관함에서 뺀다(같은 메모가 양쪽에 있으면 안 된다).
     * 내려받은 원격 문서의 목록과 보관함이 어긋났을 때의 안전장치다.
     */
    fun withoutLive(list: List<TrashedMemo>, live: List<Memo>): List<TrashedMemo> {
        if (list.isEmpty() || live.isEmpty()) return list
        val liveIds = live.mapTo(HashSet()) { it.id }
        return list.filterNot { it.id in liveIds }
    }

    /** 지운 지 얼마나 됐는지 — `오늘 14:03` 처럼 사람이 읽는 표기. */
    fun deletedLabel(
        deletedAt: String?,
        nowMillis: Long = System.currentTimeMillis(),
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): String = Memos.friendlyTime(deletedAt, nowMillis, zone)
}
