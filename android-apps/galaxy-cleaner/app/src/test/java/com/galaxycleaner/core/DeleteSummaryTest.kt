package com.galaxycleaner.core

import com.galaxycleaner.core.logic.DeleteSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 완료/중단 요약 문구와 남은 개수·용량 계산. */
class DeleteSummaryTest {

    private val gb = 1024L * 1024L * 1024L

    private fun summary(
        removed: Int = 19_050,
        removedBytes: Long = 24 * gb,
        failed: Int = 12,
        cancelled: Boolean = false,
        trash: Boolean = false,
        scanRefreshed: Boolean = true,
        note: String? = null,
    ) = DeleteSummary(
        totalCount = 19_882,
        totalBytes = 25 * gb,
        removedCount = removed,
        removedBytes = removedBytes,
        failedCount = failed,
        chunkSize = 200,
        chunkCount = 100,
        processedChunks = 96,
        cancelled = cancelled,
        trash = trash,
        scanRefreshed = scanRefreshed,
        note = note,
    )

    @Test
    fun `남은 개수와 용량은 전체에서 실제로 사라진 만큼을 뺀 값`() {
        val result = summary()

        assertEquals(832, result.remainingCount)
        assertEquals(1 * gb, result.remainingBytes)
        assertEquals("정리를 마쳤습니다", result.title)
        assertEquals("삭제 19,050개 · 24.00 GB", result.resultLine())
        assertEquals("남은 파일 832개 · 1.00 GB (삭제 실패 12개 포함)", result.remainingLine())
        assertEquals("200개씩 96/100묶음 처리", result.chunkLine())
    }

    @Test
    fun `중단하면 중단 전까지 처리한 양을 보여 준다`() {
        val result = summary(removed = 1_250, removedBytes = 2 * gb, failed = 0, cancelled = true)

        assertEquals("정리를 중단했습니다", result.title)
        assertEquals("중단 전까지 삭제 1,250개 · 2.00 GB", result.resultLine())
        assertEquals("남은 파일 18,632개 · 23.00 GB", result.remainingLine())
    }

    @Test
    fun `휴지통 이동은 삭제와 다른 낱말을 쓴다`() {
        val result = summary(trash = true)

        assertEquals("휴지통 이동 19,050개 · 24.00 GB", result.resultLine())
    }

    @Test
    fun `다시 읽지 못했거나 안내 문구가 있으면 본문에 덧붙인다`() {
        val result = summary(scanRefreshed = false, note = "빈 폴더 3개도 함께 삭제했습니다.")

        assertEquals(5, result.lines().size)
        assertTrue(result.lines()[3].contains("다시 읽지 못해"))
        assertEquals("빈 폴더 3개도 함께 삭제했습니다.", result.lines()[4])
    }
}
