package com.picklechat.app.core

/** 내려받는 파일 이름을 다듬는 규칙(경로 구분자·위험한 문자 제거, 확장자 유지). */
object DownloadName {

    private val forbidden = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|', '\n', '\r', '\t')

    /** 주어진 후보들을 차례로 보고 쓸 만한 파일 이름을 고른다. 모두 비면 기본값. */
    fun resolve(candidates: List<String?>, fallback: String = "download"): String {
        candidates.forEach { raw ->
            val name = sanitize(raw)
            if (name.isNotEmpty()) return name
        }
        return fallback
    }

    /** 파일 이름 하나를 다듬는다. 쓸 수 없으면 빈 문자열. */
    fun sanitize(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        var name = trimmed
        forbidden.forEach { name = name.replace(it, '_') }
        name = name.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
        if (name == "." || name == "..") return ""
        name = name.trimStart('.')
        if (name.length > 120) {
            val stem = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "")
            name = if (ext.isEmpty() || ext.length > 8) stem.take(120)
            else stem.take(120 - ext.length - 1) + "." + ext
        }
        return name.trim()
    }
}
