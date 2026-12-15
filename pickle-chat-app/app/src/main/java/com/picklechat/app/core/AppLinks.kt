package com.picklechat.app.core

/**
 * 앱 안에서 열 주소와 바깥 브라우저로 넘길 주소를 가르는 규칙.
 *
 * 단톡방은 GitHub Pages 에 올라간 웹앱이라, 그 경로 안의 주소만 앱 안에서 열고
 * 다른 사이트(설명에 링크된 곳, 메일·전화 등)는 브라우저/다른 앱에 맡긴다.
 * 규칙은 순수 함수라 단위 테스트로 확인한다.
 */
object AppLinks {

    /** 앱이 처음 여는 주소 — 배포된 단톡방 웹앱. */
    const val START_URL = "https://engleshope-glitch.github.io/secretray/pickle-chat/"

    /** 단톡방이 있는 호스트(저장소 Pages 주소). */
    const val HOST = "engleshope-glitch.github.io"

    /** 단톡방 경로. 이 접두사 아래만 앱 안에서 연다. */
    const val PATH = "/secretray/pickle-chat"

    /**
     * 이 주소를 앱의 WebView 안에서 열어야 하는가.
     *
     * - `https` 이고 호스트가 [HOST] 이며 경로가 [PATH] 이거나 그 아래여야 한다.
     * - `/secretray/pickle-chat-old` 처럼 접두사만 같은 다른 폴더는 앱 밖이다.
     * - `http`, `mailto:`, `intent:`, 빈 값은 모두 앱 밖이다.
     */
    fun staysInside(url: String?): Boolean {
        val parts = parse(url) ?: return false
        if (parts.scheme != "https") return false
        if (parts.host != HOST) return false
        if (parts.port.isNotEmpty() && parts.port != "443") return false
        val path = parts.path.ifEmpty { "/" }
        return path == PATH || path == "$PATH/" || path.startsWith("$PATH/")
    }

    /** 같은 호스트의 다른 경로인가(앱 밖으로 넘길 때 안내 문구를 고르는 데 쓴다). */
    fun isSameHost(url: String?): Boolean = parse(url)?.host == HOST

    /** 다운로드에 쓸 파일 이름 후보 — 경로의 마지막 조각(폴더면 null). */
    fun fileNameFrom(url: String?): String? {
        val path = parse(url)?.path ?: return null
        if (path.isEmpty() || path.endsWith("/")) return null
        val last = path.substringAfterLast('/')
        val clean = last.substringBefore('?').substringBefore('#')
        return clean.ifEmpty { null }
    }

    private data class Parts(val scheme: String, val host: String, val port: String, val path: String)

    private fun parse(url: String?): Parts? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase()
        val schemeEnd = lower.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = lower.substring(0, schemeEnd)
        val rest = raw.substring(schemeEnd + 3)
        if (rest.isEmpty()) return null
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority = if (authorityEnd < 0) rest else rest.substring(0, authorityEnd)
        val tail = if (authorityEnd < 0) "" else rest.substring(authorityEnd)
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
        if (host.isEmpty()) return null
        val port = authority.substringAfterLast('@').substringAfter(':', "")
        val path = when {
            tail.isEmpty() -> ""
            tail.startsWith("?") || tail.startsWith("#") -> ""
            else -> tail.substringBefore('?').substringBefore('#')
        }
        return Parts(scheme, host, port, path)
    }
}
