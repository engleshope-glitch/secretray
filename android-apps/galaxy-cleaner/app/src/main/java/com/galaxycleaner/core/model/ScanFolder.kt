package com.galaxycleaner.core.model

/** 스크린샷·다운로드 정리에서 기본으로 훑는 폴더. 사용자가 폴더별로 켜고 끌 수 있다. */
enum class ScanFolder(
    val relativePath: String,
    val title: String,
    val description: String,
) {
    PICTURES_SCREENSHOTS(
        relativePath = "Pictures/Screenshots",
        title = "Pictures/Screenshots",
        description = "화면 캡처 기본 저장 위치",
    ),
    DCIM_SCREENSHOTS(
        relativePath = "DCIM/Screenshots",
        title = "DCIM/Screenshots",
        description = "캡처 도구에 따라 여기에도 저장됩니다",
    ),
    DOWNLOAD(
        relativePath = "Download",
        title = "Download",
        description = "내려받은 사진·이미지",
    ),
    ;

    fun contains(path: String): Boolean {
        val relative = path.replace('\\', '/').trimStart('/')
        return relative.startsWith("$relativePath/", ignoreCase = true)
    }

    companion object {
        val DEFAULT = setOf(PICTURES_SCREENSHOTS, DCIM_SCREENSHOTS, DOWNLOAD)
    }
}
