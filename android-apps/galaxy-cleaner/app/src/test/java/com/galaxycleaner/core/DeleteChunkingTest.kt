package com.galaxycleaner.core

import com.galaxycleaner.core.logic.DeleteChunking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 청크 분할·진행률 문구. 19,882개 실측 규모를 그대로 쓴다. */
class DeleteChunkingTest {

    @Test
    fun `19882개를 200개씩 나누면 100묶음이고 마지막은 82개`() {
        val items = (1..19_882).toList()
        val chunks = DeleteChunking.split(items, 200)

        assertEquals(100, chunks.size)
        assertEquals(200, chunks.first().size)
        assertEquals(82, chunks.last().size)
        assertEquals(19_882, chunks.sumOf { it.size })
        assertTrue(chunks.all { it.size <= DeleteChunking.MAX_CHUNK_SIZE })
        // 순서가 유지되고 중복이 없어야 한다.
        assertEquals(items, chunks.flatten())
    }

    @Test
    fun `청크 크기는 50~250 사이로 보정된다`() {
        assertEquals(200, DeleteChunking.sanitizeChunkSize(0))
        assertEquals(200, DeleteChunking.sanitizeChunkSize(-5))
        assertEquals(50, DeleteChunking.sanitizeChunkSize(1))
        assertEquals(200, DeleteChunking.sanitizeChunkSize(200))
        assertEquals(250, DeleteChunking.sanitizeChunkSize(250))
        assertEquals(250, DeleteChunking.sanitizeChunkSize(10_000))
    }

    @Test
    fun `묶음 수는 올림으로 센다`() {
        assertEquals(0, DeleteChunking.chunkCount(0))
        assertEquals(1, DeleteChunking.chunkCount(1))
        assertEquals(1, DeleteChunking.chunkCount(200))
        assertEquals(2, DeleteChunking.chunkCount(201))
        assertEquals(100, DeleteChunking.chunkCount(19_882))
    }

    @Test
    fun `빈 목록은 빈 묶음`() {
        assertTrue(DeleteChunking.split(emptyList<Int>()).isEmpty())
    }

    @Test
    fun `진행률은 0과 1 사이로 잘린다`() {
        assertEquals(0f, DeleteChunking.progressFraction(0, 19_882), 0.0001f)
        assertEquals(0.5f, DeleteChunking.progressFraction(100, 200), 0.0001f)
        assertEquals(1f, DeleteChunking.progressFraction(200, 200), 0.0001f)
        assertEquals(1f, DeleteChunking.progressFraction(300, 200), 0.0001f)
        assertEquals(1f, DeleteChunking.progressFraction(0, 0), 0.0001f)
    }

    @Test
    fun `진행 문구는 세 자리 쉼표를 넣는다`() {
        assertEquals(
            "1,250 / 19,882개 삭제 중…",
            DeleteChunking.progressLabel(1_250, 19_882),
        )
        assertEquals(
            "19,882 / 19,882개 이동 중…",
            DeleteChunking.progressLabel(19_882, 19_882, verb = "이동"),
        )
        assertEquals("19,882", DeleteChunking.formatCount(19_882))
    }
}
