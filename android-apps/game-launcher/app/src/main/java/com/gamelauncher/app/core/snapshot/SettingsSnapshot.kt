package com.gamelauncher.app.core.snapshot

/**
 * 게임을 실행하기 직전의 기기 설정을 담아 두는 값.
 * 숫자는 모두 안드로이드 상수 그대로이며, 이 클래스는 안드로이드에 기대지 않는다.
 */
data class SettingsSnapshot(
    val capturedAtMillis: Long,
    /** NotificationManager.INTERRUPTION_FILTER_* */
    val interruptionFilter: Int,
    val autoBrightness: Boolean,
    /** 0~255 */
    val brightness: Int,
    val mediaVolume: Int,
    val mediaVolumeMax: Int,
    val autoRotate: Boolean,
    /** Surface.ROTATION_* */
    val userRotation: Int,
) {

    fun toPrefsMap(): Map<String, String> = mapOf(
        KEY_CAPTURED_AT to capturedAtMillis.toString(),
        KEY_FILTER to interruptionFilter.toString(),
        KEY_AUTO_BRIGHTNESS to if (autoBrightness) "1" else "0",
        KEY_BRIGHTNESS to brightness.toString(),
        KEY_VOLUME to mediaVolume.toString(),
        KEY_VOLUME_MAX to mediaVolumeMax.toString(),
        KEY_AUTO_ROTATE to if (autoRotate) "1" else "0",
        KEY_USER_ROTATION to userRotation.toString(),
    )

    /** 부가 설명 없이 값만 있는지(복원 가능 여부). */
    fun isComplete(): Boolean =
        interruptionFilter >= 0 && brightness in 0..255 && mediaVolume >= 0 &&
            mediaVolumeMax > 0 && mediaVolume <= mediaVolumeMax

    fun sameAs(other: SettingsSnapshot): Boolean =
        interruptionFilter == other.interruptionFilter &&
            autoBrightness == other.autoBrightness &&
            brightness == other.brightness &&
            mediaVolume == other.mediaVolume &&
            autoRotate == other.autoRotate &&
            userRotation == other.userRotation

    companion object {
        const val KEY_CAPTURED_AT = "snapshot_captured_at"
        const val KEY_FILTER = "snapshot_filter"
        const val KEY_AUTO_BRIGHTNESS = "snapshot_auto_brightness"
        const val KEY_BRIGHTNESS = "snapshot_brightness"
        const val KEY_VOLUME = "snapshot_volume"
        const val KEY_VOLUME_MAX = "snapshot_volume_max"
        const val KEY_AUTO_ROTATE = "snapshot_auto_rotate"
        const val KEY_USER_ROTATION = "snapshot_user_rotation"

        val KEYS = setOf(
            KEY_CAPTURED_AT, KEY_FILTER, KEY_AUTO_BRIGHTNESS, KEY_BRIGHTNESS,
            KEY_VOLUME, KEY_VOLUME_MAX, KEY_AUTO_ROTATE, KEY_USER_ROTATION,
        )

        /** 저장 값이 하나라도 빠지거나 숫자가 깨졌으면 null 을 돌려 복원을 막는다. */
        fun fromPrefsMap(map: Map<String, String?>): SettingsSnapshot? {
            val filter = map[KEY_FILTER]?.toIntOrNull() ?: return null
            val autoBrightness = map[KEY_AUTO_BRIGHTNESS]?.toBooleanFlag() ?: return null
            val brightness = map[KEY_BRIGHTNESS]?.toIntOrNull() ?: return null
            val volume = map[KEY_VOLUME]?.toIntOrNull() ?: return null
            val volumeMax = map[KEY_VOLUME_MAX]?.toIntOrNull() ?: return null
            val autoRotate = map[KEY_AUTO_ROTATE]?.toBooleanFlag() ?: return null
            val userRotation = map[KEY_USER_ROTATION]?.toIntOrNull() ?: return null
            val capturedAt = map[KEY_CAPTURED_AT]?.toLongOrNull() ?: 0L
            val snapshot = SettingsSnapshot(
                capturedAtMillis = capturedAt,
                interruptionFilter = filter,
                autoBrightness = autoBrightness,
                brightness = brightness,
                mediaVolume = volume,
                mediaVolumeMax = volumeMax,
                autoRotate = autoRotate,
                userRotation = userRotation,
            )
            return snapshot.takeIf { it.isComplete() }
        }

        private fun String.toBooleanFlag(): Boolean? = when (this) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
    }
}
