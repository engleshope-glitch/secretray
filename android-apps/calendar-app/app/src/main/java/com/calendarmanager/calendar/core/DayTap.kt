package com.calendarmanager.calendar.core

/**
 * 달력 날짜 칸의 **한 번 탭 / 더블탭** 구분 — v1.2.9.
 *
 * 앱 본체 달력(`ui/MonthScreen`)의 날짜 칸은 두 가지 동작을 함께 받는다.
 *
 * - **한 번 탭** → 그 날짜를 골라 아래에 그날 일정을 보여 준다(기존 동작 그대로).
 * - **더블탭** → 그 날짜가 시작일(곧 종료일)로 채워진 **새 일정 입력 시트**를 바로 연다.
 *
 * ## 왜 `detectTapGestures(onDoubleTap = …)` · `combinedClickable` 을 쓰지 않는가
 *
 * Compose 의 그 두 가지는 더블탭을 기다리느라 **한 번 탭의 반응을 더블탭 시간만큼(≈300ms) 늦춘다**.
 * 김진현 님 요구(“한 번 탭의 반응이 지나치게 느려지지 않게”)에 맞춰, 여기서는
 * **누를 때마다 곧바로 날짜를 고르고**, 두 번째 탭이 [DOUBLE_TAP_MS] 안에 같은 칸에 오면 그때 시트를 연다.
 * 그래서 한 번 탭은 손을 떼는 순간 바로 반영되고, 더블탭은 두 번째 탭 순간에 열린다(지연 없음).
 *
 * ## 중복 실행
 *
 * 시트를 여는 쪽은 `CalendarViewModel.openAddSheet()` 이고, 그 안에서 **이미 시트가 열려 있으면
 * 아무것도 하지 않는다**. 그래서 세 번째 탭·연타·화면 재구성으로 두 번 불려도 시트가 두 겹으로 쌓이지 않는다.
 * (여기서도 더블탭 한 번 뒤에는 이전 탭을 지워, 세 번째 탭이 또 더블탭으로 읽히지 않게 한다.)
 *
 * ## 판단 규칙(순수 함수 — [DayTapDetector])
 *
 * | 앞 탭과의 관계 | 결과 |
 * |---|---|
 * | 같은 칸 · [DOUBLE_TAP_MS] 이내 | **더블탭** (시트 열기) |
 * | 같은 칸 · [DOUBLE_TAP_MS] 초과 | 한 번 탭 (그리고 이번 탭이 다음 기준이 된다) |
 * | 다른 칸 | 한 번 탭 (이번 탭이 다음 기준이 된다) |
 * | 시간이 거꾸로(음수) | 한 번 탭 (기기 시계가 바뀌어도 시트가 저절로 열리지 않게) |
 */
object DayTap {

    /**
     * 더블탭으로 인정하는 두 탭 사이의 최대 시간(ms).
     *
     * Android `ViewConfiguration.getDoubleTapTimeout()` 과 같은 **300ms** 를 쓴다 — 사용자가 기기에서
     * 이미 익숙한 더블탭 속도 그대로이고, 한 번 탭은 이 시간을 기다리지 않으므로 반응도 늦지 않는다.
     */
    const val DOUBLE_TAP_MS = 300L
}

/**
 * 날짜 칸 탭을 순서대로 받아 **이번 탭이 더블탭인지** 알려 준다 — v1.2.9.
 *
 * Compose 화면 없이 그대로 검증할 수 있게 순수 Kotlin 으로 둔다(단위 테스트 `DayTapTest`).
 * 시각은 호출하는 쪽이 넘긴다 — 화면은 `System.currentTimeMillis()`, 테스트는 원하는 값.
 */
class DayTapDetector(private val windowMs: Long = DayTap.DOUBLE_TAP_MS) {

    private var lastKey: String? = null
    private var lastAtMs: Long = 0L

    /** 이번 탭에서 시트를 열어야 하는가(더블탭) — 아니면 그 날짜를 고르기만 한다. */
    fun onTap(key: String, nowMs: Long): Boolean {
        val isDouble = lastKey == key && (nowMs - lastAtMs) in 0..windowMs
        if (isDouble) {
            // 더블탭 한 번으로 끝낸다 — 세 번째 탭이 또 더블탭으로 읽혀 시트가 거듭 열리지 않게.
            clear()
        } else {
            lastKey = key
            lastAtMs = nowMs
        }
        return isDouble
    }

    /** 기억해 둔 앞 탭을 잊는다(달을 옮기는 등 흐름이 끊겼을 때). */
    fun clear() {
        lastKey = null
        lastAtMs = 0L
    }
}
