package com.galaxycleaner.core

import com.galaxycleaner.core.logic.ChunkDecision
import com.galaxycleaner.core.logic.ChunkedDeleteSession
import com.galaxycleaner.core.model.MediaFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** MediaStore 시스템 확인 창을 200개씩 순서대로 띄우는 흐름. */
class ChunkedDeleteSessionTest {

    private fun files(count: Int, vararg extras: MediaFile): List<MediaFile> = buildList {
        repeat(count) { index ->
            add(
                TestFixtures.file(
                    name = "call_$index.m4a",
                    path = "Recordings/Call/call_$index.m4a",
                    size = 1_000L,
                ),
            )
        }
        extras.forEach { add(it) }
    }

    @Test
    fun `19882개는 200개씩 100묶음이 된다`() {
        val session = ChunkedDeleteSession(files(19_882), chunkSize = 200)

        assertEquals(19_882, session.totalCount)
        assertEquals(100, session.chunkCount)
        assertEquals(200, session.currentChunk?.size)
        assertEquals(1, session.currentChunkNumber)
        assertFalse(session.finished)
    }

    @Test
    fun `모든 묶음을 허용하면 100묶음 끝에 완료된다`() {
        val session = ChunkedDeleteSession(files(450), chunkSize = 200)
        var continues = true

        while (continues) {
            continues = session.completeCurrent(ChunkDecision.APPROVED)
        }

        assertEquals(450, session.approvedCount)
        assertEquals(session.totalBytes, session.approvedBytes)
        assertEquals(3, session.processedChunks)
        assertEquals(0, session.remainingCount())
        assertTrue(session.finished)
        assertFalse(session.cancelled)
        assertNull(session.currentChunk)
    }

    @Test
    fun `두 번째 묶음에서 취소하면 거기서 멈추고 남은 수가 계산된다`() {
        val session = ChunkedDeleteSession(files(450), chunkSize = 200)

        assertTrue(session.completeCurrent(ChunkDecision.APPROVED))
        val continues = session.completeCurrent(ChunkDecision.DECLINED)

        assertFalse(continues)
        assertTrue(session.cancelled)
        assertEquals(200, session.approvedCount)
        assertEquals(200L * 1_000L, session.approvedBytes)
        assertEquals(2, session.processedChunks)
        assertEquals(250, session.remainingCount())
        assertNull(session.currentChunk)
    }

    @Test
    fun `요청을 만들지 못한 묶음은 건너뛰고 다음 묶음을 계속한다`() {
        val session = ChunkedDeleteSession(files(450), chunkSize = 200)

        val continues = session.completeCurrent(ChunkDecision.SKIPPED)

        assertTrue(continues)
        assertFalse(session.cancelled)
        assertEquals(0, session.approvedCount)
        assertEquals(200, session.skippedCount)
        assertEquals(2, session.currentChunkNumber)
        // 건너뛴 묶음도 진행률에는 반영된다.
        assertEquals(200, session.processedCount)
    }

    @Test
    fun `카메라 원본은 요청에서 빼고 처음부터 건너뛴 것으로 센다`() {
        val camera = TestFixtures.file("IMG_1.jpg", "DCIM/Camera/IMG_1.jpg")
        val session = ChunkedDeleteSession(files(250, camera), chunkSize = 200)

        assertTrue(session.currentChunk?.none { it.path.startsWith("DCIM/Camera") } == true)
        assertEquals(1, session.skippedCount)
        assertEquals(2, session.chunkCount)

        session.completeCurrent(ChunkDecision.APPROVED)
        session.completeCurrent(ChunkDecision.APPROVED)

        assertEquals(250, session.approvedCount)
        assertEquals(1, session.skippedCount)
        assertEquals(251, session.processedCount)
        assertEquals(1f, session.fraction, 0.0001f)
    }

    private fun ChunkedDeleteSession.remainingCount(): Int = totalCount - approvedCount
}
