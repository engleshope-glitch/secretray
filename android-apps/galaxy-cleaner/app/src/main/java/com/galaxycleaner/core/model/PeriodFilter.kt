package com.galaxycleaner.core.model

/** 스크린샷·다운로드 정리에서 쓰는 기간 필터. */
enum class PeriodFilter {
    /** 오늘 0시 이후 수정된 파일. */
    TODAY,

    /** 최근 7일(오늘 포함) 안에 수정된 파일. */
    THIS_WEEK,

    /** 7일 이상 지난 파일(7일 전 시각 이전). */
    OVER_7_DAYS,

    /** 30일 이상 지난 파일. */
    OVER_30_DAYS,

    /** 전체. */
    ALL;

    fun matches(
        lastModified: Long,
        now: Long,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Boolean = when (this) {
        TODAY -> dayKey(lastModified, zone) == dayKey(now, zone)
        THIS_WEEK -> lastModified >= now - SEVEN_DAYS_MS
        OVER_7_DAYS -> lastModified < now - SEVEN_DAYS_MS
        OVER_30_DAYS -> lastModified < now - THIRTY_DAYS_MS
        ALL -> true
    }

    companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val SEVEN_DAYS_MS = 7L * DAY_MS
        const val THIRTY_DAYS_MS = 30L * DAY_MS

        private fun dayKey(epochMillis: Long, zone: java.time.ZoneId): Long =
            java.time.Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toEpochDay()
    }
}
