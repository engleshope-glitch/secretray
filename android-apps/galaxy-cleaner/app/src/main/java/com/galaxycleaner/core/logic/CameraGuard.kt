package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.FileSource
import com.galaxycleaner.core.model.MediaFile
import java.util.Locale

/**
 * 카메라 원본 보호 장치.
 *
 * 이 앱에서 지울 수 있는 목록에는 DCIM/Camera 아래 파일이 절대 들어가지 않는다.
 * 스캔 단계(MediaStoreScanner / FileWalker)와 삭제 직전 단계에서 두 번 확인한다.
 */
@Suppress("SdCardPath")
object CameraGuard {

    /** 보호 대상 폴더(저장소 루트 기준). */
    val PROTECTED_FOLDERS = listOf("DCIM/Camera")

    private val STORAGE_PREFIXES = listOf(
        "/storage/emulated/0/",
        "/storage/emulated/",
        "/storage/self/primary/",
        "/mnt/sdcard/",
        "/sdcard/",
        "/storage/",
    )

    /** 어떤 형태의 경로든 "저장소 루트 기준 상대 경로"로 바꾼다. */
    fun toRelativePath(rawPath: String): String {
        var path = rawPath.replace('\\', '/').trim()
        for (prefix in STORAGE_PREFIXES) {
            val index = path.indexOf(prefix)
            if (index >= 0) {
                path = path.substring(index + prefix.length)
                break
            }
        }
        while (path.contains("//")) path = path.replace("//", "/")
        return path.trimStart('/')
    }

    /** DCIM/Camera(대소문자 무관) 아래 경로인지. */
    fun isProtected(rawPath: String): Boolean {
        val relative = toRelativePath(rawPath).lowercase(Locale.ROOT)
        return PROTECTED_FOLDERS.any { protected ->
            val key = protected.lowercase(Locale.ROOT)
            relative == key || relative.startsWith("$key/")
        }
    }

    /** 폴더 경로(끝 슬래시 허용)가 보호 대상인지. */
    fun isProtectedFolder(folderPath: String): Boolean = isProtected(folderPath)

    /**
     * 목록을 (지워도 되는 파일, 보호된 파일)로 나눈다.
     * 보호된 파일은 화면에 "제외됨"으로만 알려 주고 선택할 수 없다.
     */
    fun partition(files: List<MediaFile>): Pair<List<MediaFile>, List<MediaFile>> {
        val safe = ArrayList<MediaFile>(files.size)
        val blocked = ArrayList<MediaFile>()
        for (file in files) {
            if (isProtected(file.path)) blocked += file else safe += file
        }
        return safe to blocked
    }

    /** 삭제 직전 최종 확인. 하나라도 보호 대상이면 그 항목은 빼고 돌려준다. */
    fun filterDeletable(files: List<MediaFile>): List<MediaFile> =
        files.filterNot { isProtected(it.path) }

    /** 전체 파일 접근 권한이 없을 때도 MediaStore 경로로 보호 여부를 판단할 수 있게 한다. */
    fun isMediaStoreProtected(file: MediaFile): Boolean =
        file.source == FileSource.MEDIA_STORE && isProtected(file.path)
}
