package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.EventSync
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.Series
import com.calendarmanager.calendar.core.json.JsonValue

/** 새 일정/수정 시트가 넘기는 값. */
data class EventFields(
    val title: String,
    val date: String,
    val time: String = "",
    val endDate: String = "",
    val kind: com.calendarmanager.calendar.core.EventKind = com.calendarmanager.calendar.core.EventKind.WORK,
    val memo: String = "",
    val important: Boolean = false,
    /** 일정 시작 몇 분 전에 알릴지([com.calendarmanager.calendar.core.Reminders]). -1 이면 없음. */
    val reminder: Int = com.calendarmanager.calendar.core.Reminders.NONE,
)

/** 문서 동기화 상태(설정·머리 표시용). */
enum class SyncStatus { LOCAL, READY, SYNCING, SYNCED, ERROR, OFFLINE }

data class SyncState(
    val loggedIn: Boolean = false,
    val email: String = "",
    val status: SyncStatus = SyncStatus.LOCAL,
    val busy: Boolean = false,
    val message: String = "",
    /** 기기 기준 마지막 성공 시각(ISO). */
    val lastSyncedAt: String? = null,
    val eventsStamp: String = "",
) {
    val statusLabel: String
        get() = when (status) {
            SyncStatus.LOCAL -> "기기 저장"
            SyncStatus.READY -> "동기화 준비됨"
            SyncStatus.SYNCING -> "동기화 중…"
            SyncStatus.SYNCED -> "동기화됨"
            SyncStatus.ERROR -> "동기화 오류"
            SyncStatus.OFFLINE -> "오프라인"
        }
}

/**
 * 실시간(WebSocket) 연결 상태 — v1.2.14.
 *
 * 폴링은 그대로 도는 **백업**이고, 실시간이 붙어 있으면 다른 기기의 변경이 곧바로 당겨진다.
 */
enum class RealtimeStatus {
    /** 앱이 뒤에 있거나 로그인 전 — 연결하지 않는다. */
    OFF,

    /** 붙는 중. */
    CONNECTING,

    /** 구독됨(`phx_reply ok`) — 변경이 오면 바로 당긴다. */
    LIVE,

    /** 붙지 못했거나 끊겨 다시 붙는 중 — 그동안은 15초 폴링이 맡는다. */
    ERROR,
}

data class RealtimeState(
    val status: RealtimeStatus = RealtimeStatus.OFF,
    val message: String = "",
    /** 구독이 붙은 시각(epoch millis). */
    val liveSince: Long? = null,
) {
    val label: String
        get() = when (status) {
            RealtimeStatus.OFF -> "꺼짐"
            RealtimeStatus.CONNECTING -> "연결 중…"
            RealtimeStatus.LIVE -> "실시간 연결됨"
            RealtimeStatus.ERROR -> "폴링으로 동작 중"
        }
}

/** 구글 캘린더 동기화 상태. */
enum class GcalStatus { OFF, READY, SYNCING, SYNCED, ERROR, NEED_AUTH }

data class GcalState(
    val connected: Boolean = false,
    val mode: GcalMode = GcalMode.OFF,
    val email: String = "",
    val clientId: String = "",
    val serverToken: Boolean = false,
    /** gcal-token 함수가 배포되어 있는지(확인했을 때). null = 아직 모름. */
    val serverAvailable: Boolean? = null,
    val status: GcalStatus = GcalStatus.OFF,
    val busy: Boolean = false,
    val message: String = "",
    val lastSyncAt: String = "",
    /** 구글에 올릴 대기 중인 일정 수. */
    val pending: Int = 0,
    /** 구글에서 지울 대기 중인 수. */
    val pendingDeletes: Int = 0,
    /** 올리지 못한 일정. */
    val failed: List<GcalFailure> = emptyList(),
    /** 구글이 수정을 거절하는 읽기전용 일정 수(birthday 등). */
    val readOnly: Int = 0,
) {
    val statusLabel: String
        get() = when {
            busy -> "동기화 중…"
            !connected -> "연결 안 됨"
            status == GcalStatus.NEED_AUTH -> "다시 연결 필요"
            status == GcalStatus.ERROR -> "동기화 오류"
            status == GcalStatus.SYNCED -> "연결됨 ✓"
            else -> "연결됨"
        }
}

/** 브라우저 연결을 시작한 결과(화면이 브라우저를 연다). */
data class GcalAuthStart(val url: String = "", val error: String = "")

/**
 * 중복 일정 정리 결과 — 안내 문구에 쓴다.
 * [removed] 는 이 기기·클라우드 문서에서 지운 사본 수, [googleGids] 는 구글에서 함께 지울 대상 수다.
 */
data class DuplicateCleanup(val removed: Int = 0, val googleGids: Int = 0)

/**
 * 일정을 여러 건 지웠을 때 되돌리기 정보.
 *
 * `이 회차만 삭제` 는 [occurrenceOnly] 가 true 이고, 머리가 옮겨지거나 `exdates` 가 바뀌었으면
 * [eventsSnapshot] (지우기 전 일정 목록) 으로 통째로 되돌린다.
 */
data class DeletedEvents(
    val items: List<Pair<Int, com.calendarmanager.calendar.core.Event>>,
    val occurrenceOnly: Boolean = false,
    /** 지우기 전 일정 목록 — 머리·exdates 가 바뀐 삭제의 되돌리기용. */
    val eventsSnapshot: List<com.calendarmanager.calendar.core.Event>? = null,
    /** 되돌릴 때 구글에 다시 올릴 머리 id. */
    val gcalMasterId: String = "",
) {
    val count: Int get() = if (occurrenceOnly) 1 else items.size
    val title: String get() = items.firstOrNull()?.second?.title.orEmpty()
}

/**
 * 분류를 지운 결과 — 안내 문구에 쓴다.
 * 일정은 지워지지 않고 `개인` 으로 옮겨지므로 [moved] 가 0보다 크면 그 수를 알려 준다.
 */
data class CategoryDeletion(val name: String, val moved: Int)
