package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue
import com.calendarmanager.calendar.core.json.jsonEquals

/**
 * 일정 영역만 주고받는 동기화 판단·문서 조립.
 *
 * 일정수첩(v1.9+)은 문서 안을 영역(`events` · `todos` · `notes` · `memos` · `ai` ·
 * `shortcuts` · `settings`)으로 나누고 `meta.domains` 에 영역별 마지막 수정 시각을 둔다.
 * 이 앱은 그중 `events` 만 읽고 쓴다.
 *
 * 올릴 때는 **원격 문서를 그대로 복사한 뒤 `events` 와 `meta.domains.events` 만** 바꾼다.
 * 다른 영역은 값도 키 순서도 손대지 않는다(문자 단위로 같은지 테스트로 확인한다).
 */
object EventSync {

    enum class Action {
        /** 원격 일정이 더 최신 — 내려받기만 한다. */
        PULL,

        /** 이 기기 일정이 더 최신(또는 원격 줄이 없음) — 원격을 읽어 합쳐 올린다. */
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
     * 어느 쪽 일정을 남길지 정한다(웹 `sMergeStates` 의 영역 규칙과 같다).
     *
     * - 원격 줄이 없으면 올린다(새로 만든다).
     * - 영역 시각이 더 새로운 쪽이 이긴다. 같으면 이 기기에 아직 안 올린 변경이 있을 때만 이 기기가 이긴다.
     * - 양쪽 다 시각 표시가 없는 예전 저장분이면: 이 기기에만 일정이 있으면 올리고, 아니면 원격을 따른다.
     */
    fun decide(local: JsonValue.Obj?, remote: JsonValue.Obj?, dirty: Boolean): Decision {
        val localStamp = EventDocument.ownStamp(local)
        val remoteStamp = EventDocument.ownStamp(remote)
        if (remote == null) {
            return Decision(Action.PUSH, localStamp, remoteStamp, "remote-missing")
        }
        if (dirty) {
            if (remoteStamp.isNotEmpty() && EventDocument.isAfter(remoteStamp, localStamp)) {
                return Decision(Action.PULL, localStamp, remoteStamp, "remote-newer")
            }
            return Decision(Action.PUSH, localStamp, remoteStamp, "local-dirty")
        }
        if (localStamp.isEmpty() && remoteStamp.isEmpty()) {
            val localHas = !EventDocument.hasNoEvents(local)
            val remoteHas = !EventDocument.hasNoEvents(remote)
            return if (localHas && !remoteHas) {
                Decision(Action.PUSH, localStamp, remoteStamp, "legacy-local-only")
            } else {
                Decision(Action.PULL, localStamp, remoteStamp, "legacy-remote")
            }
        }
        if (remoteStamp.isEmpty()) return Decision(Action.PUSH, localStamp, remoteStamp, "local-stamped")
        if (localStamp.isEmpty()) return Decision(Action.PULL, localStamp, remoteStamp, "remote-stamped")
        if (EventDocument.isAfter(localStamp, remoteStamp)) {
            return Decision(Action.PUSH, localStamp, remoteStamp, "local-newer")
        }
        if (EventDocument.isAfter(remoteStamp, localStamp)) {
            return Decision(Action.PULL, localStamp, remoteStamp, "remote-newer")
        }
        return Decision(Action.NONE, localStamp, remoteStamp, "equal")
    }

    /**
     * 원격에 올릴 문서를 만든다.
     *
     * [remote] 의 모든 키·값·순서를 그대로 복사하고, `events`·`eventCategories` 와
     * `meta.domains.events` (그리고 뒤로 가지 않는 `meta.updatedAt`)만 이 기기 기준으로 바꾼다.
     * [remote] 가 없으면 일정만 든 최소 문서를 새로 만든다.
     */
    fun buildUpload(
        local: JsonValue.Obj?,
        remote: JsonValue.Obj?,
        stamp: String,
        now: String = stamp,
    ): JsonValue.Obj {
        val source = remote ?: EventDocument.empty(now)
        val out = source.deepCopy()
        val arr = JsonValue.Arr()
        for (e in Events.fromDocument(local).take(Events.MAX_COUNT)) arr.add(e.toJson())
        out.put(Events.KEY_EVENTS, arr)
        // 분류 목록도 같은 영역으로 올린다 — 원격에 없으면(구버전 저장분) 이 기기 목록을 쓴다.
        out.put(Categories.KEY, Categories.toJson(Categories.mergeDocuments(local, remote)))

        val meta = out.obj("meta")?.deepCopy() ?: JsonValue.Obj.of(
            "createdAt" to JsonValue.Str(now),
            "updatedAt" to JsonValue.Str(now),
        )
        val domains = meta.obj("domains")?.deepCopy() ?: JsonValue.Obj()
        domains.put(EventDocument.DOMAIN_EVENTS, JsonValue.Str(stamp))
        meta.put("domains", domains)
        if (EventDocument.isAfter(stamp, meta.string("updatedAt"))) {
            meta.put("updatedAt", JsonValue.Str(stamp))
        }
        out.put("meta", meta)
        return out
    }

    /**
     * 내려받은 원격 문서를 이 기기의 문서로 삼는다(그대로 복사).
     *
     * 다만 `eventCategories` 가 원격에 없으면(구버전 앱·웹이 저장) 이 기기의 분류 목록을 그대로 둔다.
     * 있으면 [Categories.merge] 로 합쳐, 이 기기에서 지운 분류(tombstone)가 되살아나지 않게 한다.
     */
    fun adoptRemote(remote: JsonValue.Obj, local: JsonValue.Obj? = null): JsonValue.Obj {
        val out = remote.deepCopy()
        if (Categories.hasStored(remote) || Categories.hasStored(local)) {
            val merged = Categories.merge(Categories.stored(local), Categories.stored(remote))
            out.put(Categories.KEY, Categories.toJson(merged))
        }
        return out
    }

    /**
     * 원격 일정에 이 기기 일정을 "더하기만" 한다(처음 로그인했을 때).
     * 같은 id 는 이 기기 것을 남기고, 원격에 없는 일정만 뒤에 붙인다.
     * 원격 일정을 지우지는 않으므로 클라우드 데이터를 덮어쓰지 않는다.
     */
    fun mergeNewEvents(remote: List<Event>, local: List<Event>): List<Event> {
        val out = remote.toMutableList()
        for (event in local) {
            val index = out.indexOfFirst { it.id == event.id }
            if (index < 0) out.add(event) else out[index] = event
        }
        return if (out.size > Events.MAX_COUNT) out.take(Events.MAX_COUNT) else out
    }

    /**
     * 올릴 문서가 원격의 다른 영역을 그대로 담고 있는지 확인해, 바뀐 곳의 이름을 돌려준다.
     * 비어 있으면 다른 영역은 하나도 바뀌지 않았다는 뜻이다.
     * (`events`·`eventCategories` 는 이 앱이 책임지는 같은 영역이라 세지 않는다.)
     */
    fun changedOtherDomains(remote: JsonValue.Obj?, uploaded: JsonValue.Obj?): List<String> {
        if (remote == null || uploaded == null) return emptyList()
        val changed = ArrayList<String>()
        for (key in remote.keys) {
            if (key == Events.KEY_EVENTS || key == Categories.KEY || key == "meta") continue
            if (!jsonEquals(remote[key], uploaded[key])) changed.add(key)
        }
        val remoteDomains = remote.obj("meta")?.obj("domains")
        val upDomains = uploaded.obj("meta")?.obj("domains")
        if (remoteDomains != null) {
            for (key in remoteDomains.keys) {
                if (key == EventDocument.DOMAIN_EVENTS) continue
                if (!jsonEquals(remoteDomains[key], upDomains?.get(key))) changed.add("meta.domains.$key")
            }
        }
        return changed
    }

    fun keepsOtherDomains(remote: JsonValue.Obj?, uploaded: JsonValue.Obj?): Boolean =
        changedOtherDomains(remote, uploaded).isEmpty()

    /**
     * 일정·문서 시각을 뺀 나머지 영역의 지문(키 + 값의 직렬화).
     * "1바이트도 바뀌지 않았는지"를 문자열로 비교할 때 쓴다.
     */
    fun otherDomainsFingerprint(doc: JsonValue.Obj?): String {
        if (doc == null) return ""
        val sb = StringBuilder()
        for ((k, v) in doc.entries) {
            if (k == Events.KEY_EVENTS || k == Categories.KEY || k == "meta") continue
            sb.append(k).append('=').append(Json.encode(v)).append('\n')
        }
        doc.obj("meta")?.obj("domains")?.let { d ->
            for ((k, v) in d.entries) {
                if (k == EventDocument.DOMAIN_EVENTS) continue
                sb.append("meta.domains.").append(k).append('=').append(Json.encode(v)).append('\n')
            }
        }
        return sb.toString()
    }
}
