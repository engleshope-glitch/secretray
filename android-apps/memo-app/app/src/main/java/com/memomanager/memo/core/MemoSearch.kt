package com.memomanager.memo.core

import java.util.Locale

/**
 * 검색이 메모의 어느 부분에서 걸렸는지.
 * 화면은 이 값을 써서 "제목에서 찾음" 같은 안내를 덧붙일 수 있다.
 */
enum class SearchField { TITLE, BODY, KIND }

/**
 * 검색 결과 한 건 — 화면이 그대로 그릴 수 있게 **미리 계산해 둔 값**만 담는다.
 *
 * - [title] : 결과 줄에 굵게 보여 줄 제목(제목이 없으면 본문 첫 줄, [Memo.displayTitle])
 * - [snippet] : 검색어가 걸린 **본문** 앞뒤를 잘라 낸 미리보기(`…` 로 잘린 곳 표시)
 * - [titleRanges] · [snippetRanges] : 화면에서 검색어를 강조할 글자 위치(0부터, 끝 포함)
 * - [rank] : 관련도 — 작을수록 위. 0 제목, 1 제목·분류, 2 제목·본문, 3 본문·분류
 */
data class SearchHit(
    val memo: Memo,
    val kindLabel: String,
    val matchedFields: Set<SearchField>,
    val title: String,
    val titleRanges: List<IntRange>,
    val snippet: String,
    val snippetRanges: List<IntRange>,
    val rank: Int,
)

/**
 * 메모 검색 — 제목·본문·분류 이름을 **낱말 단위(AND)** 로 찾는다.
 *
 * 순수 코틀린이라 단위 테스트로 규칙을 고정한다. 화면([com.memomanager.memo.ui.MemoApp])은
 * 이 결과만 그린다. 검색은 지금 고른 분류 필터와 상관없이 **모든 메모**를 대상으로 한다
 * (다른 분류에 있는 메모를 못 찾아 헤매지 않게). 결과 줄에 분류 배지가 함께 보인다.
 *
 * 규칙
 * - 검색어는 앞뒤 공백을 지우고 공백으로 낱말을 나눈다. 모든 낱말이 (제목·본문·분류 이름)
 *   어딘가에 있어야 결과에 든다. 낱말 하나라도 없으면 뺀다.
 * - 대소문자는 가리지 않는다(영문). 한글은 그대로 부분 일치.
 * - v1.1.0 — **자음만** 넣은 낱말(`ㅇㅈ`)은 초성으로도 찾는다([Chosung]).
 *   `일정`·`안전`처럼 첫소리가 같은 낱말이 모두 걸리고, 결과 줄에서는 걸린 글자를 그대로 강조한다.
 *   글자가 섞인 낱말(`일ㅈ`)은 보통 부분 일치로만 본다(초성 검색은 자음만일 때).
 * - 순서는 **관련도 → 최근에 적은 순**. 고정(📌)은 검색 결과에서는 관련도를 이기지 않는다
 *   (찾는 메모가 고정 때문에 아래로 밀리면 불편하다).
 */
object MemoSearch {

    /** 미리보기에서 검색어 앞에 남길 글자 수. */
    const val SNIPPET_BEFORE = 24

    /** 미리보기에서 검색어 뒤에 남길 글자 수. */
    const val SNIPPET_AFTER = 40

    /** 검색어가 본문에 없을 때(제목·분류만 걸림) 보여 줄 본문 앞부분 길이. */
    const val SNIPPET_HEAD = 70

    /** 미리보기가 낱말 중간에서 잘리지 않게 앞뒤로 넓혀 볼 최대 글자 수. */
    private const val SNIPPET_WORD_SLACK = 12

    /** 검색어를 낱말 목록으로 — 앞뒤 공백 제거, 소문자, 중복 제거. */
    fun queryTerms(query: String): List<String> =
        query.trim()
            .lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .distinct()

    /** 검색 중인가(공백만 입력하면 검색이 아니다). */
    fun isActive(query: String): Boolean = queryTerms(query).isNotEmpty()

    /**
     * [memos] 전체에서 [query] 와 맞는 메모를 찾는다. [kinds] 는 분류 이름을 찾는 데 쓴다.
     * 검색어가 비었으면 빈 목록.
     */
    fun search(
        memos: List<Memo>,
        kinds: List<MemoKindDef>,
        query: String,
    ): List<SearchHit> {
        val terms = queryTerms(query)
        if (terms.isEmpty()) return emptyList()

        val hits = ArrayList<SearchHit>(memos.size)
        for (memo in memos) {
            val title = memo.displayTitle
            // 미리보기는 제목을 뺀 나머지가 아니라 **본문 전체**에서 잘라 낸다.
            // (제목 없이 한 줄로 적은 메모도 걸린 곳 앞뒤를 보여 줄 수 있게)
            val body = memo.body
            val def = kinds.firstOrNull { it.id == memo.kind }
            val kindLabel = def?.label ?: MemoKinds.labelOf(memo.kind, kinds)

            val titleRanges = rangesOf(title, terms)
            val bodyRanges = rangesOf(body, terms)
            val kindRanges = rangesOf(kindLabel, terms)

            // 모든 낱말이 세 곳 중 어딘가에 있어야 결과로 본다(자음 낱말은 초성으로도).
            val allFound = terms.all { term ->
                matches(title, term) || matches(body, term) || matches(kindLabel, term)
            }
            if (!allFound) continue

            val matched = LinkedHashSet<SearchField>(3)
            if (titleRanges.isNotEmpty()) matched.add(SearchField.TITLE)
            if (bodyRanges.isNotEmpty()) matched.add(SearchField.BODY)
            if (kindRanges.isNotEmpty()) matched.add(SearchField.KIND)

            val snippet = snippetOf(body, terms)
            hits.add(
                SearchHit(
                    memo = memo,
                    kindLabel = kindLabel,
                    matchedFields = matched,
                    title = title,
                    titleRanges = titleRanges,
                    snippet = snippet.text,
                    snippetRanges = snippet.ranges,
                    rank = rankOf(title, body, kindLabel, terms),
                )
            )
        }

        return hits.sortedWith(
            compareBy<SearchHit> { it.rank }
                .thenByDescending { it.memo.createdAt }
                .thenByDescending { it.memo.id },
        )
    }

    /** 관련도 — 작을수록 위. 제목 > 분류 > 본문 순으로 본다. */
    private fun rankOf(title: String, body: String, kind: String, terms: List<String>): Int {
        if (terms.all { matches(title, it) }) return 0
        if (terms.all { matches(title, it) || matches(kind, it) }) return 1
        if (terms.all { matches(title, it) || matches(body, it) }) return 2
        return 3
    }

    /** 보통 부분 일치 또는(자음 낱말이면) 초성 일치. */
    private fun matches(text: String, term: String): Boolean =
        containsIgnoreCase(text, term) || Chosung.contains(text, term)

    /**
     * 대소문자를 가리지 않고 [term] 이 [text] 에 있는지.
     * `lowercase()` 로 길이가 달라질 수 있는 문자(터키어 İ 등)에서도 위치가 어긋나지 않게
     * 글자 수를 바꾸지 않는 [String.regionMatches] 로 비교한다.
     */
    fun containsIgnoreCase(text: String, term: String): Boolean =
        indexOfIgnoreCase(text, term, 0) >= 0

    /**
     * [text] 에서 [term] 이 나오는 **모든** 위치(0부터, 끝 포함)를 순서대로.
     * 겹치거나 붙어 있는 구간은 하나로 합친다(강조가 겹쳐 진해지지 않게).
     */
    fun rangesOf(text: String, terms: List<String>): List<IntRange> {
        if (text.isEmpty() || terms.isEmpty()) return emptyList()
        val found = ArrayList<IntRange>()
        for (term in terms) found.addAll(occurrences(text, term))
        if (found.isEmpty()) return emptyList()
        found.sortBy { it.first }
        val merged = ArrayList<IntRange>(found.size)
        for (range in found) {
            val last = merged.lastOrNull()
            if (last != null && range.first <= last.last + 1) {
                merged[merged.size - 1] = last.first..maxOf(last.last, range.last)
            } else {
                merged.add(range)
            }
        }
        return merged
    }

    /** 본문에서 첫 검색어 위치를 찾아 앞뒤를 남긴 미리보기. */
    private fun snippetOf(body: String, terms: List<String>): Snippet {
        // 여러 줄·연속 공백은 한 칸으로 눌러 결과 줄에서 두 줄 안에 들어오게 한다.
        val text = body.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return Snippet("", emptyList())

        val first = firstMatch(text, terms)
            ?: return Snippet(head(text, SNIPPET_HEAD), emptyList())

        var start = (first.first - SNIPPET_BEFORE).coerceAtLeast(0)
        var end = (first.first + first.second + SNIPPET_AFTER).coerceAtMost(text.length)

        // 낱말 중간에서 자르면 읽기 나쁘다 → 공백까지 넓힌다(최대 SNIPPET_WORD_SLACK 자).
        var widen = 0
        while (start > 0 && !text[start - 1].isWhitespace() && widen < SNIPPET_WORD_SLACK) {
            start--
            widen++
        }
        widen = 0
        while (end < text.length && !text[end].isWhitespace() && widen < SNIPPET_WORD_SLACK) {
            end++
            widen++
        }

        val core = text.substring(start, end).trim()
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        val ranges = rangesOf(core, terms).map {
            (it.first + prefix.length)..(it.last + prefix.length)
        }
        return Snippet(prefix + core + suffix, ranges)
    }

    /**
     * 한 낱말이 [text] 에서 나오는 자리들 — 보통 부분 일치에, 자음 낱말이면 초성 일치까지.
     * 두 방식이 같은 글자에서 겹치면 [rangesOf] 가 하나로 합친다.
     */
    private fun occurrences(text: String, term: String): List<IntRange> {
        if (term.isEmpty() || text.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        var from = 0
        while (true) {
            val at = indexOfIgnoreCase(text, term, from)
            if (at < 0) break
            out.add(at until at + term.length)
            from = at + term.length
        }
        if (Chosung.isJamo(term)) out.addAll(Chosung.ranges(text, term))
        return out
    }

    /** 검색어 중 가장 앞에 나오는 것의 (위치, 길이). 없으면 null. */
    private fun firstMatch(text: String, terms: List<String>): Pair<Int, Int>? {
        var best: IntRange? = null
        for (term in terms) {
            for (range in occurrences(text, term)) {
                val current = best
                if (current == null || range.first < current.first) best = range
            }
        }
        val found = best ?: return null
        return found.first to (found.last - found.first + 1)
    }

    /** 앞에서 [max] 자까지 자르고 잘렸으면 `…`. */
    private fun head(text: String, max: Int): String =
        if (text.length <= max) text else text.substring(0, max).trimEnd() + "…"

    private data class Snippet(val text: String, val ranges: List<IntRange>)

    /** 대소문자를 가리지 않는 indexOf — 길이를 바꾸지 않아 강조 위치가 정확하다. */
    fun indexOfIgnoreCase(text: String, term: String, start: Int): Int {
        if (term.isEmpty()) return -1
        val last = text.length - term.length
        if (last < 0) return -1
        var i = start.coerceAtLeast(0)
        while (i <= last) {
            if (text.regionMatches(i, term, 0, term.length, ignoreCase = true)) return i
            i++
        }
        return -1
    }
}
