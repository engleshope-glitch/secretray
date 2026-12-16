package com.galaxycleaner.ui

import com.galaxycleaner.core.model.JunkCategory
import com.galaxycleaner.core.model.MediaFile
import com.galaxycleaner.core.model.PeriodFilter
import com.galaxycleaner.core.model.RecordingBucket
import com.galaxycleaner.core.model.ScanFolder
import com.galaxycleaner.data.EmptyFolder

enum class CleanerSection { SCREENSHOTS, JUNK, RECORDINGS }

data class ScreenshotState(
    val loading: Boolean = false,
    val progress: Float = 0f,
    val items: List<MediaFile> = emptyList(),
    val folders: Set<ScanFolder> = ScanFolder.DEFAULT,
    val filter: PeriodFilter = PeriodFilter.OVER_7_DAYS,
    /** 사용자가 체크를 해제한 파일. 기본은 모두 선택 상태다. */
    val deselected: Set<String> = emptySet(),
    val blockedCount: Int = 0,
    val scannedAt: Long = 0L,
    val error: String? = null,
    val notice: String? = null,
    val hasScanned: Boolean = false,
)

data class JunkState(
    val loading: Boolean = false,
    val progress: Float = 0f,
    val groups: Map<JunkCategory, List<MediaFile>> = emptyMap(),
    val emptyFolders: List<EmptyFolder> = emptyList(),
    /** 사용자가 직접 체크한 파일(기본 미선택). */
    val checked: Set<String> = emptySet(),
    val checkedFolders: Set<String> = emptySet(),
    val hasAllFilesAccess: Boolean = false,
    val scannedAt: Long = 0L,
    val error: String? = null,
    val notice: String? = null,
    val hasScanned: Boolean = false,
) {
    val fileCount: Int get() = groups.values.sumOf { it.size }
    val totalBytes: Long get() = groups.values.flatten().sumOf { it.sizeBytes }
}

data class RecordingState(
    val loading: Boolean = false,
    val progress: Float = 0f,
    val items: List<MediaFile> = emptyList(),
    val bucket: RecordingBucket = RecordingBucket.OVER_30,
    val deselected: Set<String> = emptySet(),
    val scannedAt: Long = 0L,
    val error: String? = null,
    val notice: String? = null,
    val hasScanned: Boolean = false,
)
