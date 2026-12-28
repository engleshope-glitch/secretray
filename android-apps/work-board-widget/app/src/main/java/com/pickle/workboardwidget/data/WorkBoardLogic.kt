package com.pickle.workboardwidget.data

import com.pickle.workboardwidget.core.json.Json
import com.pickle.workboardwidget.core.json.JsonValue
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 업무현황판(pickle_tasks) 한 항목 — 위젯에 필요한 열만 남긴 사본. */
data class WorkTask(
    val id: Long,
    val title: String,
    val status: String,
    val owner: String,
    val category: String,
    val summary: String,
    val priority: Int,
    val updatedAt: String,
)

/**
 * 탭·숫자 카드(v1.1.1)와 헤더 `총 N건`에 쓰는 숫자 — 전체 / 진행 / 로그 / 루틴 / 완료.
 *  - [log] 는 `로그` 탭에 실제로 나오는 항목 수와 **정확히 같다**(진행 중 제외 + [문제/개선/변경/특이점] 태그).
 */
data class WorkCounts(
    val total: Int,
    val inProgress: Int,
    val log: Int,
    val routine: Int,
    val done: Int,
) {
    /** 탭 카드에 찍을 그 탭의 항목 수. */
    fun forTab(tab: WidgetTab): Int = when (tab) {
        WidgetTab.PROGRESS -> inProgress
        WidgetTab.LOG -> log
        WidgetTab.ROUTINE -> routine
        WidgetTab.DONE -> done
    }
}

/** 상단 크게 보여 줄 한 줄 — 진행 중이거나 [문제/개선/변경/특이점] 로그인 항목. */
data class HighlightRow(
    val task: WorkTask,
    val active: Boolean,
    val tag: String?,
) {
    /** 왼쪽 태그 칩 글자 — 태그가 있으면 태그, 진행 중인데 태그가 없으면 `진행`. */
    val chip: String
        get() = when {
            tag != null -> tag
            active -> "진행"
            else -> "완료"
        }

    /** 앞머리 `[태그]` 를 떼어 낸 제목(칩과 겹치지 않게). */
    val title: String
        get() = WorkBoardLogic.displayTitle(task.title)

    /** 11sp 한 줄 — `담당자 · 태그 · 요약 첫 줄`. */
    val subLine: String
        get() = WorkBoardLogic.subLine(task, active, tag)
}

/**
 * 탭별로 채워지는 위젯 한 줄 — 칩(태그)·제목·보조 줄(세부/담당만)을 미리 계산해 둔다.
 *  - [subLine]    : `담당자 · 상태 · 요약 첫 줄` (보조 줄 `세부 내용` 모드)
 *  - [ownerLine]  : `담당자` 한 명만 (보조 줄 `담당만` 모드)
 */
data class WidgetRow(
    val task: WorkTask,
    val chip: String,
    val chipColor: Int,
    val title: String,
    val subLine: String,
    val ownerLine: String = WorkBoardLogic.ownerOnlyLine(task),
)

/**
 * 업무현황판 위젯의 순수 로직(Android 프레임워크 없음 → JVM 단위 테스트 가능).
 *
 * 분류·정렬 규칙은 `work-board/index.html` v7 과 같은 방향을 따른다.
 *  - 상태: in_progress / routine / done (그 밖의 값은 hold 로 묶어 표시만 한다).
 *  - 로그 태그: `[문제]/[개선]/[변경]/[특이점]` 우선, 없으면 제목·요약의 낱말로 추정.
 *  - 정렬: 진행 중은 priority 내림차순 → 최신 갱신순, 로그는 최신 갱신순 → priority.
 */
object WorkBoardLogic {

    const val STATUS_IN_PROGRESS = "in_progress"
    const val STATUS_ROUTINE = "routine"
    const val STATUS_DONE = "done"

    val LOG_TAGS = listOf("문제", "개선", "변경", "특이점")

    private val LOG_TAG_RE = Regex("^\\s*\\[(문제|개선|변경|특이점)\\]\\s*")
    private val PROBLEM_RE = Regex("문제|오류|에러|지연|실패|장애")
    private val CHANGE_RE = Regex("변경|수정|배포")
    private val CATEGORY_LOG_RE = Regex("이슈|변경|로그|특이")

    private val ROUTINE_KEYWORDS = listOf(
        "아침 브리핑" to "아침 브리핑",
        "아침 루틴" to "조회수 갱신",
        "단톡방" to "단톡방 감시",
        "유튜브" to "콘텐츠 발행",
        "스레드" to "스레드 3회",
        "시세" to "시세 갱신",
        "네이버페이" to "네이버페이",
        "경품" to "경품 응모",
        "젠존제" to "결제 이벤트",
        "AI 스톡" to "AI 스톡 업로드",
    )

    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")

    /** Supabase REST 응답(JSON 배열)을 항목 목록으로 읽는다. 형식이 깨졌으면 null. */
    fun parseTasks(text: String?): List<WorkTask>? {
        if (text.isNullOrBlank()) return null
        val root = runCatching { Json.parse(text) }.getOrNull() as? JsonValue.Arr ?: return null
        return root.items.mapNotNull { item ->
            val o = item as? JsonValue.Obj ?: return@mapNotNull null
            val title = o.string("title").orEmpty().trim()
            WorkTask(
                id = (o["id"] as? JsonValue.Num)?.long
                    ?: (o["id"] as? JsonValue.Str)?.value?.toLongOrNull() ?: 0L,
                title = title.ifEmpty { "(제목 없음)" },
                status = o.string("status").orEmpty().trim().lowercase(Locale.ROOT),
                owner = o.string("owner").orEmpty().trim(),
                category = o.string("category").orEmpty().trim(),
                summary = o.string("summary").orEmpty().trim(),
                priority = (o["priority"] as? JsonValue.Num)?.double?.toInt()
                    ?: o.string("priority")?.toDoubleOrNull()?.toInt() ?: 0,
                updatedAt = o.string("updated_at").orEmpty().trim(),
            )
        }
    }

    /** 알 수 없는 상태값은 `hold` 로 묶는다(DB 값은 바꾸지 않는다 — 웹과 같은 태도). */
    fun statusGroup(task: WorkTask): String = when (task.status) {
        STATUS_IN_PROGRESS, STATUS_ROUTINE, STATUS_DONE -> task.status
        else -> "hold"
    }

    /** 제목·요약(그리고 분류)에서 [문제/개선/변경/특이점] 로그 종류를 추정한다. */
    fun logTagOf(task: WorkTask): String? {
        val hay = "${task.title} ${task.summary}"
        for (tag in LOG_TAGS) {
            if (hay.contains("[$tag]")) return tag
        }
        if (PROBLEM_RE.containsMatchIn(hay)) return "문제"
        if (hay.contains("개선")) return "개선"
        if (hay.contains("특이점")) return "특이점"
        if (CHANGE_RE.containsMatchIn(hay)) return "변경"
        if (CATEGORY_LOG_RE.containsMatchIn(task.category)) return "변경"
        return null
    }

    fun counts(tasks: List<WorkTask>): WorkCounts = WorkCounts(
        total = tasks.size,
        inProgress = tasks.count { statusGroup(it) == STATUS_IN_PROGRESS },
        log = logCount(tasks),
        routine = tasks.count { statusGroup(it) == STATUS_ROUTINE },
        done = tasks.count { statusGroup(it) == STATUS_DONE },
    )

    /**
     * `로그` 탭 항목 수 — [rowsForTab] 의 `로그` 필터(진행 중 제외 + 로그 태그 있음)와 같은 규칙.
     * 탭 카드 숫자와 탭 목록이 어긋나지 않도록 한 곳에서 센다.
     */
    fun logCount(tasks: List<WorkTask>): Int =
        tasks.count { statusGroup(it) != STATUS_IN_PROGRESS && logTagOf(it) != null }

    /**
     * 상단 크게 보여 줄 항목(최대 [maxRows]개).
     *  - 진행 중 항목을 priority 내림차순 → 최신 갱신순으로 먼저 채운다.
     *  - 로그([문제/개선/변경/특이점]) 항목은 최신 갱신순으로 **최대 2개**까지 아래에 붙인다
     *    (진행 중이 비어 있으면 남는 자리를 로그로 채운다).
     */
    fun highlight(tasks: List<WorkTask>, maxRows: Int): List<HighlightRow> {
        if (maxRows <= 0) return emptyList()
        val byPriority = compareByDescending<WorkTask> { it.priority }
            .thenByDescending { epochMillis(it.updatedAt) }
            .thenBy { it.id }
        val byUpdated = compareByDescending<WorkTask> { epochMillis(it.updatedAt) }
            .thenByDescending { it.priority }
            .thenBy { it.id }

        val active = tasks.filter { statusGroup(it) == STATUS_IN_PROGRESS }.sortedWith(byPriority)
        val logs = tasks.filter { statusGroup(it) != STATUS_IN_PROGRESS && logTagOf(it) != null }
            .sortedWith(byUpdated)

        if (logs.isEmpty()) {
            return active.take(maxRows).map { HighlightRow(it, true, logTagOf(it)) }
        }
        val reserve = minOf(2, logs.size, maxRows - 1).coerceAtLeast(0)
        val activeSlots = maxRows - reserve
        val out = mutableListOf<HighlightRow>()
        active.take(activeSlots).forEach { out += HighlightRow(it, true, logTagOf(it)) }
        val remaining = maxRows - out.size
        logs.take(remaining).forEach { out += HighlightRow(it, false, logTagOf(it)) }
        return out
    }

    /** `[변경] 제목` 앞의 태그를 떼어 낸 표시용 제목. */
    fun displayTitle(title: String): String {
        val cleaned = title.replaceFirst(LOG_TAG_RE, "").trim()
        return cleaned.ifEmpty { title.trim() }
    }

    fun firstLine(summary: String): String =
        summary.lineSequence().firstOrNull()?.trim().orEmpty()

    /** `담당만` 보조 줄 — 담당자 한 명만 짧게(없으면 `미지정`). */
    fun ownerOnlyLine(task: WorkTask): String = task.owner.ifBlank { "미지정" }

    /** 보조 줄 모드에 따라 한 줄에 쓸 글자를 고른다 — 숨김이면 빈 문자열. */
    fun subLineFor(mode: SubLineMode, ownerLine: String, detailLine: String): String = when (mode) {
        SubLineMode.NONE -> ""
        SubLineMode.OWNER_ONLY -> ownerLine
        SubLineMode.DETAIL -> detailLine
    }

    /** 11sp 보조 줄 — `담당자 · 태그 · 요약 첫 줄`. */
    fun subLine(task: WorkTask, active: Boolean, tag: String?): String {
        val owner = task.owner.ifBlank { "미지정" }
        val tagPart = when {
            tag != null -> "[$tag]"
            active -> "진행 중"
            else -> "완료"
        }
        // 요약 첫 줄이 `[개선] …` 처럼 태그로 시작하면 앞 태그는 뗀다(왼쪽 칩·가운데 태그와 겹치지 않게).
        val sum = displayTitle(firstLine(task.summary))
        return listOf(owner, tagPart, sum).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** 정기 루틴 한 줄 요약 — `루틴 10건 · 아침 브리핑 · 조회수 갱신 · 단톡방 감시 …`. */
    fun routineSummary(tasks: List<WorkTask>): String {
        val routine = tasks.filter { statusGroup(it) == STATUS_ROUTINE }
            .sortedWith(
                compareByDescending<WorkTask> { it.priority }
                    .thenByDescending { epochMillis(it.updatedAt) }
                    .thenBy { it.id },
            )
        val head = "루틴 ${routine.size}건"
        if (routine.isEmpty()) return head
        val names = routine.map { routineShort(it.title) }.filter { it.isNotBlank() }
        if (names.isEmpty()) return head
        return (listOf(head) + names).joinToString(" · ")
    }

    /** 루틴 제목을 짧은 이름으로 — 자주 쓰는 루틴은 정해진 짧은 이름, 나머지는 괄호 앞부분. */
    fun routineShort(title: String): String {
        val base = title.substringBefore(" (")
            .substringBefore(" —")
            .substringBefore(" - ")
            .trim()
        for ((kw, short) in ROUTINE_KEYWORDS) {
            if (base.contains(kw)) return short
        }
        return if (base.length <= 12) base else base.take(11).trimEnd() + "…"
    }

    /**
     * 탭별로 보여 줄 항목(최대 [maxRows]개).
     *  - 진행: 진행 중 — priority 내림차순 → 최신 갱신순
     *  - 로그: [문제/개선/변경/특이점] 태그가 달린 항목(진행 중 제외 — 웹 v7과 같은 규칙) — 최신 갱신순
     *  - 루틴: 정기 루틴 — priority 내림차순 → 최신 갱신순
     *  - 완료: 최근 완료 항목 — 최신 갱신순
     */
    fun rowsForTab(tasks: List<WorkTask>, tab: WidgetTab, maxRows: Int): List<WidgetRow> {
        if (maxRows <= 0) return emptyList()
        val byPriority = compareByDescending<WorkTask> { it.priority }
            .thenByDescending { epochMillis(it.updatedAt) }
            .thenBy { it.id }
        val byUpdated = compareByDescending<WorkTask> { epochMillis(it.updatedAt) }
            .thenByDescending { it.priority }
            .thenBy { it.id }

        val sorted = when (tab) {
            WidgetTab.PROGRESS -> tasks.filter { statusGroup(it) == STATUS_IN_PROGRESS }.sortedWith(byPriority)
            WidgetTab.LOG -> tasks.filter { statusGroup(it) != STATUS_IN_PROGRESS && logTagOf(it) != null }
                .sortedWith(byUpdated)
            WidgetTab.ROUTINE -> tasks.filter { statusGroup(it) == STATUS_ROUTINE }.sortedWith(byPriority)
            WidgetTab.DONE -> tasks.filter { statusGroup(it) == STATUS_DONE }.sortedWith(byUpdated)
        }

        return sorted.take(maxRows).map { task ->
            when (tab) {
                WidgetTab.PROGRESS -> {
                    // 진행 중이라도 [문제/개선/변경/특이점] 태그가 있으면 그 태그를 칩으로 보여 준다(정보 유지).
                    val tag = logTagOf(task)
                    val chip = tag ?: "진행"
                    WidgetRow(
                        task = task,
                        chip = chip,
                        chipColor = chipColor(chip),
                        title = displayTitle(task.title),
                        subLine = subLine(task, active = true, tag = tag),
                        ownerLine = ownerOnlyLine(task),
                    )
                }
                WidgetTab.LOG -> {
                    val tag = logTagOf(task) ?: "변경"
                    WidgetRow(
                        task = task,
                        chip = tag,
                        chipColor = chipColor(tag),
                        title = displayTitle(task.title),
                        subLine = subLine(task, active = false, tag = tag),
                        ownerLine = ownerOnlyLine(task),
                    )
                }
                WidgetTab.ROUTINE -> WidgetRow(
                    task = task,
                    chip = "루틴",
                    chipColor = chipColor("루틴"),
                    title = displayTitle(task.title),
                    subLine = subLineWithLabel(task, "루틴"),
                    ownerLine = ownerOnlyLine(task),
                )
                WidgetTab.DONE -> WidgetRow(
                    task = task,
                    chip = "완료",
                    chipColor = chipColor("완료"),
                    title = displayTitle(task.title),
                    subLine = subLine(task, active = false, tag = null),
                    ownerLine = ownerOnlyLine(task),
                )
            }
        }
    }

    /**
     * 선택한 탭의 **전체** 항목(v1.2.0) — 줄 수 제한 없는 ListView 스크롤용.
     * [counts] 의 그 탭 숫자(forTab)와 같은 개수를 돌려준다.
     */
    fun allRowsForTab(tasks: List<WorkTask>, tab: WidgetTab): List<WidgetRow> =
        rowsForTab(tasks, tab, Int.MAX_VALUE)

    /** 보조 줄 — `담당자 · [라벨] · 요약 첫 줄`. */
    fun subLineWithLabel(task: WorkTask, label: String): String {
        val owner = task.owner.ifBlank { "미지정" }
        val sum = displayTitle(firstLine(task.summary))
        return listOf(owner, label, sum).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /**
     * 위젯 높이(dp)에 맞는 자동 표시 줄 수(3~6줄).
     * v1.1.1 부터는 KPI 스트립과 탭 바가 **한 줄 탭·숫자 카드**로 합쳐져 그만큼 높이가 ~46dp 늘었고,
     * 그 자리에 항목 줄이 한 줄 더 들어온다(예: 크게 1.25x · 4×5 380dp → 4줄 → 5줄).
     * 글자 크기 프리셋·탭 카드/루틴 표시 여부·보조 줄 표시 여부로 실제 차지 높이를 어림해 계산한다.
     * (기본 인자는 v1.0.0 의 보통 크기 기준.)
     */
    fun maxRowsForHeight(
        heightDp: Float,
        fontScale: FontScale = FontScale.NORMAL,
        tabStripVisible: Boolean = true,
        routineVisible: Boolean = true,
        subVisible: Boolean = true,
    ): Int {
        val chrome = 22f + headerHeightDp(fontScale) + 6f +
            (if (tabStripVisible) tabStripHeightDp(fontScale) else 0f) +
            (if (routineVisible) routineHeightDp(fontScale) else 0f)
        val row = rowHeightDp(fontScale, subVisible)
        val available = heightDp - chrome
        if (available <= 0f) return 3
        return (available / row).toInt().coerceIn(3, 6)
    }

    private const val LINE = 1.17f

    /** 헤더 높이 — 제목+갱신 줄과 ⚙/↻ 버튼(38dp) 중 큰 쪽. */
    fun headerHeightDp(fontScale: FontScale): Float =
        maxOf(38f, (fontScale.headerSp + fontScale.updatedSp) * LINE)

    /**
     * 한 줄 탭·숫자 카드(진행/로그/루틴/완료) 높이 — 위 여백 6 + 카드 안 여백 4+4 + 라벨·숫자 2줄 + 1dp 간격.
     * v1.1.0 의 KPI 스트립 + 탭 바(≈104dp)를 합친 자리라 한 줄에 ~46dp 를 아낀다.
     */
    fun tabStripHeightDp(fontScale: FontScale): Float =
        6f + 4f + 1f + (fontScale.kpiLabelSp + fontScale.kpiValueSp) * LINE + 4f

    /** 하단 루틴 한 줄 높이(위 여백 포함). */
    fun routineHeightDp(fontScale: FontScale): Float =
        4f + 8f + fontScale.routineSp * LINE

    /** 항목 한 줄 높이 — 보조 줄을 숨기면 제목을 2줄까지 쓴다. */
    fun rowHeightDp(fontScale: FontScale, subVisible: Boolean): Float {
        val titleLines = if (subVisible) 1f else 2f
        val title = fontScale.titleSp * LINE * titleLines
        val sub = if (subVisible) 1f + fontScale.subSp * LINE else 0f
        return 6f + title + sub
    }

    /** 태그 칩 글자색(ARGB) — 다크 배경에서 고대비. */
    fun chipColor(chip: String): Int = when (chip) {
        "문제" -> 0xFFFF6B6B.toInt()
        "개선" -> 0xFF4ADE80.toInt()
        "변경" -> 0xFFFFB74D.toInt()
        "특이점" -> 0xFFC084FC.toInt()
        "진행" -> 0xFF4FC3F7.toInt()
        "루틴" -> 0xFFB388FF.toInt()
        "완료" -> 0xFF66BB6A.toInt()
        "로그" -> 0xFFFFB74D.toInt()
        else -> 0xFF9AA7B8.toInt()
    }

    /** ISO 시각을 epoch ms 로 — Supabase(`+00:00`)·`Z` 둘 다 받는다. 실패하면 0. */
    fun epochMillis(iso: String): Long {
        if (iso.isBlank()) return 0L
        return runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(iso).toEpochMilli() }
            .getOrDefault(0L)
    }

    /** epoch ms → `HH:mm`(기기의 시간대). 값이 없으면 `-`. */
    fun timeLabel(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (epochMs <= 0L) return "-"
        return TIME_FMT.format(Instant.ofEpochMilli(epochMs).atZone(zone))
    }
}
