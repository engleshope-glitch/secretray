package com.golfanalyzer.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `golf-formulas.md` 의 계산식이 앱 로직대로 나오는지 확인합니다. */
class ShotMathTest {

    private val eps = 0.01

    @Test
    fun `스매시 팩터는 볼스피드 나누기 헤드스피드`() {
        assertEquals(1.35, ShotMath.smashFactor(48.2, 35.8)!!, eps)
        assertEquals(1.50, ShotMath.smashFactor(54.0, 36.0)!!, eps)
        assertNull(ShotMath.smashFactor(null, 36.0))
        assertNull(ShotMath.smashFactor(48.2, 0.0))
    }

    @Test
    fun `웨지 스매시 1_20 도 정상 범위로 계산된다`() {
        val smash = ShotMath.smashFactor(27.6, 23.0)!!
        assertEquals(1.20, smash, eps)
    }

    @Test
    fun `비거리는 캐리 더하기 런`() {
        assertEquals(151.4, ShotMath.totalDistance(142.0, 9.4, null)!!, eps)
        assertEquals(151.4, ShotMath.totalDistance(142.0, null, 151.4)!!, eps)
        assertEquals(142.0, ShotMath.totalDistance(142.0, null, null)!!, eps)
        assertEquals(9.4, ShotMath.runDistance(142.0, 151.4)!!, eps)
        assertEquals(0.0, ShotMath.runDistance(151.4, 151.4)!!, eps)
    }

    @Test
    fun `최고점 추정 - 드라이버 200m 13도는 약 25m`() {
        assertEquals(25.4, ShotMath.estimatedApex(200.0, 13.0)!!, 0.3)
        assertEquals(26.8, ShotMath.estimatedApex(150.0, 18.0)!!, 0.3)
        assertEquals(29.5, ShotMath.estimatedApex(110.0, 26.0)!!, 0.4)
        assertNull(ShotMath.estimatedApex(null, 13.0))
        assertNull(ShotMath.estimatedApex(0.0, 13.0))
    }

    @Test
    fun `볼스피드 60m_s 캐리 추정은 195~207m`() {
        val (lo, hi) = ShotMath.estimatedCarryRange(60.0)!!
        assertEquals(195.0, lo, eps)
        assertEquals(207.0, hi, eps)
        assertNull(ShotMath.estimatedCarryRange(null))
    }

    @Test
    fun `거리 오차는 짧으면 음수 김은 양수`() {
        assertEquals(-4.0, ShotMath.distanceError(16.0, 20.0)!!, eps)
        assertEquals(3.0, ShotMath.distanceError(53.0, 50.0)!!, eps)
        assertNull(ShotMath.distanceError(null, 50.0))
    }

    @Test
    fun `미스 거리는 거리오차와 좌우편차의 직선거리`() {
        assertEquals(5.0, ShotMath.missDistance(53.0, 4.0, 50.0)!!, eps)
        assertEquals(3.0, ShotMath.missDistance(47.0, 0.0, 50.0)!!, eps)
        assertEquals(4.0, ShotMath.missDistance(50.0, -4.0, 50.0)!!, eps)
    }

    @Test
    fun `평균 표준편차 절대평균오차`() {
        assertEquals(3.0, ShotMath.mean(listOf(1.0, 3.0, 5.0))!!, eps)
        assertNull(ShotMath.mean(listOf(null, null)))
        assertEquals(1.633, ShotMath.standardDeviation(listOf(1.0, 3.0, 5.0))!!, 0.001)
        assertEquals(0.0, ShotMath.standardDeviation(listOf(7.0))!!, eps)
        assertEquals(2.0, ShotMath.meanAbsoluteError(listOf(-2.0, 2.0, 2.0))!!, eps)
    }

    @Test
    fun `안착률은 반경 안에 든 비율`() {
        val misses = listOf(1.0, 2.5, 3.0, 4.2, 5.1)
        assertEquals(0.6, ShotMath.rateWithin(misses, 3.0)!!, eps)
        assertEquals(0.8, ShotMath.rateWithin(misses, 5.0)!!, eps)
        assertNull(ShotMath.rateWithin(listOf(null), 3.0))
    }

    @Test
    fun `단위 환산 - mph 와 m_s 가 왕복한다`() {
        assertEquals(1.0, ShotMath.mpsToMph(0.44704), 0.001)
        assertEquals(0.44704, ShotMath.mphToMps(1.0), 0.0001)
        val back = ShotMath.mphToMps(ShotMath.mpsToMph(48.2))
        assertEquals(48.2, back, 0.0001)
        assertEquals(91.44, ShotMath.yardsToMeters(100.0), eps)
        assertEquals(100.0, ShotMath.metersToYards(91.44), eps)
    }

    @Test
    fun `내보내기 파일 이름이 안전하게 만들어진다`() {
        assertEquals("golf-shots-2026-12-03.json", ShotMath.exportFileName("golf-shots", "2026-12-03"))
        assertEquals("golf-shots-backup.json", ShotMath.exportFileName("../..", "  "))
        assertEquals("a-b-backup.json", ShotMath.exportFileName("a/b", "c"))
        assertTrue(ShotMath.sanitizeFileName("골프 샷/백업").contains("골프-샷-백업"))
    }
}
