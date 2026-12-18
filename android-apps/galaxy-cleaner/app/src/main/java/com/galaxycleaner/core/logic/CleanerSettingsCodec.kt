package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.PeriodFilter
import com.galaxycleaner.core.model.RecordingBucket
import com.galaxycleaner.core.model.ScanFolder
import java.util.Locale

/**
 * SharedPreferences 에 저장한 문자열을 안전하게 값으로 되돌리는 순수 함수 모음(v1.0.3).
 * 저장 값이 없거나 깨져 있으면 항상 안전한 기본값으로 돌아간다.
 */
object CleanerSettingsCodec {

    val DEFAULT_PERIOD: PeriodFilter = PeriodFilter.OVER_7_DAYS
    val DEFAULT_BUCKET: RecordingBucket = RecordingBucket.OVER_30
    val DEFAULT_FOLDERS: Set<ScanFolder> = ScanFolder.DEFAULT

    fun parsePeriod(raw: String?): PeriodFilter =
        PeriodFilter.entries.firstOrNull { it.name == raw } ?: DEFAULT_PERIOD

    fun parseBucket(raw: String?): RecordingBucket =
        RecordingBucket.entries.firstOrNull { it.name == raw } ?: DEFAULT_BUCKET

    fun encodeFolders(folders: Set<ScanFolder>): String =
        folders.sortedBy { it.ordinal }.joinToString(",") { it.name }

    /** 저장 값이 없으면 기본 3개 폴더. 값이 있으면 유효한 폴더만 남기고, 하나도 없으면 기본값. */
    fun parseFolders(raw: String?): Set<ScanFolder> {
        if (raw == null) return DEFAULT_FOLDERS
        val parsed = raw.split(',')
            .mapNotNull { name -> ScanFolder.entries.firstOrNull { it.name == name.trim() } }
            .toSet()
        return parsed.ifEmpty { DEFAULT_FOLDERS }
    }

    /** "최소크기;확장자,확장자;최소일수" 형식. */
    fun encodeCustomFilter(filter: CustomFilter): String {
        val safe = filter.normalized()
        return listOf(
            safe.minSizeBytes.toString(),
            safe.excludedExtensions.sorted().joinToString(","),
            safe.minAgeDays.toString(),
        ).joinToString(";")
    }

    fun parseCustomFilter(raw: String?): CustomFilter {
        if (raw.isNullOrBlank()) return CustomFilter.DEFAULT
        val parts = raw.split(';')
        val minSize = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val extensions = parts.getOrNull(1)
            ?.split(',')
            ?.map { it.trim().lowercase(Locale.ROOT) }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        val minAge = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return CustomFilter(minSizeBytes = minSize, excludedExtensions = extensions, minAgeDays = minAge).normalized()
    }
}
