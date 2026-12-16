package com.picklechat.app.push

import com.picklechat.app.core.AlertApi
import com.picklechat.app.core.HttpPost
import org.json.JSONObject

/**
 * FCM 등록 토큰을 Supabase 표(`pickle_chat_fcm_tokens`)에 올리는 규칙.
 *
 * 앱은 공개 키(anon)만 가지고 있으므로 `apikey` 헤더와 `on_conflict=token` upsert 로
 * 자기 토큰 한 줄만 넣거나 갱신한다. 주소·본문 만들기는 순수 함수라 단위 테스트로 고정해 둔다.
 */
object FcmTokens {

    const val TABLE = "pickle_chat_fcm_tokens"
    const val PLATFORM = "android"

    /** upsert 주소 — 주소 끝 슬래시가 겹치지 않게 정리한다. */
    fun upsertUrl(baseUrl: String): String =
        baseUrl.trim().trimEnd('/') + "/rest/v1/" + TABLE + "?on_conflict=token"

    /**
     * upsert 본문 — `token` 이 주 키라 같은 토큰은 새 줄이 아니라 갱신된다.
     * 멤버를 아직 고르지 않았으면 `member_id` 는 null 로 보낸다(서버가 내 글 걸러내기를 건너뜀).
     */
    fun upsertBody(token: String, memberId: String?, platform: String = PLATFORM): String {
        val obj = JSONObject()
        obj.put("token", token.trim())
        obj.put("member_id", if (memberId.isNullOrBlank()) JSONObject.NULL else memberId.trim())
        obj.put("platform", platform)
        return obj.toString()
    }

    /** 지금 고른 멤버와 토큰을 서버에 반영한다. 성공하면 true. */
    fun register(api: AlertApi, token: String, memberId: String?, http: HttpPost): Boolean {
        if (api.url.isBlank() || api.key.isBlank() || token.isBlank()) return false
        val result = http.post(upsertUrl(api.url), api.key, upsertBody(token, memberId))
        return result.code in 200..299
    }
}
