package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.MediaFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 청크 하나의 처리 결과. 성공/실패 파일을 정확히 나눠 돌려준다. */
data class ChunkOutcome(
    val succeeded: List<MediaFile> = emptyList(),
    val failed: List<MediaFile> = emptyList(),
) {
    companion object {
        /** 청크 전체가 실패했을 때(예외 등). */
        fun allFailed(files: List<MediaFile>): ChunkOutcome = ChunkOutcome(failed = files)
    }
}

enum class BulkDeleteStatus { COMPLETED, CANCELLED }

/** 청크 경계마다 화면에 알리는 진행 상황. */
data class BulkDeleteProgress(
    val totalCount: Int,
    val processedCount: Int,
    val deletedCount: Int,
    val failedCount: Int,
    val totalBytes: Long,
    val freedBytes: Long,
    /** 방금 끝난 묶음 번호(1부터). 아직 시작 전이면 0. */
    val chunkIndex: Int,
    val chunkCount: Int,
    val chunkSize: Int,
) {
    val remainingCount: Int get() = (totalCount - processedCount).coerceAtLeast(0)
    val fraction: Float get() = DeleteChunking.progressFraction(processedCount, totalCount)
    val label: String get() = DeleteChunking.progressLabel(processedCount, totalCount)
}

/** 러너 한 번의 결과. */
data class BulkDeleteSummary(
    val totalCount: Int,
    val deletedCount: Int,
    val failedCount: Int,
    /** 카메라 원본 보호 등으로 아예 넘기지 않은 파일 + 중단 후 남은 파일. */
    val skippedCount: Int,
    val totalBytes: Long,
    val freedBytes: Long,
    val chunkSize: Int,
    val chunkCount: Int,
    val processedChunks: Int,
    val status: BulkDeleteStatus,
) {
    val cancelled: Boolean get() = status == BulkDeleteStatus.CANCELLED
    val remainingCount: Int get() = (totalCount - deletedCount).coerceAtLeast(0)
    val remainingBytes: Long get() = (totalBytes - freedBytes).coerceAtLeast(0)
}

/**
 * 대량 삭제를 [chunkSize] 개씩 끊어 순서대로 실행하는 순수 로직(안드로이드 의존 없음).
 *
 * - 한 묶음이 끝날 때마다 [onProgress] 로 진행률을 알린다(UI 스레드에서 호출됨).
 * - 묶음 경계에서 [stopRequested] 플래그와 코루틴 취소(Job.cancel)를 모두 확인한다.
 * - 한 묶음에서 예외가 나도 전체를 멈추지 않고 그 묶음만 실패로 기록하고 다음 묶음으로 간다.
 * - 카메라 원본([CameraGuard])은 어떤 경우에도 삭제 함수로 넘기지 않는다.
 */
class BulkDeleteRunner(
    chunkSize: Int = DeleteChunking.DEFAULT_CHUNK_SIZE,
    private val stopRequested: () -> Boolean = { false },
    private val onProgress: (BulkDeleteProgress) -> Unit = {},
) {

    val chunkSize: Int = DeleteChunking.sanitizeChunkSize(chunkSize)

    suspend fun run(
        files: List<MediaFile>,
        deleteChunk: suspend (List<MediaFile>) -> ChunkOutcome,
    ): BulkDeleteSummary {
        val totalBytes = files.sumOf { it.sizeBytes }
        val deletable = CameraGuard.filterDeletable(files)
        val chunks = DeleteChunking.split(deletable, chunkSize)

        var deletedCount = 0
        var failedCount = 0
        var freedBytes = 0L
        var processedCount = 0
        var processedChunks = 0
        var status = BulkDeleteStatus.COMPLETED

        onProgress(
            BulkDeleteProgress(
                totalCount = files.size,
                processedCount = 0,
                deletedCount = 0,
                failedCount = 0,
                totalBytes = totalBytes,
                freedBytes = 0L,
                chunkIndex = 0,
                chunkCount = chunks.size,
                chunkSize = chunkSize,
            ),
        )

        for ((index, chunk) in chunks.withIndex()) {
            if (stopRequested()) {
                status = BulkDeleteStatus.CANCELLED
                break
            }
            // Job.cancel() 로도 묶음 경계에서 멈출 수 있게 한다.
            currentCoroutineContext().ensureActive()

            val outcome = try {
                deleteChunk(chunk)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ChunkOutcome.allFailed(chunk)
            }

            // 구현이 묶음 밖 항목을 돌려주더라도 집계가 어긋나지 않게 이 묶음 것만 센다.
            val chunkIds = chunk.mapTo(HashSet(chunk.size)) { it.id }
            val succeeded = outcome.succeeded.filter { it.id in chunkIds }
            val succeededIds = succeeded.mapTo(HashSet(succeeded.size)) { it.id }
            val reportedFailed = outcome.failed.filter { it.id in chunkIds && it.id !in succeededIds }
            val failedIds = reportedFailed.mapTo(HashSet(reportedFailed.size)) { it.id }
            val missing = chunk.filter { it.id !in succeededIds && it.id !in failedIds }

            deletedCount += succeeded.size
            failedCount += reportedFailed.size + missing.size
            freedBytes += succeeded.sumOf { it.sizeBytes }
            processedCount += chunk.size
            processedChunks++

            onProgress(
                BulkDeleteProgress(
                    totalCount = files.size,
                    processedCount = processedCount,
                    deletedCount = deletedCount,
                    failedCount = failedCount,
                    totalBytes = totalBytes,
                    freedBytes = freedBytes,
                    chunkIndex = index + 1,
                    chunkCount = chunks.size,
                    chunkSize = chunkSize,
                ),
            )
        }

        val skipped = (files.size - deletedCount - failedCount).coerceAtLeast(0)
        return BulkDeleteSummary(
            totalCount = files.size,
            deletedCount = deletedCount,
            failedCount = failedCount,
            skippedCount = skipped,
            totalBytes = totalBytes,
            freedBytes = freedBytes,
            chunkSize = chunkSize,
            chunkCount = chunks.size,
            processedChunks = processedChunks,
            status = status,
        )
    }
}
