package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.MediaFile
import java.util.Locale

/**
 * 통화 녹음 판정 규칙.
 *
 * 삼성 갤럭시 기본 통화 녹음은 보통 아래 폴더에 .m4a 로 저장된다.
 *  - Recordings/Call
 *  - Call
 *  - Recordings/Call recordings (일부 모델/지역)
 *  - Sounds/Call (구형)
 */
object RecordingRules {

    /** 폴더 이름 조각으로 "통화 녹음 폴더"임을 알아본다. */
    private val CALL_DIR_TOKENS = setOf(
        "call",
        "calls",
        "call recording",
        "call recordings",
        "callrecording",
        "callrecordings",
        "통화 녹음",
        "통화녹음",
    )

    /** Recordings 루트(대체 스캔용). */
    private val RECORDINGS_ROOT_TOKENS = setOf("recordings", "recording", "recordings(통화)")

    fun pathSegments(path: String): List<String> =
        CameraGuard.toRelativePath(path).lowercase(Locale.ROOT)
            .split('/')
            .filter { it.isNotBlank() }

    /** 파일이 "통화 녹음" 폴더에 있는지. */
    fun isCallRecording(file: MediaFile): Boolean = isCallRecordingPath(file.path) && file.isAudio

    fun isCallRecordingPath(path: String): Boolean {
        val directories = pathSegments(path).dropLast(1)
        if (directories.isEmpty()) return false
        return directories.any { segment ->
            segment in CALL_DIR_TOKENS ||
                segment.replace("-", " ").replace("_", " ").trim() in CALL_DIR_TOKENS ||
                segment.contains("call recording") ||
                segment.contains("callrec")
        }
    }

    /** Recordings 루트 아래인지(통화 폴더가 따로 없을 때의 대체 스캔 범위). */
    fun isUnderRecordingsRoot(path: String): Boolean {
        val segments = pathSegments(path).dropLast(1)
        return segments.firstOrNull()?.let { it in RECORDINGS_ROOT_TOKENS } == true
    }

    /** 오디오 확장자만 남긴다(이미지·문서 제외). */
    fun audioOnly(files: List<MediaFile>): List<MediaFile> = files.filter { it.isAudio }
}
