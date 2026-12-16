package com.galaxycleaner.core

import com.galaxycleaner.core.logic.FileGrouper
import com.galaxycleaner.core.logic.FileMerge
import com.galaxycleaner.core.logic.Selection
import com.galaxycleaner.core.model.FileSource
import com.galaxycleaner.core.model.MediaFile
import com.galaxycleaner.core.model.PeriodFilter
import com.galaxycleaner.core.model.RecordingBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class FileGrouperTest {

    private val now = TestFixtures.millis(LocalDateTime.of(2026, 12, 2, 12, 0, 0))

    private val files = listOf(
        TestFixtures.file("today.png", "Pictures/Screenshots/today.png", size = 1000, modified = TestFixtures.millis(LocalDateTime.of(2026, 12, 2, 9, 0, 0))),
        TestFixtures.file("recent.png", "Pictures/Screenshots/recent.png", size = 2000, modified = TestFixtures.millis(LocalDateTime.of(2026, 11, 28, 9, 0, 0))),
        TestFixtures.file("old.png", "Download/old.png", size = 4000, modified = TestFixtures.millis(LocalDateTime.of(2026, 10, 1, 9, 0, 0))),
    )

    @Test
    fun `기간 그룹별 개수와 용량을 정확히 센다`() {
        val groups = FileGrouper.groups(files, now, TestFixtures.ZONE)
        val byFilter = groups.associateBy { it.filter }

        assertEquals(1, byFilter[PeriodFilter.TODAY]?.files?.size)
        assertEquals(2, byFilter[PeriodFilter.THIS_WEEK]?.files?.size)
        assertEquals(1, byFilter[PeriodFilter.OVER_7_DAYS]?.files?.size)
        assertEquals(1, byFilter[PeriodFilter.OVER_30_DAYS]?.files?.size)
        assertEquals(3, byFilter[PeriodFilter.ALL]?.files?.size)
        assertEquals(7000L, byFilter[PeriodFilter.ALL]?.totalBytes)
    }

    @Test
    fun `선택 요약은 선택된 파일만 합산한다`() {
        val selected = setOf(files[0].id, files[2].id)
        val summary = FileGrouper.summarize(files, selected)

        assertEquals(3, summary.count)
        assertEquals(7000L, summary.totalBytes)
        assertEquals(2, summary.selectedCount)
        assertEquals(5000L, summary.selectedBytes)
    }

    @Test
    fun `정렬은 최신 파일이 먼저 오도록 한다`() {
        val sorted = FileGrouper.filter(files, PeriodFilter.ALL, now, TestFixtures.ZONE)
        assertEquals(listOf("today.png", "recent.png", "old.png"), sorted.map { it.displayName })
    }
}

class FileMergeTest {

    @Test
    fun `같은 경로는 MediaStore 항목을 남긴다`() {
        val mediaStore = TestFixtures.file("a.apk", "Download/a.apk")
        val fileSystem = MediaFile(
            id = "fs:Download/a.apk",
            uri = "file:///storage/emulated/0/Download/a.apk",
            displayName = "a.apk",
            path = "Download/a.apk",
            sizeBytes = 10,
            lastModified = 1,
            mimeType = null,
            source = FileSource.FILE_SYSTEM,
        )

        val merged = FileMerge.dedupe(listOf(fileSystem, mediaStore))

        assertEquals(1, merged.size)
        assertEquals(FileSource.MEDIA_STORE, merged.first().source)
    }
}

class SelectionTest {

    @Test
    fun `체크 토글과 전체 선택 해제가 예측 가능하다`() {
        var selection = emptySet<String>()

        selection = Selection.toggle(selection, "a")
        assertTrue("a" in selection)

        selection = Selection.toggle(selection, "a")
        assertFalse("a" in selection)

        selection = Selection.selectAll(selection, listOf("a", "b", "c"))
        assertEquals(setOf("a", "b", "c"), selection)

        selection = Selection.deselectAll(selection, listOf("b"))
        assertEquals(setOf("a", "c"), selection)

        selection = Selection.retain(selection, listOf("a"))
        assertEquals(setOf("a"), selection)
    }
}

class RecordingBucketTest {

    private val now = TestFixtures.millis(LocalDateTime.of(2026, 12, 2, 12, 0, 0))
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun `30일 경계값부터 포함한다`() {
        assertFalse(RecordingBucket.OVER_30.matches(now - 29 * day, now))
        assertTrue(RecordingBucket.OVER_30.matches(now - 30 * day, now))
    }

    @Test
    fun `90일 180일 365일 경계도 같은 규칙이다`() {
        assertTrue(RecordingBucket.OVER_90.matches(now - 91 * day, now))
        assertFalse(RecordingBucket.OVER_90.matches(now - 89 * day, now))
        assertTrue(RecordingBucket.OVER_180.matches(now - 181 * day, now))
        assertTrue(RecordingBucket.OVER_365.matches(now - 400 * day, now))
        assertFalse(RecordingBucket.OVER_365.matches(now - 100 * day, now))
    }

    @Test
    fun `전체는 모든 파일을 포함한다`() {
        assertTrue(RecordingBucket.ALL.matches(now, now))
        assertTrue(RecordingBucket.ALL.matches(now - 1000 * day, now))
    }
}
