package com.galaxycleaner.core

import com.galaxycleaner.core.logic.CleanupHistory
import com.galaxycleaner.core.logic.CleanerSettingsCodec
import com.galaxycleaner.core.logic.CustomFilter
import com.galaxycleaner.core.logic.FileGrouper
import com.galaxycleaner.core.model.CleanupRecord
import com.galaxycleaner.core.model.PeriodFilter
import com.galaxycleaner.core.model.RecordingBucket
import com.galaxycleaner.core.model.ScanFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CustomFilterTest {

    private val now = TestFixtures.millis(LocalDateTime.of(2026, 12, 18, 12, 0, 0))

    private val small = TestFixtures.file("a.png", "Pictures/Screenshots/a.png", size = 50_000, modified = now - 10 * CustomFilter.DAY_MS)
    private val big = TestFixtures.file("b.jpg", "Download/b.jpg", size = 3_000_000, modified = now - 10 * CustomFilter.DAY_MS)
    private val fresh = TestFixtures.file("c.png", "Pictures/Screenshots/c.png", size = 3_000_000, modified = now - 1 * CustomFilter.DAY_MS)

    @Test
    fun `최소 크기보다 작은 파일은 제외한다`() {
        val filter = CustomFilter(minSizeBytes = 1_000_000L)
        assertFalse(filter.matches(small, now))
        assertTrue(filter.matches(big, now))
        assertTrue(filter.matches(fresh, now))
    }

    @Test
    fun `제외 확장자에 든 파일은 제외한다`() {
        val filter = CustomFilter(excludedExtensions = setOf("png"))
        assertFalse(filter.matches(small, now))
        assertFalse(filter.matches(fresh, now))
        assertTrue(filter.matches(big, now))
    }

    @Test
    fun `최소 경과 일수보다 최근인 파일은 제외한다`() {
        val filter = CustomFilter(minAgeDays = 7)
        assertTrue(filter.matches(small, now))
        assertFalse(filter.matches(fresh, now))
    }

    @Test
    fun `기본 필터는 모든 파일을 통과시키고 비활성 상태다`() {
        val filter = CustomFilter.DEFAULT
        assertFalse(filter.isActive)
        assertNull(filter.summary())
        listOf(small, big, fresh).forEach { assertTrue(filter.matches(it, now)) }
    }

    @Test
    fun `깨진 값을 정리한다`() {
        val fixed = CustomFilter(minSizeBytes = -5, excludedExtensions = setOf(".PNG", " JPG ", ""), minAgeDays = -3).normalized()
        assertEquals(0L, fixed.minSizeBytes)
        assertEquals(setOf("png", "jpg"), fixed.excludedExtensions)
        assertEquals(0, fixed.minAgeDays)
        assertTrue(fixed.isActive)

        val tooOld = CustomFilter(minAgeDays = 99999).normalized()
        assertEquals(CustomFilter.MAX_AGE_DAYS, tooOld.minAgeDays)
    }

    @Test
    fun `켠 필터만 요약에 들어간다`() {
        val filter = CustomFilter(minSizeBytes = 1024L * 1024L, excludedExtensions = setOf("png"), minAgeDays = 7)
        val summary = filter.summary()!!
        assertTrue(summary.contains("1 MB 이상"))
        assertTrue(summary.contains("7일 이상"))
        assertTrue(summary.contains("png 제외"))
        assertTrue(filter.isActive)
    }

    @Test
    fun `기간 필터와 추가 필터를 함께 적용한다`() {
        val oldSmall = TestFixtures.file("old-small.png", "Download/old-small.png", size = 1_000, modified = now - 40 * CustomFilter.DAY_MS)
        val oldBig = TestFixtures.file("old-big.png", "Download/old-big.png", size = 5_000_000, modified = now - 40 * CustomFilter.DAY_MS)
        val files = listOf(oldSmall, oldBig)
        val custom = CustomFilter(minSizeBytes = 1_000_000L)

        val visible = FileGrouper.filter(files, PeriodFilter.OVER_30_DAYS, now, TestFixtures.ZONE, custom)
        assertEquals(listOf("old-big.png"), visible.map { it.displayName })

        val groups = FileGrouper.groups(files, now, TestFixtures.ZONE, custom)
        val byFilter = groups.associateBy { it.filter }
        assertEquals(1, byFilter[PeriodFilter.OVER_30_DAYS]?.files?.size)
        assertEquals(1, byFilter[PeriodFilter.ALL]?.files?.size)
        assertEquals(0, byFilter[PeriodFilter.TODAY]?.files?.size)
    }
}

class CleanupHistoryTest {

    private fun record(at: Long, bytes: Long = 1000, count: Int = 1, label: String = "찌꺼기", trash: Boolean = false) =
        CleanupRecord(finishedAt = at, freedBytes = bytes, removedCount = count, sectionLabel = label, trash = trash)

    @Test
    fun `새 기록이 맨 앞에 오고 최신순 최대 개수만 남는다`() {
        var list = emptyList<CleanupRecord>()
        list = CleanupHistory.add(list, record(100L))
        list = CleanupHistory.add(list, record(300L))
        list = CleanupHistory.add(list, record(200L))
        assertEquals(listOf(300L, 200L, 100L), list.map { it.finishedAt })

        val capped = CleanupHistory.add(list, record(400L), max = 2)
        assertEquals(listOf(400L, 300L), capped.map { it.finishedAt })
        assertTrue(CleanupHistory.add(list, record(500L), max = 0).isEmpty())
    }

    @Test
    fun `저장 문자열로 왕복해도 값이 그대로다`() {
        val records = listOf(
            record(1_700_000_000_000L, bytes = 12_345_678L, count = 42, label = "스크린샷·다운로드", trash = true),
            record(1_600_000_000_000L, bytes = 0L, count = 3, label = "찌꺼기 · 빈 폴더", trash = false),
        )
        val encoded = CleanupHistory.encode(records)
        assertEquals(records, CleanupHistory.decode(encoded))
    }

    @Test
    fun `구분자와 퍼센트가 든 이름도 깨지지 않는다`() {
        val weird = record(500L, label = "100% | 이상한\n이름")
        val decoded = CleanupHistory.decode(CleanupHistory.encode(listOf(weird)))
        assertEquals(1, decoded.size)
        assertEquals("100% | 이상한\n이름", decoded.first().sectionLabel)
    }

    @Test
    fun `깨진 줄은 건너뛰고 정상 줄만 읽는다`() {
        val raw = "bad\n500|1000|2|0|찌꺼기\n600|abc|2|0|찌꺼기\n700|1000|2|9|찌꺼기\n800|2000|3|1|통화 녹음"
        val decoded = CleanupHistory.decode(raw)
        assertEquals(2, decoded.size)
        assertEquals(800L, decoded[0].finishedAt)
        assertEquals(500L, decoded[1].finishedAt)
        assertEquals(1000L, decoded[1].freedBytes)
        assertTrue(decoded[0].trash)
        assertFalse(decoded[1].trash)
    }

    @Test
    fun `빈 문자열은 빈 목록이다`() {
        assertTrue(CleanupHistory.decode(null).isEmpty())
        assertTrue(CleanupHistory.decode("").isEmpty())
        assertTrue(CleanupHistory.decode("   ").isEmpty())
    }
}

class CleanerSettingsCodecTest {

    @Test
    fun `기간과 녹음 기간은 저장 이름을 그대로 읽고 모르는 값은 기본값이다`() {
        assertEquals(PeriodFilter.ALL, CleanerSettingsCodec.parsePeriod("ALL"))
        assertEquals(CleanerSettingsCodec.DEFAULT_PERIOD, CleanerSettingsCodec.parsePeriod("없는값"))
        assertEquals(CleanerSettingsCodec.DEFAULT_PERIOD, CleanerSettingsCodec.parsePeriod(null))

        assertEquals(RecordingBucket.OVER_365, CleanerSettingsCodec.parseBucket("OVER_365"))
        assertEquals(CleanerSettingsCodec.DEFAULT_BUCKET, CleanerSettingsCodec.parseBucket("nope"))
        assertEquals(CleanerSettingsCodec.DEFAULT_BUCKET, CleanerSettingsCodec.parseBucket(null))
    }

    @Test
    fun `폴더 선택은 왕복되고 비었거나 이상하면 기본으로 돌아간다`() {
        val selected = setOf(ScanFolder.DOWNLOAD)
        assertEquals(selected, CleanerSettingsCodec.parseFolders(CleanerSettingsCodec.encodeFolders(selected)))
        assertEquals(ScanFolder.DEFAULT, CleanerSettingsCodec.parseFolders(null))
        assertEquals(ScanFolder.DEFAULT, CleanerSettingsCodec.parseFolders(""))
        assertEquals(ScanFolder.DEFAULT, CleanerSettingsCodec.parseFolders("UNKNOWN,Zzz"))
        assertEquals(setOf(ScanFolder.DOWNLOAD), CleanerSettingsCodec.parseFolders("DOWNLOAD,UNKNOWN"))
    }

    @Test
    fun `추가 필터는 왕복되고 깨진 값은 안전하게 정리된다`() {
        val filter = CustomFilter(minSizeBytes = 10L * 1024 * 1024, excludedExtensions = setOf("png", "apk"), minAgeDays = 30)
        val encoded = CleanerSettingsCodec.encodeCustomFilter(filter)
        assertEquals(filter, CleanerSettingsCodec.parseCustomFilter(encoded))

        assertEquals(CustomFilter.DEFAULT, CleanerSettingsCodec.parseCustomFilter(null))
        assertEquals(CustomFilter.DEFAULT, CleanerSettingsCodec.parseCustomFilter(""))
        assertEquals(CustomFilter.DEFAULT, CleanerSettingsCodec.parseCustomFilter("abc;;q"))
        val normalized = CleanerSettingsCodec.parseCustomFilter("-1;.PNG,,JPG;99999")
        assertEquals(0L, normalized.minSizeBytes)
        assertEquals(setOf("png", "jpg"), normalized.excludedExtensions)
        assertEquals(CustomFilter.MAX_AGE_DAYS, normalized.minAgeDays)
    }
}
