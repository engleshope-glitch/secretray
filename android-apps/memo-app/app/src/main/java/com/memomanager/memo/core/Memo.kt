package com.memomanager.memo.core

import com.memomanager.memo.core.json.JsonValue
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/* 메모 색([MemoColor])은 core/MemoPalette.kt 에 있다 — v1.0.11 부터 24색 이름표(DesktopCalendar v1.0.21·
 * 일정수첩 v1.30 과 같은 ID)이고, 메모 자체의 색은 화면에 쓰지 않고 값만 보존하며(웹에서 고른 색이
 * 왕복해도 바뀌지 않게), 사용자가 만든 **분류 배지 색**으로 쓴다([MemoKinds]). */

/**
 * 메모 한 건 — `data.memos[]` 의 원소와 1:1 대응한다.
 *
 * v1.0.7 부터 **제목([title])과 본문([body])** 을 나눠 갖고, 웹·구버전과 주고받는 한 덩어리
 * 본문은 [text] 로 계산한다(`제목 + "\n" + 본문`). 저장 문서에는 `text` 를 **항상** 쓰고,
 * 제목이 있을 때만 `title`·`body` 를 덧붙인다 — 제목 없이 적은 메모는 v1.0.6 과 똑같은 모양이다.
 *
 * [kind] 는 분류 id 다. `work`/`personal` 은 기본 분류(웹과 같은 키)이고, 사용자가 만든 분류는
 * `k_...` id 를 쓴다. 이름·색·이모지는 [MemoKinds] 목록이 갖는다.
 */
data class Memo(
    val id: String,
    val title: String,
    val body: String,
    val kind: String = MemoKinds.WORK,
    /** 맞춤 분류 이름의 사본(분류 목록을 잃은 문서에서도 이름을 되살리기 위한 힌트). */
    val kindName: String = "",
    val color: MemoColor = MemoColor.YELLOW,
    val pinned: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
) {
    /** 웹·구버전이 읽는 한 덩어리 본문(`제목 + 줄바꿈 + 본문`, 최대 300자). */
    val text: String get() = Memos.composeText(title, body)

    /** 목록·위젯에 크게 보여 줄 제목 — 제목이 없으면 본문 첫 줄. */
    val displayTitle: String get() = Memos.displayTitle(title, body)

    /** 제목 아래에 짧게 보여 줄 요약 — 제목이 없으면 본문 첫 줄 다음부터. */
    val summary: String get() = Memos.summary(title, body)

    /**
     * 저장 문서에 넣을 정식 모양(키 순서도 웹과 같게).
     *
     * `text` 다음에 `title`·`body` 를 두어, 제목이 없는 메모(구버전·웹에서 적은 메모)는
     * v1.0.6 과 **똑같은 키·순서**로 나간다.
     */
    fun toJson(): JsonValue.Obj {
        val out = JsonValue.Obj.of(
            "id" to JsonValue.Str(id),
            "text" to JsonValue.Str(text),
        )
        if (title.isNotBlank()) {
            out.put("title", JsonValue.Str(title))
            out.put("body", JsonValue.Str(body))
        }
        out.put("color", JsonValue.Str(color.wire))
        out.put("kind", JsonValue.Str(kind))
        if (kindName.isNotBlank() && !MemoKinds.isBuiltIn(kind)) {
            out.put("kindName", JsonValue.Str(kindName))
        }
        out.put("pinned", JsonValue.Bool(pinned))
        out.put("createdAt", JsonValue.Str(createdAt))
        out.put("updatedAt", JsonValue.Str(updatedAt))
        return out
    }

    /** 내용을 고칠 때 제목·본문·분류·고정·색·수정 시각을 바꾼다. 색을 넘기지 않으면 그대로 둔다(v1.1.3). */
    fun edited(
        title: String,
        body: String,
        kind: String = this.kind,
        kindName: String = this.kindName,
        pinned: Boolean = this.pinned,
        color: MemoColor = this.color,
        updatedAt: String = this.updatedAt,
    ): Memo = copy(
        title = title,
        body = body,
        kind = kind,
        kindName = kindName,
        color = color,
        pinned = pinned,
        updatedAt = updatedAt,
    )

    companion object {
        /** 제목 없이 한 덩어리 본문만 있는 메모(구버전·웹 모양). */
        fun ofText(
            id: String,
            text: String,
            kind: String = MemoKinds.WORK,
            kindName: String = "",
            color: MemoColor = MemoColor.YELLOW,
            pinned: Boolean = false,
            createdAt: String,
            updatedAt: String,
        ): Memo = Memo(
            id = id,
            title = "",
            body = text,
            kind = kind,
            kindName = kindName,
            color = color,
            pinned = pinned,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }
}

object Memos {

    /** 웹(`sClean(mm.text, 300)`)과 같은 한 덩어리 본문 길이 한도. */
    const val MAX_TEXT = 300

    /** 제목 한도 — 제목이 길면 목록·위젯에서 제목이 한 줄을 넘어간다. */
    const val MAX_TITLE = 60

    const val MAX_COUNT = 300

    private val ISO_MILLIS: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).withZone(ZoneOffset.UTC)

    /** `new Date().toISOString()` 와 같은 모양(항상 밀리초 3자리, UTC, Z). */
    fun toIso(millis: Long): String = ISO_MILLIS.format(Instant.ofEpochMilli(millis))

    fun nowIso(nowMillis: Long = System.currentTimeMillis()): String = toIso(nowMillis)

    /** 여러 표기를 받아 밀리초로. 읽을 수 없으면 null. */
    fun parseMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        runCatching { return Instant.parse(s).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching {
            return java.time.LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
        runCatching {
            return java.time.LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        }
        return null
    }

    /** 읽을 수 있는 시각은 표준 ISO 로 다듬고, 아니면 [fallback]. */
    fun isoOr(raw: String?, fallback: String): String {
        val ms = parseMillis(raw) ?: return fallback
        return toIso(ms)
    }

    /**
     * 본문 정리 — 일정수첩 `sClean` 과 같은 규칙.
     * CRLF → LF, 제어 문자 제거, 줄 끝 공백 제거, 앞뒤 공백 제거, 길이 제한.
     */
    fun cleanText(raw: String?, max: Int = MAX_TEXT): String {
        if (raw == null) return ""
        var s = raw.replace("\r\n", "\n").replace('\r', '\n')
        s = s.filter { ch -> ch.code >= 0x20 || ch == '\n' || ch == '\t' }
        s = s.split('\n').joinToString("\n") { it.trimEnd(' ', '\t') }
        s = s.trim()
        if (max > 0 && s.length > max) s = s.substring(0, max)
        return s
    }

    /** 제목 정리 — 한 줄로 눌러 쓰고(줄바꿈·연속 공백은 한 칸), [MAX_TITLE] 자까지. */
    fun cleanTitle(raw: String?): String {
        if (raw == null) return ""
        val oneLine = cleanText(raw).replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        return if (oneLine.length > MAX_TITLE) oneLine.substring(0, MAX_TITLE).trim() else oneLine
    }

    /** 제목이 [title] 일 때 본문에 쓸 수 있는 글자 수(한 덩어리 본문 300자 안에서). */
    fun bodyLimit(title: String): Int {
        val t = cleanTitle(title)
        if (t.isEmpty()) return MAX_TEXT
        return (MAX_TEXT - t.length - 1).coerceAtLeast(0)
    }

    /**
     * 웹·구버전이 읽는 한 덩어리 본문 — 제목이 있으면 `제목\n본문`.
     * 전체 길이는 언제나 [MAX_TEXT] 이하로 잘라, 웹이 저장할 때 내용이 잘리지 않게 한다.
     */
    fun composeText(title: String, body: String): String {
        val t = cleanTitle(title)
        val b = cleanText(body)
        if (t.isEmpty()) return b
        if (b.isEmpty()) return t
        val room = (MAX_TEXT - t.length - 1).coerceAtLeast(0)
        if (room <= 0) return t
        return t + "\n" + b.take(room)
    }

    /** 정리된 제목·본문 한 쌍. */
    data class TitleBody(val title: String, val body: String) {
        val text: String get() = composeText(title, body)
    }

    /**
     * 사용자가 적은 제목·본문을 저장 모양으로 정리한다.
     * 둘 다 비면 null(메모로 만들지 않는다). 합계는 한 덩어리 본문 300자 안에 맞춘다.
     */
    fun normalize(title: String?, body: String?): TitleBody? {
        val t = cleanTitle(title)
        var b = cleanText(body)
        if (t.isEmpty() && b.isEmpty()) return null
        if (t.isNotEmpty()) {
            val room = bodyLimit(t)
            if (b.length > room) b = b.substring(0, room).trim()
        }
        return TitleBody(t, b)
    }

    /** 목록·위젯의 제목 — 제목이 비어 있으면 본문 첫 줄(구버전·웹에서 적은 메모). */
    fun displayTitle(title: String, body: String): String {
        val t = cleanTitle(title)
        if (t.isNotEmpty()) return t
        return cleanText(body).lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    }

    /** 제목 아래 요약 — 제목이 있으면 본문 전체, 없으면 본문 첫 줄 다음부터(없으면 ""). */
    fun summary(title: String, body: String): String {
        val b = cleanText(body)
        if (b.isEmpty()) return ""
        if (cleanTitle(title).isNotEmpty()) return b
        return b.lines().drop(1).joinToString("\n").trim()
    }

    /**
     * 문서에서 읽은 메모 JSON 의 `title`·`body`·`text` 를 하나의 제목·본문으로 맞춘다.
     *
     * - `title`/`body` 가 있고 `text` 가 그 합과 같으면 그대로 쓴다.
     * - `title`/`body` 가 없으면 `text` 만 있는 구버전 메모다 → 본문 전체로 읽고,
     *   화면에서 첫 줄을 제목처럼 보여 준다([displayTitle]).
     * - `title`/`body` 가 있는데 `text` 가 다르면 **다른 앱(웹)이 `text` 를 고친 것**이므로
     *   `text` 를 기준으로 되살린다(제목이 `text` 의 첫 줄이면 제목을 살리고 나머지를 본문으로).
     */
    fun resolve(title: String, body: String, text: String): TitleBody? {
        val t = cleanTitle(title)
        val b = cleanText(body)
        val raw = cleanText(text)
        if (raw.isEmpty()) return normalize(t, b)
        if (t.isEmpty() && b.isEmpty()) return TitleBody("", raw)
        val composed = composeText(t, b)
        val same = raw == composed || (raw.length >= MAX_TEXT && composed.startsWith(raw))
        if (same) return normalize(t, b)
        if (t.isNotEmpty() && raw.startsWith(t)) {
            return normalize(t, raw.removePrefix(t).removePrefix("\n"))
        }
        return TitleBody("", raw)
    }

    /** 문서에서 읽은 메모 목록(읽기 전용). 잘못된 원소는 건너뛴다. */
    fun fromDocument(doc: JsonValue.Obj?): List<Memo> {
        val arr = doc?.arr(KEY_MEMOS) ?: return emptyList()
        val out = ArrayList<Memo>(arr.size)
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            if (out.size >= MAX_COUNT) break
            out.add(fromJson(obj) ?: continue)
        }
        return out
    }

    /** 저장 문서의 한 원소를 메모로. 제목·본문이 모두 비면 null(웹의 정규화와 같은 규칙). */
    fun fromJson(obj: JsonValue.Obj): Memo? {
        val resolved = resolve(
            title = obj.string("title").orEmpty(),
            body = obj.string("body") ?: obj.string("content") ?: "",
            text = obj.string("text").orEmpty(),
        ) ?: return null
        val id = cleanId(obj.string("id")) ?: newId()
        val created = isoOr(obj.string("createdAt"), nowIso())
        val kindRaw = cleanKindId(obj.string("kind"))
        return Memo(
            id = id,
            title = resolved.title,
            body = resolved.body,
            kind = kindRaw,
            kindName = cleanTitle(obj.string("kindName")),
            color = MemoColor.of(obj.string("color")),
            pinned = (obj["pinned"] as? JsonValue.Bool)?.value == true,
            createdAt = created,
            updatedAt = isoOr(obj.string("updatedAt"), created),
        )
    }

    /** 분류 id — 비었거나 너무 길면 기본 `work`(웹이 모르는 값도 여기서 살려 둔다). */
    fun cleanKindId(raw: String?): String {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 40) return MemoKinds.WORK
        return v
    }

    private fun cleanId(raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty() || v.length > 60) return null
        return v
    }

    /** `sUid('mm')` 와 같은 모양: mm_ + base36 시각 + 일련번호 + 임의 문자. */
    private val seq = java.util.concurrent.atomic.AtomicInteger(0)
    fun newId(nowMillis: Long = System.currentTimeMillis()): String {
        val n = seq.incrementAndGet()
        val rand = Random.nextInt(0, 36 * 36 * 36)
        return "mm_" + nowMillis.toString(36) + n.toString(36) + rand.toString(36).padStart(3, '0')
    }

    /** 고정된 메모가 항상 먼저, 그 안에서는 최근에 쓴 것이 위로(웹 `sSortMemos` 와 같음). */
    fun sort(list: List<Memo>): List<Memo> = list.sortedWith(
        compareByDescending<Memo> { it.pinned }
            .thenByDescending { it.createdAt }
            .thenByDescending { it.id },
    )

    fun filter(list: List<Memo>, filter: MemoFilter): List<Memo> {
        val sorted = sort(list)
        val kindId = filter.kindId ?: return sorted
        return sorted.filter { it.kind == kindId }
    }

    /** 전체·분류별 개수. 분류는 사용자가 만든 것까지 동적으로 센다. */
    fun counts(list: List<Memo>): MemoCounts {
        val byKind = LinkedHashMap<String, Int>()
        var pinned = 0
        for (m in list) {
            byKind[m.kind] = (byKind[m.kind] ?: 0) + 1
            if (m.pinned) pinned++
        }
        return MemoCounts(all = list.size, pinned = pinned, byKind = byKind)
    }

    /** 날짜 표시 `12.02` (웹 `sMemoStamp`). */
    fun shortStamp(createdAt: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val ms = parseMillis(createdAt) ?: return ""
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        return String.format(Locale.US, "%02d.%02d", d.monthValue, d.dayOfMonth)
    }

    /** 날짜 표시 `2026.12.02` (웹 `sMemoStampFull`). */
    fun fullStamp(createdAt: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val ms = parseMillis(createdAt) ?: return ""
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        return String.format(Locale.US, "%04d.%02d.%02d", d.year, d.monthValue, d.dayOfMonth)
    }

    /** `오늘 14:03` 처럼 사람이 읽기 쉬운 시각(마지막 동기화 표시용). */
    fun friendlyTime(iso: String?, nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val ms = parseMillis(iso) ?: return "-"
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val hm = String.format(Locale.US, "%02d:%02d", d.hour, d.minute)
        return when {
            d.toLocalDate() == now.toLocalDate() -> "오늘 $hm"
            d.toLocalDate() == now.toLocalDate().minusDays(1) -> "어제 $hm"
            d.year == now.year -> String.format(Locale.US, "%d.%02d.%02d %s", d.year, d.monthValue, d.dayOfMonth, hm)
            else -> String.format(Locale.US, "%04d.%02d.%02d %s", d.year, d.monthValue, d.dayOfMonth, hm)
        }
    }

    fun relativeAge(iso: String?, nowMillis: Long = System.currentTimeMillis()): String {
        val ms = parseMillis(iso) ?: return ""
        val diff = abs(nowMillis - ms)
        val minutes = diff / 60_000
        return when {
            minutes < 1 -> "방금"
            minutes < 60 -> "${minutes}분 전"
            minutes < 60 * 24 -> "${minutes / 60}시간 전"
            else -> "${minutes / (60 * 24)}일 전"
        }
    }

    const val KEY_MEMOS = "memos"
}

/**
 * 목록 위의 분류 필터 — `null` 이면 전체, 아니면 그 분류 id.
 * v1.0.6 까지 저장값(`ALL` · `WORK` · `PERSONAL`)도 그대로 읽는다.
 */
data class MemoFilter(val kindId: String?) {

    val isAll: Boolean get() = kindId == null

    companion object {
        val ALL = MemoFilter(null)

        fun kind(id: String): MemoFilter = MemoFilter(id)

        fun of(raw: String?): MemoFilter {
            val v = raw?.trim().orEmpty()
            return when {
                v.isEmpty() || v.equals("all", ignoreCase = true) -> ALL
                v == "WORK" -> kind(MemoKinds.WORK)
                v == "PERSONAL" -> kind(MemoKinds.PERSONAL)
                else -> kind(v)
            }
        }

        fun store(filter: MemoFilter): String = filter.kindId ?: "all"
    }
}

/** 전체·고정·분류별 개수(분류 목록은 사용자가 늘릴 수 있어 map 으로 센다). */
data class MemoCounts(
    val all: Int,
    val pinned: Int,
    private val byKind: Map<String, Int> = emptyMap(),
) {
    fun of(filter: MemoFilter): Int = filter.kindId?.let { byKind[it] ?: 0 } ?: all

    fun ofKind(kindId: String): Int = byKind[kindId] ?: 0
}
