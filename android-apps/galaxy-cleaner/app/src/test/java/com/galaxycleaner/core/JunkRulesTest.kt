package com.galaxycleaner.core

import com.galaxycleaner.core.logic.JunkRules
import com.galaxycleaner.core.model.JunkCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JunkRulesTest {

    private val now = TestFixtures.millis(java.time.LocalDateTime.of(2026, 12, 2, 12, 0, 0))
    private val day = 24L * 60 * 60 * 1000

    private fun daysAgo(days: Long) = now - days * day

    @Test
    fun `7일 이상 지난 apk 는 설치 파일 찌꺼기로 분류된다`() {
        val old = TestFixtures.file("app.apk", "Download/app.apk", modified = daysAgo(8))
        val recent = TestFixtures.file("new.apk", "Download/new.apk", modified = daysAgo(3))

        assertEquals(JunkCategory.OLD_APK, JunkRules.classify(old, now))
        assertNull(JunkRules.classify(recent, now))
    }

    @Test
    fun `임시 파일은 하루가 지나야 대상이 된다`() {
        val old = TestFixtures.file("trace.log", "Download/trace.log", modified = daysAgo(2))
        val fresh = TestFixtures.file("live.log", "Download/live.log", modified = now - 3_600_000L)
        val temp = TestFixtures.file("cache.tmp", "Download/cache.tmp", modified = daysAgo(5))
        val bak = TestFixtures.file("note.bak", "Download/note.bak", modified = daysAgo(5))

        assertEquals(JunkCategory.TEMP_FILE, JunkRules.classify(old, now))
        assertNull(JunkRules.classify(fresh, now))
        assertEquals(JunkCategory.TEMP_FILE, JunkRules.classify(temp, now))
        assertEquals(JunkCategory.TEMP_FILE, JunkRules.classify(bak, now))
    }

    @Test
    fun `0바이트 파일은 확장자와 관계없이 우선 분류된다`() {
        val emptyApk = TestFixtures.file("ghost.apk", "Download/ghost.apk", size = 0L, modified = daysAgo(30))
        assertEquals(JunkCategory.ZERO_BYTE, JunkRules.classify(emptyApk, now))
    }

    @Test
    fun `50MB 이상 30일 이상 파일만 대용량 찌꺼기로 본다`() {
        val bigOld = TestFixtures.file("movie.zip", "Download/movie.zip", size = 60L * 1024 * 1024, modified = daysAgo(40))
        val bigNew = TestFixtures.file("fresh.zip", "Download/fresh.zip", size = 60L * 1024 * 1024, modified = daysAgo(10))
        val smallOld = TestFixtures.file("small.zip", "Download/small.zip", size = 10L * 1024 * 1024, modified = daysAgo(100))

        assertEquals(JunkCategory.LARGE_OLD_DOWNLOAD, JunkRules.classify(bigOld, now))
        assertNull(JunkRules.classify(bigNew, now))
        assertNull(JunkRules.classify(smallOld, now))
    }

    @Test
    fun `카메라 원본과 찌꺼기 폴더 밖 파일은 절대 포함하지 않는다`() {
        val camera = TestFixtures.file("IMG_1.jpg", "DCIM/Camera/IMG_1.jpg", size = 0L, modified = daysAgo(30))
        val documents = TestFixtures.file("report.tmp", "Documents/report.tmp", modified = daysAgo(30))

        assertNull(JunkRules.classify(camera, now))
        assertNull(JunkRules.classify(documents, now))
    }

    @Test
    fun `스크린샷 폴더의 임시 파일도 대상이다`() {
        val temp = TestFixtures.file("shot.png.tmp", "Pictures/Screenshots/shot.png.tmp", modified = daysAgo(9))
        assertEquals(JunkCategory.TEMP_FILE, JunkRules.classify(temp, now))
    }

    @Test
    fun `한 파일은 한 항목에만 들어가 용량이 중복되지 않는다`() {
        val files = listOf(
            TestFixtures.file("a.apk", "Download/a.apk", size = 80L * 1024 * 1024, modified = daysAgo(40)),
            TestFixtures.file("b.tmp", "Download/b.tmp", size = 2048, modified = daysAgo(3)),
            TestFixtures.file("c.bin", "Download/c.bin", size = 0, modified = daysAgo(3)),
            TestFixtures.file("d.jpg", "Download/d.jpg", size = 5000, modified = daysAgo(3)),
        )

        val groups = JunkRules.classifyAll(files, now)
        val allIds = groups.values.flatten().map { it.id }

        assertEquals(allIds.size, allIds.distinct().size)
        assertEquals(1, groups[JunkCategory.OLD_APK]?.size)
        assertEquals(1, groups[JunkCategory.TEMP_FILE]?.size)
        assertEquals(1, groups[JunkCategory.ZERO_BYTE]?.size)
        assertNull(groups[JunkCategory.LARGE_OLD_DOWNLOAD])
    }
}
