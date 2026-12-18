package com.gamelauncher.app.core.profile

import com.gamelauncher.app.core.options.LaunchOptions

/**
 * 게임 한 개의 커스텀 프로필(v1.0.1).
 * 게임(패키지)마다 옵션 한 벌을 따로 저장하고, [profileName]으로 여러 용도를 구분한다(예: "기본", "고성능").
 */
data class GameProfile(
    val packageName: String,
    val label: String,
    val profileName: String = DEFAULT_PROFILE_NAME,
    val options: LaunchOptions = LaunchOptions.DEFAULT,
    val updatedAtMillis: Long = 0L,
) {

    fun normalized(): GameProfile = copy(
        packageName = packageName.trim(),
        label = label.trim().ifEmpty { packageName.trim() },
        profileName = profileName.trim().ifEmpty { DEFAULT_PROFILE_NAME }.take(MAX_NAME_LENGTH),
        options = options.normalized(),
    )

    /** 화면에 보여 줄 이름. "젠레스 존 제로 · 기본" 처럼 보인다(이름이 비어 있으면 기본). */
    val displayName: String
        get() = if (profileName.isBlank() || profileName == DEFAULT_PROFILE_NAME) {
            label
        } else {
            "$label · $profileName"
        }

    companion object {
        const val DEFAULT_PROFILE_NAME = "기본"
        const val MAX_NAME_LENGTH = 24
    }
}
