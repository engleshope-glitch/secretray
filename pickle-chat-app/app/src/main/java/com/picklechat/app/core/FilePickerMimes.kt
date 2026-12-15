package com.picklechat.app.core

/**
 * 파일 선택(`<input type="file">`)을 안드로이드 문서 선택기로 넘길 때 쓸 MIME 목록.
 *
 * 단톡방 v1.0.0 에는 아직 파일 첨부가 없지만, 웹앱이 첨부를 받게 되면
 * `accept` 값을 그대로 문서 선택기에 넘기면 확장자로 거르지 못해 파일이 목록에서 사라진다.
 * 그래서 확장자를 MIME 으로 바꿔 두고, 모르는 값만 있으면 전체 파일로 연다.
 */
object FilePickerMimes {

    const val ALL = "*/*"

    private val json = arrayOf("application/json", "text/json")
    private val text = arrayOf("text/plain")
    private val pdf = arrayOf("application/pdf")
    private val image = arrayOf("image/*")
    private val audio = arrayOf("audio/*")
    private val video = arrayOf("video/*")

    fun mimeTypes(acceptTypes: Array<String>?): Array<String> {
        val tokens = acceptTypes
            ?.flatMap { it.split(',') }
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        if (tokens.isEmpty()) return arrayOf(ALL)

        val out = LinkedHashSet<String>()
        var known = false
        var data = false
        tokens.forEach { t ->
            when (t) {
                ".json", "application/json", "text/json" -> {
                    known = true; data = true; out += json
                }
                ".txt", "text/plain", ".sql", ".md", ".log" -> {
                    known = true; out += text
                }
                ".pdf", "application/pdf" -> {
                    known = true; out += pdf
                }
                ".png", ".jpg", ".jpeg", ".gif", ".webp", "image/*" -> {
                    known = true; out += image
                }
                ".mp3", ".m4a", ".wav", "audio/*" -> {
                    known = true; out += audio
                }
                ".mp4", ".mov", ".webm", "video/*" -> {
                    known = true; out += video
                }
                ALL -> return arrayOf(ALL)
                else -> Unit
            }
        }
        if (!known) return arrayOf(ALL)
        if (data) out += "application/octet-stream"
        return out.toTypedArray()
    }
}
