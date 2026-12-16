package com.ledgermanager.ledger.core

/**
 * 다운로드 폴더에 저장할 때 쓰는 파일 이름·MIME 규칙 (v1.0.15).
 *
 * 웹 화면(`www/index.html`)이 만든 글자를 `LedgerAndroid.saveBackup`·`saveCsv` 로 받아
 * MediaStore 에 넣기 전에 여기서 한 번 다듬는다. 안드로이드 클래스에 기대지 않는 순수 함수라
 * JVM 단위 테스트로 규칙을 고정해 둔다.
 */
object BackupFile {
    const val FALLBACK_JSON = "가계부-백업.json"
    const val FALLBACK_CSV = "가계부-내역.csv"

    /** 파일 이름에 쓸 수 없는 문자(경로·와일드카드·따옴표 등) */
    private val UNSAFE = Regex("[\\\\/:*?\"<>|]")

    /** MediaStore 에 넣을 이름 — 위험한 문자는 `_` 로 바꾸고 80자로 자른다.
     *  쓸 만한 글자가 하나도 남지 않으면(예: `////`) 넘겨받은 기본 이름을 쓴다. */
    fun safeDownloadName(name: String?, fallback: String = FALLBACK_JSON): String {
        val cleaned = (name ?: fallback).replace(UNSAFE, "_").trim().take(80)
        return if (cleaned.any { it.isLetterOrDigit() }) cleaned else fallback
    }

    /** 확장자로 정하는 MIME — CSV 는 `text/csv`, 나머지는 JSON 백업으로 본다. */
    fun mimeFor(name: String): String =
        if (name.endsWith(".csv", ignoreCase = true)) "text/csv" else "application/json"

    /** 토스트에 쓸 짧은 이름 — `JSON` / `CSV`. */
    fun kindLabel(name: String): String =
        if (name.endsWith(".csv", ignoreCase = true)) "CSV" else "JSON"
}
