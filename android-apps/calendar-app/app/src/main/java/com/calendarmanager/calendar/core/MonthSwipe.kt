package com.calendarmanager.calendar.core

import kotlin.math.abs

/**
 * 달력 화면 **좌우 스와이프로 달 넘기기** — v1.2.19.
 *
 * 김진현 님 요청(`#3490`): *"일정어플 옆으로 스와이프 하면 달력 넘기는 기능 넣어주고"*.
 *
 * - **왼쪽**으로 밀면 **다음 달**(+1), **오른쪽**으로 밀면 **이전 달**(-1).
 * - 세로 스크롤과 다투지 않도록 처음 움직임의 방향을 [axis] 로 먼저 정하고,
 *   손을 뗀 자리까지의 이동을 [monthDelta] 로 본다 — 가로 이동이 충분히 크고([minDistance])
 *   세로 이동보다 뚜렷이 가로여야([slope] 배) 달을 넘긴다.
 * - 화면 좌우 가장자리 [EDGE_DP] 안에서 시작한 터치는 무시한다(안드로이드·삼성 인터넷의 좌우 가장자리 뒤로가기 제스처).
 *
 * 기준값은 웹 일정수첩 **v1.49** 의 `CAL_SWIPE_*` 와 같다(가장자리 20 · 최소 50 · 기울기 1.4 · 방향 판정 8).
 * 값의 단위는 모두 같은 길이 단위(화면은 dp)로 보고 비교한다 — Compose 화면 없이 그대로 검증한다(`MonthSwipeTest`).
 */
object MonthSwipe {

    /** 화면 좌우 가장자리에서 이만큼 안쪽(가장자리 뒤로가기 제스처를 피하는 여백). */
    const val EDGE_DP = 20f

    /** 달을 넘기는 최소 가로 이동. */
    const val MIN_DISTANCE_DP = 50f

    /** `|dx| > |dy| * 1.4` — 세로 스크롤로 보지 않는 가로 우세 기준. */
    const val SLOPE = 1.4f

    /** 처음 움직임이 이만큼은 되어야 끄는 방향(가로/세로)을 정한다. */
    const val SLOP_DP = 8f

    /** 끄는 방향. */
    enum class Axis { X, Y }

    /** 손가락이 화면 좌우 가장자리(뒤로가기 제스처 구역) 안에서 시작했는가. */
    fun isEdgeStart(x: Float, width: Float, edge: Float = EDGE_DP): Boolean {
        if (width <= 0f) return false
        return x <= edge || x >= width - edge
    }

    /**
     * 처음 움직임([dx], [dy])으로 끄는 방향을 정한다.
     * 아직 [slop] 보다 작으면 `null`(아직 모름), 가로가 세로보다 클 때만 [Axis.X] 다.
     */
    fun axis(dx: Float, dy: Float, slop: Float = SLOP_DP): Axis? = when {
        abs(dx) < slop && abs(dy) < slop -> null
        abs(dx) > abs(dy) -> Axis.X
        else -> Axis.Y
    }

    /**
     * 손을 뗀 자리까지의 이동으로 **넘길 달의 방향**을 정한다.
     *
     * - 왼쪽으로 밀면(`dx < 0`) **다음 달** `+1`
     * - 오른쪽으로 밀면(`dx > 0`) **이전 달** `-1`
     * - 가로 이동이 [minDistance] 보다 짧거나 `|dx| <= |dy| * slope` 이면 `0`(달을 넘기지 않는다).
     */
    fun monthDelta(dx: Float, dy: Float, minDistance: Float = MIN_DISTANCE_DP, slope: Float = SLOPE): Int {
        if (abs(dx) < minDistance) return 0
        if (abs(dx) <= abs(dy) * slope) return 0
        return if (dx < 0f) 1 else -1
    }
}
