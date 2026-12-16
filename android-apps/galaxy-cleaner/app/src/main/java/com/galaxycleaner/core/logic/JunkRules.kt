package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.JunkCategory
import com.galaxycleaner.core.model.MediaFile
import java.util.Locale

/**
 * 찌꺼기 판정 규칙. 화면·스캐너와 분리된 순수 함수라 단위 테스트로 규칙을 고정한다.
 */
object JunkRules {

    /** .apk 는 만들어진 지 이 기간이 지나야 "오래된 설치 파일"로 본다. */
    const val APK_MIN_AGE_DAYS = 7

    /** 임시 파일은 이 기간이 지나야 지운다(방금 만들어진 로그 보호). */
    const val TEMP_MIN_AGE_DAYS = 1

    /** 대용량 기준. */
    const val LARGE_FILE_MIN_BYTES = 50L * 1024L * 1024L

    /** 대용량 파일은 이 기간이 지나야 대상이 된다. */
    const val LARGE_FILE_MIN_AGE_DAYS = 30

    val TEMP_EXTENSIONS = setOf("tmp", "temp", "log", "bak")

    /** 찌꺼기 탐색을 허용하는 폴더(저장소 루트 기준, 소문자). */
    val JUNK_ROOTS = listOf("download", "pictures/screenshots", "dcim/screenshots")

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    /** 경과 일수(내림). 미래 시각이면 0. */
    fun ageInDays(now: Long, lastModified: Long): Long {
        if (lastModified >= now) return 0
        return (now - lastModified) / DAY_MS
    }

    /** 허용된 폴더(Download 등) 안의 파일인지. */
    fun isInJunkRoot(path: String): Boolean {
        val relative = CameraGuard.toRelativePath(path).lowercase(Locale.ROOT)
        return JUNK_ROOTS.any { root -> relative.startsWith("$root/") }
    }

    /**
     * 파일 하나를 찌꺼기 항목으로 분류한다. 해당 없으면 null.
     * 우선순위: 보호 폴더 제외 → 0바이트 → 오래된 APK → 오래된 대용량 → 임시 파일.
     */
    fun classify(file: MediaFile, now: Long): JunkCategory? {
        if (CameraGuard.isProtected(file.path)) return null
        if (!isInJunkRoot(file.path)) return null

        val ageDays = ageInDays(now, file.lastModified)

        return when {
            file.sizeBytes == 0L && ageDays >= TEMP_MIN_AGE_DAYS -> JunkCategory.ZERO_BYTE
            file.extension == "apk" && ageDays >= APK_MIN_AGE_DAYS -> JunkCategory.OLD_APK
            file.sizeBytes >= LARGE_FILE_MIN_BYTES && ageDays >= LARGE_FILE_MIN_AGE_DAYS ->
                JunkCategory.LARGE_OLD_DOWNLOAD
            file.extension in TEMP_EXTENSIONS && ageDays >= TEMP_MIN_AGE_DAYS -> JunkCategory.TEMP_FILE
            else -> null
        }
    }

    /** 목록 전체를 항목별로 묶는다(한 파일은 한 항목에만). */
    fun classifyAll(files: List<MediaFile>, now: Long): Map<JunkCategory, List<MediaFile>> {
        val result = LinkedHashMap<JunkCategory, MutableList<MediaFile>>()
        for (file in files) {
            val category = classify(file, now) ?: continue
            result.getOrPut(category) { mutableListOf() } += file
        }
        return result
    }
}
