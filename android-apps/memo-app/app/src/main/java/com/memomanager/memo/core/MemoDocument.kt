package com.memomanager.memo.core

import com.memomanager.memo.core.json.JsonValue

/**
 * `secretary_state.data`(jsonb) 문서를 다루는 순수 함수들.
 *
 * 문서는 일정수첩의 저장 모양을 그대로 쓴다.
 *
 * ```json
 * {
 *   "version": 1,
 *   "meta": { "createdAt": "...", "updatedAt": "...", "domains": { "events": "...", "memos": "..." } },
 *   "events": [...], "todos": [...], "notes": ...,
 *   "memos": [ { "id": "mm_...", "text": "...", "color": "yellow", "kind": "work",
 *                "pinned": false, "createdAt": "...", "updatedAt": "..." } ],
 *   "memoTrash": [ { "id": "mm_...", "text": "...", ... , "deletedAt": "..." } ],
 *   "ai": [...], "shortcuts": [...], "settings": { ... }
 * }
 * ```
 *
 * 이 앱은 `memos` 영역만 책임진다. 문서를 고칠 때는 언제나
 * **원격 문서를 깊은 복사한 뒤 `memos`(과 그 영역의 시각 표시, v1.0.7 의
 * 맞춤 분류 목록 `memoKinds`, v1.0.12 의 보관함 `memoTrash`)만 바꾼다.**
 * 다른 영역은 값도 키 순서도 그대로 남는다.
 *
 * v1.0.12 — 보관함(`memoTrash`)은 `memos` 와 **같은 영역**이다. 따로 `meta.domains` 시각을
 * 만들지 않고 `meta.domains.memos` 하나로 함께 오간다(지우기·복구가 같은 시각으로 기록된다).
 * 보관함 쓰기는 [MemoTrash.put] 이 맡는다.
 */
object MemoDocument {

    const val DOMAIN_MEMOS = "memos"

    fun empty(now: String): JsonValue.Obj = JsonValue.Obj.of(
        "version" to JsonValue.Num("1"),
        "meta" to JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(now),
            "updatedAt" to JsonValue.Str(now),
        ),
        DOMAIN_MEMOS to JsonValue.Arr(),
    )

    /** `meta.domains[key]` 에 실제로 적힌 시각(없으면 ""). 문서 시각으로 대신하지 않는다. */
    fun ownStamp(doc: JsonValue.Obj?, key: String = DOMAIN_MEMOS): String {
        val raw = doc?.obj("meta")?.obj("domains")?.string(key)
        return raw?.takeIf { Memos.parseMillis(it) != null } ?: ""
    }

    /** 그 영역의 기준 시각 — 표시가 없으면 문서 수정 시각(예전 저장분과 같은 기준). */
    fun effectiveStamp(doc: JsonValue.Obj?, key: String = DOMAIN_MEMOS): String {
        val own = ownStamp(doc, key)
        if (own.isNotEmpty()) return own
        return doc?.obj("meta")?.string("updatedAt").orEmpty()
    }

    fun updatedAt(doc: JsonValue.Obj?): String = doc?.obj("meta")?.string("updatedAt").orEmpty()

    /** a 가 b 보다 뒤인가(읽을 수 없으면 문자열 비교). */
    fun isAfter(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank()) return false
        if (b.isNullOrBlank()) return true
        val am = Memos.parseMillis(a)
        val bm = Memos.parseMillis(b)
        return if (am != null && bm != null) am > bm else a > b
    }

    /**
     * 문서에 메모 목록을 써 넣은 새 문서를 만든다(원본은 건드리지 않는다).
     *
     * - [doc] 의 다른 키·값·키 순서는 그대로.
     * - `memos` 만 [memos] 로 바꾼다(최대 300개).
     * - [kinds] 를 주면 맞춤 분류 목록(`memoKinds`)도 그 값으로 쓴다(삭제 표시 포함).
     *   `null` 이면 문서에 있던 `memoKinds` 를 그대로 둔다.
     * - `meta.domains.memos` 를 [stamp] 로 표시한다. 다른 영역의 시각은 그대로.
     * - `meta.updatedAt` 은 뒤로 가지 않게만 올린다.
     */
    fun withMemos(
        doc: JsonValue.Obj?,
        memos: List<Memo>,
        stamp: String,
        kinds: List<MemoKindDef>? = null,
        now: String = stamp,
    ): JsonValue.Obj {
        val out = doc?.deepCopy() ?: empty(now)
        val arr = JsonValue.Arr()
        for (m in memos.take(Memos.MAX_COUNT)) arr.add(m.toJson())
        out.put(DOMAIN_MEMOS, arr)
        if (kinds != null) {
            val custom = kinds.filter { !it.builtIn }
            if (custom.isEmpty() && !out.contains(MemoKinds.KEY)) {
                // 맞춤 분류가 없으면 키를 만들지 않는다(예전 저장분에 빈 키를 더하지 않음).
            } else {
                out.put(MemoKinds.KEY, MemoKinds.toArray(custom))
            }
        }

        val meta = out.obj("meta")?.deepCopy() ?: JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(now),
            "updatedAt" to JsonValue.Str(now),
        )
        val domains = meta.obj("domains")?.deepCopy() ?: JsonValue.Obj()
        domains.put(DOMAIN_MEMOS, JsonValue.Str(stamp))
        meta.put("domains", domains)
        if (isAfter(stamp, meta.string("updatedAt"))) meta.put("updatedAt", JsonValue.Str(stamp))
        out.put("meta", meta)
        return out
    }

    /** 메모를 고쳤다고 표시한 새 문서(메모 목록도 함께 정리해 넣는다). */
    fun touchMemos(
        doc: JsonValue.Obj?,
        memos: List<Memo>,
        stamp: String,
        kinds: List<MemoKindDef>? = null,
    ): JsonValue.Obj = withMemos(doc, memos, stamp, kinds)

    /** 메모가 하나도 없는 문서인가(첫 설치에서 원격을 받아야 하는지 판단). */
    fun hasNoMemos(doc: JsonValue.Obj?): Boolean = Memos.fromDocument(doc).isEmpty()
}
