package com.gamelauncher.app.core.snapshot

import com.gamelauncher.app.core.values.Conversions
import com.gamelauncher.app.core.values.Formatters

/** 스냅샷을 복원 배너/알림에 보여 줄 문장으로 바꾼다. */
object SnapshotSummary {

    fun interruptionFilterLabel(filter: Int): String = when (filter) {
        1 -> "모든 알림 허용"
        2 -> "우선 순위 알림만"
        3 -> "알림 없음"
        4 -> "무음"
        5 -> "알람만"
        else -> "알 수 없음"
    }

    fun rotationLabel(autoRotate: Boolean, userRotation: Int): String = when {
        autoRotate -> "자동 회전"
        userRotation == 1 -> "가로 고정"
        userRotation == 0 -> "세로 고정"
        else -> "고정(${userRotation * 90}°)"
    }

    /** "방해 금지 · 밝기 45% · 음량 30%" 처럼 짧게. */
    fun compact(snapshot: SettingsSnapshot): String {
        val brightness = Conversions.brightnessToPercent(snapshot.brightness)
        val volume = Conversions.volumeIndexToPercent(snapshot.mediaVolume, snapshot.mediaVolumeMax)
        val rotation = rotationLabel(snapshot.autoRotate, snapshot.userRotation)
        val autoBright = if (snapshot.autoBrightness) "자동" else "수동"
        return "${interruptionFilterLabel(snapshot.interruptionFilter)} · 밝기 $brightness%($autoBright) · 음량 $volume% · $rotation"
    }

    /** 배너에 한 줄씩 보여 줄 항목들. */
    fun lines(snapshot: SettingsSnapshot): List<String> = listOf(
        "방해 금지: ${interruptionFilterLabel(snapshot.interruptionFilter)}",
        "밝기: ${Conversions.brightnessToPercent(snapshot.brightness)}% " +
            "(${if (snapshot.autoBrightness) "자동 밝기" else "수동"})",
        "미디어 음량: ${Conversions.volumeIndexToPercent(snapshot.mediaVolume, snapshot.mediaVolumeMax)}%" +
            " (${snapshot.mediaVolume}/${snapshot.mediaVolumeMax})",
        "화면 회전: ${rotationLabel(snapshot.autoRotate, snapshot.userRotation)}",
    )

    fun capturedAtText(snapshot: SettingsSnapshot): String =
        if (snapshot.capturedAtMillis <= 0L) "시각 정보 없음"
        else "${Formatters.clockTime(snapshot.capturedAtMillis)} 저장"
}
