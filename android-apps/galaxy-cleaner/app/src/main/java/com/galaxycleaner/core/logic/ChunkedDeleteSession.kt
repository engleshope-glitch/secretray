package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.MediaFile

/** 시스템 확인 창 한 번의 결과. */
enum class ChunkDecision {
    /** 사용자가 '허용'을 눌렀다. */
    APPROVED,

    /** 사용자가 '취소'를 눌렀다(또는 창을 닫았다). 남은 묶음은 진행하지 않는다. */
    DECLINED,

    /** 이 묶음은 시스템 요청을 만들 수 없어 건너뛴다(나머지는 계속). */
    SKIPPED,
}

/**
 * Android 11+ 에서 `MediaStore.createDeleteRequest` / `createTrashRequest` 를
 * 200개 단위로 순서대로 띄우는 흐름을 관리한다.
 *
 * 한 묶음의 결과가 돌아와야 다음 묶음 요청을 만들 수 있으므로,
 * 이 클래스는 "지금 몇 번째 묶음을 기다리는지"와 승인·건너뜀 누계만 들고 있다.
 */
class ChunkedDeleteSession(
    val files: List<MediaFile>,
    chunkSize: Int = DeleteChunking.DEFAULT_CHUNK_SIZE,
) {
    private val deletable: List<MediaFile> = CameraGuard.filterDeletable(files)
    private val chunks: List<List<MediaFile>> = DeleteChunking.split(deletable, chunkSize)

    val totalCount: Int = files.size
    val totalBytes: Long = files.sumOf { it.sizeBytes }
    val chunkSize: Int = DeleteChunking.sanitizeChunkSize(chunkSize)
    val chunkCount: Int = chunks.size

    /** 카메라 원본 보호 등으로 시스템 요청에 넣지 않은 파일 수. */
    private val protectedCount: Int = files.size - deletable.size

    private var index = 0
    private var declined = false

    /** 승인된 묶음의 파일 수·용량. */
    var approvedCount: Int = 0
        private set
    var approvedBytes: Long = 0L
        private set

    /** 시스템 요청을 만들지 못해 건너뛴 파일 수. */
    private var skippedChunkCount: Int = 0

    /** 승인되지 않아 남은 파일 수(보호 파일 + 건너뛴 묶음). */
    val skippedCount: Int get() = protectedCount + skippedChunkCount

    /** 결과가 확정된 묶음 수. */
    var processedChunks: Int = 0
        private set

    /** 사용자가 취소를 눌러 남은 묶음을 진행하지 않는 상태. */
    val cancelled: Boolean get() = declined

    val finished: Boolean get() = declined || index >= chunks.size

    /** 지금 띄워야 할 묶음. 끝났으면 null. */
    val currentChunk: List<MediaFile>? get() = if (finished) null else chunks[index]

    /** 지금 묶음 번호(1부터). */
    val currentChunkNumber: Int get() = (index + 1).coerceAtMost(chunkCount.coerceAtLeast(1))

    /** 진행률. 승인·건너뜀·보호 파일을 모두 '처리한 것'으로 센다. */
    val processedCount: Int
        get() = approvedCount + skippedChunkCount + protectedCount

    val fraction: Float get() = DeleteChunking.progressFraction(processedCount, totalCount)

    /**
     * 지금 묶음의 결과를 반영한다. 다음 묶음이 남아 있으면 true.
     */
    fun completeCurrent(decision: ChunkDecision): Boolean {
        val chunk = currentChunk ?: return false
        when (decision) {
            ChunkDecision.APPROVED -> {
                approvedCount += chunk.size
                approvedBytes += chunk.sumOf { it.sizeBytes }
            }
            ChunkDecision.SKIPPED -> skippedChunkCount += chunk.size
            ChunkDecision.DECLINED -> declined = true
        }
        index++
        processedChunks++
        return currentChunk != null
    }

    /** 사용자가 중단을 눌렀을 때. 남은 묶음은 처리하지 않는다. */
    fun cancel() {
        declined = true
    }
}
