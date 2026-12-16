package com.carlog.app.core

import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * 페이지가 만든 백업(JSON)·가계부 호환(JSON/CSV) 파일을 기기에 저장할 때 쓰는 순수 계산들.
 *
 * 안드로이드 WebView 에서는 페이지의 `a[download]` + `Blob` 내려받기가 동작하지 않는다.
 * 그래서 페이지가 만든 파일 바이트를 JS 다리에서 base64 로 받아 여기서 파일로 되돌린다.
 * 이 파일은 기기·프레임워크 없이 단위 테스트로만 검증한다.
 */
object ExportFile {

    const val JSON_MIME = "application/json"
    const val CSV_MIME = "text/csv"
    const val OCTET_MIME = "application/octet-stream"

    const val FALLBACK_NAME = "차계부-백업.json"

    /** 파일 이름에 쓸 수 없는 글자(경로 구분자·윈도/안드로이드 예약 문자). */
    private val ILLEGAL = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

    /** 이 앱이 저장하는 파일 확장자 — 차계부 백업/내보내기는 JSON 과 CSV 뿐이다. */
    private val DATA_EXT = Regex("\\.(json|csv)$", RegexOption.IGNORE_CASE)

    /** 이름 뒤에 붙일 확장자 — 이름에 확장자가 없거나 낯설 때. */
    private fun fallbackExtOf(fallback: String): String {
        val ext = fallback.substringAfterLast('.', "")
        return if (ext.isEmpty()) "json" else ext
    }

    /**
     * JS 에서 넘어온 파일 이름을 기기에 저장해도 되는 이름으로 다듬는다.
     * - 경로가 섞여 들어와도(`../../x.json`) 마지막 조각만 쓴다.
     * - 쓸 수 없는 글자는 `_` 로 바꾸고, 너무 길면 자른다.
     * - 확장자가 없거나 낯설면 [fallback] 의 확장자(기본 `.json`)를 붙인다.
     */
    fun safeName(raw: String?, fallback: String = FALLBACK_NAME): String {
        val base = (raw ?: "")
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        var name = ILLEGAL.replace(base, "_").trim().trim('.')
        if (name.isEmpty()) return fallback
        if (!DATA_EXT.containsMatchIn(name)) {
            name = name.substringBeforeLast('.', name) + "." + fallbackExtOf(fallback)
        }
        val stem = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.')
        val maxStem = 80
        val trimmed = if (stem.length > maxStem) stem.take(maxStem) else stem
        return if (trimmed.isEmpty()) fallback else "$trimmed.$ext".replace("..", ".")
    }

    /** base64 문자열을 파일 바이트로 되돌린다. 잘못된 값이면 [IllegalArgumentException]. */
    fun decodeBase64(base64: String): ByteArray {
        val cleaned = base64.trim()
        require(cleaned.isNotEmpty()) { "empty" }
        return Base64.getMimeDecoder().decode(cleaned)
    }

    /** 이름으로 MIME 을 고른다(다운로드 폴더·공유 시트가 파일 종류를 알아보게). */
    fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> JSON_MIME
        "csv" -> CSV_MIME
        "txt" -> "text/plain"
        else -> OCTET_MIME
    }

    /** 이름이 차계부가 내보내는 데이터 파일(JSON/CSV)인지. */
    fun isDataFile(name: String): Boolean = DATA_EXT.containsMatchIn(name)

    /** base64 를 UTF-8 문자열로. (테스트·로그용) */
    fun decodeBase64Text(base64: String): String = String(decodeBase64(base64), StandardCharsets.UTF_8)
}
