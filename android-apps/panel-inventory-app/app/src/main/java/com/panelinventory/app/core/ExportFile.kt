package com.panelinventory.app.core

import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * 내려받은 파일(.xlsx · .csv · .json 백업)을 다운로드 폴더에 저장할 때 쓰는 순수 계산들.
 *
 * 안드로이드 WebView 에서는 페이지의 `a[download]` + `Blob` 내려받기가 동작하지 않는다.
 * 그래서 페이지가 만든 파일 바이트를 JS 다리에서 base64 로 받아 여기서 파일로 되돌린다.
 * 이 파일은 기기·프레임워크 없이 단위 테스트로만 검증한다.
 */
object ExportFile {

    /** `.xlsx` 표준 MIME. 일부 기기 파일 앱이 이 값을 모르면 다운로드 폴더에 보이지 않는다. */
    const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val XLS_MIME = "application/vnd.ms-excel"
    const val CSV_MIME = "text/csv"
    const val JSON_MIME = "application/json"

    const val FALLBACK_NAME = "원판재고.xlsx"

    /** 파일 이름에 쓸 수 없는 글자(경로 구분자·윈도/안드로이드 예약 문자). */
    private val ILLEGAL = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

    /** 이름 뒤에 붙는 확장자 — 이 앱이 저장하는 것은 엑셀·csv·JSON 백업 뿐이다. */
    private val FILE_EXT = Regex("\\.(xlsx|xls|csv|json)$", RegexOption.IGNORE_CASE)

    /** 표 형식(엑셀·csv) 내려받기인지 확인할 때 쓰는 확장자. */
    private val SPREADSHEET_EXT = Regex("\\.(xlsx|xls|csv)$", RegexOption.IGNORE_CASE)

    /**
     * JS 에서 넘어온 파일 이름을 기기에 저장해도 되는 이름으로 다듬는다.
     * - 경로가 섞여 들어와도(`../../x.xlsx`) 마지막 조각만 쓴다.
     * - 쓸 수 없는 글자는 `_` 로 바꾸고, 너무 길면 자른다.
     * - 확장자가 없거나 낯설면 `.xlsx` 를 붙인다.
     */
    fun safeName(raw: String?, fallback: String = FALLBACK_NAME): String {
        val base = (raw ?: "")
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        var name = ILLEGAL.replace(base, "_").trim().trim('.')
        if (name.isEmpty()) return fallback
        if (!FILE_EXT.containsMatchIn(name)) {
            // 확장자가 아예 없거나 다른 확장자면 엑셀로 저장한다.
            name = name.substringBeforeLast('.', name) + ".xlsx"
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
        "xlsx" -> XLSX_MIME
        "xls" -> XLS_MIME
        "csv" -> CSV_MIME
        "json" -> JSON_MIME
        else -> XLSX_MIME
    }

    /** 이름이 엑셀/CSV 인지 — 표 형식 내려받기인지 확인할 때 쓴다. */
    fun isSpreadsheet(name: String): Boolean = SPREADSHEET_EXT.containsMatchIn(name)

    /** 이 앱이 저장하는 파일(엑셀·csv·JSON 백업)인지. */
    fun isSupportedFile(name: String): Boolean = FILE_EXT.containsMatchIn(name)

    /** JSON 백업 파일인지(복원에 쓰는 파일). */
    fun isBackupFile(name: String): Boolean =
        name.substringAfterLast('.', "").equals("json", ignoreCase = true)

    /**
     * 저장 완료 안내 창의 제목 — 파일 종류에 맞게.
     * (v1.1.1까지는 JSON 백업에도 "엑셀을 저장했어요" 가 떴다.)
     */
    fun savedTitle(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> "백업 파일을 저장했어요"
        "xlsx", "xls" -> "엑셀을 저장했어요"
        "csv" -> "CSV 파일을 저장했어요"
        else -> "파일을 저장했어요"
    }

    /** base64 를 UTF-8 문자열로. (테스트·로그용) */
    fun decodeBase64Text(base64: String): String = String(decodeBase64(base64), StandardCharsets.UTF_8)
}
