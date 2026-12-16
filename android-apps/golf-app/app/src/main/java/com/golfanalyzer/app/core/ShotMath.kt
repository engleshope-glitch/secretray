package com.golfanalyzer.app.core

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 골프 샷 계산식 모음.
 *
 * 앱 화면(JavaScript)과 같은 식을 네이티브에서도 검증할 수 있도록 순수 Kotlin 으로 두었습니다.
 * 단위는 항상 **미터(m)·초(s) 기반(m/s)** 으로 저장하고, 화면 표시에서만 mph/yd 로 바꿉니다.
 *
 * 기준: `golf-formulas.md` (TrackMan·한국 아마추어 기준)
 */
object ShotMath {

    /** 1 m/s = 2.236936… mph */
    const val MPH_PER_MPS = 2.2369362920544

    /** 1 yd = 0.9144 m */
    const val METERS_PER_YARD = 0.9144

    /** 발사각·캐리로 최고점을 추정할 때 쓰는 경험 계수(백스핀 양력을 근사). */
    const val APEX_LIFT_COEFFICIENT = 0.55

    fun mphToMps(mph: Double): Double = mph / MPH_PER_MPS

    fun mpsToMph(mps: Double): Double = mps * MPH_PER_MPS

    fun yardsToMeters(yd: Double): Double = yd * METERS_PER_YARD

    fun metersToYards(m: Double): Double = m / METERS_PER_YARD

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    fun round1(value: Double): Double = round(value * 10.0) / 10.0

    /** 스매시 팩터 = 볼스피드 ÷ 헤드스피드 (단위가 같을 때). */
    fun smashFactor(ballSpeedMps: Double?, headSpeedMps: Double?): Double? {
        if (ballSpeedMps == null || headSpeedMps == null) return null
        if (ballSpeedMps <= 0.0 || headSpeedMps <= 0.0) return null
        return round2(ballSpeedMps / headSpeedMps)
    }

    /** 비거리 = 캐리 + 런. 셋 중 둘만 있으면 나머지를 채웁니다. */
    fun totalDistance(carry: Double?, run: Double?, total: Double?): Double? {
        if (total != null) return round1(total)
        if (carry != null && run != null) return round1(carry + run)
        return carry?.let { round1(it) }
    }

    /** 런 = 비거리 − 캐리 (음수는 0). */
    fun runDistance(carry: Double?, total: Double?): Double? {
        if (carry == null || total == null) return null
        return round1((total - carry).coerceAtLeast(0.0))
    }

    /**
     * 최고점(apex) 추정: `apex ≈ 0.55 × 캐리 × tan(발사각)`.
     *
     * 기계 화면에 높이 값이 없어 탄도 그래프용으로 쓰는 근사식입니다.
     * 드라이버 캐리 200m·발사각 13° → 25.4m, 7번 150m·18° → 26.8m, PW 110m·26° → 29.5m 로
     * 실제 아마추어 탄도와 비슷한 값이 나옵니다.
     */
    fun estimatedApex(carry: Double?, launchAngleDeg: Double?): Double? {
        if (carry == null || launchAngleDeg == null) return null
        if (carry <= 0.0) return null
        val rad = launchAngleDeg * PI / 180.0
        return round1(carry * tan(rad) * APEX_LIFT_COEFFICIENT)
    }

    /** 볼스피드만으로 보는 드라이버 캐리 추정 범위: 볼스피드(m/s) × 3.25 ~ 3.45. */
    fun estimatedCarryRange(ballSpeedMps: Double?): Pair<Double, Double>? {
        if (ballSpeedMps == null || ballSpeedMps <= 0.0) return null
        return round1(ballSpeedMps * 3.25) to round1(ballSpeedMps * 3.45)
    }

    /** 거리 오차 = 실제 비거리 − 목표 거리 (음수 = 짧음, 양수 = 김). */
    fun distanceError(actualTotal: Double?, targetDistance: Double?): Double? {
        if (actualTotal == null || targetDistance == null) return null
        return round1(actualTotal - targetDistance)
    }

    /** 핀까지의 직선 미스 거리 = hypot(거리오차, 좌우편차). */
    fun missDistance(actualTotal: Double?, offline: Double?, targetDistance: Double?): Double? {
        val err = distanceError(actualTotal, targetDistance) ?: return null
        return round1(hypot(err, offline ?: 0.0))
    }

    fun mean(values: List<Double?>): Double? {
        val valid = values.filterNotNull()
        if (valid.isEmpty()) return null
        return valid.sum() / valid.size
    }

    /** 모집단 표준편차(일관성 지표). 값이 1개면 0. */
    fun standardDeviation(values: List<Double?>): Double? {
        val valid = values.filterNotNull()
        if (valid.isEmpty()) return null
        val avg = valid.sum() / valid.size
        val variance = valid.sumOf { (it - avg) * (it - avg) } / valid.size
        return sqrt(variance)
    }

    fun meanAbsoluteError(values: List<Double?>): Double? {
        val valid = values.filterNotNull()
        if (valid.isEmpty()) return null
        return valid.sumOf { kotlin.math.abs(it) } / valid.size
    }

    /** 반경 안에 든 비율(0~1). 값이 없으면 null. */
    fun rateWithin(missDistances: List<Double?>, radius: Double): Double? {
        val valid = missDistances.filterNotNull()
        if (valid.isEmpty()) return null
        return valid.count { it <= radius }.toDouble() / valid.size
    }

    /** JSON 내보내기 파일 이름: `golf-shots-2026-12-03.json` */
    fun exportFileName(prefix: String, dateIso: String): String {
        val safePrefix = sanitizeFileName(prefix).ifBlank { "golf-shots" }
        val safeDate = dateIso.filter { it.isDigit() || it == '-' }.ifBlank { "backup" }
        return "$safePrefix-$safeDate.json"
    }

    /** 경로·공백·특수문자를 지운 파일 이름. */
    fun sanitizeFileName(name: String): String {
        return name.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
            .trim('-', '.')
            .take(80)
    }
}
