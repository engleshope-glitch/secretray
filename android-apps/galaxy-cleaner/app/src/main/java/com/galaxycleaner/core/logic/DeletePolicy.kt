package com.galaxycleaner.core.logic

/** 어떤 경로로 삭제할지, 대량 안내를 띄울지 정하는 규칙(안드로이드 의존 없음). */
object DeletePolicy {

    /**
     * 시스템 확인 창(MediaStore.createDeleteRequest / createTrashRequest)을 써야 하는가.
     *
     * - 휴지통 이동은 Android 11+ 에서는 항상 시스템 확인이 필요하다(전체 파일 접근 권한이 있어도).
     * - 영구 삭제는 전체 파일 접근 권한이 있으면 파일을 직접 지울 수 있어 확인 창이 필요 없다.
     * - Android 10 이하에는 휴지통이 없고, 쓰기 권한만 있으면 바로 지울 수 있다.
     */
    fun useSystemRequests(sdkInt: Int, allFilesAccess: Boolean, trash: Boolean): Boolean =
        sdkInt >= 30 && (trash || !allFilesAccess)

    /** 시스템 확인 창을 200개 단위로 여러 번 띄워야 하는 대량 작업인가. */
    fun needsBulkGuide(
        count: Int,
        sdkInt: Int,
        allFilesAccess: Boolean,
        trash: Boolean,
    ): Boolean = useSystemRequests(sdkInt, allFilesAccess, trash) && count > DeleteChunking.DEFAULT_CHUNK_SIZE

    /** 화면에 안내할 시스템 확인 창 횟수. */
    fun requestCount(count: Int): Int = DeleteChunking.chunkCount(count, DeleteChunking.DEFAULT_CHUNK_SIZE)
}
