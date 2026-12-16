package com.galaxycleaner.core.logic

/**
 * 대량 정리 한 번의 결과 요약. 화면이 그대로 읽어 다이얼로그에 보여 준다.
 *
 * [removedCount]·[removedBytes] 는 삭제 후 목록을 다시 읽어 실제로 사라진 항목을 센 값이다.
 * (다시 읽지 못한 경우에는 처리 결과로 계산한 값이 들어가고 [scanRefreshed] 가 false 가 된다.)
 */
data class DeleteSummary(
    val totalCount: Int,
    val totalBytes: Long,
    val removedCount: Int,
    val removedBytes: Long,
    val failedCount: Int = 0,
    val chunkSize: Int = DeleteChunking.DEFAULT_CHUNK_SIZE,
    val chunkCount: Int = 0,
    val processedChunks: Int = 0,
    val cancelled: Boolean = false,
    val trash: Boolean = false,
    val scanRefreshed: Boolean = true,
    val note: String? = null,
) {
    val remainingCount: Int get() = (totalCount - removedCount).coerceAtLeast(0)
    val remainingBytes: Long get() = (totalBytes - removedBytes).coerceAtLeast(0)

    val title: String get() = if (cancelled) "정리를 중단했습니다" else "정리를 마쳤습니다"

    val actionLabel: String get() = if (trash) "휴지통 이동" else "삭제"

    fun resultLine(): String {
        val prefix = if (cancelled) "중단 전까지 " else ""
        return "$prefix$actionLabel ${DeleteChunking.formatCount(removedCount)}개 · " +
            SizeFormatter.format(removedBytes)
    }

    fun remainingLine(): String {
        val failNote = if (failedCount > 0) {
            " (삭제 실패 ${DeleteChunking.formatCount(failedCount)}개 포함)"
        } else {
            ""
        }
        return "남은 파일 ${DeleteChunking.formatCount(remainingCount)}개 · " +
            SizeFormatter.format(remainingBytes) + failNote
    }

    fun chunkLine(): String = "${DeleteChunking.formatCount(chunkSize)}개씩 " +
        "${DeleteChunking.formatCount(processedChunks)}/${DeleteChunking.formatCount(chunkCount)}묶음 처리"

    /** 다이얼로그 본문에 한 줄씩 넣을 문장들. */
    fun lines(): List<String> = buildList {
        add(resultLine())
        add(remainingLine())
        add(chunkLine())
        if (!scanRefreshed) {
            add("목록을 다시 읽지 못해 남은 수량은 처리 결과로 계산한 값입니다.")
        }
        if (!note.isNullOrBlank()) add(note)
    }
}
