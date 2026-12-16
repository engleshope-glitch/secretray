package com.couplediary.ourtwo.widget

/**
 * 날짜 칸에 그릴 하트 글자 — `🩷`/`❤️` 를 몇 개, 어떤 모양으로 쓸지 정한다.
 *
 * 웹앱 규칙을 그대로 따른다.
 *  - 1~3개는 아이콘을 나란히(`🩷🩷`), 4개 이상은 컴팩트(`🩷×4`).
 *  - D-day 날의 🩷 최소 1개는 [WidgetMonth.heartsOf] 가 이미 채워 준다.
 *
 * 위젯 칸은 좁아서(250dp 위젯에서 한 칸 ≈ 33dp) 두 종류를 한 줄에 넣으면 넘칠 수 있다.
 * 그래서 **칸 폭에 들어가는 가장 자세한 표기**를 고른다:
 *  ① 나란히 `🩷🩷 ❤️` ② 컴팩트 `🩷×2 ❤️×9` ③ 아주 좁으면 `🩷2❤️9`
 *  ④ 그래도 안 들어가면 하트가 많은 쪽만 `🩷×9`
 */
object HeartLabel {

    const val PINK = "🩷"
    const val RED = "❤️"

    fun of(pink: Int, red: Int, widthDp: Float, textSp: Float): String {
        val p = pink.coerceIn(0, 99)
        val r = red.coerceIn(0, 99)
        if (p == 0 && r == 0) return ""
        val width = if (widthDp > 0f) widthDp else Float.MAX_VALUE
        val sp = if (textSp > 0f) textSp else 7f

        fun fits(s: String) = estimateWidth(s, sp) <= width

        val inline = listOf(part(p, PINK, compact = false), part(r, RED, compact = false))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val compact = listOf(part(p, PINK, compact = true), part(r, RED, compact = true))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val tiny = listOf(
            if (p > 0) PINK + p else "",
            if (r > 0) RED + r else "",
        ).filter { it.isNotEmpty() }.joinToString("")

        val oneKind = p == 0 || r == 0
        // 한 종류만 있고 3개 이하면 나란히, 4개 이상이면 컴팩트(웹앱 규칙 그대로).
        if (oneKind) {
            val only = if (p > 0) p else r
            val icon = if (p > 0) PINK else RED
            val label = if (only <= 3) icon.repeat(only) else "${icon}×$only"
            return label
        }
        if (p <= 3 && r <= 3 && fits(inline)) return inline
        if (fits(compact)) return compact
        if (fits(tiny)) return tiny
        // 마지막 — 하트가 많은 쪽만 남긴다. 그것도 안 들어가면 아이콘 하나만.
        val bigIcon = if (p >= r) PINK else RED
        val bigCount = if (p >= r) p else r
        if (bigCount <= 0) return ""
        val bigCompact = if (bigCount <= 3) bigIcon.repeat(bigCount) else "$bigIcon×$bigCount"
        if (fits(bigCompact)) return bigCompact
        return if (fits(bigIcon)) bigIcon else ""
    }

    private fun part(count: Int, icon: String, compact: Boolean): String = when {
        count <= 0 -> ""
        !compact && count <= 3 -> icon.repeat(count)
        else -> "$icon×$count"
    }

    /** 글자 폭 어림 — 아이콘은 글자 크기의 1.25배, 숫자는 0.56배로 본다. */
    fun estimateWidth(text: String, textSp: Float): Float {
        if (text.isEmpty()) return 0f
        var wide = 0f
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val chars = Character.charCount(cp)
            wide += when {
                cp == 0x20 -> textSp * 0.30f
                cp == 0xD7 -> textSp * 0.62f // ×
                cp in 0x30..0x39 -> textSp * 0.56f
                cp >= 0x1F000 -> textSp * 1.22f // 이모지
                cp in 0x2600..0x27BF -> textSp * 1.10f // ❤ 같은 기호
                else -> textSp * 0.60f
            }
            i += chars
        }
        return wide
    }

    /** 테스트·문서용 — 두 종류를 모두 담은 표기 후보들. */
    fun candidates(pink: Int, red: Int): List<String> {
        val p = pink.coerceIn(0, 99)
        val r = red.coerceIn(0, 99)
        return listOfNotNull(
            listOf(part(p, PINK, false), part(r, RED, false)).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null },
            listOf(part(p, PINK, true), part(r, RED, true)).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null },
        )
    }
}
