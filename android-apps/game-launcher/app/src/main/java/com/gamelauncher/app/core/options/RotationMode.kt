package com.gamelauncher.app.core.options

/**
 * 실행할 때 적용할 화면 회전 상태.
 * USER_ROTATION 값은 android.view.Surface 의 회전 상수와 같다(0=세로, 1=가로, 2=180°, 3=270°).
 */
enum class RotationMode(
    val label: String,
    val lockRotation: Boolean,
    val userRotation: Int,
) {
    LANDSCAPE("가로 고정", true, 1),
    PORTRAIT("세로 고정", true, 0),
    AUTO("자동 회전", false, 0),
    ;

    companion object {
        fun fromName(name: String?): RotationMode =
            entries.firstOrNull { it.name == name } ?: LANDSCAPE
    }
}
