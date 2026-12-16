package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.RecordingNameParts
import java.time.LocalDateTime
import java.util.Locale

/**
 * 통화 녹음 파일 이름 해석.
 *
 * 삼성 기본 녹음 파일 이름 예:
 *  - 01012345678_20240101_101010.m4a
 *  - 김철수_20240101_101010.m4a
 *  - Call_010-1234-5678_2024-01-01_10-10-10.m4a
 *  - 20240101_101010.m4a (이름 없음)
 */
object RecordingNameParser {

    private val DATE_TIME_REGEX = Regex(
        "(\\d{4})[-_.]?(\\d{2})[-_.]?(\\d{2})[ _-]?(\\d{2})[:.-]?(\\d{2})[:.-]?(\\d{2})",
    )

    private val CONTACT_NOISE = listOf(
        "call recording", "call_recordings", "call recordings", "callrecording",
        "call", "recordings", "recording", "통화녹음", "통화 녹음",
    )

    fun parse(displayName: String): RecordingNameParts {
        val baseName = displayName.substringBeforeLast('.', displayName).trim()

        // 이름(전화번호) 안에도 숫자가 있어 엉뚱한 위치가 날짜처럼 보일 수 있다.
        // 모든 시작 위치에서 날짜로 성립하는(월 1~12, 시/분/초 범위) 마지막 일치를 고른다.
        // findAll 은 앞쪽에서 잡힌 긴 숫자 덩어리가 진짜 날짜를 삼켜 버리므로 위치별로 검사한다.
        var dateRange: IntRange? = null
        var recordedAt: LocalDateTime? = null
        for (start in baseName.indices) {
            val result = DATE_TIME_REGEX.matchAt(baseName, start) ?: continue
            val parsed = parseDateTime(result.groupValues) ?: continue
            dateRange = result.range
            recordedAt = parsed
        }

        val contactRaw = if (dateRange != null) {
            baseName.substring(0, dateRange.first)
        } else {
            baseName
        }

        return RecordingNameParts(
            contactOrNumber = cleanContact(contactRaw),
            recordedAt = recordedAt,
        )
    }

    private fun parseDateTime(groups: List<String>): LocalDateTime? {
        val year = groups.getOrNull(1)?.toIntOrNull() ?: return null
        val month = groups.getOrNull(2)?.toIntOrNull() ?: return null
        val day = groups.getOrNull(3)?.toIntOrNull() ?: return null
        val hour = groups.getOrNull(4)?.toIntOrNull() ?: return null
        val minute = groups.getOrNull(5)?.toIntOrNull() ?: return null
        val second = groups.getOrNull(6)?.toIntOrNull() ?: return null

        if (year !in 1970..2100) return null
        if (month !in 1..12) return null
        if (day !in 1..31) return null
        if (hour !in 0..23) return null
        if (minute !in 0..59) return null
        if (second !in 0..59) return null

        return runCatching { LocalDateTime.of(year, month, day, hour, minute, second) }.getOrNull()
    }

    private fun cleanContact(raw: String): String? {
        val value = raw.trim().trim('_', '-', ' ', '.')
        if (value.isBlank()) return null

        // "Call_" 같은 접두어, "통화 녹음" 같은 잡음 토큰을 떼어 낸다.
        val tokens = value.split(Regex("[_\\s]+")).filter { it.isNotBlank() }
        val meaningful = tokens.filterNot { token ->
            val normalized = token.lowercase(Locale.ROOT).replace("-", " ")
            normalized in CONTACT_NOISE || "$normalized recording" in CONTACT_NOISE
        }
        if (meaningful.isEmpty()) return null

        val joined = meaningful.joinToString(" ").trim()
        // 구분자만 남은 경우(예: "___") 는 이름 없음으로 본다.
        if (joined.replace(Regex("[_\\-\\s.]+"), "").isEmpty()) return null
        return joined
    }

    /** 목록에 보여줄 짧은 이름. 이름이 없으면 전화번호 형태를 찾고, 그것도 없으면 파일 이름. */
    fun shortLabel(displayName: String, parts: RecordingNameParts = parse(displayName)): String {
        val contact = parts.contactOrNumber
        if (!contact.isNullOrBlank()) return contact
        val phone = Regex("(0\\d{1,2}[- ]?\\d{3,4}[- ]?\\d{4})").find(displayName)?.value
        return phone ?: displayName.substringBeforeLast('.', displayName)
    }
}
