package com.golfanalyzer.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 임팩트비전 화면 OCR 판독기 테스트.
 *
 * 좌표·글자는 2026-12-03 실측 사진(드라이버 10장 + 웨지·어프로치 20장 + 7번 아이언 1장)에서
 * 읽은 그대로를 옮겨 적었습니다. OCR 이 흔히 흐트러뜨리는 형태(셀 분리, "17"↔"7I",
 * 라벨-값 한 줄 붙음, 유니코드 마이너스, 소수점 누락)도 함께 넣었습니다.
 */
class ImpactVisionParserTest {

    /* ===================== 화면 흉내 도구 ===================== */

    private fun L(text: String, left: Float, top: Float, width: Float = 90f, height: Float = 20f) =
        OcrLine(text, left, top, left + width, top + height)

    /** 우측 상단 최근 5타 표: `Ball : 002` + 머리글 + 값 줄. */
    private fun tableLines(ball: String?, rows: List<String>, top: Float): List<OcrLine> {
        val out = mutableListOf<OcrLine>()
        if (ball != null) out += L(ball, 250f, top - 34f, 170f, 24f)
        out += L("Club Distance Carry Ball.Spd Angle Direction", 250f, top, 400f, 18f)
        rows.forEachIndexed { i, row -> out += L(row, 255f, top + 26f + i * 26f, 415f, 18f) }
        return out
    }

    /** 우측 상세 패널 10항목 (비거리 / 캐리·런 머리글 + 값 / 나머지 라벨-값). */
    private fun panelLines(
        total: String,
        carry: String,
        run: String,
        head: String,
        ball: String,
        launch: String,
        offline: String,
        direction: String,
        back: String,
        side: String,
        top: Float = 420f,
    ): List<OcrLine> {
        val out = mutableListOf<OcrLine>()
        out += L("비거리", 615f, top, 66f, 20f)
        out += L(total, 645f, top + 26f, 165f, 30f)
        out += L("캐리", 615f, top + 60f, 40f, 18f)
        out += L("런", 700f, top + 60f, 22f, 18f)
        out += L(carry, 630f, top + 86f, 70f, 20f)
        out += L(run, 728f, top + 86f, 40f, 20f)
        var y = top + 118f
        listOf(
            "헤드스피드" to head, "볼스피드" to ball, "발사각" to launch,
            "좌우거리" to offline, "방향각" to direction, "백스핀" to back, "사이드스핀" to side,
        ).forEach { (label, value) ->
            val w = if (label == "헤드스피드" || label == "사이드스핀") 88f else 62f
            out += L(label, 615f, y, w, 20f)
            out += L(value, 745f, y, 62f, 20f)
            y += 34f
        }
        return out
    }

    private fun icon(club: String) = L(club, 745f, 848f, 80f, 26f)

    /* ===================== 1. 7번 아이언 실측 ===================== */

    @Test
    fun `7번 아이언 상세 패널 10항목과 5타 표를 읽는다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 083", listOf(
            "17   114.0m 109.4m  39m/s  20.2°   4.0°",
            "17   105.0m  99.6m  38m/s  20.0°   7.4°",
            "17   129.8m 125.1m  43m/s  20.1°   6.1°",
            "17   112.4m 107.6m  39m/s  19.9°   5.6°",
            "17   129.6m 124.6m  42m/s  19.6°   5.7°",
        ), 180f)
        lines += panelLines(
            total = "129.6m", carry = "124.6m", run = "5.0m",
            head = "32.1m/s", ball = "42.9m/s", launch = "19.6°",
            offline = "R14.3m", direction = "R5.7°", back = "4003", side = "R31",
        )
        lines += icon("7 Iron")

        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        val s = assertNotNull2(r.shot)

        assertEquals("7I", s.club)
        assertEquals("full", s.kind)
        assertEquals(129.6, s.total!!, 0.001)
        assertEquals(124.6, s.carry!!, 0.001)
        assertEquals(5.0, s.run!!, 0.001)
        assertEquals(32.1, s.headSpeed!!, 0.001)
        assertEquals(42.9, s.ballSpeed!!, 0.001)
        assertEquals(19.6, s.launchAngle!!, 0.001)
        assertEquals(14.3, s.offline!!, 0.001)   // R → +
        assertEquals(5.7, s.direction!!, 0.001)  // R → +
        assertEquals(4003.0, s.backSpin!!, 0.001)
        assertEquals(31.0, s.sideSpin!!, 0.001)
        assertEquals(83, s.ballNo)
        assertEquals(5, r.table.size)
        assertTrue(r.table.all { it.club == "7I" })
        assertTrue(s.confidence >= 80)
    }

    /* ===================== 2. 드라이버 실측 (L/R) ===================== */

    @Test
    fun `드라이버 사진의 L 표기와 5타 표를 함께 읽는다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 002", listOf(
            "Dr   139.2m 110.5m  49m/s   5.9°  -0.1°",
            "Dr   176.1m 164.1m  53m/s  14.5°  -3.6°",
        ), 250f)
        lines += panelLines(
            total = "176.1m", carry = "164.1m", run = "11.9m",
            head = "37.3m/s", ball = "53.1m/s", launch = "14.5°",
            offline = "L36.8m", direction = "L3.5°", back = "2267", side = "L835",
            top = 480f,
        )
        lines += icon("Driver")
        lines += L("50mm", 600f, 800f, 60f, 22f)   // 고정 타일 — 값으로 쓰면 안 됨

        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        val s = assertNotNull2(r.shot)

        assertEquals("DR", s.club)
        assertEquals(176.1, s.total!!, 0.001)
        assertEquals(164.1, s.carry!!, 0.001)
        assertEquals(11.9, s.run!!, 0.001)
        assertEquals(37.3, s.headSpeed!!, 0.001)
        assertEquals(53.1, s.ballSpeed!!, 0.001)
        assertEquals(-36.8, s.offline!!, 0.001)   // L → -
        assertEquals(-3.5, s.direction!!, 0.001)  // L → -
        assertEquals(-835.0, s.sideSpin!!, 0.001)
        assertEquals(2, s.ballNo)
        assertEquals(2, r.table.size)
        assertEquals(-3.6, r.table.last().direction!!, 0.001)  // 표의 유니코드 마이너스
    }

    /* ===================== 3. SW 어프로치 + 목표 거리 ===================== */

    @Test
    fun `SW 어프로치 화면은 목표 거리와 함께 어프로치로 분류한다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 045", listOf(
            "SW    59.1m  56.2m  26m/s  35.3°  -1.8°",
            "SW    57.2m  54.1m  25m/s  33.2°   1.1°",
            "SW    50.4m  49.4m  26m/s  44.9°   2.2°",
            "SW    66.0m  61.3m  27m/s  27.8°  -1.8°",
            "SW    68.9m  65.3m  28m/s  31.8°   2.1°",
        ), 230f)
        lines += panelLines(
            total = "68.9m", carry = "65.3m", run = "3.5m",
            head = "23.1m/s", ball = "28.4m/s", launch = "31.8°",
            offline = "R3.0m", direction = "R2.2°", back = "4052", side = "R70",
            top = 470f,
        )
        lines += icon("SW")
        lines += L("70.01 m", 200f, 700f, 100f, 30f)
        lines += L("+1.01 m", 200f, 740f, 100f, 24f)

        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        val s = assertNotNull2(r.shot)

        assertEquals("approach", s.kind)
        assertEquals("SW", s.club)
        assertEquals(70.0, s.target!!, 0.001)
        assertEquals(1.01, s.targetOffset!!, 0.001)
        assertEquals(68.9, s.total!!, 0.001)
        assertEquals(3.5, s.run!!, 0.001)
        assertEquals(28.4, s.ballSpeed!!, 0.001)
        assertEquals(3.0, s.offline!!, 0.001)
    }

    /* ===================== 4. 그래프 전용 화면 ===================== */

    @Test
    fun `수치 없는 그래프 화면은 등록하지 않고 건너뛴다`() {
        val lines = listOf(
            L("50", 190f, 180f, 30f, 20f),
            L("25", 190f, 250f, 30f, 20f),
            L("0", 190f, 320f, 20f, 20f),
            L("100", 380f, 380f, 40f, 20f),
            L("200", 560f, 380f, 40f, 20f),
            L("70.01 m", 480f, 430f, 100f, 30f),
            L("+1.01 m", 480f, 470f, 100f, 24f),
            L("거리변경", 300f, 560f, 80f, 22f),
            L("LEVEL 초급", 250f, 640f, 100f, 20f),
        )
        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        assertNull(r.shot)
        assertEquals("only_target", r.reason)
    }

    /* ===================== 5. 표만 있는 사진 ===================== */

    @Test
    fun `상세 패널 없이 5타 표만 있으면 마지막 줄을 쓴다`() {
        val lines = tableLines("Ball : 006", listOf(
            "Dr   186.8m 177.4m  55m/s  17.7°  -0.5°",
            "Dr   180.3m 169.8m  53m/s  16.5°   2.7°",
        ), 250f)
        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        val s = assertNotNull2(r.shot)
        assertEquals("DR", s.club)
        assertEquals("table", s.source)
        assertEquals(180.3, s.total!!, 0.001)
        assertEquals(169.8, s.carry!!, 0.001)
        assertEquals(2.7, s.direction!!, 0.001)
        assertEquals(6, s.ballNo)
        assertTrue(s.notes.any { it.contains("5타 표") })
    }

    /* ===================== 6. 비스듬한 사진 ===================== */

    @Test
    fun `비스듬히 찍혀 값이 반 줄씩 밀려도 라벨과 값을 짝지어 준다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 003", listOf("17   112.0m 107.0m  39m/s  20.0°   5.0°"), 180f)
        // 사진이 기울어 오른쪽이 아래로 처진 상태: 값 줄이 라벨보다 9px 아래
        val panel = panelLines(
            total = "112.0m", carry = "107.0m", run = "5.0m",
            head = "30.5m/s", ball = "40.8m/s", launch = "20.0°",
            offline = "L4.0m", direction = "L1.2°", back = "5300", side = "L120",
        )
        val skewed = panel.map { line ->
            if (line.left > 740f) line.copy(top = line.top + 9f, bottom = line.bottom + 9f) else line
        }
        lines += skewed
        lines += icon("7 Iron")

        val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
        assertEquals(112.0, s.total!!, 0.001)
        assertEquals(107.0, s.carry!!, 0.001)
        assertEquals(30.5, s.headSpeed!!, 0.001)
        assertEquals(40.8, s.ballSpeed!!, 0.001)
        assertEquals(-4.0, s.offline!!, 0.001)
        assertEquals(5300.0, s.backSpin!!, 0.001)
    }

    /* ===================== 7. 라벨-값 한 줄 ===================== */

    @Test
    fun `라벨과 값이 한 줄에 붙어 읽혀도 값을 찾는다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines(null, listOf("Dr   176.1m 164.1m  53m/s  14.5°  -3.6°"), 180f)
        lines += L("비거리", 615f, 400f, 66f, 20f)
        lines += L("176.1m", 645f, 426f, 165f, 30f)
        lines += L("캐리 164.1m", 615f, 470f, 140f, 20f)
        lines += L("런 11.9m", 700f, 500f, 100f, 20f)
        lines += L("헤드스피드 37.3m/s", 615f, 530f, 190f, 20f)
        lines += L("볼스피드 53.1m/s", 615f, 560f, 190f, 20f)
        lines += L("발사각 14.5°", 615f, 590f, 150f, 20f)
        lines += L("좌우거리 L36.8m", 615f, 620f, 180f, 20f)
        lines += L("방향각 L3.5°", 615f, 650f, 160f, 20f)
        lines += L("백스핀 2267", 615f, 680f, 150f, 20f)
        lines += L("사이드스핀 L835", 615f, 710f, 170f, 20f)
        lines += icon("Driver")

        val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
        assertEquals(176.1, s.total!!, 0.001)
        assertEquals(164.1, s.carry!!, 0.001)
        assertEquals(11.9, s.run!!, 0.001)
        assertEquals(37.3, s.headSpeed!!, 0.001)
        assertEquals(53.1, s.ballSpeed!!, 0.001)
        assertEquals(-36.8, s.offline!!, 0.001)
        assertEquals(-835.0, s.sideSpin!!, 0.001)
    }

    /* ===================== 8. 클럽 토큰 ===================== */

    @Test
    fun `클럽 표기를 앱 클럽으로 바꾼다`() {
        val cases = mapOf(
            "7 Iron" to "7I", "7I" to "7I", "I7" to "7I", "7번 아이언" to "7I",
            "Driver" to "DR", "DR" to "DR", "드라이버" to "DR",
            "3 Wood" to "3W", "W3" to "3W",
            "UT" to "UT", "유틸리티" to "UT", "Utility" to "UT",
            "U3" to "3U", "H5" to "5U", "4번 유틸" to "4U",
            "PW" to "PW", "피칭" to "PW", "AW" to "AW", "SW" to "SW", "샌드웨지" to "SW",
            "50°" to "50", "52도" to "52",
        )
        cases.forEach { (raw, id) ->
            assertEquals("클럽 표기: $raw", id, ImpactVisionParser.parseClubToken(raw)?.id)
        }

        // `Club` 열·클럽 아이콘 안에서만 받는 표기 (strict)
        assertEquals("SW", ImpactVisionParser.parseClubToken("5W", true)?.id)   // SW 오인식
        assertEquals("SW", ImpactVisionParser.parseClubToken("5w", true)?.id)
        assertEquals("5W", ImpactVisionParser.parseClubToken("W5", true)?.id)   // 진짜 5번 우드
        assertEquals("7I", ImpactVisionParser.parseClubToken("17", true)?.id)
        assertEquals("7I", ImpactVisionParser.parseClubToken("l7", true)?.id)
        assertEquals("7I", ImpactVisionParser.parseClubToken("|7", true)?.id)
        assertEquals("7I", ImpactVisionParser.parseClubToken("71", true)?.id)
        assertEquals("9I", ImpactVisionParser.parseClubToken("19", true)?.id)
        assertEquals("56", ImpactVisionParser.parseClubToken("56", true)?.id)

        // 거리·속도·티 높이·축 눈금·버튼 글자는 어디에서도 클럽이 아님
        assertNull(ImpactVisionParser.parseClubToken("50mm"))
        assertNull(ImpactVisionParser.parseClubToken("50MM", true))
        assertNull(ImpactVisionParser.parseClubToken("50"))
        assertNull(ImpactVisionParser.parseClubToken("50", true))
        assertNull(ImpactVisionParser.parseClubToken("50m"))
        assertNull(ImpactVisionParser.parseClubToken("50m", true))
        assertNull(ImpactVisionParser.parseClubToken("5"))
        assertNull(ImpactVisionParser.parseClubToken("5.0", true))
        assertNull(ImpactVisionParser.parseClubToken("68.9m", true))
        assertNull(ImpactVisionParser.parseClubToken("51", true))   // SW 오인식 → 5I 금지
        assertNull(ImpactVisionParser.parseClubToken("17"))         // 영역 밖 숫자 보정 금지
        assertNull(ImpactVisionParser.parseClubToken("71"))
        assertNull(ImpactVisionParser.parseClubToken("56"))
        assertNull(ImpactVisionParser.parseClubToken("거리변경"))
        assertNull(ImpactVisionParser.parseClubToken("선풍기 사용 후 끄기!!"))
    }

    /* ===================== 9. 값 파서 ===================== */

    @Test
    fun `거리·속도·각도·스핀 값을 읽고 소수점 누락을 되돌린다`() {
        assertEquals(-36.8, ImpactVisionParser.parseDistance("L36.8m")!!, 0.001)
        assertEquals(14.3, ImpactVisionParser.parseDistance("R14.3m")!!, 0.001)
        assertEquals(129.6, ImpactVisionParser.parseDistance("129.6m")!!, 0.001)
        assertEquals(129.6, ImpactVisionParser.parseDistance("1296m")!!, 0.001) // 소수점 누락
        assertEquals(-3.6, ImpactVisionParser.parseDistance("-3.6m")!!, 0.001)
        assertNull(ImpactVisionParser.parseDistance("50mm"))
        assertNull(ImpactVisionParser.parseDistance("+1.01m"))

        assertEquals(53.1, ImpactVisionParser.parseSpeed("53.1m/s")!!, 0.001)
        assertEquals(53.1, ImpactVisionParser.parseSpeed("531m/s")!!, 0.001)
        assertNull(ImpactVisionParser.parseSpeed("129.6m"))

        assertEquals(-3.5, ImpactVisionParser.parseAngle("L3.5°")!!, 0.001)
        assertEquals(-3.6, ImpactVisionParser.parseAngle("\u22123.6°")!!, 0.001)
        assertEquals(19.6, ImpactVisionParser.parseAngle("19.6°")!!, 0.001)
        assertEquals(19.6, ImpactVisionParser.parseAngle("196°")!!, 0.001)

        assertEquals(4003.0, ImpactVisionParser.parseSpin("4003")!!, 0.001)
        assertEquals(-835.0, ImpactVisionParser.parseSpin("L835")!!, 0.001)
        assertEquals(31.0, ImpactVisionParser.parseSpin("R31")!!, 0.001)
    }

    /* ===================== 10. 주변 글자 무시 ===================== */

    @Test
    fun `안내문과 버튼 글자가 섞여도 값으로 읽지 않는다`() {
        val lines = mutableListOf<OcrLine>()
        lines += L("소속 프로 외 레슨 금지", 120f, 120f, 400f, 34f)
        lines += L("선풍기 사용 후 끄기!!", 700f, 140f, 300f, 30f)
        lines += tableLines("Ball : 001", listOf("Dr   217.6m 207.9m  63m/s  14.5°   0.6°"), 260f)
        lines += panelLines(
            total = "217.6m", carry = "207.9m", run = "9.7m",
            head = "43.0m/s", ball = "63.2m/s", launch = "14.5°",
            offline = "L8.2m", direction = "R0.6°", back = "2989", side = "L270",
        )
        lines += icon("Driver")
        lines += L("50mm", 600f, 800f, 60f, 22f)
        lines += L("분석", 700f, 860f, 60f, 24f)
        lines += L("메인", 820f, 860f, 60f, 24f)

        val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
        assertEquals("DR", s.club)
        assertEquals(217.6, s.total!!, 0.001)
        assertEquals(207.9, s.carry!!, 0.001)
        assertEquals(43.0, s.headSpeed!!, 0.001)
        assertEquals(9.7, s.run!!, 0.001)
        assertEquals(-8.2, s.offline!!, 0.001)
    }

    /* ===================== 11. 표와 패널이 어긋날 때 ===================== */

    @Test
    fun `표 값과 패널 값이 다르면 패널을 쓰고 표에서 빈 항목만 채운다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 004", listOf(
            "17   150.0m 143.0m  40m/s  18.0°   2.0°",
            "17   143.0m 137.0m  38m/s  18.5°  -2.4°",
        ), 200f)
        lines += L("비거리", 615f, 420f, 66f, 20f)
        lines += L("143.0m", 645f, 446f, 165f, 30f)
        lines += L("캐리 137.0m", 615f, 490f, 140f, 20f)
        lines += L("런 6.0m", 615f, 520f, 100f, 20f)
        lines += L("발사각 18.5°", 615f, 550f, 150f, 20f)
        lines += L("좌우거리 R2.4m", 615f, 580f, 180f, 20f)
        lines += icon("7 Iron")

        val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
        assertEquals(143.0, s.total!!, 0.001)     // 패널 값
        assertEquals(137.0, s.carry!!, 0.001)
        assertEquals(38.0, s.ballSpeed!!, 0.001)  // 표에서 채움
        assertEquals(18.5, s.launchAngle!!, 0.001)
        assertEquals(-2.4, s.direction!!, 0.001)  // 표의 마지막 줄(-2.4)에서
    }

    /* ===================== 12. 클럽을 못 읽으면 추정 ===================== */

    @Test
    fun `클럽 글자가 없으면 비거리로 추정하고 그 사실을 남긴다`() {
        val lines = panelLines(
            total = "176.1m", carry = "164.1m", run = "11.9m",
            head = "37.3m/s", ball = "53.1m/s", launch = "14.5°",
            offline = "L36.8m", direction = "L3.5°", back = "2267", side = "L835",
        )
        val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
        assertEquals("DR", s.club)
        assertTrue("notes=" + s.notes + " label=" + s.clubLabel, s.notes.any { it.contains("추정") })
        assertTrue(s.confidence < 80)
    }

    /* ===================== 13. 글자가 거의 없을 때 ===================== */

    @Test
    fun `글자가 거의 없으면 no_text 로 돌려준다`() {
        val r = ImpactVisionParser.parse(listOf(L("임팩트비전", 100f, 100f, 200f, 30f)), 1120, 1400)
        assertNull(r.shot)
        assertEquals("no_text", r.reason)
    }

    /* ===================== 14. SW → 5I 오인식 차단 ===================== */

    @Test
    fun `Club 열과 아이콘을 5W 로 잘못 읽어도 SW 로 등록한다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 045", listOf(
            "5W    59.1m  56.2m  26m/s  35.3°  -1.8°",
            "5W    50.4m  49.4m  26m/s  44.9°   2.2°",
            "5W    68.9m  65.3m  28m/s  31.8°   2.1°",
        ), 230f)
        lines += panelLines(
            total = "68.9m", carry = "65.3m", run = "3.5m",
            head = "23.1m/s", ball = "28.4m/s", launch = "31.8°",
            offline = "R3.0m", direction = "R2.2°", back = "4052", side = "R70",
            top = 470f,
        )
        lines += icon("5W")
        lines += L("70.01 m", 200f, 700f, 100f, 30f)
        lines += L("+1.01 m", 200f, 740f, 100f, 24f)
        lines += L("50mm", 620f, 810f, 60f, 22f)   // 티 높이 타일은 클럽이 아님

        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        val s = assertNotNull2(r.shot)

        assertEquals("5W 는 SW 로 읽어야 합니다", "SW", s.club)
        assertTrue(r.table.all { it.club == "SW" })
        assertEquals(68.9, s.total!!, 0.001)
        assertEquals("approach", s.kind)
    }

    /* ===================== 15. 50m → 50° 오인식 차단 ===================== */

    @Test
    fun `어프로치 50m 거리와 50mm 타일은 50도 웨지가 되지 않는다`() {
        val lines = mutableListOf<OcrLine>()
        // 클럽 열을 못 읽은 사진 — 화면에는 50m·50mm·축 눈금 50 이 가득합니다.
        lines += tableLines("Ball : 046", listOf(
            "      50.4m  49.4m  26m/s  44.9°   2.2°",
            "      52.8m  51.2m  27m/s  32.1°   1.0°",
        ), 230f)
        lines += panelLines(
            total = "52.8m", carry = "51.2m", run = "1.6m",
            head = "24.0m/s", ball = "27.2m/s", launch = "32.1°",
            offline = "R1.0m", direction = "R1.0°", back = "4210", side = "R40",
            top = 470f,
        )
        lines += L("50mm", 620f, 800f, 60f, 22f)    // 티 높이 타일(클럽 아이콘 자리)
        lines += L("50m", 600f, 520f, 50f, 22f)      // 배경 거리 표지
        lines += L("50", 300f, 640f, 30f, 20f)       // 그래프 축 눈금
        lines += L("70.01 m", 200f, 700f, 100f, 30f)
        lines += L("+1.01 m", 200f, 740f, 100f, 24f)

        val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
        assertNotEquals("50m·50mm 은 50° 웨지가 아닙니다", "50", s.club)
        assertTrue("클럽을 못 읽으면 추정으로 남겨야 합니다: " + s.club, s.notes.any { it.contains("추정") })
        assertEquals(52.8, s.total!!, 0.001)
    }

    /* ===================== 16. 표의 5.6° → 56° 차단 ===================== */

    @Test
    fun `표의 방향각 5_6 은 56도 웨지가 되지 않는다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 047", listOf(
            "      112.0m 107.0m  39m/s  20.0°   5.6°",
            "      118.4m 112.6m  40m/s  19.9°   5.1°",
        ), 200f)
        lines += panelLines(
            total = "118.4m", carry = "112.6m", run = "5.8m",
            head = "30.5m/s", ball = "40.8m/s", launch = "19.9°",
            offline = "R1.0m", direction = "R5.1°", back = "5300", side = "R120",
        )

        val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
        assertNotEquals("5.6° 는 56° 웨지가 아닙니다", "56", s.club)
        assertEquals(118.4, s.total!!, 0.001)
        assertEquals(5.1, s.direction!!, 0.001)
    }

    /* ===================== 17. 4번 유틸(U4/H4) → 5번 아이언 오인식 차단 ===================== */

    /**
     * 2026-12-03 실기기 제보: 4번 유틸로 친 3타(비거리 145.4m)가 `5번 아이언` 으로 등록됐습니다.
     * `U4` 는 예전에 `UT` 로 뭉뜬 표기였고, `H4` 는 모르는 표기라 클럽을 못 읽은 것으로 처리돼
     * 비거리 추정 규칙(`145m↑ → 5I`)이 5번 아이언을 만들어 내던 경로입니다.
     */
    @Test
    fun `U4 와 H4 는 4번 유틸로 읽고 5번 아이언으로 보내지 않는다`() {
        val cases = mapOf(
            "U4" to "4U", "u4" to "4U", "H4" to "4U", "h4" to "4U",
            "4U" to "4U", "4H" to "4U", "UT4" to "4U", "J4" to "4U",
            "4 Utility" to "4U", "4 하이브리드" to "4U", "4번 유틸" to "4U",
            "U3" to "3U", "H3" to "3U", "H5" to "5U", "U2" to "2U",
            // 앱 클럽 목록에 없는 번호는 이름만 있는 유틸리티로(화면에서 클럽을 못 찾는 일 방지)
            "U1" to "UT", "U6" to "UT", "H7" to "UT",
        )
        cases.forEach { (raw, id) ->
            assertEquals("클럽 표기: $raw → $id", id, ImpactVisionParser.parseClubToken(raw)?.id)
        }
        // 5번 아이언으로 읽히면 안 되는 표기
        listOf("U4", "H4", "4U", "4H").forEach { raw ->
            assertNotEquals("$raw 는 5I 가 아닙니다", "5I", ImpactVisionParser.parseClubToken(raw)?.id)
        }
        // 아이언 표기는 그대로 아이언
        assertEquals("4I", ImpactVisionParser.parseClubToken("I4")?.id)
        assertEquals("5I", ImpactVisionParser.parseClubToken("I5")?.id)
    }

    /** 실제로 겪은 상황: 표의 클럽 칸이 `H4` 이고 비거리 145.4m — 5번 아이언이 되면 안 됩니다. */
    @Test
    fun `4번 유틸 표 사진의 145_4m 샷은 4U 로 등록된다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 101", listOf(
            "H4   152.1m 143.2m  43m/s  16.8°   1.0°",
            "H4   146.0m 137.9m  42m/s  17.2°  -1.4°",
            "H4   138.2m 130.5m  41m/s  16.5°   0.6°",
        ), 230f)
        lines += panelLines(
            total = "146.0m", carry = "137.9m", run = "8.1m",
            head = "32.4m/s", ball = "42.0m/s", launch = "17.2°",
            offline = "L1.4m", direction = "L1.4°", back = "4300", side = "L90",
            top = 470f,
        )
        lines += icon("H4")

        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        val s = assertNotNull2(r.shot)

        assertEquals("4U", s.club)
        assertEquals("4U", s.clubLabel)
        assertEquals(146.0, s.total!!, 0.001)
        assertEquals("표의 클럽 칸도 4U 로 읽어야 합니다", "4U", r.table[0].club)
        assertEquals(3, r.table.size)
        assertTrue("추정 문구가 붙으면 안 됩니다", s.notes.none { it.contains("추정") })
    }

    /** 표를 못 읽고 오른쪽 아래 클럽 아이콘만 남은 사진(`H4`·`u4`)도 4U. */
    @Test
    fun `클럽 아이콘만 있는 사진도 U4 _ H4 를 4번 유틸로 읽는다`() {
        listOf("H4", "u4", "4U").forEach { raw ->
            val lines = mutableListOf<OcrLine>()
            lines += panelLines(
                total = "145.4m", carry = "137.0m", run = "8.4m",
                head = "32.0m/s", ball = "41.8m/s", launch = "17.0°",
                offline = "R2.1m", direction = "R2.1°", back = "4280", side = "R110",
            )
            lines += icon(raw)

            val s = assertNotNull2(ImpactVisionParser.parse(lines, 1120, 1400).shot)
            assertEquals("클럽 아이콘 $raw", "4U", s.club)
            assertEquals(145.4, s.total!!, 0.001)
            assertTrue(s.confidence >= 70)
        }
    }

    /** 클럽 칸에 모르는 표기가 있어도 그 줄을 통째로 버리지 않습니다(예전에는 첫 값을 클럽으로 오해). */
    @Test
    fun `클럽 칸을 못 읽어도 표 줄은 살린다`() {
        val lines = mutableListOf<OcrLine>()
        lines += tableLines("Ball : 102", listOf(
            "QQ9  144.8m 136.1m  42m/s  17.1°   0.9°",
            "QQ9  141.2m 133.4m  41m/s  16.9°  -0.8°",
        ), 230f)
        lines += panelLines(
            total = "141.2m", carry = "133.4m", run = "7.8m",
            head = "31.6m/s", ball = "41.0m/s", launch = "16.9°",
            offline = "L0.8m", direction = "L0.8°", back = "4270", side = "L70",
            top = 470f,
        )

        val r = ImpactVisionParser.parse(lines, 1120, 1400)
        val s = assertNotNull2(r.shot)
        assertEquals(2, r.table.size)
        assertEquals(144.8, r.table[0].total!!, 0.001)
        assertEquals(141.2, s.total!!, 0.001)
    }

    private fun <T> assertNotNull2(value: T?): T {
        assertNotNull("판독 결과가 있어야 합니다", value)
        return value!!
    }
}
