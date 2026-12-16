package com.galaxycleaner.core.model

import java.util.Locale

/** 저장소 스캔 결과로 얻은 파일 한 건. 순수 데이터(안드로이드 의존 없음). */
data class MediaFile(
    /** 목록/선택 상태에서 쓰는 고유 키. MediaStore 는 "ms:<id>", 파일시스템은 "fs:<경로>". */
    val id: String,
    /** 열람·삭제에 쓰는 URI 문자열 (content:// 또는 file://). */
    val uri: String,
    /** 화면에 보여줄 파일 이름. */
    val displayName: String,
    /** 저장소 기준 상대 경로. 예: "DCIM/Camera/IMG_20260101_101010.jpg" */
    val path: String,
    val sizeBytes: Long,
    /** 마지막 수정 시각 (epoch millis). */
    val lastModified: Long,
    val mimeType: String?,
    val source: FileSource = FileSource.MEDIA_STORE,
) {
    /** 파일이 들어있는 폴더의 상대 경로. 예: "DCIM/Camera" */
    val folder: String
        get() {
            val normalized = path.replace('\\', '/').trimStart('/')
            return if (normalized.contains('/')) normalized.substringBeforeLast('/') else ""
        }

    /** 확장자(소문자, 점 제외). 확장자가 없으면 빈 문자열. */
    val extension: String
        get() = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)

    val isImage: Boolean
        get() = mimeType?.startsWith("image/") == true || extension in IMAGE_EXTENSIONS

    val isAudio: Boolean
        get() = mimeType?.startsWith("audio/") == true || extension in AUDIO_EXTENSIONS

    val isVideo: Boolean
        get() = mimeType?.startsWith("video/") == true || extension in VIDEO_EXTENSIONS

    companion object {
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng")
        val AUDIO_EXTENSIONS = setOf("m4a", "mp3", "wav", "amr", "aac", "ogg", "opus", "flac", "3gp", "3ga", "awb")
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "3gp", "webm", "avi")
    }
}

enum class FileSource {
    /** MediaStore 색인을 통해 찾은 항목 (일반 권한으로 접근 가능). */
    MEDIA_STORE,

    /** 파일 시스템을 직접 순회해 찾은 항목 (전체 파일 접근 권한 필요). */
    FILE_SYSTEM,
}
