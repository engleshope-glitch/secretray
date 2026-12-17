package com.couplediary.ourtwo.core

import java.util.Base64

/**
 * 사진·백업 파일을 안드로이드 저장소에 넣을 때 쓰는 순수 계산.
 * (MediaStore 호출 자체는 MainActivity 가 하고, 여기서는 이름·형식·폴더만 정한다)
 */
object Saving {

    /** 사진은 Pictures/우리 둘, 그 밖(JSON 백업 등)은 Download/우리 둘 로 둔다. */
    const val FOLDER_NAME = "우리 둘"

    private val BAD = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")

    /** 파일 이름으로 쓸 수 없게 만드는 문자를 지우고, 비면 대체 이름을 쓴다. */
    fun sanitizeName(name: String?, fallback: String): String {
        val cleaned = BAD.replace(name.orEmpty(), "_").trim().trim('.').take(120)
        return if (cleaned.isEmpty()) fallback else cleaned
    }

    fun mimeByName(name: String?): String = when (name.orEmpty().substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "bmp" -> "image/bmp"
        "mp4" -> "video/mp4"
        "json" -> "application/json"
        "txt" -> "text/plain"
        "csv" -> "text/csv"
        "md" -> "text/markdown"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }

    fun isImage(mime: String?): Boolean = mime.orEmpty().startsWith("image/")

    /**
     * MediaStore RELATIVE_PATH. 사진·동영상은 Pictures, 나머지는 Download 로 보낸다.
     * (둘 다 `우리 둘` 폴더 안에 모아 둔다)
     */
    fun relativePath(mime: String?, directoryPictures: String, directoryDownloads: String): String {
        val base = if (isImage(mime) || mime == "video/mp4") directoryPictures else directoryDownloads
        return base + "/" + FOLDER_NAME
    }

    /** `data:image/png;base64,...` 를 (MIME, 바이트) 로. 형식이 아니면 null. */
    fun decodeDataUrl(dataUrl: String?): Pair<String, ByteArray>? {
        val text = dataUrl.orEmpty()
        if (!text.startsWith("data:")) return null
        val comma = text.indexOf(',')
        if (comma < 0) return null
        val meta = text.substring(5, comma)
        val payload = text.substring(comma + 1)
        val mime = meta.substringBefore(';').ifEmpty { "application/octet-stream" }
        val isBase64 = meta.contains("base64", ignoreCase = true)
        return try {
            val bytes = if (isBase64) {
                Base64.getDecoder().decode(payload)
            } else {
                java.net.URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
            }
            mime to bytes
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
