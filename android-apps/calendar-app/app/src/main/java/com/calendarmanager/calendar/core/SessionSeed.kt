package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.JsonValue

/**
 * 로그인했을 때 **어느 문서로 시작할지** 정한다(계정별 분리).
 *
 * - 이 기기에 그 계정의 문서가 이미 있으면 그것을 쓴다(다른 계정의 일정이 섞이지 않는다).
 * - 처음 로그인한 계정이면 빈 문서로 시작하되, 로그아웃 상태에서 이 기기에 적어 둔 일정이
 *   있으면 그 일정을 씨앗으로 삼아 계정에 합친다(원격 일정은 지우지 않고 더하기만 한다).
 */
object SessionSeed {

    data class Seed(
        val doc: JsonValue.Obj,
        val mergeDevice: Boolean,
    )

    fun forLogin(accountDoc: JsonValue.Obj?, deviceDoc: JsonValue.Obj?, now: String): Seed {
        if (accountDoc != null) return Seed(accountDoc, false)
        val deviceEvents = Events.fromDocument(deviceDoc)
        if (deviceEvents.isEmpty()) return Seed(EventDocument.empty(now), false)
        val seeded = EventDocument.withEvents(EventDocument.empty(now), deviceEvents, now)
        return Seed(seeded, true)
    }
}
