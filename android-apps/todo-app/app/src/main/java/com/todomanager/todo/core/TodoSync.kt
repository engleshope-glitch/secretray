package com.todomanager.todo.core

import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue
import com.todomanager.todo.core.json.jsonEquals

/**
 * 할 일 영역만 주고받는 동기화 판단·문서 조립.
 *
 * 일정수첩(v1.9+)은 문서 안을 영역(`events` · `todos` · `notes` · `memos` · `ai` ·
 * `shortcuts` · `settings`)으로 나누고, `meta.domains` 에 영역별 마지막 수정 시각을 둔다.
 * 이 앱은 그중 `todos` 만 읽고 쓴다.
 *
 * 올릴 때는 **원격 문서를 그대로 복사한 뒤 `todos` 와 `meta.domains.todos` 만** 바꾼다.
 * 일정·메모·참고 메모·AI·바로가기·설정 등 다른 영역은 값도 키 순서도 손대지 않는다.
 */
object TodoSync {

    enum class Action {
        /** 원격 할 일이 더 최신 — 내려받기만 한다. */
        PULL,

        /** 이 기기 할 일이 더 최신(또는 원격 줄이 없음) — 원격을 읽어 합쳐 올린다. */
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
     * 어느 쪽 할 일을 남길지 정한다(웹 `sMergeStates` 의 영역 규칙과 같다).
     *
     * - 원격 줄이 없으면 올린다(새로 만든다).
     * - 영역 시각이 더 새로운 쪽이 이긴다. 같으면 이 기기에 아직 안 올린 변경이 있을 때만 이 기기가 이긴다.
     * - 양쪽 다 시각 표시가 없는 예전 저장분이면: 이 기기에만 할 일이 있으면 올리고, 아니면 원격을 따른다.
     */
    fun decide(local: JsonValue.Obj?, remote: JsonValue.Obj?, dirty: Boolean): Decision {
        val localStamp = TodoDocument.ownStamp(local)
        val remoteStamp = TodoDocument.ownStamp(remote)
        if (remote == null) {
            return Decision(Action.PUSH, localStamp, remoteStamp, "remote-missing")
        }
        if (dirty) {
            if (remoteStamp.isNotEmpty() && TodoDocument.isAfter(remoteStamp, localStamp)) {
                return Decision(Action.PULL, localStamp, remoteStamp, "remote-newer")
            }
            return Decision(Action.PUSH, localStamp, remoteStamp, "local-dirty")
        }
        if (localStamp.isEmpty() && remoteStamp.isEmpty()) {
            val localHas = !TodoDocument.hasNoTodos(local)
            val remoteHas = !TodoDocument.hasNoTodos(remote)
            return if (localHas && !remoteHas) {
                Decision(Action.PUSH, localStamp, remoteStamp, "legacy-local-only")
            } else {
                Decision(Action.PULL, localStamp, remoteStamp, "legacy-remote")
            }
        }
        if (remoteStamp.isEmpty()) return Decision(Action.PUSH, localStamp, remoteStamp, "local-stamped")
        if (localStamp.isEmpty()) return Decision(Action.PULL, localStamp, remoteStamp, "remote-stamped")
        if (TodoDocument.isAfter(localStamp, remoteStamp)) {
            return Decision(Action.PUSH, localStamp, remoteStamp, "local-newer")
        }
        if (TodoDocument.isAfter(remoteStamp, localStamp)) {
            return Decision(Action.PULL, localStamp, remoteStamp, "remote-newer")
        }
        return Decision(Action.NONE, localStamp, remoteStamp, "equal")
    }

    /**
     * 원격에 올릴 문서를 만든다.
     *
     * [remote] 의 모든 키·값·순서를 그대로 복사하고, `todos` 와 `meta.domains.todos`
     * (그리고 뒤로 가지 않는 `meta.updatedAt`)만 이 기기 기준으로 바꾼다.
     * [remote] 가 없으면 할 일만 든 최소 문서를 새로 만든다.
     */
    fun buildUpload(
        local: JsonValue.Obj?,
        remote: JsonValue.Obj?,
        stamp: String,
        now: String = stamp,
        trash: List<TrashedTodo>? = null,
    ): JsonValue.Obj {
        val source = remote ?: TodoDocument.empty(now)
        val out = source.deepCopy()
        val arr = JsonValue.Arr()
        for (t in Todos.fromDocument(local).take(Todos.MAX_COUNT)) arr.add(t.toJson())
        out.put(Todos.KEY_TODOS, arr)

        // 분류 목록도 할 일과 같은 영역이다. 이 기기에 적힌 목록이 있을 때만 갈아 끼운다
        // (예전 저장분에는 키가 없으므로, 그때는 원격의 목록을 그대로 둔다).
        if (Categories.hasStored(local)) {
            out.put(Categories.KEY, Categories.toJson(Categories.fromDocument(local)))
        }

        // v1.0.11 보관함 — **이 기기 보관함이 기준**이다(목록 `todos` 와 같은 규칙).
        // 원격 보관함과 합치지 않는다: 다른 기기에서 영구 삭제·전체 비우기한 것이 합치기로 되살아나기 때문이다.
        // (처음 로그인해 원격과 처음 맞물릴 때만 저장소가 합친 목록을 [trash] 로 넘긴다.)
        // 원격에 키가 없고 보관함도 비었으면 키를 새로 만들지 않는다(예전 저장분 그대로).
        val trashOut = trash ?: TodoTrash.fromDocument(local)
        if (trashOut.isNotEmpty() || out.contains(TodoTrash.KEY)) {
            out.put(TodoTrash.KEY, TodoTrash.toArray(trashOut))
        }

        val meta = out.obj("meta")?.deepCopy() ?: JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(now),
            "updatedAt" to JsonValue.Str(now),
        )
        val domains = meta.obj("domains")?.deepCopy() ?: JsonValue.Obj()
        domains.put(TodoDocument.DOMAIN_TODOS, JsonValue.Str(stamp))
        meta.put("domains", domains)
        if (TodoDocument.isAfter(stamp, meta.string("updatedAt"))) {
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
     * 되살아나지 않게). 다만 원격에 `todoTrash` 키가 **아예 없으면** 이 기능을 모르는 앱이
     * 문서를 저장하며 떨어뜨린 것이다. 그때는 이 기기 보관함에서 원격 목록에 없는 것만 되살린다
     * (원격 목록에 있으면 같은 할 일이 목록과 보관함에 겹치므로 버린다).
     */
    fun trashAfterPull(local: JsonValue.Obj?, remote: JsonValue.Obj?): List<TrashedTodo> {
        val remoteTrash = TodoTrash.fromDocument(remote)
        if (remote == null || remote.contains(TodoTrash.KEY)) return remoteTrash
        val kept = TodoTrash.withoutLive(TodoTrash.fromDocument(local), Todos.fromDocument(remote))
        if (kept.isEmpty()) return remoteTrash
        return TodoTrash.merge(remoteTrash, kept)
    }

    /**
     * 원격 할 일에 이 기기 할 일을 "더하기만" 한다(처음 로그인했을 때).
     * 같은 id 는 더 새로운 쪽(같으면 이 기기)을 남기고, 원격에 없는 할 일만 뒤에 붙인다.
     * 원격에 있던 할 일을 지우지는 않으므로 클라우드 데이터를 덮어쓰지 않는다.
     */
    fun mergeNewItems(remote: List<Todo>, local: List<Todo>): List<Todo> {
        val out = remote.toMutableList()
        for (todo in local) {
            val index = out.indexOfFirst { it.id == todo.id }
            when {
                index < 0 -> out.add(todo)
                else -> out[index] = todo
            }
        }
        return if (out.size > Todos.MAX_COUNT) out.take(Todos.MAX_COUNT) else out
    }

    /**
     * 올릴 문서가 원격의 다른 영역을 그대로 담고 있는지 확인해, 바뀐 곳의 이름을 돌려준다.
     * 비어 있으면 다른 영역은 하나도 바뀌지 않았다는 뜻이다.
     */
    fun changedOtherDomains(remote: JsonValue.Obj?, uploaded: JsonValue.Obj?): List<String> {
        if (remote == null || uploaded == null) return emptyList()
        val changed = ArrayList<String>()
        for (key in remote.keys) {
            if (key == Todos.KEY_TODOS || key == Categories.KEY || key == "meta") continue
            if (key == TodoTrash.KEY) continue
            if (!jsonEquals(remote[key], uploaded[key])) changed.add(key)
        }
        val remoteDomains = remote.obj("meta")?.obj("domains")
        val upDomains = uploaded.obj("meta")?.obj("domains")
        if (remoteDomains != null) {
            for (key in remoteDomains.keys) {
                if (key == TodoDocument.DOMAIN_TODOS) continue
                if (!jsonEquals(remoteDomains[key], upDomains?.get(key))) changed.add("meta.domains.$key")
            }
        }
        return changed
    }

    /** [uploaded] 가 [remote] 의 다른 영역을 그대로 담고 있는가. */
    fun keepsOtherDomains(remote: JsonValue.Obj?, uploaded: JsonValue.Obj?): Boolean =
        changedOtherDomains(remote, uploaded).isEmpty()

    /**
     * 할 일·문서 시각을 뺀 나머지 영역의 지문(키 + 값의 직렬화).
     * "1바이트도 바뀌지 않았는지"를 문자열로 비교할 때 쓴다.
     */
    fun otherDomainsFingerprint(doc: JsonValue.Obj?): String {
        if (doc == null) return ""
        val sb = StringBuilder()
        for ((k, v) in doc.entries) {
            if (k == Todos.KEY_TODOS || k == Categories.KEY || k == "meta") continue
            if (k == TodoTrash.KEY) continue
            sb.append(k).append('=').append(Json.encode(v)).append('\n')
        }
        doc.obj("meta")?.obj("domains")?.let { d ->
            for ((k, v) in d.entries) {
                if (k == TodoDocument.DOMAIN_TODOS) continue
                sb.append("meta.domains.").append(k).append('=').append(Json.encode(v)).append('\n')
            }
        }
        return sb.toString()
    }
}
