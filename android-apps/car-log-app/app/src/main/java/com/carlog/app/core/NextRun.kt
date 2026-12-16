package com.carlog.app.core

import java.time.Duration
import java.time.ZonedDateTime

/**
 * 매일 같은 시각에 도는 점검 작업(WorkManager)의 첫 실행까지 남은 시간.
 *
 * WorkManager 는 "지금부터 24시간마다" 로 도는데, 사용자가 고른 알림 시각(예: 09:00)에
 * 처음 울리게 하려면 첫 실행을 그 시각까지 미뤄야 한다. 계산만 따로 떼어 단위 테스트한다.
 */
object NextRun {

    /**
     * [now] 에서 [hour]:[minute] 까지 남은 밀리초. 오늘 그 시각이 이미 지났으면 내일 그 시각.
     * 시각 값이 범위를 벗어나면 0~23 / 0~59 로 다듬는다.
     */
    fun delayMillis(now: ZonedDateTime, hour: Int, minute: Int): Long {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val base = now.withSecond(0).withNano(0)
        var target = base.withHour(h).withMinute(m)
        if (!target.isAfter(base)) target = target.plusDays(1)
        return Duration.between(now, target).toMillis().coerceAtLeast(0L)
    }
}
