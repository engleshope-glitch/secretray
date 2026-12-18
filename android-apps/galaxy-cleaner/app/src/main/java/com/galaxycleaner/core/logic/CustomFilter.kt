package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.MediaFile
import java.util.Locale

/**
 * 사용자가 직접 정하는 추가 필터(v1.0.3).
 * 기간 필터 위에 겹쳐서 적용된다(AND 조건).
 *
 *  - [minSizeBytes]: 이 크기보다 작은 파일은 목록에서 뺀다(0 이면 적용 안 함).
 *  - [excludedExtensions]: 이 확장자(소문자, 점 없음) 파일은 목록에서 뺀다.
 *  - [minAgeDays]: 최근 N일 안의 파일은 목록에서 뺀다(0 이면 적용 안 함).
 */
data class CustomFilter(
    val minSizeBytes: Long = 0L,
    val excludedExtensions: Set<String> = emptySet(),
    val minAgeDays: Int = 0,
) {

    /** 범위를 벗어난 값·대문자/점이 붙은 확장자를 정리한다. */
    fun normalized(): CustomFilter = CustomFilter(
        minSizeBytes = minSizeBytes.coerceAtLeast(0L),
        excludedExtensions = excludedExtensions
            .asSequence()
            .map { it.trim().lowercase(Locale.ROOT).removePrefix(".") }
            .filter { it.isNotEmpty() }
            .toSet(),
        minAgeDays = minAgeDays.coerceIn(0, MAX_AGE_DAYS),
    )

    /** 이 파일이 추가 필터를 통과하는지. */
    fun matches(file: MediaFile, now: Long): Boolean {
        if (minSizeBytes > 0L && file.sizeBytes < minSizeBytes) return false
        if (minAgeDays > 0 && now - file.lastModified < minAgeDays * DAY_MS) return false
        if (excludedExtensions.isNotEmpty() && file.extension in excludedExtensions) return false
        return true
    }

    /** 켜 둔 추가 필터가 하나라도 있는지. */
    val isActive: Boolean
        get() = minSizeBytes > 0L || excludedExtensions.isNotEmpty() || minAgeDays > 0

    /** 화면에 보여 줄 짧은 요약. 켠 것이 없으면 null. */
    fun summary(): String? {
        if (!isActive) return null
        val parts = buildList {
            if (minSizeBytes > 0L) add(sizeLabel(minSizeBytes))
            if (minAgeDays > 0) add(ageLabel(minAgeDays))
            if (excludedExtensions.isNotEmpty()) {
                add(excludedExtensions.sorted().joinToString(", ") + " 제외")
            }
        }
        return parts.joinToString(" · ")
    }

    companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val MAX_AGE_DAYS = 3650
        const val KB = 1024L
        const val MB = 1024L * 1024L

        val DEFAULT = CustomFilter()

        /** 최소 파일 크기 선택지(0 = 없음). */
        val SIZE_CHOICES: List<Long> = listOf(0L, 100L * KB, 1L * MB, 5L * MB, 10L * MB, 50L * MB, 100L * MB)

        /** 직접 정하는 최소 경과 일수 선택지(0 = 없음). */
        val AGE_CHOICES: List<Int> = listOf(0, 3, 7, 14, 30, 90, 180, 365)

        /** 확장자 제외 칩으로 보여 줄 대표 확장자. */
        val EXTENSION_CHOICES: List<String> = listOf(
            "jpg", "jpeg", "png", "webp", "gif", "mp4", "apk", "zip", "pdf", "txt", "log", "m4a",
        )

        fun sizeLabel(bytes: Long): String = when {
            bytes <= 0L -> "없음"
            bytes >= MB -> "${bytes / MB} MB 이상"
            else -> "${(bytes / KB).coerceAtLeast(1L)} KB 이상"
        }

        fun ageLabel(days: Int): String = if (days <= 0) "없음" else "${days}일 이상"
    }
}
