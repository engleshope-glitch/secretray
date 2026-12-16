package com.galaxycleaner.core

import com.galaxycleaner.core.logic.BulkDeleteRunner
import com.galaxycleaner.core.logic.BulkDeleteStatus
import com.galaxycleaner.core.logic.ChunkOutcome
import com.galaxycleaner.core.model.MediaFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 청크 실행기: 개수 집계, 실패 처리, 취소(플래그·Job.cancel), 보호 파일. */
@OptIn(ExperimentalCoroutinesApi::class)
class BulkDeleteRunnerTest {

    private fun files(count: Int, vararg extras: MediaFile): List<MediaFile> = buildList {
        repeat(count) { index ->
            add(
                TestFixtures.file(
                    name = "call_$index.m4a",
                    path = "Recordings/Call/call_$index.m4a",
                    size = 1_000L + index,
                ),
            )
        }
        extras.forEach { add(it) }
    }

    @Test
    fun `450개를 200개씩 나누어 모두 지우면 3묶음으로 끝난다`() = runTest {
        val items = files(450)
        val chunkSizes = mutableListOf<Int>()
        val progress = mutableListOf<Int>()

        val summary = BulkDeleteRunner(
            chunkSize = 200,
            onProgress = { progress += it.processedCount },
        ).run(items) { chunk ->
            chunkSizes += chunk.size
            ChunkOutcome(succeeded = chunk)
        }

        assertEquals(listOf(200, 200, 50), chunkSizes)
        assertEquals(BulkDeleteStatus.COMPLETED, summary.status)
        assertEquals(450, summary.deletedCount)
        assertEquals(0, summary.failedCount)
        assertEquals(0, summary.skippedCount)
        assertEquals(summary.totalBytes, summary.freedBytes)
        assertEquals(0, summary.remainingCount)
        // 시작 전 0 + 묶음마다 1회
        assertEquals(listOf(0, 200, 400, 450), progress)
    }

    @Test
    fun `묶음마다 실패한 파일은 실패로 세고 남은 수에 들어간다`() = runTest {
        val items = files(400)

        val summary = BulkDeleteRunner(chunkSize = 200).run(items) { chunk ->
            ChunkOutcome(succeeded = chunk.drop(5), failed = chunk.take(5))
        }

        assertEquals(400, summary.totalCount)
        assertEquals(390, summary.deletedCount)
        assertEquals(10, summary.failedCount)
        assertEquals(0, summary.skippedCount)
        assertEquals(10, summary.remainingCount)
        val failedBytes = items.take(5).sumOf { it.sizeBytes } + items.drop(200).take(5).sumOf { it.sizeBytes }
        assertEquals(summary.totalBytes - failedBytes, summary.freedBytes)
    }

    @Test
    fun `카메라 원본은 삭제 함수로 넘기지 않는다`() = runTest {
        val camera = TestFixtures.file("IMG_20260101.jpg", "DCIM/Camera/IMG_20260101.jpg", size = 5_000)
        val items = files(3, camera)
        var handed: List<MediaFile> = emptyList()

        val summary = BulkDeleteRunner(chunkSize = 200).run(items) { chunk ->
            handed = chunk
            ChunkOutcome(succeeded = chunk)
        }

        assertTrue(handed.none { it.path.startsWith("DCIM/Camera") })
        assertEquals(3, summary.deletedCount)
        assertEquals(1, summary.skippedCount)
        assertEquals(4, summary.totalCount)
        assertFalse(summary.freedBytes == summary.totalBytes)
    }

    @Test
    fun `중단 플래그가 서면 다음 묶음부터 처리하지 않는다`() = runTest {
        var chunksRun = 0
        val summary = BulkDeleteRunner(
            chunkSize = 200,
            stopRequested = { chunksRun >= 1 },
        ).run(files(500)) { chunk ->
            chunksRun++
            ChunkOutcome(succeeded = chunk)
        }

        assertEquals(1, chunksRun)
        assertEquals(BulkDeleteStatus.CANCELLED, summary.status)
        assertTrue(summary.cancelled)
        assertEquals(200, summary.deletedCount)
        assertEquals(300, summary.skippedCount)
        assertEquals(300, summary.remainingCount)
        assertEquals(1, summary.processedChunks)
        assertEquals(3, summary.chunkCount)
    }

    @Test
    fun `한 묶음에서 예외가 나도 전체를 멈추지 않고 그 묶음만 실패로 센다`() = runTest {
        var call = 0
        val summary = BulkDeleteRunner(chunkSize = 200).run(files(450)) { chunk ->
            call++
            if (call == 2) throw IllegalStateException("저장소 오류")
            ChunkOutcome(succeeded = chunk)
        }

        assertEquals(3, summary.processedChunks)
        assertEquals(BulkDeleteStatus.COMPLETED, summary.status)
        assertEquals(250, summary.deletedCount)
        assertEquals(200, summary.failedCount)
        assertEquals(200, summary.remainingCount)
    }

    @Test
    fun `Job cancel 로 중단해도 코루틴 취소로 빠져나온다`() = runTest {
        val started = CompletableDeferred<Unit>()
        val job = launch {
            BulkDeleteRunner(chunkSize = 200).run(files(600)) {
                started.complete(Unit)
                awaitCancellation()
            }
        }

        started.await()
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
    }

    @Test
    fun `19882개도 200개 묶음으로 순서대로 처리하고 진행률이 단조 증가한다`() = runTest {
        val items = files(19_882)
        val sizes = mutableListOf<Int>()
        val fractions = mutableListOf<Float>()

        val summary = BulkDeleteRunner(
            chunkSize = 200,
            onProgress = { fractions += it.fraction },
        ).run(items) { chunk ->
            sizes += chunk.size
            ChunkOutcome(succeeded = chunk)
        }

        assertEquals(100, sizes.size)
        assertEquals(19_882, sizes.sum())
        assertTrue(sizes.all { it <= 200 })
        assertEquals(100, summary.chunkCount)
        assertEquals(19_882, summary.deletedCount)
        assertEquals(100, summary.processedChunks)
        assertEquals(1f, fractions.last(), 0.0001f)
        assertTrue(fractions.zipWithNext().all { (before, after) -> after >= before })
    }
}
