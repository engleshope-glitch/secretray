package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue

/**
 * 로그인했을 때 **어느 문서로 시작할지** 정한다(계정별 분리).
 *
 * - 이 기기에 그 계정의 문서가 이미 있으면 그것을 쓴다(다른 계정의 할 일이 섞이지 않는다).
 * - 처음 로그인한 계정이면 빈 문서로 시작하되, 로그아웃 상태에서 이 기기에 적어 둔 할 일이
 *   있으면 그 할 일을 씨앗으로 삼아 계정에 합친다(원격 할 일은 지우지 않고 더하기만 한다).
 * - 둘 다 없으면 빈 문서로 시작한다.
 */
object TodoSessionSeed {

    data class Seed(
        /** 로그인 직후 화면이 들고 있을 문서. */
        val doc: JsonValue.Obj,
        /** 원격과 처음 맞물릴 때 이 기기 할 일을 더하기만 할지(원격 할 일은 그대로 둔다). */
        val mergeDevice: Boolean,
    )

    fun forLogin(accountDoc: JsonValue.Obj?, deviceDoc: JsonValue.Obj?, now: String): Seed {
        if (accountDoc != null) return Seed(accountDoc, false)
        val deviceTodos = Todos.fromDocument(deviceDoc)
        // v1.0.11 — 로그아웃 상태에서 지운 할 일(보관함)도 함께 옮긴다.
        val deviceTrash = TodoTrash.fromDocument(deviceDoc)
        if (deviceTodos.isEmpty() && deviceTrash.isEmpty()) return Seed(TodoDocument.empty(now), false)
        var seeded = TodoDocument.withTodos(TodoDocument.empty(now), deviceTodos, now)
        // 로그아웃 상태에서 만든 분류도 함께 옮겨 둔다(계정에 합칠 때 같이 올라간다).
        if (Categories.hasStored(deviceDoc)) {
            seeded = Categories.withCategories(seeded, Categories.fromDocument(deviceDoc), now)
        }
        if (deviceTrash.isNotEmpty()) seeded = TodoTrash.put(seeded, deviceTrash)
        return Seed(seeded, true)
    }
}
