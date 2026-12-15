package com.picklechat.app.core

import org.json.JSONException
import org.json.JSONObject

/**
 * 페이지가 넘겨 준 상태 한 조각 — 마지막으로 읽은 메시지 번호와 Supabase 접속 정보.
 *
 * 페이지 스크립트는 `fetch` 를 감싸 실제로 쓰는 주소(`https://<project>.supabase.co`)와
 * 공개 키(`sb_publishable_…`)를 알아낸다. 앱은 그 값을 그대로 받아 알림 점검에 쓴다
 * (앱에 주소·키를 따로 적어 두지 않으므로 웹앱 설정이 바뀌어도 어긋나지 않는다).
 */
data class AlertSnapshot(
    /** 서버에 올라온 글 중 마지막으로 화면에 들어온 번호. 0 이면 아직 없음. */
    val cursor: Long,
    /** 지금 고른 발신자 id(참고용). */
    val sender: String,
    /** Supabase 프로젝트 주소. 페이지가 아직 API 를 부르지 않았으면 빈 값. */
    val apiUrl: String,
    /** Supabase 공개 키. 빈 값이면 알림 점검을 켤 수 없다. */
    val apiKey: String,
) {

    /** 알림 점검에 쓸 수 있는 접속 정보인가(https + supabase 호스트 + 키). */
    fun api(): AlertApi? {
        val url = apiUrl.trim().trimEnd('/')
        val key = apiKey.trim()
        if (key.isEmpty()) return null
        if (!isSupabaseUrl(url)) return null
        return AlertApi(url, key)
    }

    companion object {

        /**
         * 페이지가 준 JSON 을 읽는다. 깨진 값이면 null.
         * 접속 정보가 비어 있어도 번호는 살린다(페이지가 아직 API 를 부르지 않은 경우).
         */
        fun parse(raw: String?): AlertSnapshot? {
            if (raw.isNullOrBlank()) return null
            val obj = try {
                JSONObject(raw)
            } catch (e: JSONException) {
                return null
            }
            return AlertSnapshot(
                cursor = obj.optLong("cursor", 0L).coerceAtLeast(0L),
                sender = obj.optString("sender", ""),
                apiUrl = obj.optString("apiUrl", "").trim(),
                apiKey = obj.optString("apiKey", "").trim(),
            )
        }

        /** `https://<project>.supabase.co` 형태인가. */
        fun isSupabaseUrl(url: String): Boolean {
            val clean = url.trim().trimEnd('/')
            if (!clean.startsWith("https://", ignoreCase = true)) return false
            val rest = clean.substring("https://".length)
            val host = rest.substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
            if (host.isEmpty() || host.contains('@')) return false
            if (!host.endsWith(".supabase.co")) return false
            val project = host.removeSuffix(".supabase.co")
            if (project.isEmpty() || project.contains('.')) return false
            return rest.length == host.length // 경로가 붙은 주소는 받지 않는다.
        }
    }
}

/** 알림 점검에 쓰는 Supabase 접속 정보. */
data class AlertApi(val url: String, val key: String)
