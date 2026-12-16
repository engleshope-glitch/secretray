package com.calendarmanager.calendar.data

import com.calendarmanager.calendar.core.json.Json
import com.calendarmanager.calendar.core.json.JsonValue

/**
 * 로그인 세션 — 일정수첩(웹)과 같은 Supabase Auth 응답을 그대로 담는다.
 *
 * 저장 위치는 앱 전용 SharedPreferences 이며, 다른 앱은 읽을 수 없다.
 */
data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    /** 액세스 토큰 만료 시각(epoch millis). */
    val expiresAt: Long,
    /** 마지막으로 성공한 동기화의 원격 `updated_at`. */
    val lastSyncedAt: String? = null,
    /** 마지막으로 성공한 동기화 시각(기기 기준 ISO). */
    val lastSyncedLocalAt: String? = null,
) {
    fun toJson(): JsonValue.Obj = JsonValue.Obj.of(
        "access_token" to JsonValue.Str(accessToken),
        "refresh_token" to JsonValue.Str(refreshToken),
        "user_id" to JsonValue.Str(userId),
        "email" to JsonValue.Str(email),
        "expires_at" to JsonValue.Num(expiresAt.toString()),
        "last_synced_at" to JsonValue.ofNullable(lastSyncedAt),
        "last_synced_local_at" to JsonValue.ofNullable(lastSyncedLocalAt),
    )

    fun withTokens(
        accessToken: String = this.accessToken,
        refreshToken: String = this.refreshToken,
        expiresAt: Long = this.expiresAt,
    ): AuthSession = copy(accessToken = accessToken, refreshToken = refreshToken, expiresAt = expiresAt)

    fun withSyncedAt(remoteUpdatedAt: String?, localIso: String): AuthSession =
        copy(lastSyncedAt = remoteUpdatedAt ?: lastSyncedAt, lastSyncedLocalAt = localIso)

    /** 만료가 1분 이내면 미리 갱신한다(웹과 같은 여유). */
    fun needsRefresh(nowMillis: Long = System.currentTimeMillis()): Boolean =
        expiresAt - nowMillis <= 60_000

    companion object {
        fun fromJson(obj: JsonValue.Obj?): AuthSession? {
            if (obj == null) return null
            val token = obj.string("access_token").orEmpty()
            val userId = obj.string("user_id").orEmpty()
            if (token.isEmpty() || userId.isEmpty()) return null
            val expires = (obj["expires_at"] as? JsonValue.Num)?.long ?: 0L
            return AuthSession(
                accessToken = token,
                refreshToken = obj.string("refresh_token").orEmpty(),
                userId = userId,
                email = obj.string("email").orEmpty(),
                expiresAt = expires,
                lastSyncedAt = obj.string("last_synced_at"),
                lastSyncedLocalAt = obj.string("last_synced_local_at"),
            )
        }

        /** Supabase Auth 응답(`/auth/v1/token`)을 세션으로. */
        fun fromAuthResponse(body: String?, previous: AuthSession? = null, nowMillis: Long = System.currentTimeMillis()): AuthSession? {
            val obj = Json.parseObjectOrNull(body) ?: return null
            val access = obj.string("access_token") ?: return null
            val user = obj.obj("user")
            val expiresIn = (obj["expires_in"] as? JsonValue.Num)?.long ?: 3600L
            val expiresAt = (obj["expires_at"] as? JsonValue.Num)?.long?.times(1000)
                ?: (nowMillis + expiresIn * 1000)
            return AuthSession(
                accessToken = access,
                refreshToken = obj.string("refresh_token") ?: previous?.refreshToken.orEmpty(),
                userId = user?.string("id") ?: previous?.userId.orEmpty(),
                email = user?.string("email") ?: previous?.email.orEmpty(),
                expiresAt = expiresAt,
                lastSyncedAt = previous?.lastSyncedAt,
                lastSyncedLocalAt = previous?.lastSyncedLocalAt,
            )
        }
    }
}
