package com.galaxycleaner.core

import com.galaxycleaner.core.model.MediaFile
import java.time.LocalDateTime
import java.time.ZoneId

/** 테스트에서 쓰는 공통 도우미. */
object TestFixtures {

    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")

    fun millis(dateTime: LocalDateTime): Long =
        dateTime.atZone(ZONE).toInstant().toEpochMilli()

    fun file(
        name: String,
        path: String,
        size: Long = 1024L,
        modified: Long = 0L,
        mime: String? = null,
    ): MediaFile = MediaFile(
        id = "ms:$path",
        uri = "content://media/external/file/1",
        displayName = name,
        path = path,
        sizeBytes = size,
        lastModified = modified,
        mimeType = mime,
        source = com.galaxycleaner.core.model.FileSource.MEDIA_STORE,
    )
}
