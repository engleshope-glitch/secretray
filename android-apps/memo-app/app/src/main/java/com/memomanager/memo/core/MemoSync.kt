package com.memomanager.memo.core

import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue
import com.memomanager.memo.core.json.jsonEquals

/**
 * 메모 영역만 주고받는 동기화 판단·문서 조립.
 *
 * 일정수첩(v1.9+)은 문서 안을 영역(`events` · `todos` · `notes` · `memos` · `ai` ·
 * `shortcuts` · `settings`)으로 나누고, `meta.domains` 에 영역별 마지막 수정 시각을 둔다.
 * 이 앱은 그중 `memos` 만 읽고 쓴다.
 *
 * 올릴 때는 **원격 문서를 그대로 복사한 뒤 `memos` 와 `meta.domains.memos` 만** 바꾼다.
 * 일정·할 일·참고 메모·AI·바로가기·설정 등 다른 영역은 값도 키 순서도 손대지 않는다.
 */
object MemoSync {

    enum class Action {
        /** 원격 메모가 더 최신 — 내려받기만 한다. */
        PULL,

        /** 이 기기 메모가 더 최신(또는 원격 줄이 없음) — 원격을 읽어 합쳐 올린다. */
        PUSH,

        /** 양쪽 시각이 같고 이 기기에 올릴 변경이 없음. */
        NONE,
    }

    data class Decision(
        val action: Action,
        val localStamp: String,
        val remoteStamp: String,
        val reason: String,
    )

    /**
     * 어느 쪽 메모를 남길지 정한다(웹 `sMergeStates` 의 영역 규칙과 같다).
     *
     * - 원격 줄이 없으면 올린다(새로 만든다).
     * - 영역 시각이 더 새로운 쪽이 이긴다. 같으면 이 기기에 아직 안 올린 변경이 있을 때만 이 기기가 이긴다.
     * - 양쪽 다 시각 표시가 없는 예전 저장분이면: 이 기기에만 메모가 있으면 올리고, 아니면 원격을 따른다.
     */
    fun decide(local: JsonValue.Obj?, remote: JsonValue.Obj?, dirty: Boolean): Decision {
        val localStamp = MemoDocument.ownStamp(local)
        val remoteStamp = MemoDocument.ownStamp(remote)
        if (remote == null) {
            return Decision(Action.PUSH, localStamp, remoteStamp, "remote-missing")
        }
        if (dirty) {
            if (remoteStamp.isNotEmpty() && MemoDocument.isAfter(remoteStamp, localStamp)) {
                return Decision(Action.PULL, localStamp, remoteStamp, "remote-newer")
            }
            return Decision(Action.PUSH, localStamp, remoteStamp, "local-dirty")
        }
        if (localStamp.isEmpty() && remoteStamp.isEmpty()) {
            val localHas = !MemoDocument.hasNoMemos(local)
            val remoteHas = !MemoDocument.hasNoMemos(remote)
            return if (localHas && !remoteHas) {
                Decision(Action.PUSH, localStamp, remoteStamp, "legacy-local-only")
            } else {
                Decision(Action.PULL, localStamp, remoteStamp, "legacy-remote")
            }
        }
        if (remoteStamp.isEmpty()) return Decision(Action.PUSH, localStamp, remoteStamp, "local-stamped")
        if (localStamp.isEmpty()) return Decision(Action.PULL, localStamp, remoteStamp, "remote-stamped")
        if (MemoDocument.isAfter(localStamp, remoteStamp)) {
            return Decision(Action.PUSH, localStamp, remoteStamp, "local-newer")
        }
        if (MemoDocument.isAfter(remoteStamp, localStamp)) {
            return Decision(Action.PULL, localStamp, remoteStamp, "remote-newer")
        }
        return Decision(Action.NONE, localStamp, remoteStamp, "equal")
    }

    /**
     * 원격에 올릴 문서를 만든다.
     *
     * [remote] 의 모든 키·값·순서를 그대로 복사하고, `memos` 와 `meta.domains.memos`
     * (그리고 뒤로 가지 않는 `meta.updatedAt`)만 이 기기 기준으로 바꾼다.
     * [remote] 가 없으면 메모만 든 최소 문서를 새로 만든다.
     */
    fun buildUpload(
        local: JsonValue.Obj?,
        remote: JsonValue.Obj?,
        stamp: String,
        now: String = stamp,
        trash: List<TrashedMemo>? = null,
    ): JsonValue.Obj {
        val source = remote ?: MemoDocument.empty(now)
        val out = source.deepCopy()
        val arr = JsonValue.Arr()
        for (m in Memos.fromDocument(local).take(Memos.MAX_COUNT)) arr.add(m.toJson())
        out.put(Memos.KEY_MEMOS, arr)

        // v1.0.7 맞춤 분류 목록 — 이 기기 목록과 원격 목록을 id 로 합쳐 올린다.
        // (이 기기가 아직 원격 분류를 받기 전에 올려도 다른 기기의 분류를 지우지 않는다.)
        val kinds = MemoKinds.merge(
            MemoKinds.parse(local),
            MemoKinds.parse(remote),
        )
        if (kinds.isNotEmpty() || out.contains(MemoKinds.KEY)) {
            out.put(MemoKinds.KEY, MemoKinds.toArray(kinds))
        }

        // v1.0.12 보관함 — **이 기기 보관함이 기준**이다(목록 `memos` 와 같은 규칙).
        // 원격 보관함과 합치지 않는다: 다른 기기에서 영구 삭제·전체 비우기한 것이 합치기로 되살아나기 때문이다.
        // (처음 로그인해 원격과 처음 맞물릴 때만 저장소가 합친 목록을 [trash] 로 넘긴다.)
        // 원격에 키가 없고 보관함도 비었으면 키를 새로 만들지 않는다(예전 저장분 그대로).
        val trashOut = trash ?: MemoTrash.fromDocument(local)
        if (trashOut.isNotEmpty() || out.contains(MemoTrash.KEY)) {
            out.put(MemoTrash.KEY, MemoTrash.toArray(trashOut))
        }

        val meta = out.obj("meta")?.deepCopy() ?: JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(now),
            "updatedAt" to JsonValue.Str(now),
        )
        val domains = meta.obj("domains")?.deepCopy() ?: JsonValue.Obj()
        domains.put(MemoDocument.DOMAIN_MEMOS, JsonValue.Str(stamp))
        meta.put("domains", domains)
        if (MemoDocument.isAfter(stamp, meta.string("updatedAt"))) {
            meta.put("updatedAt", JsonValue.Str(stamp))
        }
        out.put("meta", meta)
        return out
    }

    /** 내려받은 원격 문서를 이 기기의 문서로 삼는다(그대로 복사). */
    fun adoptRemote(remote: JsonValue.Obj): JsonValue.Obj = remote.deepCopy()

    /**
     * 내려받은 뒤 이 기기가 들 보관함.
     *
     * 원칙은 **원격이 이긴다** — 원격 보관함에 있는 그대로 쓴다(다른 기기에서 영구 삭제한 것이
     * 되살아나지 않게). 다만 원격에 `memoTrash` 키가 **아예 없으면** 이 기능을 모르는 앱이
     * 문서를 저장하며 떨어뜨린 것이다. 그때는 이 기기 보관함에서 원격 목록에 없는 것만 되살린다
     * (원격 목록에 있으면 같은 메모가 목록과 보관함에 겹치므로 버린다).
     */
    fun trashAfterPull(local: JsonValue.Obj?, remote: JsonValue.Obj?): List<TrashedMemo> {
        val remoteTrash = MemoTrash.fromDocument(remote)
        if (remote == null || remote.contains(MemoTrash.KEY)) return remoteTrash
        val kept = MemoTrash.withoutLive(MemoTrash.fromDocument(local), Memos.fromDocument(remote))
        if (kept.isEmpty()) return remoteTrash
        return MemoTrash.merge(remoteTrash, kept)
    }

    /**
     * 원격 메모에 이 기기 메모를 "더하기만" 한다(처음 로그인했을 때).
     * 같은 id 는 더 새로운 쪽을 남기고, 원격에 없는 메모만 뒤에 붙인다.
     * 원격에 있던 메모를 지우지는 않으므로 클라우드 데이터를 덮어쓰지 않는다.
     */
    fun mergeNewItems(remote: List<Memo>, local: List<Memo>): List<Memo> {
        val out = remote.toMutableList()
        for (memo in local) {
            val index = out.indexOfFirst { it.id == memo.id }
            when {
                index < 0 -> out.add(memo)
                MemoDocument.isAfter(memo.updatedAt, out[index].updatedAt) -> out[index] = memo
            }
        }
        return if (out.size > Memos.MAX_COUNT) out.take(Memos.MAX_COUNT) else out
    }

    /**
     * 올릴 문서가 원격의 다른 영역을 그대로 담고 있는지 확인해, 바뀐 곳의 이름을 돌려준다.
     * 비어 있으면 다른 영역은 하나도 바뀌지 않았다는 뜻이다.
     */
    fun changedOtherDomains(remote: JsonValue.Obj?, uploaded: JsonValue.Obj?): List<String> {
        if (remote == null || uploaded == null) return emptyList()
        val changed = ArrayList<String>()
        for (key in remote.keys) {
            if (key == Memos.KEY_MEMOS || key == "meta" || key == MemoKinds.KEY) continue
            if (key == MemoTrash.KEY) continue
            if (!jsonEquals(remote[key], uploaded[key])) changed.add(key)
        }
        val remoteDomains = remote.obj("meta")?.obj("domains")
        val upDomains = uploaded.obj("meta")?.obj("domains")
        if (remoteDomains != null) {
            for (key in remoteDomains.keys) {
                if (key == MemoDocument.DOMAIN_MEMOS) continue
                if (!jsonEquals(remoteDomains[key], upDomains?.get(key))) changed.add("meta.domains.$key")
            }
        }
        return changed
    }

    /** [uploaded] 가 [remote] 의 다른 영역을 그대로 담고 있는가. */
    fun keepsOtherDomains(remote: JsonValue.Obj?, uploaded: JsonValue.Obj?): Boolean =
        changedOtherDomains(remote, uploaded).isEmpty()

    /**
     * 메모·문서 시각을 뺀 나머지 영역의 지문(키 + 값의 직렬화).
     * "1바이트도 바뀌지 않았는지"를 문자열로 비교할 때 쓴다.
     */
    fun otherDomainsFingerprint(doc: JsonValue.Obj?): String {
        if (doc == null) return ""
        val sb = StringBuilder()
        for ((k, v) in doc.entries) {
            if (k == Memos.KEY_MEMOS || k == "meta" || k == MemoKinds.KEY) continue
            if (k == MemoTrash.KEY) continue
            sb.append(k).append('=').append(Json.encode(v)).append('\n')
        }
        doc.obj("meta")?.obj("domains")?.let { d ->
            for ((k, v) in d.entries) {
                if (k == MemoDocument.DOMAIN_MEMOS) continue
                sb.append("meta.domains.").append(k).append('=').append(Json.encode(v)).append('\n')
            }
        }
        return sb.toString()
    }
}
