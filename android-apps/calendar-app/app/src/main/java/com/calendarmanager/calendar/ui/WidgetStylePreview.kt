package com.calendarmanager.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calendarmanager.calendar.R
import com.calendarmanager.calendar.core.BarStyle
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.DisplayOptions
import com.calendarmanager.calendar.core.DisplayRules
import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.KoreanHolidays
import com.calendarmanager.calendar.core.MonthHeader
import com.calendarmanager.calendar.core.MonthMetrics
import com.calendarmanager.calendar.core.SolarTerms
import com.calendarmanager.calendar.core.TodayMetrics
import com.calendarmanager.calendar.core.TodayStyle
import com.calendarmanager.calendar.core.WeekNumbers
import com.calendarmanager.calendar.core.WidgetFontSize
import com.calendarmanager.calendar.core.WidgetFontSizes
import com.calendarmanager.calendar.core.WidgetPalette
import com.calendarmanager.calendar.core.WidgetStyle
import com.calendarmanager.calendar.core.WidgetStyles
import com.calendarmanager.calendar.core.WidgetThemeChoice
import com.calendarmanager.calendar.core.WidgetTransparency
import com.calendarmanager.calendar.core.WidgetTypeScale
import com.calendarmanager.calendar.widget.WidgetStyling

/**
 * `⚙ 설정 → 위젯 스타일` 의 실시간 미리보기 (v1.1.4).
 *
 * 투명도·테마·글자색·글자 크기를 고를 때마다 **오늘 일정 위젯**과 **월간 달력 위젯**이
 * 홈 화면에 놓였을 때와 비슷한 비율(4×3 · 4×5)로 이 자리에서 바로 바뀐다.
 *
 * - 색은 위젯과 같은 계산([WidgetStyles.resolve])을 쓰므로 실제 위젯과 어긋나지 않는다.
 * - 글자 크기도 위젯과 같은 sp 표([WidgetFontSizes])를 쓰고, 미리보기 폭에 맞춰 비율만 곱한다.
 * - 배경 투명도 0% 는 뒤의 ‘배경화면’ 예시가 그대로 비쳐 보이게 그린다.
 * - 카드 안의 제목은 위젯 제목과 같은 계열의 문자열 자원을 쓴다. 미리보기 카드는 어떤 위젯인지 바로
 *   알아보도록 `오늘 일정`(v1.1.4), 홈 위젯은 좁은 폭에 개수까지 함께 보여야 해 `일정` 이다.
 *   (v1.1.3 까지 이 자리에 할일관리 미리보기에서 옮겨 온 `"할 일"` 이 남아 제목이 잘못 보였다 — v1.1.4 수정)
 */
@Composable
fun WidgetStylePreview(style: WidgetStyle, display: DisplayOptions = DisplayOptions(), modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val systemDark = remember { WidgetStyling.isSystemDark(context) }
    val wallpaperDark = remember(style.theme, style.transparency) {
        if (style.theme == WidgetThemeChoice.SYSTEM && style.transparency == WidgetTransparency.CLEAR) {
            WidgetStyling.wallpaperDark(context)
        } else {
            null
        }
    }
    val palette = remember(style, systemDark, wallpaperDark) {
        WidgetStyles.resolve(style, systemDark, wallpaperDark)
    }
    val type = remember(style.dateSize, style.titleSize) {
        WidgetFontSizes.of(style.dateSize, style.titleSize)
    }

    Column(modifier.fillMaxWidth()) {
        Text(
            text = "실시간 미리보기 (예시)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "홈 화면에 놓았을 때와 비슷한 비율이에요. 위에서 고른 투명도·테마·글자색·글자 크기가 바로 반영됩니다.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 미리보기 폭을 실제 위젯 폭(250dp)에 맞춰 글자·여백을 같은 비율로 줄이거나 늘린다.
            val scale = (maxWidth.value / 250f).coerceIn(0.6f, 1.15f)
            Column {
                PreviewSlot(
                    label = "① 오늘 일정 위젯",
                    palette = palette,
                    scale = scale,
                ) {
                    TodayWidgetPreview(
                        palette = palette,
                        type = type,
                        scale = scale,
                        size = style.titleSize,
                        display = display,
                    )
                }
                Spacer(Modifier.height(12.dp))
                PreviewSlot(
                    label = "② 월간 달력 위젯",
                    palette = palette,
                    scale = scale,
                ) {
                    MonthWidgetPreview(
                        palette = palette,
                        type = type,
                        scale = scale,
                        display = display,
                    )
                }
            }
        }
    }
}

/** 배경화면 예시 위에 위젯 한 장을 얹는다(투명도가 그대로 보이게). */
@Composable
private fun PreviewSlot(
    label: String,
    palette: WidgetPalette,
    scale: Float,
    content: @Composable () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    val wallpaper = if (palette.dark) {
        // 밤 배경화면 — 어두운 배경에서 글자색 ‘자동’이 흰색 계열로 바뀌는 모습
        listOf(Color(0xFF080D1A), Color(0xFF14203A), Color(0xFF2B3550))
    } else {
        // 낮 배경화면 — 밝은 배경에서는 검정 계열
        listOf(Color(0xFFCBD9EE), Color(0xFFE4ECF8), Color(0xFFF7FAFF))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(wallpaper))
            .padding(10.dp * scale),
    ) {
        content()
    }
}

/** 위젯 한 장의 바탕 — 실제 위젯과 같은 배경색·테두리(투명 0% 면 테두리도 없다). */
@Composable
private fun WidgetFrame(
    palette: WidgetPalette,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val frame = modifier
        .clip(shape)
        .background(Color(palette.background))
    Box(
        modifier = if (palette.transparent) frame else frame.border(1.dp, Color(palette.stroke), shape),
    ) {
        content()
    }
}

/** 미리보기용 분류 색 — 실제 위젯과 같은 분류 색을 쓴다(샘플은 기본 세 분류). */
private fun sampleColor(palette: WidgetPalette, kind: EventKind): Int =
    Categories.resolve(Categories.DEFAULTS, kind.wire).color.argb(palette.dark)

private data class PreviewRow(
    val title: String,
    val whenLabel: String,
    val kind: EventKind,
)

/** 미리보기 탭 — 실제 위젯처럼 `전체 | 업무 | 개인 | 기념일` 을 그리고 첫 칸을 고른 모습으로 보여 준다. */
private val PREVIEW_TABS = listOf(
    "전체" to null,
    "업무" to EventKind.WORK,
    "개인" to EventKind.PERSONAL,
    "기념일" to EventKind.ANNIVERSARY,
)

@Composable
private fun PreviewTabs(
    palette: WidgetPalette,
    type: WidgetTypeScale,
    scale: Float,
    compact: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp * scale, bottom = 2.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PREVIEW_TABS.forEachIndexed { index, (label, kind) ->
            val accent = kind?.let { sampleColor(palette, it) } ?: palette.accent
            val selected = index == 0
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height((if (compact) 20 else 26).dp * scale)
                    .background(
                        if (selected) Color(accent).copy(alpha = 0.15f) else Color.Transparent,
                        RoundedCornerShape(999.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = Color(if (selected) accent else palette.sub),
                    fontSize = (type.tab * PREVIEW_TAB_SCALE * scale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (index != PREVIEW_TABS.lastIndex) Spacer(Modifier.width(4.dp * scale))
        }
    }
}

private val SAMPLE_ROWS = listOf(
    PreviewRow("지식공유 복합패널 판 작도", "오늘 · 오후 2:30", EventKind.WORK),
    PreviewRow("경험간설 컴포즈 판 작도", "오늘 · 오후 4:00", EventKind.WORK),
    PreviewRow("월급날", "12.05", EventKind.PERSONAL),
    PreviewRow("애들 크리스마스 선물 준비", "12.12", EventKind.ANNIVERSARY),
    PreviewRow("카드결제금액", "12.24", EventKind.ANNIVERSARY),
)

/** ① 오늘 일정 위젯 미리보기 — 4×3(250×170dp) 비율. */
@Composable
private fun TodayWidgetPreview(
    palette: WidgetPalette,
    type: WidgetTypeScale,
    scale: Float,
    size: WidgetFontSize,
    display: DisplayOptions,
) {
    // 실제 위젯과 같은 규칙으로 지금 크기에서 몇 줄이 들어가는지 계산한다(분류 탭 줄 포함).
    val rows = TodayMetrics.rowsForHeight(170, size, tabDp = TodayMetrics.TAB_DP)
    // 기념일 표시 설정도 실제 위젯과 같은 규칙으로 미리보기에 반영한다(예시 탭은 `전체`).
    val visible = SAMPLE_ROWS.filter { DisplayRules.accepts(it.kind, EventFilter.ALL, display.anniversary) }
    val shown = visible.take(rows)
    val overflow = visible.size - shown.size
    WidgetFrame(palette, Modifier.fillMaxWidth().height(170.dp * scale)) {
        Column(Modifier.padding(horizontal = 13.dp * scale, vertical = 8.dp * scale)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // 할일관리 문구가 남지 않도록 문자열 자원으로 둔다(@string/widget_today_preview_title = `오늘 일정`).
                    text = stringResource(R.string.widget_today_preview_title),
                    color = Color(palette.title),
                    fontSize = (type.todayTitle * scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp * scale))
                Text(
                    text = "오늘 2 · 앞으로 3",
                    color = Color(palette.sub),
                    fontSize = (type.todayCount * scale).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "↻",
                    color = Color(palette.sub),
                    fontSize = (type.todayTitle * scale).sp,
                    maxLines = 1,
                )
            }
            PreviewTabs(palette, type, scale)
            shown.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp * scale),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "●",
                        color = Color(sampleColor(palette, row.kind)),
                        fontSize = (type.todayDot * scale).sp,
                        maxLines = 1,
                        modifier = Modifier.width(14.dp * scale),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = row.title,
                        color = Color(palette.text),
                        fontSize = (type.todayRowTitle * scale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp * scale))
                    Text(
                        text = row.whenLabel,
                        color = Color(palette.sub),
                        fontSize = (type.todayRowWhen * scale).sp,
                        maxLines = 1,
                    )
                }
            }
            if (overflow > 0) {
                Text(
                    text = "+${overflow}개 더 보기",
                    color = Color(palette.accent),
                    fontSize = (type.todayMore * scale).sp,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp * scale),
                )
            }
        }
    }
}

private data class SampleCell(
    /** 실제 날짜 키 — 미리보기의 공휴일·24절기·주차 조회에 쓴다. */
    val key: String,
    val day: Int,
    val inMonth: Boolean,
    val today: Boolean = false,
    val label: String? = null,
    val kind: EventKind = EventKind.WORK,
    /**
     * 막대(Pill) 예시인가 — v1.2.0 규칙([BarStyle])의 예시를 그대로 보여 준다.
     * 다일 일정·시간 없는 하루 일정은 막대, 시간이 정해진 하루 일정만 `|` + 제목.
     */
    val pill: Boolean = false,
)

/** 2026년 12월(1일 화요일 시작) 예시 — 막대·`|` 줄·오늘 강조·공휴일·절기가 어떻게 보이는지 보여 준다. */
private val SAMPLE_WEEKS: List<List<SampleCell>> = run {
    Dates.calendarCells("2026-12").map { cell ->
        // v1.2.0 — 막대(다일·종일)와 `|` 줄(시간 있는 하루)을 실제 규칙대로 나눠 보여 준다.
        val sample = when {
            !cell.out && cell.day in listOf(1, 2) -> Triple("관리감독자 교육", EventKind.WORK, true)
            !cell.out && cell.day in listOf(5, 12, 19, 26) -> Triple("근무", EventKind.WORK, true)
            !cell.out && cell.day == 15 -> Triple("월급", EventKind.PERSONAL, true)
            !cell.out && cell.day == 24 -> Triple("카드결제금액", EventKind.ANNIVERSARY, true)
            !cell.out && cell.day == 7 -> Triple("회의", EventKind.WORK, false)
            else -> null
        }
        SampleCell(
            key = cell.key,
            day = cell.day,
            inMonth = !cell.out,
            today = cell.key == "2026-12-03",
            label = sample?.first,
            kind = sample?.second ?: EventKind.WORK,
            pill = sample?.third == true,
        )
    }.chunked(7)
}

/** 미리보기의 탭 확대 배율 — v1.2.7 에서 1.2배를 걷어 내고 v1.2.4·v1.2.5 크기(26dp·12.5sp)로 되돌렸다. */
private const val PREVIEW_TAB_SCALE = 1.0f

/** 미리보기 상단의 화살표 칸 — 실제 위젯처럼 배경 없이 화살표만. */
@Composable
private fun PreviewNavCell(
    modifier: Modifier,
    glyph: String,
    palette: WidgetPalette,
    type: WidgetTypeScale,
    headScale: Float,
    scale: Float,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = glyph,
            color = Color(palette.sub),
            fontSize = (type.monthLabel * headScale * scale).sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun MonthWidgetPreview(
    palette: WidgetPalette,
    type: WidgetTypeScale,
    scale: Float,
    display: DisplayOptions,
) {
    // 예시 달(2026년 12월)의 공휴일·24절기·주차 — 설정을 끄면 미리보기에서도 나오지 않는다.
    val monthKey = "2026-12"
    val holidays = if (display.showHolidays) KoreanHolidays.forCalendarMonth(monthKey) else emptyMap()
    val terms = if (display.showSolarTerms) SolarTerms.forCalendarMonth(monthKey) else emptyMap()
    val weekNumbers = if (display.showWeekNumbers) WeekNumbers.forMonth(monthKey) else emptyList()
    WidgetFrame(palette, Modifier.fillMaxWidth().height(320.dp * scale)) {
        Column(Modifier.padding(horizontal = 8.dp * scale, vertical = 2.dp * scale)) {
            // 상단 연월 줄 (v1.2.8 확정 시안) — 실제 월간 위젯과 같은
            //   `<   2026년 12월   >   [5]   +   ↻` 여섯 칸. 화살표·`[5]`·`+` 에 배경 박스가 없다.
            // 미리보기는 폭 250dp(최소 위젯) 기준이라, 실물이 좁은 위젯에서 줄어드는 만큼(PREVIEW_SCALE)을 곱한다.
            val headScale = MonthHeader.PREVIEW_SCALE
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MonthHeader.ROW_HEIGHT_DP.dp * scale),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PreviewNavCell(Modifier.weight(MonthHeader.PREV_WEIGHT), "‹", palette, type, headScale, scale)
                Box(
                    modifier = Modifier.weight(MonthHeader.LABEL_WEIGHT),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = Dates.monthLabel(monthKey),
                        color = Color(palette.title),
                        fontSize = (type.monthLabel * headScale * scale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PreviewNavCell(Modifier.weight(MonthHeader.NEXT_WEIGHT), "›", palette, type, headScale, scale)
                // `[5]` 칸은 실제 위젯처럼 **고정 폭**(TODAY_CELL_DP) — 옆 `+` 의 좌우 여백이 같아지게 한다.
                Box(
                    modifier = Modifier.width(MonthHeader.TODAY_CELL_DP.dp * scale),
                    contentAlignment = Alignment.Center,
                ) {
                    // `오늘` 버튼(v1.2.11) — 투명한 둥근 사각형 테두리 안 **위 작은 `오늘` + 아래 큰 숫자**.
                    val todayNumberSp = type.monthLabel * headScale * scale * MonthHeader.TODAY_TEXT_RATIO
                    Box(
                        modifier = Modifier
                            .width(MonthHeader.TODAY_BOX_DP.dp * scale)
                            .height(MonthHeader.TODAY_BOX_HEIGHT_DP.dp * scale)
                            .border(
                                1.5.dp * scale,
                                Color(palette.title),
                                RoundedCornerShape(10.dp * scale),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.widget_today_button),
                                color = Color(palette.title),
                                fontSize = (todayNumberSp * MonthHeader.TODAY_LABEL_RATIO)
                                    .coerceAtLeast(MonthHeader.TODAY_LABEL_MIN_SP).sp,
                                maxLines = 1,
                            )
                            Text(
                                text = Dates.todayDayOfMonth().toString(),
                                color = Color(palette.title),
                                fontSize = todayNumberSp.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
                // `+` 새 일정 (v1.2.8) — 칸 가운데에 24dp 아이콘 하나, 배경 없이 연월·`[5]` 와 같은 색.
                Box(
                    modifier = Modifier.weight(MonthHeader.PLUS_WEIGHT),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_widget_add),
                        contentDescription = stringResource(R.string.widget_add_event),
                        tint = Color(palette.title),
                        modifier = Modifier.size(MonthHeader.PLUS_ICON_DP.dp * scale),
                    )
                }
                Box(
                    modifier = Modifier.weight(MonthHeader.REFRESH_WEIGHT),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "↻",
                        color = Color(palette.sub),
                        fontSize = (type.monthLabel * 0.8f * headScale * scale).sp,
                        maxLines = 1,
                    )
                }
            }
            // 실제 월간 위젯처럼 월 이름 아래에 분류 탭 한 줄.
            PreviewTabs(palette, type, scale, compact = true)
            // v1.2.7 — 탭 줄 아래 여백도 실제 위젯과 같은 값(MonthMetrics.TAB_GAP_DP)으로 두어,
            // 헤더 쪽 여백과 균형을 맞춘다.
            Spacer(Modifier.height(MonthMetrics.TAB_GAP_DP.dp * scale))
            Row(Modifier.fillMaxWidth()) {
                if (display.showWeekNumbers) Spacer(Modifier.width(14.dp * scale))
                listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { i, label ->
                    Text(
                        text = label,
                        color = Color(
                            when (i) {
                                0 -> palette.sun
                                6 -> palette.sat
                                else -> palette.sub
                            },
                        ),
                        fontSize = (type.weekday * scale).sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                SAMPLE_WEEKS.forEachIndexed { weekIndex, week ->
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        if (display.showWeekNumbers) {
                            val weekNo = weekNumbers.getOrElse(weekIndex) { 0 }
                            Text(
                                text = if (weekNo > 0) weekNo.toString() else "",
                                color = Color(palette.sub),
                                fontSize = (type.weekday * scale * 0.7f).sp,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.width(14.dp * scale),
                            )
                        }
                        week.forEach { cell ->
                            val holiday = holidays[cell.key]
                            val term = terms[cell.key]
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    // 오늘(v1.2.4) — 실제 위젯처럼 칸 전체에 파스텔 반투명 배경(둥근 모서리).
                                    .background(
                                        if (cell.today) Color(TodayStyle.fillArgb(palette.accent)) else Color.Transparent,
                                        RoundedCornerShape(TodayStyle.CORNER_DP.dp * scale),
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Top,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = cell.day.toString(),
                                        color = Color(
                                            when {
                                                cell.today -> palette.todayText
                                                !cell.inMonth -> palette.out
                                                holiday != null -> palette.sun
                                                else -> palette.text
                                            },
                                        ),
                                        fontSize = (type.dayNumber * scale).sp,
                                        maxLines = 1,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 3.dp * scale, vertical = 0.5.dp * scale),
                                        fontWeight = if (cell.today) FontWeight.Bold else FontWeight.Normal,
                                    )
                                    if (cell.inMonth && (holiday != null || term != null)) {
                                        Text(
                                            text = holiday?.let { KoreanHolidays.shortName(it) } ?: term.orEmpty(),
                                            color = Color(if (holiday != null) palette.sun else palette.sub),
                                            fontSize = (type.chip * scale * 0.72f).sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 18.dp * scale),
                                        )
                                    }
                                }
                                if (cell.label != null && cell.inMonth) {
                                    if (cell.pill) {
                                        // 규칙 1·2 (v1.2.0) — 칸을 감싸는 둥근 색 막대 + 흰 제목.
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 1.dp * scale, vertical = 0.5.dp * scale)
                                                .background(
                                                    Color(BarStyle.pillFill(sampleColor(palette, cell.kind))),
                                                    RoundedCornerShape(3.dp * scale),
                                                )
                                                .padding(horizontal = 1.dp * scale),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = cell.label,
                                                color = Color(BarStyle.PILL_TEXT),
                                                fontSize = (type.chip * scale * 0.92f).sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    } else {
                                        // 규칙 3 (v1.2.0) — 배경 없이 세로 색 막대(`|`) + 제목.
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 1.dp * scale),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                Modifier
                                                    .width(2.dp)
                                                    .height(9.dp * scale)
                                                    .background(
                                                        Color(sampleColor(palette, cell.kind)),
                                                        RoundedCornerShape(1.dp),
                                                    ),
                                            )
                                            Spacer(Modifier.width(2.dp * scale))
                                            Text(
                                                text = cell.label,
                                                color = Color(palette.text),
                                                fontSize = (type.chip * scale).sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                lineHeight = (type.chip * scale * 1.15f).sp,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
