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

/** 일정을 여러 건 지웠을 때 되돌리기 정보. */
data class DeletedEvents(val items: List<Pair<Int, com.calendarmanager.calendar.core.Event>>) {
    val count: Int get() = items.size
    val title: String get() = items.firstOrNull()?.second?.title.orEmpty()
}

/**
 * 분류를 지운 결과 — 안내 문구에 쓴다.
 * 일정은 지워지지 않고 `개인` 으로 옮겨지므로 [moved] 가 0보다 크면 그 수를 알려 준다.
 */
data class CategoryDeletion(val name: String, val moved: Int)
