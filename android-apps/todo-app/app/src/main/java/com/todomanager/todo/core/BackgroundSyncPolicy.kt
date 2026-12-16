package com.todomanager.todo.core

/**
 * 백그라운드 동기화(WorkManager)와 위젯 새로고침이 따르는 규칙.
 *
 * 안드로이드 클래스에 기대지 않는 값·판단만 모아 두어 단위 테스트로 그대로 검증한다.
 * 실제 등록/취소는 `work/TodoSyncScheduler`, 실행은 `work/TodoSyncWorker` 가 맡는다.
 */
object BackgroundSyncPolicy {

    /**
     * 주기(분).
     *
     * 처음 요청은 15분이었지만, 사용자 피드백으로 **30분**으로 늘렸다
     * (새로고침 버튼이 있으니 15분은 너무 잦다는 판단). WorkManager 가 허용하는
     * 최소 주기는 15분이라 그 아래로는 내려가지 않는다.
     */
    const val INTERVAL_MINUTES = 30L

    /** WorkManager 가 받아 주는 최소 주기(분) — [INTERVAL_MINUTES] 가 이보다 작아지지 않게 한다. */
    const val MIN_INTERVAL_MINUTES = 15L

    /** 고유 작업 이름 — 같은 이름으로 다시 등록해도 하나만 남는다. */
    const val UNIQUE_WORK_NAME = "todo-periodic-sync"

    /** 위젯 새로고침이 방송을 붙잡고 서버 동기화를 기다리는 최대 시간. */
    const val REFRESH_SYNC_TIMEOUT_MS = 7_000L

    /** `BroadcastReceiver.goAsync()` 로 붙잡을 수 있는 한도(안드로이드 기준 10초) — 넘기면 ANR. */
    const val BROADCAST_LIMIT_MS = 10_000L

    /** 재시도 간격의 기준값(분) — 실패하면 WorkManager 가 지수로 늘려 다시 시도한다. */
    const val BACKOFF_MINUTES = 10L

    enum class Schedule { REGISTER, CANCEL }

    /** 로그인했으면 주기 작업을 등록하고, 아니면 취소한다(로그인·로그아웃·앱 시작에서 같은 규칙). */
    fun scheduleFor(loggedIn: Boolean): Schedule =
        if (loggedIn) Schedule.REGISTER else Schedule.CANCEL

    /** 위젯 `↻` 가 서버 동기화를 먼저 할지 — 로그인한 경우에만(로그아웃 상태는 기기 저장분만 다시 읽는다). */
    fun refreshSyncFirst(loggedIn: Boolean): Boolean = loggedIn

    /** 실제 등록에 쓰는 주기(분) — 최소 주기 아래로 내려가지 않게 보정한다. */
    fun intervalMinutes(): Long = INTERVAL_MINUTES.coerceAtLeast(MIN_INTERVAL_MINUTES)
}

/** 한 번의 동기화 시도 결과 — 안드로이드 비의존. */
enum class SyncOutcome {
    /** 로그인하지 않아 할 일이 없다. */
    SKIPPED,

    /** 서버와 맞췄다. */
    SYNCED,

    /** 네트워크가 없어 기기 저장분만 남는다(다음 기회에 다시). */
    OFFLINE,

    /** 그 밖의 오류(서버 오류·인증 만료 등). */
    FAILED,
}
