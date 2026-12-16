package com.couplediary.ourtwo.widget

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * D-day 의 분위기 — 색을 고르는 데 쓴다.
 * 웹앱 `ddayInfo()` 의 tone(today / soon / far / past)과 같은 규칙이다.
 */
enum class DdayTone { TODAY, SOON, FAR, PAST }

/** D-day 하나의 계산 결과 — `D-23` 같은 표기와 그 기준 날짜. */
data class DdayCount(
    val days: Long,
    val target: String,
    val label: String,
    val tone: DdayTone,
)

/** 위젯에 그릴 D-day 한 줄. */
data class DdayItem(
    val id: String,
    val emoji: String,
    val label: String,
    /** `D-23` · `D-Day` · `D+700` */
    val count: String,
    /** 오늘에서 기준 날짜까지의 날 수(지난 날은 음수) — 정렬·시험에 쓴다. */
    val days: Long,
    val tone: DdayTone,
    /** `2026.12.29` — 매년 반복이면 올해(또는 내년)의 그날. */
    val dateText: String,
    /** `매년` 처럼 날짜 뒤에 덧붙일 말. 없으면 빈 문자열. */
    val note: String,
    val pinned: Boolean,
    val yearly: Boolean,
)

/**
 * 위젯 크기에 따른 배치.
 *  - [TINY]   `1×1` 초소형 — 제목 + 큰 숫자만 (머리·날짜·목록 없음).
 *  - [SMALL]  2칸 높이 기본 — 큰 카드 하나.
 *  - [NORMAL] 3칸~ — 큰 카드 + 목록.
 */
enum class DdayLayout { TINY, SMALL, NORMAL }

/**
 * 초소형(`1×1`) 한 칸의 제목·이모지 배치 — 제목 글자 크기(sp), 이모지 크기(sp), 이모지를 넣을지.
 *
 * v1.1.6 까지는 폭이 90dp 미만이면 이모지를 **무조건** 숨겨서 `🩷 사귄 날` 의 하트가 사라졌다.
 * 이제는 제목이 짧으면 이모지를 함께 넣고, 정말 좁아 제목이 두 글자도 못 들어갈 때만 이모지를 뺀다.
 */
data class TinyFit(
    val titleSp: Float,
    val emojiSp: Float,
    /** 이모지를 함께 보여 주는가(별도 뷰 또는 제목 글자 안). */
    val showEmoji: Boolean,
    /** 좁은 1×1 — 이모지를 **제목 글자 안**에 넣는다(별도 뷰·여백 없이 한 줄). */
    val inlineEmoji: Boolean = false,
)

/** 위젯 한 장에 그릴 D-day 목록. */
data class DdayPlan(
    val items: List<DdayItem>,
    /** 앱에 있는 D-day 전체 개수(목록에 다 못 넣어도 알 수 있게). */
    val total: Int,
    /** 앱 자료 사본이 있는지 — 없으면 "앱을 열면 보여요" 안내. */
    val hasData: Boolean,
    /** D-day 가 0개인지 — "D-day를 추가해 보세요" 안내. */
    val empty: Boolean,
)

/**
 * D-day 위젯이 무엇을 그릴지 — 순수 계산만 한다(안드로이드 없이 시험 가능).
 *
 * 웹앱(`CoupleCore.ddayInfo` · `planDday` · `sortDdays`)의 규칙을 그대로 옮겼다.
 *  - `until` 은 기준 날짜까지 남은 날(`D-23`), `since` 는 기준 날짜부터 지난 날(`D+700`).
 *  - `repeat=yearly` + `until` 이면 오늘 이후 처음 돌아오는 그날을 기준으로 센다.
 *  - 목록 순서는 **핀 고정 먼저**, 그 다음 가까운 날 → 지난 날.
 *  - 특정 D-day 를 골라 두면 그것 하나만 크게 보여 준다.
 */
object WidgetDdayPlan {

    /** 위젯에 한 번에 보여 줄 수 있는 최대 개수(크게 1 + 목록 2). */
    const val MAX_ITEMS = 3

    /** 이보다 좁거나 낮으면 `1×1` 초소형 배치 — 제목 + 숫자만 남긴다. */
    const val TINY_WIDTH_DP = 120f
    const val TINY_HEIGHT_DP = 100f

    /** 초소형에서 제목을 줄이는 기준(글자 수) — 1×1 ≈5자, 70~100dp 6자, 그 위 8자. */
    private const val TINY_LABEL_SMALL = 5
    private const val TINY_LABEL_MID = 6

    /** 초소형 제목의 최소 글자 크기(sp) — 이보다 작아지면 읽기 어려워 이모지를 뺀다. */
    const val TINY_MIN_TITLE_SP = 7f

    /** 이모지 하나가 차지하는 폭(글자 크기 대비 em) — 이모지 글리프는 글자보다 조금 넓다. */
    private const val EMOJI_WIDTH_EM = 1.25f

    /** 이모지와 제목 사이 여백(dp) — 레이아웃의 `layout_marginStart="5dp"`. */
    private const val EMOJI_GAP_DP = 5f

    /** 이보다 좁으면 이모지를 제목 글자 안에 넣는다 — 별도 뷰·여백이 폭을 너무 먹는다. */
    const val TINY_INLINE_EMOJI_DP = 90f

    /** 이모지 한 글자의 폭(em). */
    private const val EMOJI_EM = 1.1f
    private const val TINY_LABEL_WIDE = 8

    /** 저장값이 비었을 때의 기본 이름·이모지 — 웹앱 `normalizeData` 와 같다. */
    private const val DEFAULT_LABEL = "디데이"
    private const val DEFAULT_EMOJI = "💗"

    /** 지난 날을 목록 뒤로 보내는 기준값(웹앱과 같은 방식). */
    private const val PAST_ORDER_BASE = 900_000L

    /**
     * 한 D-day 의 남은(또는 지난) 날과 표기.
     * [date] 가 `2026-12-29` 형식이 아니면 null.
     */
    fun info(date: String, mode: String, repeat: String, today: String): DdayCount? {
        val base = WidgetDates.parseDate(date) ?: return null
        val now = WidgetDates.parseDate(today) ?: LocalDate.now()
        val yearly = repeat == "yearly"
        val since = mode == "since"
        // 매년 반복(until)이면 오늘 이후 처음 돌아오는 그날을 센다(웹앱 yearlyTarget 과 같다).
        val target = if (yearly && !since) yearlyOn(base, now) else base
        // diff 는 `기준일 - 오늘` 의 방향에 따라 다르다: since 는 기준일부터 지난 날, until 은 남은 날.
        val diff = if (since) {
            ChronoUnit.DAYS.between(base, now)
        } else {
            ChronoUnit.DAYS.between(now, target)
        }
        // 화면·정렬용 [days] 는 `남은 날` 기준(미래가 양수) — since 는 지난 날이 음수가 된다(웹앱과 같다).
        val days = if (since) -diff else diff
        val label = when {
            diff == 0L -> "D-DAY"
            since -> if (diff > 0L) "D+" + diff else "D-" + (-diff)
            else -> if (diff > 0L) "D-" + diff else "D+" + (-diff)
        }
        val tone = when {
            diff == 0L -> DdayTone.TODAY
            days > 0L -> if (days <= 7L) DdayTone.SOON else DdayTone.FAR
            else -> DdayTone.PAST
        }
        return DdayCount(days = days, target = WidgetDates.key(target), label = label, tone = tone)
    }

    /** 그해의 같은 월·일. 윤년 2월 29일은 그해 마지막 날로 맞춘다. */
    private fun yearlyOn(base: LocalDate, around: LocalDate): LocalDate {
        fun inYear(year: Int): LocalDate {
            val month = YearMonth.of(year, base.monthValue)
            return month.atDay(minOf(base.dayOfMonth, month.lengthOfMonth()))
        }

        val thisYear = inYear(around.year)
        return if (thisYear.isBefore(around)) inYear(around.year + 1) else thisYear
    }

    /** 위젯용 D-day 한 줄로. 날짜가 잘못된 항목은 null. */
    fun item(dday: WidgetDday, today: String): DdayItem? {
        val count = info(dday.date, dday.mode, dday.repeat, today) ?: return null
        val yearly = dday.repeat == "yearly" && dday.mode != "since"
        return DdayItem(
            id = dday.id,
            emoji = dday.emoji.ifEmpty { DEFAULT_EMOJI },
            label = dday.label.ifEmpty { DEFAULT_LABEL },
            count = count.label,
            days = count.days,
            tone = count.tone,
            dateText = dotDate(count.target),
            note = if (yearly) "매년" else "",
            pinned = dday.pinned,
            yearly = yearly,
        )
    }

    /**
     * 위젯에 그릴 목록.
     *
     * @param pick 고른 D-day id. 비어 있으면 핀 고정 우선 자동. 고른 id 가 사라졌으면 자동으로 돌아간다.
     * @param max 위젯 크기에 들어가는 개수(1~3).
     */
    fun items(snapshot: WidgetSnapshot?, today: String, pick: String, max: Int): DdayPlan {
        if (snapshot == null) {
            // 아직 앱을 한 번도 열지 않아 사본이 없다.
            return DdayPlan(items = emptyList(), total = 0, hasData = false, empty = false)
        }
        val all = snapshot.ddays.mapNotNull { item(it, today) }
        if (all.isEmpty()) {
            return DdayPlan(items = emptyList(), total = 0, hasData = true, empty = true)
        }
        val chosen = pick.trim().let { key -> if (key.isEmpty()) null else all.firstOrNull { it.id == key } }
        if (chosen != null) {
            return DdayPlan(items = listOf(chosen), total = all.size, hasData = true, empty = false)
        }
        val limit = max.coerceIn(1, MAX_ITEMS)
        return DdayPlan(
            items = sorted(all).take(limit),
            total = all.size,
            hasData = true,
            empty = false,
        )
    }

    /** 핀 고정 먼저, 그 다음 가까운 날 → 지난 날(웹앱 `sortDdays` 와 같다). */
    fun sorted(items: List<DdayItem>): List<DdayItem> = items.sortedWith(
        compareBy<DdayItem> { if (it.pinned) 0 else 1 }
            .thenBy { if (it.days >= 0L) it.days else PAST_ORDER_BASE + (-it.days) }
            .thenBy { it.label },
    )

    /**
     * 위젯 크기(런처가 알려 주는 dp)에 들어가는 개수.
     * 기본(작은) 크기는 1개만 크게, 키우면 2~3개를 목록으로 보여 준다.
     * 글자를 크게 고르면 줄 높이가 커지므로 그만큼 더 큰 위젯에서만 목록을 붙인다.
     */
    fun maxItems(widthDp: Float, heightDp: Float, scale: Float = 1f): Int {
        val s = scale.coerceIn(0.85f, 1.3f)
        // 글자 배율만큼 목록 한 줄이 더 필요하다. 크게(1.15)·아주 크게(1.3)에서 계산이 달라진다.
        val rowExtra = (s - 1f) * 60f
        return when {
            widthDp < 140f -> 1
            heightDp >= 200f + rowExtra -> 3
            heightDp >= 168f + rowExtra * 0.7f -> 2
            else -> 1
        }
    }

    /**
     * 위젯 크기(런처가 알려 주는 dp)에 맞는 배치.
     *  `1×1`(≈56dp)은 물론, 한쪽으로 아주 좁거나 낮게 줄인 위젯도 초소형으로 그린다.
     */
    fun layout(widthDp: Float, heightDp: Float): DdayLayout = when {
        widthDp < TINY_WIDTH_DP || heightDp < TINY_HEIGHT_DP -> DdayLayout.TINY
        heightDp < 150f -> DdayLayout.SMALL
        else -> DdayLayout.NORMAL
    }

    /** 초소형(1×1) 배치인가 — 머리·날짜·목록을 숨기고 제목+숫자만 그린다. */
    fun isTiny(widthDp: Float, heightDp: Float): Boolean = layout(widthDp, heightDp) == DdayLayout.TINY

    /**
     * 초소형 칸에 들어가는 짧은 제목 — 폭에 따라 글자 수를 줄이고 말줄임(`…`)을 붙인다.
     * 실제 한 줄 말줄임은 레이아웃(`ellipsize=end`)이 한 번 더 맡는다.
     */
    fun tinyLabel(label: String, widthDp: Float): String {
        val text = label.trim()
        val max = when {
            widthDp < 70f -> TINY_LABEL_SMALL
            widthDp < 100f -> TINY_LABEL_MID
            else -> TINY_LABEL_WIDE
        }
        return if (text.length <= max) text else text.take(max).trimEnd() + "…"
    }

    /**
     * 초소형 한 칸에서 제목과 이모지를 함께 넣는 방법을 계산한다.
     *
     * v1.1.6 까지는 폭 90dp 미만이면 이모지를 **무조건** 숨겨 `🩷 사귄 날` 의 하트가 사라졌다.
     * 이제는 폭에 따라 두 가지로 그린다.
     *  - **좁은 1×1(<90dp)**: 이모지를 **제목 글자 안**에 넣는다(`🩷 사귄 날`). 별도 뷰와 5dp 여백이
     *    없어져 한 줄에 들어가고, 넘치면 레이아웃의 말줄임이 줄인다 — 하트는 늘 보인다.
     *  - **넓은 초소형(≥90dp)**: 이모지를 따로 9~11sp 로 크게 두고 제목과 나란히. 제목이 두 글자만큼
     *    들어가지 않을 만큼 좁을 때만 이모지를 뺀다.
     */
    fun tinyFit(label: String, widthDp: Float, scale: Float = 1f): TinyFit {
        val cap = minOf(scale, 1.15f)
        val room = (widthDp - 10f).coerceAtLeast(20f)
        val emojiSp = (if (widthDp < 70f) 9f else 11f) * cap
        val baseTitle = (if (widthDp < 70f) 8.5f else 10f) * cap
        val shown = tinyLabel(label, widthDp)
        val em = textEm(shown).coerceAtLeast(0.6f)
        if (widthDp < TINY_INLINE_EMOJI_DP) {
            // 한 줄 안에 `🩷 사귄 날` — 이모지 + 띄어쓰기까지 폭에 넣어 글자 크기를 정한다.
            val size = minOf(baseTitle, room / (EMOJI_EM + 0.35f + em))
            return TinyFit(
                titleSp = size.coerceAtLeast(TINY_MIN_TITLE_SP),
                emojiSp = emojiSp,
                showEmoji = true,
                inlineEmoji = true,
            )
        }
        val emojiRoom = room - emojiSp * EMOJI_WIDTH_EM - EMOJI_GAP_DP
        // 이모지를 따로 두고도 제목이 최소 글자 크기로 들어가는가.
        val withEmoji = minOf(baseTitle, emojiRoom / em)
        if (withEmoji >= TINY_MIN_TITLE_SP) {
            return TinyFit(titleSp = withEmoji, emojiSp = emojiSp, showEmoji = true)
        }
        // 아주 좁은 칸 — 이모지를 빼고 제목에 폭을 다 준다.
        val size = minOf(baseTitle, room / em)
        return TinyFit(
            titleSp = size.coerceAtLeast(TINY_MIN_TITLE_SP),
            emojiSp = emojiSp,
            showEmoji = false,
        )
    }

    /**
     * 글자 폭을 em 단위로 어림한다 — 한글 0.9 · 띄어쓰기 0.35 · 숫자/영문 0.55 · 이모지 1.1.
     * (글꼴을 못 재는 곳에서 제목 크기를 정할 때 쓴다. 실제 말줄임은 레이아웃이 한 번 더 맡는다.)
     */
    fun textEm(text: String): Float {
        var em = 0f
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            em += when {
                cp == ' '.code -> 0.35f
                cp in 0x1100..0x11FF || cp in 0x3130..0x318F || cp in 0xAC00..0xD7A3 -> 0.9f
                cp >= 0x1F000 || cp in 0x2600..0x27BF -> 1.1f
                else -> 0.55f
            }
            i += Character.charCount(cp)
        }
        return em
    }

    /** `2026-12-29` → `2026.12.29`. */
    fun dotDate(key: String): String =
        if (key.length == 10 && key[4] == '-' && key[7] == '-') {
            key.substring(0, 4) + "." + key.substring(5, 7) + "." + key.substring(8)
        } else {
            key
        }
}
