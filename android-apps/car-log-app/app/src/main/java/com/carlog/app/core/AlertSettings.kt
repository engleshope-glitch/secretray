package com.carlog.app.core

/**
 * 소모품 교체 알림 설정 — 켜기/끄기, 알림 시각, 어디까지 알릴지(임박 기준).
 *
 * 값은 앱이 기기에 저장하고(클라우드에 올리지 않는다), 알림을 띄우는 판단은
 * [MaintAlert] 가 한다. 이 파일은 안드로이드 없이 단위 테스트로만 검증한다.
 */
enum class SoonMode(val key: String, val soonDays: Int, val soonKm: Int, val title: String) {
    /** 교체 시기(기준을 넘긴 것)만 알린다. */
    DUE_ONLY("due", 0, 0, "교체 필요만"),

    /** 7일 이내 또는 500km 이내를 함께 알린다(기본). */
    SOON_7_500("soon7", 7, 500, "임박 포함 · 7일 / 500km"),

    /** 30일 이내 또는 1,000km 이내를 함께 알린다(웹앱 화면의 '임박'과 같은 폭). */
    SOON_30_1000("soon30", 30, 1000, "임박 포함 · 30일 / 1,000km");

    val includeSoon: Boolean get() = this != DUE_ONLY

    companion object {
        val DEFAULT = SOON_7_500

        /** 저장된 키 → 설정. 모르는 값이면 기본값. */
        fun of(key: String?): SoonMode = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

data class AlertSettings(
    val enabled: Boolean = true,
    val hour: Int = 9,
    val minute: Int = 0,
    val mode: SoonMode = SoonMode.DEFAULT,
) {

    /** `09:00` 처럼 두 자리로 맞춘 알림 시각. */
    val timeText: String get() = String.format(java.util.Locale.KOREA, "%02d:%02d", hour, minute)

    /** 설정 시트에 한 줄로 보여 줄 요약. 알림이 꺼져 있으면 꺼짐만 알린다. */
    fun summary(): String {
        if (!enabled) return "꺼짐"
        return "켜짐 · 매일 $timeText · ${mode.title}"
    }

    companion object {
        val DEFAULT = AlertSettings()

        /** 저장소에서 읽은 값이 이상해도 화면·알림이 깨지지 않게 다듬는다. */
        fun from(enabled: Boolean?, hour: Int?, minute: Int?, modeKey: String?): AlertSettings =
            AlertSettings(
                enabled = enabled ?: true,
                hour = (hour ?: 9).coerceIn(0, 23),
                minute = (minute ?: 0).coerceIn(0, 59),
                mode = SoonMode.of(modeKey),
            )
    }
}
