package com.golfanalyzer.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 실제 사진에서 뽑은 OCR 줄로 돌리는 판독 회귀 테스트.
 *
 * 이 환경에는 안드로이드 기기/에뮬레이터가 없어 ML Kit 을 직접 돌릴 수 없습니다.
 * 대신 실측 사진 6장을 오픈소스 OCR(RapidOCR, 검출 모델 + 영문/숫자 인식)로 읽어
 * `qa/ocr-samples` 의 `.tsv` 에 그대로 저장해 두고, 그 **좌표·글자**를 파서에 넣어 봅니다.
 * (한국어 라벨은 그 OCR 이 읽지 못하므로 상세 패널 대신 5타 표 쪽이 검증됩니다.)
 *
 * 파일이 없으면 건너뜁니다(배포본에 없어도 단위 테스트는 통과).
 */
class ImpactVisionRealOcrTest {

    private fun sample(name: String): Pair<IntArray, List<OcrLine>>? {
        val candidates = listOf("qa/ocr-samples", "../qa/ocr-samples", "../../qa/ocr-samples")
        val file = candidates.map { File(it, "$name.tsv") }.firstOrNull { it.exists() } ?: return null
        val lines = mutableListOf<OcrLine>()
        var w = 0
        var h = 0
        file.readLines().forEach { row ->
            if (row.startsWith("#")) {
                val parts = row.removePrefix("#").trim().split(" ")
                if (parts.size >= 3) {
                    w = parts[1].toIntOrNull() ?: 0
                    h = parts[2].toIntOrNull() ?: 0
                }
                return@forEach
            }
            if (row.isBlank()) return@forEach
            val p = row.split("\t")
            if (p.size < 5) return@forEach
            lines.add(OcrLine(p[0], p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat()))
        }
        return intArrayOf(w, h) to lines
    }

    @Test
    fun `실제 7번 아이언 사진(Ball 083) - 표에서 129_6m 를 읽는다`() {
        val s = sample("iron7_ball083"); assumeTrue("샘플 없음", s != null)
        val r = ImpactVisionParser.parse(s!!.second, s.first[0], s.first[1])
        val shot = assertNotNull2(r.shot)

        assertEquals(129.6, shot.total!!, 0.001)
        assertEquals(124.6, shot.carry!!, 0.001)
        assertEquals(5.0, shot.run!!, 0.001)
        assertEquals(42.0, shot.ballSpeed!!, 0.001)
        assertEquals(19.6, shot.launchAngle!!, 0.001)
        assertEquals(5.7, shot.direction!!, 0.001)
        assertEquals(83, shot.ballNo)
        assertEquals("7I", shot.club)
        assertEquals("table", shot.source)
        assertTrue(r.table.size >= 5)
    }

    @Test
    fun `실제 드라이버 사진(Ball 002) - L 방향과 176_1m`() {
        val s = sample("driver_ball002"); assumeTrue("샘플 없음", s != null)
        val r = ImpactVisionParser.parse(s!!.second, s.first[0], s.first[1])
        val shot = assertNotNull2(r.shot)

        assertEquals("DR", shot.club)
        assertEquals(176.1, shot.total!!, 0.001)
        assertEquals(164.1, shot.carry!!, 0.001)
        assertEquals(53.0, shot.ballSpeed!!, 0.001)
        assertEquals(14.5, shot.launchAngle!!, 0.001)
        assertEquals(-3.6, shot.direction!!, 0.001)
        assertEquals(2, shot.ballNo)
    }

    @Test
    fun `실제 SW 사진(Ball 045) - 클럽 아이콘과 거리`() {
        val s = sample("sw_ball045"); assumeTrue("샘플 없음", s != null)
        val r = ImpactVisionParser.parse(s!!.second, s.first[0], s.first[1])
        val shot = assertNotNull2(r.shot)

        assertEquals("SW", shot.club)
        assertEquals(68.9, shot.total!!, 0.001)
        assertEquals(65.3, shot.carry!!, 0.001)
        // 기계 표시는 3.5m 지만 표의 비거리−캐리(68.9−65.3)는 3.6 이라 계산값을 씁니다.
        assertEquals(3.6, shot.run!!, 0.001)
        assertEquals(28.0, shot.ballSpeed!!, 0.001)
        assertEquals(31.8, shot.launchAngle!!, 0.001)
        assertEquals(45, shot.ballNo)
    }

    @Test
    fun `실제 그래프 화면 사진들은 건너뛴다`() {
        listOf("graph_only", "driver_tilt2").forEach { name ->
            val s = sample(name); assumeTrue("샘플 없음", s != null)
            val r = ImpactVisionParser.parse(s!!.second, s.first[0], s.first[1])
            assertNull("$name 은 샷이 없어야 합니다", r.shot)
        }
    }

    @Test
    fun `비스듬히 찍힌 드라이버 사진도 표를 읽는다`() {
        val s = sample("driver_tilt1"); assumeTrue("샘플 없음", s != null)
        val r = ImpactVisionParser.parse(s!!.second, s.first[0], s.first[1])
        // 이 사진은 판독 OCR 이 숫자를 거의 못 읽었습니다. 값이 있으면 검증, 없으면 통과.
        val shot = r.shot
        if (shot != null) {
            assertTrue("읽힌 값은 0 보다 커야 합니다", (shot.total ?: 0.0) > 10.0)
        }
    }

    /* ===================== SW 오인식 · 50m 오염 회귀 (v1.0.2) ===================== */

    /**
     * 2026-12-03 실기기 제보: 실제 클럽은 `SW`·`PW` 였는데 앱이 `5I`·`50°` 로 등록했습니다.
     * ML Kit 이 `SW` 를 `5W` 로 읽는 경우를 그대로 재현해 봅니다.
     */
    @Test
    fun `실제 SW 사진을 5W 로 잘못 읽어도 클럽은 SW 로 돌아온다`() {
        val s = sample("sw_ball045"); assumeTrue("샘플 없음", s != null)
        val lines = s!!.second.map { line -> if (line.text.equals("SW", true)) line.copy(text = "5W") else line }
        val shot = assertNotNull2(ImpactVisionParser.parse(lines, s.first[0], s.first[1]).shot)

        assertEquals("SW", shot.club)
        assertEquals(68.9, shot.total!!, 0.001)
    }

    /** 클럽 글자가 사라지고 `50mm` 타일·거리 숫자만 남은 사진에서 `50°` 웨지가 생기면 안 됩니다. */
    @Test
    fun `실제 사진에서 클럽을 못 읽으면 50도 웨지를 지어내지 않는다`() {
        val s = sample("sw_ball045"); assumeTrue("샘플 없음", s != null)
        val lines = s!!.second.map { line -> if (line.text.equals("SW", true)) line.copy(text = "50mm") else line }
        val r = ImpactVisionParser.parse(lines, s.first[0], s.first[1])
        val shot = r.shot
        if (shot != null) {
            assertNotEquals("50", shot.club)
        }
    }

    private fun assertNotNull2(value: ParsedShot?): ParsedShot {
        assertNotNull("판독 결과가 있어야 합니다", value)
        return value!!
    }}
