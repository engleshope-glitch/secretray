package com.golfanalyzer.app.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * OCR 이 읽은 글자 한 줄(위치 포함). 좌표는 사진 픽셀 기준입니다.
 *
 * ML Kit 의 `Text.Line` 을 그대로 담도록 만든 순수 Kotlin 자료형이라
 * JVM 단위 테스트에서도 같은 파서를 돌릴 수 있습니다.
 */
data class OcrLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val cx: Float get() = (left + right) / 2f
    val cy: Float get() = (top + bottom) / 2f

    fun sub(from: Int, to: Int): OcrLine {
        val len = text.length.coerceAtLeast(1)
        val start = from.coerceIn(0, len)
        val end = to.coerceIn(start, len)
        val x0 = left + width * start / len
        val x1 = left + width * end / len
        return copy(text = text.substring(start, end), left = x0, right = x1)
    }
}

/** 사진 한 장에서 뽑아낸 샷 한 개. 값이 없는 항목은 null. */
data class ParsedShot(
    val club: String,
    val clubLabel: String,
    val kind: String,
    val total: Double? = null,
    val carry: Double? = null,
    val run: Double? = null,
    val headSpeed: Double? = null,
    val ballSpeed: Double? = null,
    val launchAngle: Double? = null,
    val offline: Double? = null,
    val direction: Double? = null,
    val backSpin: Double? = null,
    val sideSpin: Double? = null,
    val ballNo: Int? = null,
    val target: Double? = null,
    val targetOffset: Double? = null,
    val source: String = "panel",
    val fields: Int = 0,
    val confidence: Int = 0,
    val notes: List<String> = emptyList(),
)

/** 사진 한 장의 판독 결과. `shot == null` 이면 등록할 숫자가 없는 사진(그래프 화면 등). */
data class PhotoParse(
    val shot: ParsedShot?,
    val ballNo: Int?,
    val target: Double?,
    val table: List<ParsedShot>,
    val reason: String,
    val text: String,
)

/**
 * 임팩트비전(Impact Vision) 타석 화면 판독기.
 *
 * 화면 구성(2026-12 실측 30장 기준):
 *  - 우측 상세 패널: `비거리` 큰 값 + `캐리 | 런` 머리글/값 + `헤드스피드`·`볼스피드`·`발사각`·
 *    `좌우거리`·`방향각`·`백스핀`·`사이드스핀` 라벨-값 10항목
 *  - 우측 상단 최근 5타 표: `Club | Distance | Carry | Ball.Spd | Angle | Direction` + `Ball : 083`
 *  - 우측 하단 클럽 아이콘: `7 Iron` / `SW` / `Driver`
 *  - 어프로치 모드 좌측: 목표 거리 `70.01m` + `+1.01m`
 *
 * 사진이 비스듬해도 라벨과 값을 **같은 줄 → 오른쪽 → 바로 아래** 순서로 찾고,
 * 단위(m, m/s, °)와 5타 표를 서로 맞춰 보며 보정합니다.
 */
object ImpactVisionParser {

    const val KIND_FULL = "full"
    const val KIND_APPROACH = "approach"

    /* ===================== 공개 진입점 ===================== */

    fun parse(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int): PhotoParse {
        val clean = lines
            .mapNotNull { line ->
                val t = line.text.replace('\u00A0', ' ').replace('\t', ' ').trim()
                if (t.isEmpty()) null else line.copy(text = t)
            }
            .filter { it.width > 0f && it.height > 0f }

        val rawText = clean.joinToString(" · ") { it.text }.take(600)
        if (clean.isEmpty()) {
            return PhotoParse(null, null, null, emptyList(), "no_text", "")
        }

        val lineH = median(clean.map { it.height }).coerceAtLeast(1f)
        val bands = bandify(clean, lineH * 0.62f)

        val ballNo = findBallNo(clean)

        /* ---- 5타 요약표 ---- */
        val headerIndex = bands.indexOfFirst { band ->
            val all = band.lines.joinToString(" ") { compact(it.text) }
            all.contains("CLUB") && (all.contains("DISTANCE") || all.contains("CARRY"))
        }
        val tableBands = mutableListOf<Band>()
        val table = mutableListOf<ParsedShot>()
        var tableEnd = headerIndex
        // 표의 가로 범위: 머리글(Club~Direction) 밖의 글자(차트 축 눈금 100/200/300 등)는 버립니다.
        val headerVertices = bands.getOrNull(headerIndex)?.lines.orEmpty().filter { line ->
            // 머리글이 한 줄로 합쳐 읽혀도("Club Distance Carry …") 같은 범위를 얻습니다.
            val c = compact(line.text)
            c.contains("CLUB") || c.contains("DISTANCE") || c.contains("CARRY") ||
                c.contains("ANGLE") || c.contains("DIRECTION") ||
                c.contains("BALL.SPD") || c.contains("BALLSPD")
        }
        val headerLeft = headerVertices.minOfOrNull { it.left } ?: 0f
        val headerRight = headerVertices.maxOfOrNull { it.right } ?: 0f
        val xPad = (headerRight - headerLeft) * 0.06f
        val tableX = (headerLeft - xPad)..(headerRight + xPad)
        // `Club` 머리글 바로 아래 좌측 열의 가로 범위. 클럽 글자는 이 안에서만 읽습니다.
        val clubColumn = clubColumnRange(bands.getOrNull(headerIndex), headerLeft, headerRight)
        if (headerIndex >= 0) {
            var idx = headerIndex + 1
            var gap = 0
            while (idx < bands.size && table.size < 6 && gap < 2) {
                val row = parseTableRow(bands[idx], ballNo, tableX, clubColumn)
                if (row != null) {
                    table.add(row); gap = 0; tableEnd = idx
                } else {
                    gap++
                }
                idx++
            }
            var k = headerIndex + 1
            while (k <= tableEnd) { tableBands.add(bands[k]); k++ }
        }
        val tableLineIds = tableBands.flatMap { it.lines }.map { System.identityHashCode(it) }.toSet()

        /* ---- 우측 상세 패널 ---- */
        val labels = mutableListOf<LabelHit>()
        val tableRange = if (tableBands.isEmpty()) IntRange.EMPTY else (headerIndex + 1)..tableEnd
        bands.forEachIndexed { bandIndex, band ->
            if (bandIndex in tableRange) return@forEachIndexed
            band.lines.forEach { line ->
                if (System.identityHashCode(line) in tableLineIds) return@forEach
                matchLabels(line).forEach { labels.add(it.copy(bandIndex = bandIndex)) }
            }
        }

        val found = HashMap<F, Double?>()
        labels.forEach { hit ->
            if (found.containsKey(hit.field)) return@forEach
            val value = findValue(hit, bands, lineH, imageWidth.toFloat(), tableLineIds)
            if (value != null) found[hit.field] = value
        }

        /* ---- 목표 거리(어프로치) ---- */
        val target = findTarget(clean, lineH, imageWidth.toFloat())
        // 어프로치 화면에만 있는 `거리변경` 버튼 글자도 어프로치 신호로 씁니다.
        val approachCue = clean.any { compact(it.text).contains("거리변경") }
        val isApproach = target != null || approachCue

        val panelFields = listOf(F.TOTAL, F.CARRY, F.BALL, F.LAUNCH).count { found[it] != null }
        val iconClub = findIconClub(clean, tableBands, imageWidth.toFloat(), imageHeight.toFloat())
        val lastRow = table.lastOrNull()

        val total = found[F.TOTAL] ?: lastRow?.total
        val carry = found[F.CARRY] ?: lastRow?.carry
        val panelShot = if (panelFields >= 2) {
            val tableClub = lastRow?.takeIf { it.club.isNotEmpty() }
            val clubToken = iconClub
                ?: tableClub?.let { ClubToken(it.club, it.clubLabel, true) }
                ?: guessClub(total, found[F.BALL], isApproach)
            val notes = mutableListOf<String>()
            if (approachCue) notes.add("어프로치 화면이에요")
            if (iconClub == null && tableClub == null) notes.add("클럽을 읽지 못해 비거리로 추정했어요")
            if (iconClub == null && tableClub != null) notes.add("클럽은 5타 표에서 확인했어요")

            val matchedRow = bestRow(table, total, carry)
            var ball = found[F.BALL]
            var launch = found[F.LAUNCH]
            var dir = found[F.DIRECTION]
            var off = found[F.OFFLINE]
            var back = found[F.BACK]
            var side = found[F.SIDE]
            var useCarry = carry
            var useTotal = total
            var useRun = found[F.RUN]
            if (matchedRow != null) {
                if (ball == null && matchedRow.ballSpeed != null) ball = matchedRow.ballSpeed
                if (launch == null && matchedRow.launchAngle != null) launch = matchedRow.launchAngle
                if (dir == null && matchedRow.direction != null) dir = matchedRow.direction
                if (useCarry == null && matchedRow.carry != null) useCarry = matchedRow.carry
                if (useTotal == null && matchedRow.total != null) useTotal = matchedRow.total
                if (useRun == null && useTotal != null && useCarry != null) {
                    useRun = ((useTotal - useCarry) * 10).roundToInt() / 10.0
                }
                notes.add("5타 표와 맞춰 봤어요")
            }
            if (useRun == null && useTotal != null && useCarry != null && useTotal >= useCarry) {
                useRun = ((useTotal - useCarry) * 10).roundToInt() / 10.0
            }
            val base = ParsedShot(
                club = clubToken.id,
                clubLabel = clubToken.label,
                kind = if (isApproach) KIND_APPROACH else KIND_FULL,
                total = useTotal,
                carry = useCarry,
                run = useRun,
                headSpeed = found[F.HEAD],
                ballSpeed = ball,
                launchAngle = launch,
                offline = off,
                direction = dir,
                backSpin = back,
                sideSpin = side,
                ballNo = ballNo,
                target = target?.first,
                targetOffset = target?.second,
                source = "panel",
                notes = notes,
                fields = listOf(useTotal, useCarry, ball, launch, found[F.HEAD], off, dir, back, side)
                    .count { it != null },
                confidence = confidence(true, clubToken, listOf(useTotal, useCarry, ball, launch), matchedRow != null),
            )
            base
        } else null

        val shot = panelShot ?: lastRow?.let { row ->
            val known = row.club.isNotEmpty()
            val clubToken = if (known) ClubToken(row.club, row.clubLabel, true)
                else guessClub(row.total, row.ballSpeed, isApproach)
            row.copy(
                club = clubToken.id,
                clubLabel = clubToken.label,
                ballNo = ballNo,
                target = target?.first,
                targetOffset = target?.second,
                kind = if (isApproach) KIND_APPROACH else KIND_FULL,
                source = "table",
                notes = buildList {
                    add("상세 패널이 없어 5타 표의 마지막 줄을 썼어요")
                    if (!known) add("클럽을 읽지 못해 비거리로 추정했어요")
                    if (approachCue) add("어프로치 화면이에요")
                },
                confidence = if (known) confidence(false, clubToken, listOf(row.total, row.carry, row.ballSpeed, row.launchAngle), true) else 55,
            )
        }

        val reason = when {
            shot != null -> "ok"
            clean.size < 3 -> "no_text"
            target != null -> "only_target"
            table.isEmpty() && labels.isEmpty() -> "no_numbers"
            else -> "no_numbers"
        }
        return PhotoParse(shot, ballNo, target?.first, table, reason, rawText)
    }

    /* ===================== 내부 자료형 ===================== */

    internal data class Band(val lines: List<OcrLine>) {
        val top: Float get() = lines.minOf { it.top }
        val bottom: Float get() = lines.maxOf { it.bottom }
        val cy: Float get() = lines.map { it.cy }.average().toFloat()
    }

    internal data class ClubToken(val id: String, val label: String, val exact: Boolean)

    internal enum class F { TOTAL, CARRY, RUN, HEAD, BALL, LAUNCH, OFFLINE, DIRECTION, BACK, SIDE }

    internal data class LabelHit(
        val field: F,
        val anchor: OcrLine,
        val bandIndex: Int = -1,
    )

    private val LABEL_TABLE: List<Pair<F, List<String>>> = listOf(
        F.SIDE to listOf("사이드스핀", "사이드스핀", "사이드"),
        F.BACK to listOf("백스핀", "백스핀"),
        F.OFFLINE to listOf("좌우거리", "좌우"),
        F.DIRECTION to listOf("방향각", "방향"),
        F.HEAD to listOf("헤드스피드", "해드스피드", "헤드"),
        F.BALL to listOf("볼스피드", "볼"),
        F.LAUNCH to listOf("발사각", "밭사각"),
        F.TOTAL to listOf("비거리", "바거리"),
        F.CARRY to listOf("캐리"),
        F.RUN to listOf("런", "란"),
    )

    private const val ALLOWED_CLUBS =
        "DR,3W,5W,UT,2U,3U,4U,5U,5I,6I,7I,8I,9I,PW,AW,50,52,56,SW,60"

    /* ===================== 글자 다듬기 ===================== */

    internal fun compact(s: String): String = s.uppercase()
        .replace('\u2212', '-')   // 유니코드 마이너스(−)
        .replace('\u2013', '-')
        .replace('\u2014', '-')
        .replace(Regex("\\s+"), "")

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2f else sorted[mid]
    }

    private fun bandify(lines: List<OcrLine>, tolerance: Float): List<Band> {
        val sorted = lines.sortedWith(compareBy({ it.cy }, { it.left }))
        val bands = mutableListOf<MutableList<OcrLine>>()
        var anchor = 0f
        sorted.forEach { line ->
            val current = bands.lastOrNull()
            if (current == null || abs(line.cy - anchor) > tolerance) {
                bands.add(mutableListOf(line))
                anchor = line.cy
            } else {
                current.add(line)
                anchor = (anchor * (current.size - 1) + line.cy) / current.size
            }
        }
        return bands.map { Band(it) }
    }

    /** 공백으로만 나눈 조각(위치 포함). 머리글의 `Club`·`Distance` 칸을 찾을 때 씁니다. */
    internal fun splitWords(line: OcrLine): List<OcrLine> {
        val out = mutableListOf<OcrLine>()
        Regex("\\S+").findAll(line.text).forEach { m -> out.add(line.sub(m.range.first, m.range.last + 1)) }
        return out
    }

    /** 숫자와 단위만 뽑는 조각(`129.6m`, `42m/s`, `R31`, `19.6`). */
    private val NUMBER_GROUP = Regex("[LR+\\-]?\\d{1,4}(?:[.,]\\d{1,2})?(?:M/S|MPH|MM|M|°|º|도|RPM)?")

    /**
     * 한 줄을 공백 기준 토큰으로 쪼개고, 글자 위치를 좌표로 환산합니다.
     *
     * OCR 이 옆 칸 숫자를 붙여 읽는 일이 흔해(`129.6m124.6m`, `42m/s19.6`)
     * 한 토큰 안에 숫자가 둘 이상이면 숫자 단위로 다시 나눕니다.
     */
    internal fun splitTokens(line: OcrLine): List<OcrLine> {
        val out = mutableListOf<OcrLine>()
        val regex = Regex("\\S+")
        regex.findAll(line.text).forEach { m ->
            val token = line.sub(m.range.first, m.range.last + 1)
            val groups = NUMBER_GROUP.findAll(token.text.uppercase()).toList()
            when {
                groups.size >= 2 -> groups.forEach { g -> out.add(token.sub(g.range.first, g.range.last + 1)) }
                groups.size == 1 && token.text.any { it.isDigit() } -> out.add(token)
                // 숫자 없는 클럽 칸("Dr", "SW")
                parseClubToken(token.text) != null -> out.add(token)
            }
        }
        return out
    }

    /* ===================== 값 읽기 ===================== */

    private fun numberOf(raw: String): Double? {
        val s = raw.replace(',', '.')
        return s.toDoubleOrNull()
    }

    /** L/R·좌/우·부호를 모두 받아 왼쪽 = 음수로 돌려줍니다. */
    private fun signed(prefix: String?, value: Double): Double {
        val p = (prefix ?: "").uppercase()
        return when {
            p == "L" || p == "-" || p == "좌" -> -abs(value)
            p == "R" || p == "+" || p == "우" -> abs(value)
            else -> value
        }
    }

    private fun tidy(raw: String): String = compact(raw).trimEnd('.', ';', ':', '·', '。', ' ')

    internal fun parseDistance(raw: String): Double? {
        val c = tidy(raw)
        val m = Regex("^([LR\\-])?(\\d{1,4}(?:[.,]\\d{1,2})?)(M|MM|M/S)?$").find(c) ?: return null
        if (m.groupValues[3] == "M/S") return null
        if (m.groupValues[3] == "MM") return null
        var v = numberOf(m.groupValues[2]) ?: return null
        // 소수점을 못 읽은 경우(124.6m → 1246m) 한 번만 되돌려 봅니다.
        if (v > 400.0 && v / 10.0 <= 400.0) v /= 10.0
        if (v > 400.0) return null
        return signed(m.groupValues[1], v)
    }

    internal fun parseSpeed(raw: String): Double? {
        val c = tidy(raw)
        val m = Regex("^([LR+\\-])?(\\d{1,4}(?:[.,]\\d{1,2})?)(M/S|MPH)?$").find(c) ?: return null
        var v = numberOf(m.groupValues[2]) ?: return null
        val mph = m.groupValues[3] == "MPH"
        if (mph) v /= ShotMath.MPH_PER_MPS
        if (v > 95.0 && v / 10.0 >= 5.0) v /= 10.0
        if (v < 5.0 || v > 95.0) return null
        return v
    }

    internal fun parseAngle(raw: String): Double? {
        val c = tidy(raw)
        val m = Regex("^([LR+\\-])?(\\d{1,4}(?:[.,]\\d{1,2})?)(°|º|도)?$").find(c) ?: return null
        var v = numberOf(m.groupValues[2]) ?: return null
        if (v > 75.0 && v / 10.0 <= 75.0) v /= 10.0
        if (v > 75.0) return null
        return signed(m.groupValues[1], v)
    }

    internal fun parseSpin(raw: String): Double? {
        val c = tidy(raw)
        val m = Regex("^([LR+\\-])?(\\d{1,2}(?:[.,]\\d{1,3})?)(RPM)?$").find(c)
        if (m == null) {
            val m2 = Regex("^([LR+\\-])?(\\d{3,5})(RPM)?$").find(c) ?: return null
            val v2 = numberOf(m2.groupValues[2]) ?: return null
            return signed(m2.groupValues[1], v2)
        }
        val v = numberOf(m.groupValues[2]) ?: return null
        if (v < 10.0) return null // "4003" 이 한 글자로 끊긴 조각은 버립니다.
        return signed(m.groupValues[1], v)
    }

    private fun parseAs(field: F, raw: String): Double? = when (field) {
        F.TOTAL, F.CARRY, F.RUN, F.OFFLINE -> parseDistance(raw)
        F.HEAD, F.BALL -> parseSpeed(raw)
        // 각도 칸인데 `14.5°` 를 `14.50m` 로 읽는 일이 있어 한 번 더 봅니다.
        F.LAUNCH, F.DIRECTION -> parseAngle(raw) ?: parseAngle(tidy(raw).removeSuffix("M"))
        F.BACK, F.SIDE -> parseSpin(raw)
    }

    /* ===================== 라벨 찾기 ===================== */

    internal fun matchLabels(line: OcrLine): List<LabelHit> {
        val c = compact(line.text)
        if (c.isEmpty()) return emptyList()
        // 글자 인덱스 → 원문 인덱스(공백 제거 전) 매핑
        val map = IntArray(c.length)
        var ci = 0
        line.text.forEachIndexed { i, ch ->
            if (!ch.isWhitespace()) {
                if (ci < map.size) map[ci] = i
                ci++
            }
        }
        val hits = mutableListOf<LabelHit>()
        val used = BooleanArray(c.length)
        LABEL_TABLE.forEach { (field, aliases) ->
            aliases.forEach { alias ->
                val up = alias.uppercase()
                var from = 0
                while (true) {
                    val at = c.indexOf(up, from)
                    if (at < 0) break
                    val free = (at until at + up.length).none { used[it] }
                    if (free) {
                        for (k in at until at + up.length) used[k] = true
                        val startOrig = map[at]
                        val endOrig = map[at + up.length - 1] + 1
                        hits.add(LabelHit(field, line.sub(startOrig, endOrig)))
                    }
                    from = at + up.length
                }
            }
        }
        return hits.sortedBy { it.anchor.left }
    }

    /* ===================== 값 찾기 ===================== */

    private fun findValue(
        hit: LabelHit,
        bands: List<Band>,
        lineH: Float,
        imageWidth: Float,
        excludedLineIds: Set<Int>,
    ): Double? {
        val anchor = hit.anchor
        val band = bands.getOrNull(hit.bandIndex) ?: return null
        val tolerance = anchor.height.coerceAtLeast(lineH) * 1.2f

        // (1) 같은 줄 안에서 라벨 오른쪽 글자: "헤드스피드 32.1m/s", "캐리 124.6m"
        val ownLine = band.lines.firstOrNull { it.left <= anchor.left + 1f && it.right >= anchor.right - 1f && abs(it.cy - anchor.cy) < lineH * 0.35f }
        val inlineText = ownLine?.text?.let { text ->
            val from = (anchor.right - ownLine.left) / ownLine.width.coerceAtLeast(1f) * text.length
            text.substring(from.toInt().coerceIn(0, text.length))
        }
        if (!inlineText.isNullOrBlank()) {
            inlineText.split(Regex("\\s+"))
                .mapNotNull { parseAs(hit.field, it) }
                .firstOrNull { plausible(hit.field, it) }
                ?.let { return it }
        }

        // (2) 같은 행(밴드)에서 라벨 오른쪽 칸 — 실제 화면은 라벨과 값이 한 줄입니다.
        val sameRow = band.lines
            .filter { abs(it.cy - anchor.cy) <= lineH * 0.6f && it !== ownLine }
            .flatMap { splitTokens(it) }
        pick(hit.field, sameRow, anchor, tolerance)?.let { return it }

        // (3) 바로 아래 줄: `비거리` 제목 아래 큰 값, `캐리 | 런` 머리글 아래 값
        for (offset in 1..2) {
            val below = bands.getOrNull(hit.bandIndex + offset) ?: break
            val tokens = below.lines.flatMap { splitTokens(it) }
            pick(hit.field, tokens, anchor, tolerance)?.let { return it }
        }
        return null
    }

    /** 라벨 칸에 정렬된 후보를 우선하고, 없으면 가장 가까운 오른쪽 후보. */
    private fun pick(field: F, tokens: List<OcrLine>, anchor: OcrLine, tolerance: Float): Double? {
        var best: Double? = null
        var bestScore = Float.MAX_VALUE
        tokens.forEach { token ->
            if (!token.text.any { it.isDigit() }) return@forEach
            // 클럽 이름 칸("SW", "Dr", "7Iron")은 값이 아닙니다. 단위 글자(m, m/s)는 값입니다.
            if (looksLikeClubName(token.text)) return@forEach
            val value = parseAs(field, token.text) ?: return@forEach
            if (!plausible(field, value)) return@forEach
            val aligned = token.left >= anchor.left - tolerance && token.left <= anchor.right + tolerance
            val dx = if (aligned) 0f else abs(token.cx - anchor.right) + IMAGE_WIDTH_PENALTY
            if (dx < bestScore) {
                bestScore = dx
                best = value
            }
        }
        return best
    }

    private const val IMAGE_WIDTH_PENALTY = 10_000f

    /** 고정 클럽 아이콘 자리(사진 오른쪽 아래). 실측 30장에서 아이콘은 늘 이 안에 있었습니다. */
    private const val CLUB_ICON_X = 0.50f
    private const val CLUB_ICON_Y = 0.42f

    /** 단위를 떼고 봐도 글자가 남고, 클럽 표기로 읽히면 클럽 칸입니다. */
    private fun looksLikeClubName(raw: String): Boolean {
        val c = tidy(raw)
            .removeSuffix("RPM").removeSuffix("M/S").removeSuffix("MPH").removeSuffix("MM").removeSuffix("M")
        return c.any { it.isLetter() } && parseClubToken(raw) != null
    }

    private fun plausible(field: F, value: Double): Boolean = when (field) {
        F.TOTAL, F.CARRY, F.RUN -> value >= 0.5 && value <= 400.0
        F.OFFLINE -> abs(value) <= 200.0
        F.HEAD, F.BALL -> value >= 5.0 && value <= 95.0
        F.LAUNCH -> value >= 0.0 && value <= 75.0
        F.DIRECTION -> abs(value) <= 45.0
        F.BACK -> value >= 100.0 && value <= 15000.0
        F.SIDE -> abs(value) <= 4000.0
    }

    private fun bestCandidate(field: F, tokens: List<OcrLine>, anchor: OcrLine): Double? =
        pick(field, tokens, anchor, anchor.height.coerceAtLeast(1f) * 1.2f)

    /* ===================== 클럽 ===================== */

    /**
     * 글자 하나하나를 클럽 표기로 바꿉니다.
     *
     * `strict = true` 는 **5타 표의 `Club` 열**이나 **화면 오른쪽 아래 고정 클럽 아이콘**에서
     * 읽은 글자에만 씁니다. 그 밖의 글자(우측 10항목 값·거리·속도·축 눈금·`50mm` 티 높이·`거리변경` 버튼)는
     * `strict = false` 로 보고, 숫자만 있는 표기나 한 글짜 표기는 아예 클럽으로 보지 않습니다.
     *
     * 2026-12-03 실기기 제보: 실제로 친 클럽은 `SW`·`PW` 였는데 앱이 `5I`·`50°` 로 등록하는 일이 있었습니다.
     *  - `SW` 를 ML Kit 이 `5W`·`5w` 로 읽은 경우 → `Club` 열 안에서는 `SW` 로 먼저 매핑합니다
     *    (임팩트비전은 5번 우드를 `W5` 로 표기하므로 `5W` 는 나올 수 없습니다).
     *  - `50m` 거리·`50mm` 티 높이·축 눈금 `50` 이 `50°` 웨지로 들어가던 문제 →
     *    도수 웨지는 각도 표기(`50°`·`52도`)가 있는 글자만 받고, `50` 단독 숫자는 어디에서도 받지 않습니다.
     */
    internal fun parseClubToken(raw: String, strict: Boolean = false): ClubToken? {
        val c = compact(raw)
            .replace(".", "")
            .replace(":", "")
            .replace("'", "")
            .replace("`", "")
            .replace("_", "")
            .trim('·', ';', ',', '/', '-', '(', ')', '|', '"')
        if (c.isEmpty() || c.length > 12) return null
        // `50mm`·`68.9m`·`70.01m`·`42m/s` 처럼 단위가 붙은 숫자는 거리·속도이지 클럽이 아닙니다.
        if (c.any { it.isDigit() } && c.contains('M')) return null

        namedClub(c, strict)?.let { return it }

        // 유틸리티(하이브리드): 임팩트비전 표기 `U4`·`H4` / 화면 아이콘 `4 Utility` · `4H` · `4번 유틸`
        // 2026-12-03 실기기 제보: 4번 유틸(`U4`/`H4`)로 친 3타가 `5번 아이언` 으로 등록됐습니다.
        // `U4` 는 예전에 `UT` 로 뭉뜬 표기였고, `H4` 는 아예 모르는 표기라 클럽을 못 읽은 것으로 처리돼
        // 비거리 추정 규칙(`145m↑ → 5I`)으로 5번 아이언이 되던 경로입니다. → `4U`(4번 유틸)로 정확히 맞춥니다.
        Regex("^(?:U|H|J|UT)([1-7])$").find(c)?.let { m ->
            return utility(m.groupValues[1].toInt())
        }
        Regex("^([1-7])(?:U|H|J|UT|UTILITY|UTIL|HYBRID|번유틸|유틸|번하이브리드|하이브리드)$").find(c)?.let { m ->
            return utility(m.groupValues[1].toInt())
        }

        // 아이언: 화면 표기 `I7` / 앱 표기 `7I` / `7 Iron` / `7번 아이언`
        Regex("^I([4-9])$").find(c)?.let { return iron(it.groupValues[1], true) }
        Regex("^([4-9])I$").find(c)?.let { return iron(it.groupValues[1], true) }
        Regex("^([4-9])(?:IRON|번아이언|아이언)$").find(c)?.let { return iron(it.groupValues[1], true) }

        // 도수 웨지: 각도 표기(`50°`·`52도`)가 있을 때만. 단독 숫자는 받지 않습니다.
        Regex("^(4[6-9]|5[0-9]|6[0-2])(°|º|도)$").find(c)?.let { m ->
            return wedge(m.groupValues[1].toInt(), true)
        }

        if (strict) {
            // Club 열·클럽 아이콘 안에서만: OCR 이 각도 기호를 떨어뜨린 `52`·`56`·`60` (`50` 은 거리와 겹쳐 제외)
            Regex("^(52|56|60)$").find(c)?.let { return wedge(it.groupValues[1].toInt(), false) }
            // OCR 이 `I7` 을 `17`·`l7`·`|7` 로, `7I` 를 `71` 로 읽은 경우
            // (`51` 은 `SW` 오인식이 잦아 `5I` 로 되돌리지 않습니다 — 6~9 만 받습니다)
            Regex("^1([4-9])$").find(c)?.let { return iron(it.groupValues[1], false) }
            Regex("^(?:L|\\|)?([4-9])$").find(c)?.let { return iron(it.groupValues[1], false) }
            Regex("^([6-9])1$").find(c)?.let { return iron(it.groupValues[1], false) }
        }
        return null
    }

    /** 이름으로 확실한 클럽. `strict` 가 필요한 표기는 헷갈릴 수 있어 클럽 영역 안에서만 받습니다. */
    private fun namedClub(c: String, strict: Boolean): ClubToken? {
        when (c) {
            "DR", "DRIVER", "DRIV", "DRIVE", "드라이버", "드라이브" -> return ClubToken("DR", "Driver", true)
            "3W", "3WOOD", "W3", "3번우드" -> return ClubToken("3W", "3 Wood", true)
            "W5", "5WOOD", "5번우드" -> return ClubToken("5W", "5 Wood", true)
            "UT", "유틸", "유틸리티", "UTILITY", "HYBRID", "하이브리드" -> return ClubToken("UT", "UT", true)
            "PW", "피칭", "피칭웨지", "PITCHINGWEDGE" -> return ClubToken("PW", "PW", true)
            "AW", "어프로치웨지", "APPROACHWEDGE", "GAPWEDGE" -> return ClubToken("AW", "AW", true)
            "SW", "샌드", "샌드웨지", "SANDWEDGE" -> return ClubToken("SW", "SW", true)
        }
        if (!strict) return null
        return when (c) {
            // 한 글짜 표기·숫자와 헷갈리는 표기는 클럽 영역 안에서만
            "P" -> ClubToken("PW", "PW", true)
            "S" -> ClubToken("SW", "SW", true)
            // `SW` 를 ML Kit 이 `5W`·`5w` 로 읽은 경우 (임팩트비전 5번 우드는 `W5`)
            "5W" -> ClubToken("SW", "SW", true)
            "0R" -> ClubToken("DR", "Driver", true)
            else -> null
        }
    }

    private fun iron(n: String, exact: Boolean): ClubToken? =
        n.toIntOrNull()?.let { ClubToken("${it}I", "$it Iron", exact) }

    /**
     * 유틸리티(하이브리드) `nU`. 화면 표기 `U4`/`H4` 는 앱에서 `4U`(4번 유틸) 하나로 모읍니다.
     * 앱 클럽 목록에 있는 2~5번만 번호로 남기고, 그 밖의 번호는 `UT`(유틸리티)로 둡니다
     * (목록에 없는 id 가 기록에 들어가면 앱 화면에서 클럽을 찾지 못합니다).
     */
    private fun utility(n: Int): ClubToken =
        if (n in 2..5) ClubToken("${n}U", "${n}U", true) else ClubToken("UT", "UT", false)

    private fun wedge(deg: Int, exact: Boolean): ClubToken? {
        val id = when (deg) {
            50 -> "50"
            52 -> "52"
            56 -> "56"
            60 -> "60"
            else -> return null
        }
        return ClubToken(id, "$deg°", exact)
    }

    /**
     * 5타 표 `Club` 머리글 아래 열의 가로 범위(사진 픽셀).
     * 머리글을 못 읽었으면 `null` 이고, 그때는 줄의 맨 앞 글자만 클럽 후보로 봅니다.
     */
    internal fun clubColumnRange(
        header: Band?,
        tableLeft: Float = 0f,
        tableRight: Float = 0f,
    ): ClosedFloatingPointRange<Float>? {
        if (header == null) return null
        val words = header.lines.flatMap { splitWords(it) }
        val club = words.filter { compact(it.text) == "CLUB" }.minByOrNull { it.left }
        if (club != null) {
            val next = words.filter { it.left > club.left + 1f }.minByOrNull { it.left }
            val right = next?.left ?: (club.right + club.width * 2.5f)
            val pad = (right - club.left).coerceAtLeast(1f) * 0.10f
            return (club.left - pad)..(right - pad)
        }
        // 머리글에서 `Club` 만 못 읽은 경우: 표 왼쪽 20% 를 클럽 열로 봅니다.
        if (tableRight > tableLeft) {
            val width = tableRight - tableLeft
            return tableLeft..(tableLeft + width * 0.20f)
        }
        return null
    }

    /** 사진 오른쪽 아래에 붙어 있는 고정 클럽 아이콘 자리인지. */
    internal fun inClubIconArea(line: OcrLine, imageWidth: Float, imageHeight: Float): Boolean =
        line.cx >= imageWidth * CLUB_ICON_X && line.cy >= imageHeight * CLUB_ICON_Y

    private fun findIconClub(
        lines: List<OcrLine>,
        tableBands: List<Band>,
        imageWidth: Float,
        imageHeight: Float,
    ): ClubToken? {
        val tableIds = tableBands.flatMap { it.lines }.map { System.identityHashCode(it) }.toSet()
        var best: ClubToken? = null
        var bestScore = Float.MAX_VALUE
        lines.forEach { line ->
            if (System.identityHashCode(line) in tableIds) return@forEach
            // 고정 클럽 아이콘 자리(오른쪽 아래) 밖의 글자는 클럽으로 보지 않습니다.
            if (!inClubIconArea(line, imageWidth, imageHeight)) return@forEach
            val token = parseClubToken(line.text, strict = true) ?: return@forEach
            // 오른쪽 아래 모서리에 가까울수록 우선
            val score = (imageWidth - line.cx) + (imageHeight - line.cy)
            if (score < bestScore) {
                bestScore = score
                best = token
            }
        }
        return best
    }

    private fun guessClub(total: Double?, ballSpeed: Double?, approach: Boolean): ClubToken {
        if (approach) return ClubToken("PW", "PW(추정)", false)
        val t = total ?: return ClubToken("7I", "7I(추정)", false)
        val id = when {
            ballSpeed != null && ballSpeed >= 55 -> "DR"
            t >= 160 -> "DR"
            t >= 145 -> "5I"
            t >= 132 -> "6I"
            t >= 118 -> "7I"
            t >= 105 -> "8I"
            t >= 92 -> "9I"
            else -> "PW"
        }
        return ClubToken(id, "$id(추정)", false)
    }

    /* ===================== 5타 표 ===================== */

    internal fun parseTableRow(
        band: Band,
        ballNo: Int?,
        xRange: ClosedFloatingPointRange<Float>,
        clubRange: ClosedFloatingPointRange<Float>? = null,
    ): ParsedShot? {
        val tokens = band.lines.sortedBy { it.left }
            .flatMap { splitTokens(it) }
            .filter { it.cx in xRange }
        if (tokens.size < 4) return null
        // 클럽은 `Club` 머리글 아래 열(없으면 줄의 맨 앞 글자)에서만 읽습니다.
        // 거리·속도·각도 값은 이 칸에 들어오지 않으므로 `50m` 이 `50°` 로 새는 일이 없습니다.
        var club: ClubToken? = null
        val rest = mutableListOf<OcrLine>()
        tokens.forEach { token ->
            if (club == null && isClubCell(token, clubRange, tokens.first())) {
                val parsed = parseClubToken(token.text, strict = true)
                if (parsed != null) {
                    club = parsed
                    return@forEach
                }
                // 클럽 칸인데 모르는 표기면 값 칸으로 넘기지 않고 버립니다.
                // (`H4` 같은 표기를 첫 값으로 삼아 거리 파싱에 실패하면 줄 전체가 사라집니다.)
                if (looksLikeClubCell(token.text)) return@forEach
            }
            rest.add(token)
        }
        if (rest.size < 4) return null

        val total = parseDistance(rest[0].text) ?: return null
        val carry = parseDistance(rest[1].text) ?: return null
        if (total < 5.0 || total > 400.0 || carry > 400.0) return null
        val ball = rest.getOrNull(2)?.let { parseSpeed(it.text) }
        val angle = rest.getOrNull(3)?.let { parseAngle(it.text) }
        val dir = rest.getOrNull(4)?.let { parseAngle(it.text) }
        if (ball == null && angle == null) return null

        val (dist, car) = if (carry > total + 0.6) carry to total else total to carry
        return ParsedShot(
            club = club?.id ?: "",
            clubLabel = club?.label ?: "",
            kind = KIND_FULL,
            total = dist,
            carry = car,
            run = ((dist - car) * 10).roundToInt() / 10.0,
            ballSpeed = ball,
            launchAngle = angle,
            direction = dir,
            ballNo = ballNo,
            source = "table",
            fields = listOf(dist, car, ball, angle, dir).count { it != null },
            confidence = if (club != null) confidence(false, club, listOf(dist, car, ball, angle), true) else 40,
        )
    }

    /** 클럽 칸에 들어 있는데 앱이 모르는 표기(`H4`, `U4` 오인식 등)인지. 값 칸과 구분합니다. */
    private fun looksLikeClubCell(raw: String): Boolean {
        val c = compact(raw)
        if (c.isEmpty() || c.length > 8) return false
        if (c.any { it.isDigit() } && c.contains('M')) return false   // 50m · 42m/s 같은 값
        if (c.any { it.isDigit() } && !c.any { it.isLetter() }) return false   // 순수 숫자는 값 칸
        return c.any { it.isLetter() }
    }

    /** 이 글자가 5타 표의 클럽 칸인지. `Club` 열 범위를 알면 그 안만, 모르면 줄의 맨 앞 글자만 봅니다. */
    private fun isClubCell(token: OcrLine, clubRange: ClosedFloatingPointRange<Float>?, first: OcrLine): Boolean {
        if (clubRange != null) return token.cx in clubRange
        return token === first && token.text.any { it.isLetter() }
    }

    private fun bestRow(table: List<ParsedShot>, total: Double?, carry: Double?): ParsedShot? {
        if (table.isEmpty()) return null
        if (total == null && carry == null) return table.lastOrNull()
        return table.minByOrNull { row ->
            abs((row.total ?: 0.0) - (total ?: row.total ?: 0.0)) +
                abs((row.carry ?: 0.0) - (carry ?: row.carry ?: 0.0))
        }
    }

    /* ===================== 목표 거리·볼 번호 ===================== */

    private fun findBallNo(lines: List<OcrLine>): Int? {
        lines.forEach { line ->
            val m = Regex("BALL\\s*[:：]?\\s*(\\d{2,3})").find(compact(line.text))
            if (m != null) return m.groupValues[1].toIntOrNull()
        }
        return null
    }

    /** 어프로치 화면 좌측의 `70.01m` + `+1.01m` 한 쌍. */
    private fun findTarget(lines: List<OcrLine>, lineH: Float, imageWidth: Float): Pair<Double, Double?>? {
        val targets = lines.filter { Regex("^\\d{1,3}[.,]\\d{1,2}M$").matches(compact(it.text)) }
        val offsets = lines.filter { Regex("^[+±]\\d{1,2}[.,]\\d{1,2}M$").matches(compact(it.text)) }
        if (targets.isEmpty() || offsets.isEmpty()) return null
        targets.forEach { t ->
            val offset = offsets.minByOrNull { abs(it.cy - t.cy) + abs(it.cx - t.cx) } ?: return null
            val closeY = abs(offset.cy - t.cy) < lineH * 3.0f
            val closeX = abs(offset.cx - t.cx) < imageWidth * 0.30f
            if (closeY && closeX) {
                val raw = compact(t.text).removeSuffix("M").replace(',', '.')
                val value = raw.toDoubleOrNull() ?: return null
                val offText = compact(offset.text).removeSuffix("M").replace('±', '+').replace(',', '.')
                val off = offText.toDoubleOrNull()
                val target = value.roundToInt().toDouble()
                return target to off
            }
        }
        return null
    }

    private fun confidence(
        panel: Boolean,
        club: ClubToken,
        values: List<Double?>,
        tableMatch: Boolean,
    ): Int {
        var score = if (panel) 35 else 28
        values.forEach { if (it != null) score += 10 }
        if (club.exact) score += 12 else score -= 10
        if (tableMatch) score += 8
        return score.coerceIn(10, 99)
    }

    /** 앱이 아는 클럽 목록(참고용, 테스트에서 함께 확인합니다). */
    fun knownClubIds(): List<String> = ALLOWED_CLUBS.split(",")
}
