package com.calendarmanager.calendar.core

import com.calendarmanager.calendar.core.json.JsonValue
import java.util.Locale

/**
 * 일정 검색 — v1.2.10.
 *
 * 김진현 님 요청: **제목·메모(및 장소 등 관련 필드)** 로 일정을 실시간으로 찾고,
 * 결과에서 그 일정이 걸린 **내용을 미리** 보여 준다. 화면(Compose)과 분리한 순수 Kotlin 이라
 * 검색어 나누기·일치 판단·순서·미리보기 잘라 내기를 단위 테스트로 그대로 재현한다.
 *
 * 규칙
 * - 검색어는 **공백으로 나눈 낱말 모두**가 어딘가에 들어 있어야 결과다(AND).
 * - 대소문자를 구분하지 않는다(`회의`·`Meeting`·`meeting` 모두 같다).
 * - 찾는 곳: 제목 · 메모 · 장소 등 **추가 필드의 문자열 값** · 분류 이름.
 *   - 분류 이름도 찾는 이유: `업무`·`개인` 처럼 분류로도 일정을 모아 보고 싶을 때가 있다.
 *     다만 점수를 낮게 주어 제목·메모가 걸린 일정이 언제나 위에 온다.
 * - 분류 탭 필터·기념일 표시 설정과 상관없이 **모든 일정**에서 찾는다(검색은 명시적인 동작이므로).
 * - 순서: **관련도 점수** 높은 순 → **오늘에 가까운 날짜** 순(앞으로의 일정이 먼저, 지난 일정은 최근 것부터)
 *   → 날짜 → 시각 → id.
 */
object EventSearch {

    /** 검색어 한 번에 받는 최대 길이. */
    const val MAX_QUERY = 80

    /** 한 검색어에서 쓰는 낱말 수 상한(너무 많은 낱말은 앞에서부터 [MAX_TOKENS] 개만). */
    const val MAX_TOKENS = 6

    /** 미리보기(일치 내용) 최대 글자 수. */
    const val MAX_EXCERPT = 72

    // 관련도 점수 — 제목 > 메모 > 장소 등 > 분류.
    private const val TITLE_POINTS = 100
    private const val MEMO_POINTS = 40
    private const val EXTRA_POINTS = 30
    private const val CATEGORY_POINTS = 20

    // 제목이 걸린 방식에 따른 보탬 — 제목 전체와 같음 > 제목이 그 낱말로 시작 > 낱말 경계에서 시작.
    private const val TITLE_EXACT_BONUS = 120
    private const val TITLE_PREFIX_BONUS = 50
    private const val TITLE_WORD_BONUS = 20

    /** 지난 일정을 앞으로의 일정 뒤로 미는 기준값. */
    private const val PAST_BASE = 100_000

    /** 일치한 곳 — 화면에서 `제목`·`메모`·`내용`·`분류` 로 표시한다. */
    enum class Field(val label: String) {
        TITLE("제목"),
        MEMO("메모"),
        EXTRA("내용"),
        CATEGORY("분류"),
    }

    /**
     * 검색 결과 한 건.
     *
     * @param score 관련도 점수(높을수록 위)
     * @param fields 걸린 곳(제목·메모·내용·분류 중 하나 이상)
     * @param label 미리보기 앞에 붙는 이름 — `메모`·`내용`·`분류`, 보여 줄 내용이 없으면 빈 문자열
     * @param preview 일치 내용 미리보기 — 검색어가 걸린 자리를 중심으로 잘라 낸 글
     */
    data class Hit(
        val event: Event,
        val score: Int,
        val fields: Set<Field>,
        val label: String,
        val preview: String,
    )

    /** 검색어를 비교용 낱말로 나눈다 — 앞뒤 공백 제거, 소문자, 중복 제거, 길이·개수 제한. */
    fun tokens(query: String?): List<String> {
        val raw = query?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.lowercase(Locale.ROOT)
            .split(WHITESPACE)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { if (it.length > MAX_QUERY) it.substring(0, MAX_QUERY) else it }
            .distinct()
            .take(MAX_TOKENS)
    }

    /**
     * 일정 목록에서 [query] 를 찾는다. 검색어가 비었으면 빈 목록.
     *
     * @param categories 분류 이름을 붙이는 데 쓴다(모르는 분류는 id 를 이름처럼 쓴다 — [Categories.resolve] 와 같다)
     * @param today `오늘에 가까운 순` 을 셀 기준 날짜
     */
    fun search(
        events: List<Event>,
        query: String?,
        categories: List<EventCategory> = emptyList(),
        today: String = Dates.todayKey(),
    ): List<Hit> {
        val tokens = tokens(query)
        if (tokens.isEmpty()) return emptyList()
        val terms = tokens.map { Term(it, wordStartOf(it)) }
        val hits = ArrayList<Hit>()
        for (event in events) {
            val hit = hitOf(event, terms, tokens, categories) ?: continue
            hits.add(hit)
        }
        return rank(hits, today)
    }

    /** 관련도 → 오늘에 가까운 날짜 → 날짜 → 시각 → id 순서. */
    fun rank(hits: List<Hit>, today: String): List<Hit> = hits.sortedWith(
        compareByDescending<Hit> { it.score }
            .thenBy { closeness(it.event, today) }
            .thenBy { it.event.date }
            .thenBy { it.event.time.ifEmpty { "99:99" } }
            .thenBy { it.event.id },
    )

    /**
     * [text] 안에서 검색어가 걸린 구간 — 화면이 그 부분을 굵게 표시할 때 쓴다.
     * 겹치는 구간은 하나로 합치고 앞에서부터 돌려준다. 낱말이 없으면 빈 목록.
     */
    fun ranges(text: String, tokens: List<String>): List<IntRange> {
        if (text.isEmpty() || tokens.isEmpty()) return emptyList()
        val lower = text.lowercase(Locale.ROOT)
        val found = ArrayList<IntRange>()
        for (token in tokens) {
            if (token.isEmpty()) continue
            var from = 0
            while (true) {
                val at = lower.indexOf(token, from)
                if (at < 0) break
                found.add(at until at + token.length)
                from = at + token.length
            }
        }
        if (found.isEmpty()) return emptyList()
        found.sortBy { it.first }
        val merged = ArrayList<IntRange>()
        for (range in found) {
            val last = merged.lastOrNull()
            if (last != null && range.first <= last.last + 1) {
                merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
            } else {
                merged.add(range)
            }
        }
        return merged
    }

    /**
     * 긴 글에서 검색어가 걸린 자리를 중심으로 [max] 글자만큼 잘라 낸다.
     * 줄바꿈·연속 공백은 한 칸으로 눌러 한 줄로 보여 준다. 잘라 낸 쪽에는 `…` 를 붙인다.
     */
    fun excerpt(text: String, tokens: List<String>, max: Int = MAX_EXCERPT): String {
        val flat = text.replace(WHITESPACE, " ").trim()
        if (flat.isEmpty()) return ""
        if (flat.length <= max) return flat
        val lower = flat.lowercase(Locale.ROOT)
        val at = tokens.asSequence()
            .filter { it.isNotEmpty() }
            .map { lower.indexOf(it) }
            .filter { it >= 0 }
            .minOrNull() ?: 0
        val width = max.coerceAtLeast(8)
        // 걸린 자리가 가운데쯤 오게 — 앞은 1/3 만 남긴다.
        val start = (at - width / 3).coerceIn(0, (flat.length - width).coerceAtLeast(0))
        val end = (start + width).coerceAtMost(flat.length)
        val head = if (start > 0) "…" else ""
        val tail = if (end < flat.length) "…" else ""
        return head + flat.substring(start, end).trim() + tail
    }

    // ------------------------------ 안쪽 ------------------------------

    /** 미리 컴파일한 낱말 — 낱말 경계(공백·괄호·구두점 뒤)에서 시작하는지도 한 번에 본다. */
    private class Term(val text: String, val wordStart: Regex)

    private fun wordStartOf(token: String): Regex =
        Regex("(^|[\\s\\[\\](){}·,.:;/\\-])" + Regex.escape(token))

    private fun hitOf(
        event: Event,
        terms: List<Term>,
        tokens: List<String>,
        categories: List<EventCategory>,
    ): Hit? {
        val title = event.title
        val titleLower = title.lowercase(Locale.ROOT)
        val memo = event.memo
        val memoLower = memo.lowercase(Locale.ROOT)
        val extras = extraValues(event)
        val extrasLower = extras.map { it.lowercase(Locale.ROOT) }
        val category = Categories.resolve(categories, event.kind.wire).name
        val categoryLower = category.lowercase(Locale.ROOT)

        var score = 0
        val fields = LinkedHashSet<Field>()
        var matchedExtra: String? = null
        for (term in terms) {
            val token = term.text
            var gained = 0
            if (titleLower.contains(token)) {
                fields.add(Field.TITLE)
                gained += TITLE_POINTS
                when {
                    titleLower == token -> gained += TITLE_EXACT_BONUS
                    titleLower.startsWith(token) -> gained += TITLE_PREFIX_BONUS
                    term.wordStart.containsMatchIn(titleLower) -> gained += TITLE_WORD_BONUS
                }
            }
            if (memoLower.contains(token)) {
                fields.add(Field.MEMO)
                gained += MEMO_POINTS
            }
            if (matchedExtra == null) {
                val index = extrasLower.indexOfFirst { it.contains(token) }
                if (index >= 0) matchedExtra = extras[index]
            }
            if (extrasLower.any { it.contains(token) }) {
                fields.add(Field.EXTRA)
                gained += EXTRA_POINTS
            }
            if (categoryLower.contains(token)) {
                fields.add(Field.CATEGORY)
                gained += CATEGORY_POINTS
            }
            // 낱말 하나라도 어디에도 없으면 결과가 아니다(AND).
            if (gained == 0) return null
            score += gained
        }

        val (label, preview) = when {
            Field.MEMO in fields -> Field.MEMO.label to excerpt(memo, tokens)
            matchedExtra != null -> Field.EXTRA.label to excerpt(matchedExtra, tokens)
            Field.CATEGORY in fields -> Field.CATEGORY.label to category
            memo.isNotEmpty() -> Field.MEMO.label to excerpt(memo, emptyList())
            else -> "" to ""
        }
        return Hit(event = event, score = score, fields = fields, label = label, preview = preview)
    }

    /** 추가 필드(장소 등) 중 문자열 값만 — 구글에서 온 `location` 같은 값을 찾을 수 있게. */
    private fun extraValues(event: Event): List<String> = event.extras.values.mapNotNull { value ->
        when (value) {
            is JsonValue.Str -> value.value.trim().takeIf { it.isNotEmpty() }
            is JsonValue.Num -> value.raw.takeIf { it.isNotEmpty() }
            else -> null
        }
    }

    /** 정렬용 거리 — 오늘 걸친 일정 0, 앞으로의 일정은 남은 날, 지난 일정은 최근 것부터 뒤로. */
    private fun closeness(event: Event, today: String): Int {
        if (event.covers(today)) return 0
        val diff = Dates.dayDiff(today, event.date) ?: return Int.MAX_VALUE
        return if (diff > 0) diff else PAST_BASE + (-diff)
    }

    private val WHITESPACE = Regex("\\s+")
}
