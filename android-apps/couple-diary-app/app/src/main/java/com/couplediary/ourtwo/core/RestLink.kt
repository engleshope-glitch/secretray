package com.couplediary.ourtwo.core

/**
 * 앱으로 들어오는 주소(딥링크)와 웹앱이 쓰는 주소를 해석하는 순수 함수들.
 *
 * v1.1.0 부터는 초대 링크(`couplediary://join#join=…`, `#join=…`)를 쓰지 않는다.
 * 앱이 받는 딥링크는 Google 승인 복귀 하나뿐이다.
 */
object RestLink {

    const val SCHEME = "couplediary"
    const val WEB_URL = "https://engleshope-glitch.github.io/couple-diary/"

    /** 구글 승인 뒤 앱으로 돌아오는 주소인가 — `couplediary://oauth/done` */
    fun isOAuthReturn(url: String?): Boolean {
        val u = url.orEmpty()
        return u.startsWith("$SCHEME://oauth")
    }

    /** 옛 초대 링크인가 — v1.1.0 에서는 열지 않고 안내만 한다(호환 확인용). */
    fun isOldJoinLink(url: String?): Boolean = url.orEmpty().startsWith("$SCHEME://join")

    /** Drive 사진의 썸네일 주소(`drive.google.com/thumbnail?id=…`)에서 파일 ID. */
    fun thumbFileId(url: String?): String? {
        val u = url.orEmpty()
        if (!u.contains("drive.google.com/thumbnail")) return null
        return queryValue(u, "id")
    }

    fun isThumbUrl(url: String?): Boolean = thumbFileId(url) != null

    /** 웹앱의 Drive 다운로드 주소에서 파일 ID(브리지가 쓰지 않을 때를 대비한 보조). */
    fun mediaFileId(url: String?): String? {
        val u = url.orEmpty()
        val marker = "/drive/v3/files/"
        val idx = u.indexOf(marker)
        if (idx < 0) return null
        return u.substring(idx + marker.length).substringBefore('?').substringBefore('/').ifEmpty { null }
    }

    private fun queryValue(url: String, key: String): String? {
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            if (pair.substring(0, idx) != key) continue
            return try {
                java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            } catch (e: IllegalArgumentException) {
                pair.substring(idx + 1)
            }
        }
        return null
    }
}
