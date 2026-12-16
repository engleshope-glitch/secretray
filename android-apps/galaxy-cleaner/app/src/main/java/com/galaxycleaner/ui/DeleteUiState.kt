package com.galaxycleaner.ui

import android.content.IntentSender
import com.galaxycleaner.core.logic.DeleteChunking
import com.galaxycleaner.core.logic.DeleteSummary

/** 삭제 작업 화면 상태. */
enum class DeletePhase {
    IDLE,
    /** 백그라운드에서 청크를 처리하는 중. */
    RUNNING,
    /** 시스템 확인 창이 떠 있고 결과를 기다리는 중. */
    AWAITING_CONFIRM,
    /** 끝나고 요약을 보여 주는 중. */
    FINISHED,
}

enum class DeleteMode {
    /** 전체 파일 접근 권한으로 파일을 직접 삭제. */
    DIRECT,

    /** MediaStore 시스템 확인 창을 청크마다 띄움. */
    MEDIA_STORE,
}

/** 시스템 확인 창을 띄울 차례. [id] 로 같은 요청을 두 번 띄우지 않는다. */
data class SystemDeleteRequest(
    val id: Long,
    val sender: IntentSender,
    val chunkNumber: Int,
    val chunkCount: Int,
)

data class DeleteUiState(
    val phase: DeletePhase = DeletePhase.IDLE,
    val section: CleanerSection = CleanerSection.SCREENSHOTS,
    val trash: Boolean = false,
    val mode: DeleteMode = DeleteMode.DIRECT,
    val totalCount: Int = 0,
    val totalBytes: Long = 0L,
    val processedCount: Int = 0,
    val deletedCount: Int = 0,
    val failedCount: Int = 0,
    val freedBytes: Long = 0L,
    val chunkSize: Int = DeleteChunking.DEFAULT_CHUNK_SIZE,
    val chunkIndex: Int = 0,
    val chunkCount: Int = 0,
    val pendingRequest: SystemDeleteRequest? = null,
    val summary: DeleteSummary? = null,
    val message: String? = null,
) {
    val active: Boolean get() = phase == DeletePhase.RUNNING || phase == DeletePhase.AWAITING_CONFIRM

    val fraction: Float get() = DeleteChunking.progressFraction(processedCount, totalCount)

    val progressLabel: String
        get() = DeleteChunking.progressLabel(processedCount, totalCount, if (trash) "이동" else "삭제")

    val title: String
        get() = when {
            phase == DeletePhase.AWAITING_CONFIRM -> "시스템 확인을 기다리는 중"
            trash -> "휴지통으로 이동 중"
            else -> "삭제 중"
        }
}
