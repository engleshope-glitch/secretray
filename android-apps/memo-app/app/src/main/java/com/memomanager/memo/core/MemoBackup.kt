package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * 메모 백업 — JSON 내보내기/가져오기와 사람이 읽는 Markdown 내보내기 (v1.1.0).
 *
 * 파일 모양(JSON)
 * ```json
 * {
 *   "format": "memo-backup",
 *   "version": 1,
 *   "exportedAt": "2026-12-17T04:20:00.000Z",
 *   "memos": [ ... 저장 문서의 memos[] 와 같은 모양 ... ],
 *   "memoKinds": [ ... 사용자가 만든 분류 ... ],
 *   "memoTrash": [ ... 보관함(지운 메모) ... ]
 * }
 * ```
 *
 * 가져오기는 **합치기**다. 이 기기에 없는 메모·분류·보관함 항목만 더하고,
 * 이미 있는 것은 건드리지 않는다(기존 메모를 덮어쓰거나 지우지 않는다).
 * 클라우드 문서(`secretary_state.data`)의 다른 영역(일정·할 일 등)은 이 파일과 무관하다.
 *
 * 모든 함수는 순수 코틀린이라 단위 테스트로 규칙을 고정한다.
 */
object MemoBackup {

    const val FORMAT = "memo-backup"
    const val VERSION = 1

    /** 백업 파일에서 읽은 내용. */
    data class Data(
        val memos: List<Memo>,
        val kinds: List<MemoKindDef>,
        val trash: List<TrashedMemo>,
    )

    /** 지금 데이터에 백업을 합친 결과 — 화면은 더한 개수를 안내에 쓴다. */
    data class MergeResult(
        val memos: List<Memo>,
        val kinds: List<MemoKindDef>,
        val trash: List<TrashedMemo>,
        val addedMemos: Int,
        val skippedMemos: Int,
        val addedKinds: Int,
        val addedTrash: Int,
    ) {
        val changed: Boolean get() = addedMemos > 0 || addedKinds > 0 || addedTrash > 0
    }

    // ------------------------------ 내보내기 ------------------------------

    /** 메모·분류·보관함을 JSON 한 장으로. [now] 는 `exportedAt` 에 적는다. */
    fun export(
        memos: List<Memo>,
        kinds: List<MemoKindDef>,
        trash: List<TrashedMemo>,
        now: String = Memos.nowIso(),
    ): String {
        val memoArr = JsonValue.Arr()
        for (memo in Memos.sort(memos).take(Memos.MAX_COUNT)) memoArr.add(memo.toJson())
        val root = JsonValue.Obj.of(
            "format" to JsonValue.Str(FORMAT),
            "version" to JsonValue.Num(VERSION.toString()),
            "exportedAt" to JsonValue.Str(now),
            Memos.KEY_MEMOS to memoArr,
            MemoKinds.KEY to MemoKinds.toArray(kinds),
            MemoTrash.KEY to MemoTrash.toArray(trash),
        )
        return Json.encode(root)
    }

    /** 백업 JSON → 메모·분류·보관함. 읽을 수 없거나 `memos` 배열이 없으면 null. */
    fun parse(text: String?): Data? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val root = try {
            Json.parse(raw) as? JsonValue.Obj
        } catch (e: Exception) {
            null
        } ?: return null
        val arr = root.arr(Memos.KEY_MEMOS) ?: return null

        val memos = ArrayList<Memo>()
        val seen = HashSet<String>()
        for (item in arr.items) {
            if (memos.size >= Memos.MAX_COUNT) break
            val obj = item as? JsonValue.Obj ?: continue
            val memo = Memos.fromJson(obj) ?: continue
            if (!seen.add(memo.id)) continue
            memos.add(memo)
        }
        return Data(
            memos = Memos.sort(memos),
            kinds = MemoKinds.parse(root),
            trash = MemoTrash.fromDocument(root),
        )
    }

    // ------------------------------ 가져오기(합치기) ------------------------------

    /**
     * 지금 데이터에 백업을 합친다.
     *
     * - **메모** — 이 기기 목록·보관함에 이미 있는 id 는 건너뛴다(같은 메모가 두 줄이 되지 않게).
     *   [Memos.MAX_COUNT] 를 넘는 만큼은 더하지 않는다.
     * - **분류** — 기본 분류·지운 분류·이미 있는 id·같은 이름은 거르고, [MemoKinds.MAX_KINDS] 까지만.
     * - **보관함** — 합친 뒤 목록에 들어간 메모는 빼고, 없는 id 만 [MemoTrash.MAX] 까지 더한다.
     */
    fun merge(
        currentMemos: List<Memo>,
        currentKinds: List<MemoKindDef>,
        currentTrash: List<TrashedMemo>,
        backup: Data,
    ): MergeResult {
        val liveIds = currentMemos.mapTo(HashSet()) { it.id }
        val trashedIds = currentTrash.mapTo(HashSet()) { it.id }

        val addedMemos = ArrayList<Memo>()
        var skipped = 0
        for (memo in backup.memos) {
            if (memo.id in liveIds || memo.id in trashedIds) {
                skipped++
                continue
            }
            if (currentMemos.size + addedMemos.size >= Memos.MAX_COUNT) {
                skipped++
                continue
            }
            liveIds.add(memo.id)
            addedMemos.add(memo)
        }
        val memos = Memos.sort(currentMemos + addedMemos)

        val kinds = ArrayList(currentKinds)
        var addedKinds = 0
        var custom = MemoKinds.customCount(currentKinds)
        for (def in backup.kinds) {
            if (def.builtIn || def.deleted) continue
            if (kinds.any { it.id == def.id }) continue
            if (custom >= MemoKinds.MAX_KINDS) continue
            if (MemoKinds.isDuplicate(def.name, MemoKinds.defaults + kinds, exceptId = def.id)) continue
            kinds.add(def)
            custom++
            addedKinds++
        }

        val mergedLiveIds = memos.mapTo(HashSet()) { it.id }
        val trash = ArrayList(currentTrash)
        var addedTrash = 0
        for (entry in backup.trash) {
            if (entry.id in mergedLiveIds) continue
            if (trash.any { it.id == entry.id }) continue
            if (trash.size >= MemoTrash.MAX) break
            trash.add(entry)
            addedTrash++
        }

        return MergeResult(
            memos = memos,
            kinds = kinds,
            trash = MemoTrash.sorted(trash),
            addedMemos = addedMemos.size,
            skippedMemos = skipped,
            addedKinds = addedKinds,
            addedTrash = addedTrash,
        )
    }

    // ------------------------------ 사람이 읽는 글로 내보내기 ------------------------------

    /**
     * 메모를 **Markdown** 한 장으로. 다른 앱·PC·인쇄에서 바로 읽을 수 있는 모양이다.
     *
     * 📌 고정 메모를 먼저 모으고, 그다음 분류별로 나눈다(분류 순서는 [kinds] 순서).
     * 각 메모는 `### 제목`, 그 아래 `분류 · 적은 날`, 본문 순서다.
     */
    fun markdown(
        memos: List<Memo>,
        kinds: List<MemoKindDef>,
        now: String = Memos.nowIso(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val sorted = Memos.sort(memos).take(Memos.MAX_COUNT)
        val sb = StringBuilder()
        sb.append("# 메모관리 백업\n\n")
        sb.append(dateStamp(now, zone)).append(" 기준 · 메모 ").append(sorted.size)
            .append("개 · 분류 ").append(kinds.size).append("개\n")

        appendSection(sb, "📌 고정", sorted.filter { it.pinned }, kinds)

        val byKind = LinkedHashMap<String, MutableList<Memo>>()
        for (memo in sorted) {
            if (memo.pinned) continue
            byKind.getOrPut(memo.kind) { ArrayList() }.add(memo)
        }
        val order = kinds.map { it.id } + byKind.keys.filter { id -> kinds.none { it.id == id } }
        for (id in order.distinct()) {
            val list = byKind[id] ?: continue
            appendSection(sb, MemoKinds.labelOf(id, kinds), list, kinds)
        }
        return sb.toString()
    }

    private fun appendSection(
        sb: StringBuilder,
        heading: String,
        memos: List<Memo>,
        kinds: List<MemoKindDef>,
    ) {
        if (memos.isEmpty()) return
        sb.append("\n## ").append(heading).append(" (").append(memos.size).append(")\n")
        for (memo in memos) {
            sb.append("\n### ").append(memo.displayTitle.ifBlank { "제목 없는 메모" }).append("\n")
            sb.append(MemoKinds.labelOf(memo.kind, kinds))
                .append(" · ").append(Memos.fullStamp(memo.createdAt)).append("\n")
            val body = memo.summary
            if (body.isNotBlank()) sb.append("\n").append(body).append("\n")
        }
        sb.append("\n")
    }

    /** 백업 파일 이름에 쓸 `2026-12-17`. */
    fun fileStamp(now: String = Memos.nowIso(), zone: ZoneId = ZoneId.systemDefault()): String {
        val millis = Memos.parseMillis(now) ?: System.currentTimeMillis()
        val date = Instant.ofEpochMilli(millis).atZone(zone)
        return String.format(Locale.US, "%04d-%02d-%02d", date.year, date.monthValue, date.dayOfMonth)
    }

    /** 사람이 읽는 `2026.12.17`. */
    private fun dateStamp(now: String, zone: ZoneId): String {
        val millis = Memos.parseMillis(now) ?: System.currentTimeMillis()
        val date = Instant.ofEpochMilli(millis).atZone(zone)
        return String.format(Locale.US, "%04d.%02d.%02d", date.year, date.monthValue, date.dayOfMonth)
    }
}
