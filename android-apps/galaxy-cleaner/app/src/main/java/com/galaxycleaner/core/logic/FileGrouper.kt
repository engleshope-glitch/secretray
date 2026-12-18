package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.FileSource
import com.galaxycleaner.core.model.MediaFile
import com.galaxycleaner.core.model.PeriodFilter
import java.time.ZoneId
import java.util.Locale

/** 선택 개수·용량 요약. */
data class GroupSummary(
    val count: Int = 0,
    val totalBytes: Long = 0L,
    val selectedCount: Int = 0,
    val selectedBytes: Long = 0L,
)

data class FileGroup(
    val filter: PeriodFilter,
    val files: List<MediaFile>,
) {
    val totalBytes: Long get() = files.sumOf { it.sizeBytes }
}

object FileGrouper {

    /** 선택한 기간 필터(와 사용자 추가 필터)에 맞는 파일만, 최신순으로. */
    fun filter(
        files: List<MediaFile>,
        filter: PeriodFilter,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        custom: CustomFilter = CustomFilter.DEFAULT,
    ): List<MediaFile> = files
        .filter { filter.matches(it.lastModified, now, zone) && custom.matches(it, now) }
        .sortedByDescending { it.lastModified }

    /** 기간별 그룹(개수·용량 표시용). 추가 필터가 켜져 있으면 그 기준도 함께 적용한다. */
    fun groups(
        files: List<MediaFile>,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        custom: CustomFilter = CustomFilter.DEFAULT,
    ): List<FileGroup> = PeriodFilter.entries.map { filter ->
        FileGroup(filter, filter(files, filter, now, zone, custom))
    }

    /** 현재 목록의 총 개수/용량과 선택된 개수/용량. */
    fun summarize(files: List<MediaFile>, selectedIds: Set<String>): GroupSummary {
        var total = 0L
        var selectedBytes = 0L
        var selectedCount = 0
        for (file in files) {
            total += file.sizeBytes
            if (file.id in selectedIds) {
                selectedCount++
                selectedBytes += file.sizeBytes
            }
        }
        return GroupSummary(
            count = files.size,
            totalBytes = total,
            selectedCount = selectedCount,
            selectedBytes = selectedBytes,
        )
    }
}

/** 여러 스캐너(MediaStore + 파일 시스템)가 같은 파일을 찾았을 때 하나로 합친다. */
object FileMerge {

    fun dedupe(files: List<MediaFile>): List<MediaFile> {
        val byPath = LinkedHashMap<String, MediaFile>()
        for (file in files) {
            val key = CameraGuard.toRelativePath(file.path).lowercase(Locale.ROOT)
            val existing = byPath[key]
            if (existing == null) {
                byPath[key] = file
            } else if (existing.source == FileSource.FILE_SYSTEM && file.source == FileSource.MEDIA_STORE) {
                // MediaStore 항목을 우선한다(삭제 요청·썸네일이 더 안정적).
                byPath[key] = file
            }
        }
        return byPath.values.toList()
    }
}
