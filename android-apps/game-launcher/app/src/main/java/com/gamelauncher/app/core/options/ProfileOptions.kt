package com.gamelauncher.app.core.options

/**
 * v1.0.1 — 게임별 프로필에서 고르는 추가 선택지.
 *
 * 해상도·프레임·성능 모드는 안드로이드가 다른 앱의 화면에 직접 적용하도록 허용하지 않는다.
 * 그래서 이 값들은 프로필에 저장해 두고, 실행할 때 "이 게임은 이 설정이 좋아요" 안내(토스트·알림)와
 * 화면의 권장 설정 카드로 보여 준다. 밝기·음량·회전·방해 금지·백그라운드 정리는 그대로 실제 적용된다.
 */

/** 게임에 권장하는 해상도(게임 내 그래픽 설정에서 고를 값). */
enum class ResolutionMode(val label: String, val detail: String) {
    AUTO("자동", "게임 기본 해상도"),
    QHD("QHD+", "1440p · 선명함 우선"),
    FHD("FHD+", "1080p · 균형"),
    HD("HD+", "720p · 부드러움 우선"),
    SD("SD", "480p · 절전 우선"),
    ;

    companion object {
        fun fromName(name: String?): ResolutionMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** 게임에 권장하는 프레임 상한(게임 내 설정에서 고를 값). */
enum class FrameLimit(val label: String, val fps: Int) {
    AUTO("자동", 0),
    FPS_30("30", 30),
    FPS_60("60", 60),
    FPS_90("90", 90),
    FPS_120("120", 120),
    FPS_144("144", 144),
    FPS_165("165", 165),
    ;

    /** "120fps" 처럼 보여 준다. 자동이면 null. */
    val fpsLabel: String? get() = if (fps > 0) "${fps}fps" else null

    companion object {
        fun fromName(name: String?): FrameLimit = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** 게임에 권장하는 성능 모드. */
enum class PerformanceMode(val label: String, val detail: String) {
    AUTO("자동", "기기 기본"),
    POWER_SAVER("절전", "발열·배터리 아끼기"),
    BALANCED("균형", "발열과 성능의 중간"),
    PERFORMANCE("고성능", "프레임 우선"),
    MAX("최대", "최고 성능 · 발열 주의"),
    ;

    companion object {
        fun fromName(name: String?): PerformanceMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** 방해 금지 모드의 강도. 예전 v1.0.0 의 "방해 금지 켜기"(우선 순위 알림만)를 세 단계로 넓혔다. */
enum class DndMode(val label: String) {
    PRIORITY("우선 순위 알림만"),
    ALARMS("알람만"),
    TOTAL_SILENCE("완전 무음"),
    ;

    companion object {
        fun fromName(name: String?): DndMode = entries.firstOrNull { it.name == name } ?: PRIORITY
    }
}
