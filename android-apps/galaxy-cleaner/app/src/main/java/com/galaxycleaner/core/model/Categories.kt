package com.galaxycleaner.core.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** 찌꺼기 정리 항목 구분. 한 파일은 한 항목에만 속한다(용량 합계 중복 방지). */
enum class JunkCategory {
    /** 0바이트 파일. */
    ZERO_BYTE,

    /** 오래된 .apk 설치 파일. */
    OLD_APK,

    /** 오래된 대용량 다운로드(기본 50MB 이상 · 30일 이상). */
    LARGE_OLD_DOWNLOAD,

    /** 임시/찌꺼기 파일(.tmp, .temp, .log, .bak). */
    TEMP_FILE,
}

/** 통화 녹음 기간 필터. */
enum class RecordingBucket(val minDays: Int) {
    OVER_30(30),
    OVER_90(90),
    OVER_180(180),
    OVER_365(365),
    ALL(0);

    fun matches(lastModified: Long, now: Long): Boolean {
        if (minDays == 0) return true
        return now - lastModified >= minDays * DAY_MS
    }

    companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}

/** 통화 녹음 파일 이름에서 뽑아낸 표시용 정보. */
data class RecordingNameParts(
    /** 상대방 이름 또는 전화번호. 알 수 없으면 null. */
    val contactOrNumber: String?,
    /** 파일 이름에 찍힌 녹음 일시. 알 수 없으면 null. */
    val recordedAt: LocalDateTime?,
) {
    fun displayContact(fallbackName: String): String =
        contactOrNumber?.takeIf { it.isNotBlank() } ?: fallbackName

    fun displayDate(zone: ZoneId, lastModified: Long): String {
        val date: LocalDate = recordedAt?.toLocalDate()
            ?: java.time.Instant.ofEpochMilli(lastModified).atZone(zone).toLocalDate()
        return "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)
    }
}
