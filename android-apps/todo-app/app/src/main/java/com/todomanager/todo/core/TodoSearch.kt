package com.todomanager.todo.core

import com.todomanager.todo.core.json.JsonValue

/**
 * 할 일 검색 — **제목(본문)·메모·분류 이름**을 한 번에 본다.
 *
 * 화면(`TodoApp`)과 단위 테스트가 같은 규칙을 쓰도록 여기에 모았다. 규칙은 네 가지다.
 *
 *  1. **완료 여부와 상관없이 찾는다.** 끝난 일도 검색 결과에 나오고, 그 자리에서 체크를 풀거나 다시 켤 수 있다.
 *     (화면의 `완료 포함` 을 끄면 끝난 일만 결과에서 빠진다 — [results] 의 `includeDone`.)
 *  2. **여러 낱말은 모두 만족해야 한다(AND).** `견적 보내기` 는 `견적서 보내기` 를 찾고, `견적 회의` 는 찾지 않는다.
 *  3. **띄어쓰기는 달라도 찾는다.** `장보기` 로 `장 보기` 를 찾는다.
 *  4. **초성으로 찾는다.** `ㄱㅈ` 로 `견적서` 를 찾는다(검색어가 자음(ㄱ~ㅎ)만일 때).
 *
 * 본문은 이 앱에서 여러 줄로 적을 수 있어([Todos.MAX_TEXT] 200자) 그 자체가 메모 역할을 한다.
 * 다른 판(웹 일정수첩 등)이 할 일에 덧붙인 모르는 필드(`dueDate`·`memo`·`tags` …)는
 * [Todo.extras] 에 그대로 보관되므로, 그 안의 글자·숫자도 함께 찾는다.
 */
object TodoSearch {

    /** 검색어 최대 길이 — 앱 입력칸과 테스트가 같은 값을 쓴다. */
    const val MAX_QUERY = 60

    /** 한 번에 받는 낱말 수 상한(너무 많은 낱말은 앞에서부터). */
    const val MAX_TOKENS = 8

    /** 검색어가 어디에서 걸렸는지 — 결과 줄에 작은 안내로 보여 준다. */
    enum class Field {
        /** 본문(제목·여러 줄 메모)에서 찾음. */
        TEXT,

        /** 다른 판이 덧붙인 필드(메모·태그·마감일 등)에서 찾음. */
        MEMO,

        /** 분류 이름에서 찾음 — 그 분류의 할 일이 모두 걸린다. */
        CATEGORY,
    }

    /** 검색 결과 한 줄. [category] 는 분류 배지를 그리는 데 쓴다. */
    data class Hit(
        val todo: Todo,
        val category: TodoCategory,
        val field: Field,
    )

    /**
     * 검색어 다듬기 — 줄바꿈·탭은 공백으로, 연속 공백은 하나로, 앞뒤 공백 제거, [MAX_QUERY] 자 제한.
     * 빈 문자열이면 "검색하지 않음"이고 [results] 는 빈 목록을 돌려준다(빈 검색어가 전부를 찾지 않는다).
     */
    fun clean(raw: String?): String {
        if (raw == null) return ""
        val sb = StringBuilder(raw.length.coerceAtMost(MAX_QUERY))
        var pendingSpace = false
        for (ch in raw) {
            if (ch == '\n' || ch == '\r' || ch == '\t' || ch == ' ') {
                pendingSpace = sb.isNotEmpty()
                continue
            }
            if (ch.code < 0x20) continue
            if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
            pendingSpace = false
            sb.append(ch)
            if (sb.length >= MAX_QUERY) break
        }
        return sb.toString().trim()
    }

    /** 검색어를 낱말로 나눈다 — 모두 만족해야 찾은 것으로 본다. */
    fun tokens(raw: String?): List<String> =
        clean(raw).split(' ').filter { it.isNotEmpty() }.take(MAX_TOKENS)

    /** 이 할 일이 검색어를 만족하나(완료 여부는 보지 않는다). */
    fun matches(todo: Todo, categories: List<TodoCategory>, query: String): Boolean {
        val wanted = tokens(query)
        if (wanted.isEmpty()) return false
        val known = Categories.ensureKnown(categories, listOf(todo))
        return fieldOf(todo, Categories.resolve(known, todo.kind), wanted) != null
    }

    /**
     * 검색 결과 — 본문에서 걸린 일이 먼저, 그 다음 메모, 마지막이 분류 이름만 걸린 일.
     * 같은 무리 안에서는 [Todos.sort] 순서(안 끝난 일 → 📌 고정 → 최근 것)를 지킨다.
     */
    fun results(
        list: List<Todo>,
        categories: List<TodoCategory>,
        query: String,
        includeDone: Boolean = true,
    ): List<Hit> {
        val wanted = tokens(query)
        if (wanted.isEmpty()) return emptyList()
        val known = Categories.ensureKnown(categories, list)
        val ordered = Todos.sort(list).filter { includeDone || !it.done }
        val hits = ArrayList<Hit>(ordered.size)
        for (todo in ordered) {
            val category = Categories.resolve(known, todo.kind)
            val field = fieldOf(todo, category, wanted) ?: continue
            hits.add(Hit(todo, category, field))
        }
        // 안정 정렬이라 같은 무리 안의 순서는 Todos.sort 그대로 남는다.
        return hits.sortedBy { it.field.ordinal }
    }

    /** 검색 결과 개수만 필요할 때(화면 요약 줄). */
    fun count(list: List<Todo>, categories: List<TodoCategory>, query: String, includeDone: Boolean = true): Int =
        results(list, categories, query, includeDone).size

    // ------------------------------ 걸린 곳 찾기 ------------------------------

    private fun fieldOf(todo: Todo, category: TodoCategory, tokens: List<String>): Field? {
        if (tokens.isEmpty()) return null
        if (hitAll(todo.text, tokens)) return Field.TEXT
        val extra = extraText(todo)
        if (extra.isNotEmpty() && hitAll(todo.text + "\n" + extra, tokens)) return Field.MEMO
        val label = listOf(category.name, category.emoji, category.label())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return if (label.isNotEmpty() && hitAll(label, tokens)) Field.CATEGORY else null
    }

    private fun hitAll(haystack: String, tokens: List<String>): Boolean {
        if (haystack.isEmpty()) return false
        return tokens.all { hit(haystack, it) }
    }

    private fun hit(haystack: String, token: String): Boolean {
        if (token.isEmpty()) return true
        val hay = haystack.lowercase()
        val tok = token.lowercase()
        if (hay.contains(tok)) return true
        // 띄어쓰기 차이 — `장보기` 로 `장 보기` 찾기(한 글자 낱말은 너무 넓어지므로 두 글자부터).
        val hayTight = hay.filterNot { it.isWhitespace() }
        val tokTight = tok.filterNot { it.isWhitespace() }
        if (tokTight.length >= 2 && hayTight.contains(tokTight)) return true
        // 초성 검색 — `ㄱㅈ` 로 `견적서`.
        if (isChosungQuery(tokTight) && chosungOf(haystack).contains(tokTight)) return true
        return false
    }

    /** 자음(ㄱ~ㅎ)만으로 된 검색어인가. */
    fun isChosungQuery(token: String): Boolean =
        token.isNotEmpty() && token.all { it in JAMO }

    /** 한글 글자의 첫소리만 이어 붙인다 — `견적서 보내기` → `ㄱㅈㅅㅂㄴㄱ`. 한글이 아닌 글자는 건너뛴다. */
    fun chosungOf(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val index = ch.code - HANGUL_FIRST
            if (index in 0 until HANGUL_COUNT) sb.append(CHOSEONG[index / JUNG_JONG_COUNT])
        }
        return sb.toString()
    }

    /** [Todo.extras] 안의 글자·숫자를 모두 모은다(중첩된 객체·배열 포함). */
    private fun extraText(todo: Todo): String {
        if (todo.extras.isEmpty()) return ""
        val out = ArrayList<String>()
        for (value in todo.extras.values) collectText(value, out, 0)
        return out.joinToString(" ")
    }

    private fun collectText(value: JsonValue, out: MutableList<String>, depth: Int) {
        if (depth > 4 || out.size >= 40) return
        when (value) {
            is JsonValue.Str -> if (value.value.isNotBlank()) out.add(value.value)
            is JsonValue.Num -> out.add(value.raw)
            is JsonValue.Arr -> for (item in value.items) collectText(item, out, depth + 1)
            is JsonValue.Obj -> for (item in value.entries.values) collectText(item, out, depth + 1)
            else -> Unit
        }
    }

    private const val HANGUL_FIRST = 0xAC00
    private const val HANGUL_COUNT = 11172 // 19 × 21 × 28
    private const val JUNG_JONG_COUNT = 21 * 28

    /** 한글 첫소리 19자 — 유니코드 합성 순서 그대로. */
    private val CHOSEONG = charArrayOf(
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ',
        'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
    )

    /** 자음(ㄱ~ㅎ) — 모음(ㅏ~ㅣ)은 이 범위 밖이라 초성 검색어로 보지 않는다. */
    private val JAMO: Set<Char> = ('ㄱ'..'ㅎ').toSet()
}
