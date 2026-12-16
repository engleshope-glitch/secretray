package com.memomanager.memo.core

import com.memomanager.memo.core.json.JsonValue

/**
 * 로그인했을 때 **어느 문서로 시작할지** 정한다(계정별 분리).
 *
 * - 이 기기에 그 계정의 문서가 이미 있으면 그것을 쓴다(다른 계정의 메모가 섞이지 않는다).
 * - 처음 로그인한 계정이면 빈 문서로 시작하되, 로그아웃 상태에서 이 기기에 적어 둔 메모가
 *   있으면 그 메모를 씨앗으로 삼아 계정에 합친다(원격 메모는 지우지 않고 더하기만 한다).
 * - 둘 다 없으면 빈 문서로 시작한다.
 */
object MemoSessionSeed {

    data class Seed(
        /** 로그인 직후 화면이 들고 있을 문서. */
        val doc: JsonValue.Obj,
        /** 원격과 처음 맞물릴 때 이 기기 메모를 더하기만 할지(원격 메모는 그대로 둔다). */
        val mergeDevice: Boolean,
    )

    fun forLogin(accountDoc: JsonValue.Obj?, deviceDoc: JsonValue.Obj?, now: String): Seed {
        if (accountDoc != null) return Seed(accountDoc, false)
        val deviceMemos = Memos.fromDocument(deviceDoc)
        val deviceKinds = MemoKinds.parse(deviceDoc)
        // v1.0.12 — 로그아웃 상태에서 지운 메모(보관함)도 함께 옮긴다.
        val deviceTrash = MemoTrash.fromDocument(deviceDoc)
        if (deviceMemos.isEmpty() && deviceKinds.isEmpty() && deviceTrash.isEmpty()) {
            return Seed(MemoDocument.empty(now), false)
        }
        var seeded = MemoDocument.withMemos(MemoDocument.empty(now), deviceMemos, now, deviceKinds)
        if (deviceTrash.isNotEmpty()) seeded = MemoTrash.put(seeded, deviceTrash)
        return Seed(seeded, true)
    }
}
