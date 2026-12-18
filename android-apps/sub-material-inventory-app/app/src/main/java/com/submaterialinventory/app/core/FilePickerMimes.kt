package com.submaterialinventory.app.core

/**
 * 파일 선택(`<input type="file">`)을 안드로이드 문서 선택기로 넘길 때 쓸 MIME 목록.
 *
 * WebView 는 `accept=".xlsx,.xls,.csv"` 또는 `accept=".json,application/json"` 를 그대로 넘겨 준다. 안드로이드 문서 선택기는
 * 확장자가 아니라 MIME 으로 거르기 때문에, 확장자를 MIME 으로 바꿔 줘야
 * 갤럭시 "내 파일"에서 엑셀 파일이 보인다.
 */
object FilePickerMimes {

    const val ALL = "*/*"

    private val xlsx = arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    private val xls = arrayOf("application/vnd.ms-excel")
    private val csv = arrayOf("text/csv", "text/comma-separated-values", "application/csv")
    private val json = arrayOf("application/json", "text/json")
    private val pdf = arrayOf("application/pdf")
    private val img = arrayOf("image/*")

    /**
     * `accept` 값들(예: [".xlsx", ".xls", ".csv"], 전체 파일)을 문서 선택기용 MIME 배열로.
     *
     * - 알 수 없는 확장자만 있으면 모든 파일(별표 슬래시 별표)로 열어 파일을 가리지 않는다.
     * - 엑셀·csv·json 이 있으면 `application/octet-stream` 도 함께 넣는다. 기기·파일 앱에 따라
     *   파일의 MIME 이 octet-stream 으로 잡히면 그 값이 없을 때 목록에서 사라진다.
     */
    fun mimeTypes(acceptTypes: Array<String>?): Array<String> {
        val tokens = acceptTypes
            ?.flatMap { it.split(',') }
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        if (tokens.isEmpty()) return arrayOf(ALL)

        val out = LinkedHashSet<String>()
        var spreadsheet = false
        var known = false
        tokens.forEach { t ->
            when (t) {
                ".xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> {
                    spreadsheet = true; known = true; out += xlsx
                }
                ".xls", "application/vnd.ms-excel" -> {
                    spreadsheet = true; known = true; out += xls
                }
                ".csv", "text/csv" -> {
                    spreadsheet = true; known = true; out += csv
                }
                ".json", "application/json", "text/json" -> {
                    spreadsheet = true; known = true; out += json
                }
                ".pdf", "application/pdf" -> {
                    known = true; out += pdf
                }
                ".png", ".jpg", ".jpeg", ".gif", ".webp", "image/*" -> {
                    known = true; out += img
                }
                ALL -> return arrayOf(ALL)
                else -> Unit // 모르는 확장자는 무시하고, 알려진 것이 하나도 없으면 */* 로 연다.
            }
        }
        if (!known) return arrayOf(ALL)
        if (spreadsheet) out += "application/octet-stream"
        return out.toTypedArray()
    }
}
