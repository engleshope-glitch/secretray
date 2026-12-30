package com.calendarmanager.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarmanager.calendar.core.BarStyle
import com.calendarmanager.calendar.core.CalendarMonth
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.DayTapDetector
import com.calendarmanager.calendar.core.DoneStyle
import com.calendarmanager.calendar.core.Event
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.KoreanHolidays
import com.calendarmanager.calendar.core.MonthHeader
import com.calendarmanager.calendar.core.MonthSwipe
import com.calendarmanager.calendar.core.Series
import com.calendarmanager.calendar.core.SolarTerms
import com.calendarmanager.calendar.core.TodayStyle
import com.calendarmanager.calendar.core.WeekNumbers
import com.calendarmanager.calendar.ui.theme.KindColors
import com.calendarmanager.calendar.ui.theme.categoryColors
import com.calendarmanager.calendar.ui.theme.darkKindColors
import com.calendarmanager.calendar.ui.theme.kindBarColor
import com.calendarmanager.calendar.ui.theme.lightKindColors
import com.calendarmanager.calendar.ui.theme.tnum
import kotlinx.coroutines.delay

/**
 * 달력 탭 — 한 달 격자(오늘 강조·일정 막대)와 그 아래 고른 날의 일정.
 *
 * v1.2.0 표시 규칙([BarStyle]) — 2일 이상 일정과 시각 없는 하루 일정은 칸을 감싸는 **둥근 색 막대**,
 * 시각이 정해진 하루 일정만 배경 없이 **앞쪽 세로 막대(`|`) + 글자**로 그린다(월간 위젯과 같은 규칙).
 *
 * 한 주에 막대가 2줄을 넘으면 그 날짜 칸에 `+N` 으로 센다.
 *
 * v1.2.9 — 날짜 칸 두 가지 동작: **한 번 탭**은 그 날짜를 골라 아래 일정을 보여 주고(즉시),
 * **더블탭**은 그 날짜가 채워진 **새 일정 입력 시트**를 바로 연다(`DayTapDetector`).
 */
@Composable
fun MonthScreen(
    viewModel: CalendarViewModel,
    onOpenSettings: () -> Unit,
) {
    val events by viewModel.events.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val display by viewModel.displayOptions.collectAsStateWithLifecycle()
    val month by viewModel.month.collectAsStateWithLifecycle()
    val selectedDay by viewModel.selectedDay.collectAsStateWithLifecycle()
    val searchJump by viewModel.searchJump.collectAsStateWithLifecycle()
    val today = remember { Dates.todayKey() }
    val kinds = if (isSystemInDarkTheme()) darkKindColors else lightKindColors

    val weeks = remember(events, month, filter, display.anniversary) {
        CalendarMonth.weeks(events, month, filter, maxLanes = 2, anniversary = display.anniversary)
    }
    val seriesIndex = remember(events, today) { Series.index(events, today) }
    val day = selectedDay ?: today
    val dayEvents = remember(events, day, filter, display.anniversary) {
        Events.onDate(events, day, filter, display.anniversary)
    }
    val monthCount = remember(weeks) { weeks.sumOf { it.counts.sum() } }

    // 공휴일·24절기·주차 — 설정에서 끄면 계산도 하지 않는다.
    val holidays = remember(month, display.showHolidays) {
        if (display.showHolidays) KoreanHolidays.forCalendarMonth(month) else emptyMap()
    }
    val terms = remember(month, display.showSolarTerms) {
        if (display.showSolarTerms) SolarTerms.forCalendarMonth(month) else emptyMap()
    }
    val weekNumbers = remember(month, display.showWeekNumbers) {
        if (display.showWeekNumbers) WeekNumbers.forMonth(month) else emptyList()
    }
    val dayNote = remember(day, holidays, terms) {
        listOfNotNull(holidays[day], terms[day]).joinToString(" · ")
    }

    // 날짜 칸 탭(v1.2.9) — 두 번째 탭인지만 순수 로직([DayTapDetector])이 판단한다.
    // · 한 번 탭: 누르는 즉시 그 날짜를 고른다(더블탭을 기다리지 않는다).
    // · 더블탭: 같은 칸을 300ms 안에 두 번 — 그 날짜를 고른 뒤 새 일정 입력 시트를 연다.
    // · 시트가 이미 열려 있으면 openAddSheet 가 무시하므로 두 번 열리지 않는다.
    val dayTap = remember { DayTapDetector() }
    fun tapDay(key: String) {
        val doubleTap = dayTap.onTap(key, System.currentTimeMillis())
        viewModel.selectDay(key)
        if (doubleTap) viewModel.openAddSheet(key)
    }

    // 검색 결과에서 건너온 자리(v1.2.10) — 그 날 일정 목록으로 스크롤하고 해당 일정을 잠깐 짚어 준다.
    val scroll = rememberScrollState()
    var daySectionY by remember { mutableIntStateOf(0) }
    var highlightId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(searchJump?.at) {
        val jump = searchJump ?: return@LaunchedEffect
        highlightId = jump.eventId
        // 목록 자리가 잡힌 뒤(첫 프레임에는 아직 0)에 스크롤한다.
        repeat(3) { withFrameNanos { } }
        if (daySectionY > 0) scroll.animateScrollTo(daySectionY)
        delay(2800)
        highlightId = null
        viewModel.clearSearchJump(jump.at)
    }

    // 달력 좌우 스와이프로 달 넘기기(v1.2.19) — 왼쪽으로 밀면 다음 달, 오른쪽으로 밀면 이전 달.
    // 판단은 순수 로직([MonthSwipe])이 하고, 여기서는 손가락 움직임만 모아 넘긴다.
    // · Initial pass 로 먼저 보아 가로 끄기가 정해지면 그 움직임을 소비한다 — 날짜 칸 clickable 이
    //   스와이프를 탭으로 읽지 않는다(끌다 만 날짜가 골라지지 않는다).
    // · 세로 끄기는 소비하지 않고 그만둔다 — 화면의 verticalScroll 이 그대로 스크롤한다.
    // · 화면 좌우 가장자리에서 시작한 터치와 손가락이 여럿인 조작은 무시한다.
    val swipeDensity = LocalDensity.current.density
    val currentMonth by rememberUpdatedState(month)
    val swipeModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (MonthSwipe.isEdgeStart(down.position.x / swipeDensity, size.width / swipeDensity)) {
                return@awaitEachGesture
            }
            val pointerId = down.id
            var dx = 0f
            var dy = 0f
            var axis: MonthSwipe.Axis? = null
            var abandoned = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                // 손가락이 여럿이면 스와이프가 아니다(핀치·두 손 조작은 건드리지 않는다).
                if (event.changes.count { it.pressed } > 1) {
                    abandoned = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                val move = change.positionChange()
                dx += move.x / swipeDensity
                dy += move.y / swipeDensity
                if (axis == null) axis = MonthSwipe.axis(dx, dy)
                if (axis == MonthSwipe.Axis.X) {
                    // 가로 끄기 — 날짜 칸의 탭이 따라 붙지 않게 움직임을 소비한다.
                    change.consume()
                } else if (axis == MonthSwipe.Axis.Y) {
                    // 세로 끄기 — 화면 스크롤에 맡긴다.
                    abandoned = true
                    break
                }
                if (!change.pressed) break
            }
            if (!abandoned && axis == MonthSwipe.Axis.X) {
                val delta = MonthSwipe.monthDelta(dx, dy)
                if (delta != 0) {
                    // 스와이프로 달을 넘긴 뒤에는 앞 탭을 잊는다 — 다음 탭이 그 날짜 더블탭으로 이어지지 않게.
                    dayTap.clear()
                    viewModel.setMonth(Dates.shiftMonth(currentMonth, delta))
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .then(swipeModifier)
            .verticalScroll(scroll),
    ) {
        // 상단 줄(v1.2.6 확정 시안) — 위젯과 같은 순서 `<   2026년 12월   >    오늘    ↻`.
        // 가중치도 위젯([MonthHeader])과 같은 값을 써서, 연월은 `‹`·`›` 의 정중앙, `오늘` 은 `›`·`↻` 의
        // 정중앙에 온다. 화살표·`오늘` 의 배경 박스는 두지 않는다.
        // 앱에는 위젯에 없는 설정(⚙) 버튼이 있어 오른쪽 끝 `↻` 옆에 함께 둔다.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 2.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(MonthHeader.PREV_WEIGHT), contentAlignment = Alignment.Center) {
                IconButton(onClick = { viewModel.setMonth(Dates.shiftMonth(month, -1)) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "이전 달",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(MonthHeader.LABEL_WEIGHT),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = Dates.monthLabel(month),
                    style = MaterialTheme.typography.titleLarge.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (monthCount > 0) {
                    Text(
                        text = "일정 $monthCount",
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Box(Modifier.weight(MonthHeader.NEXT_WEIGHT), contentAlignment = Alignment.Center) {
                IconButton(onClick = { viewModel.setMonth(Dates.shiftMonth(month, 1)) }) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "다음 달",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Box(Modifier.weight(MonthHeader.TODAY_WEIGHT), contentAlignment = Alignment.Center) {
                // `오늘` 버튼(v1.2.11 확정 시안) — 투명한 둥근 사각형 테두리 안에
                // **위 작은 `오늘` + 아래 큰 오늘 날짜 숫자** 두 줄. 위젯과 같은 모양·같은 색 규칙이다.
                // 채움색(분홍 바탕)은 넣지 않고 테두리·글자만 테마 제목 색으로 둔다. 누르면 이번 달·오늘로 돌아온다.
                // 누를 수 있는 자리는 위젯의 `[6]` 칸처럼 44×48dp 로 두고, 보이는 상자는 그 안 36×40dp 다.
                Box(
                    modifier = Modifier
                        .width(MonthHeader.TODAY_CELL_DP.dp)
                        .height(48.dp)
                        .clickable {
                            viewModel.setMonth(Dates.monthKey(today))
                            viewModel.selectDay(today)
                        }
                        .semantics { contentDescription = "오늘로 이동" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(MonthHeader.TODAY_BOX_DP.dp)
                            .height(MonthHeader.TODAY_BOX_HEIGHT_DP.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, MaterialTheme.colorScheme.onBackground, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "오늘",
                                fontSize = 10.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                            )
                            Text(
                                text = Dates.todayDayOfMonth().toString(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 17.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Box(Modifier.weight(MonthHeader.REFRESH_WEIGHT), contentAlignment = Alignment.Center) {
                IconButton(onClick = { viewModel.syncNow() }) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "지금 동기화",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            // 검색(v1.2.10) — 목록 탭 헤더와 같은 자리(⚙ 왼쪽).
            IconButton(onClick = viewModel::openSearch) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = "일정 검색",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp),
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "설정",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        CategoryTabs(
            viewModel = viewModel,
            filter = filter,
            categories = categories,
            counts = Events.counts(Series.group(Events.sort(events), today)),
            anniversary = display.anniversary,
        )

        WeekdayHeader(showWeek = display.showWeekNumbers)
        if (weeks.isEmpty()) {
            Text(
                "달력을 그리지 못했어요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(22.dp),
            )
        } else {
            weeks.forEachIndexed { index, week ->
                WeekRow(
                    week = week,
                    monthKey = month,
                    today = today,
                    selected = day,
                    categories = categories,
                    kinds = kinds,
                    showWeek = display.showWeekNumbers,
                    weekLabel = WeekNumbers.label(weekNumbers.getOrElse(index) { 0 }),
                    holidays = holidays,
                    terms = terms,
                    onDayTap = { tapDay(it) },
                    onEventClick = { viewModel.startEdit(it.id) },
                )
                // v1.2.15 — 주 구분선을 날짜 칸 그리드와 같은 인셋에 맞춘다(주차 열을 켜면 그만큼 더 들인다).
                HorizontalDivider(
                    modifier = Modifier.padding(
                        start = if (display.showWeekNumbers) 10.dp + WEEK_COLUMN_DP.dp else 10.dp,
                        end = 10.dp,
                    ),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { daySectionY = it.positionInParent().y.toInt() }
                .padding(start = 22.dp, end = 12.dp, top = 12.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = Dates.formatDateKo(day) + if (day == today) " · 오늘" else "",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (day != today) {
                    Text(
                        text = listOf(dayNote, Dates.ddayLabel(day, today)).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (dayNote.isNotEmpty()) {
                    Text(
                        text = dayNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            TextButton(onClick = { viewModel.startAdd(day) }) { Text("+ 이 날 일정") }
        }

        if (dayEvents.isEmpty()) {
            Text(
                text = "이 날은 일정이 없어요. 날짜를 두 번 누르면 바로 적을 수 있어요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 24.dp),
            )
        } else {
            Column(Modifier.padding(bottom = 96.dp)) {
                dayEvents.forEach { event ->
                    DayEventRow(
                        event = event,
                        category = Categories.resolve(categories, event.kind.wire),
                        badge = seriesIndex[event.seriesKey]?.badge.orEmpty(),
                        kinds = kinds,
                        today = today,
                        highlighted = event.id == highlightId,
                        onTap = { viewModel.startEdit(event.id) },
                        onToggleDone = { viewModel.toggleDone(event.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekdayHeader(showWeek: Boolean = false) {
    val labels = listOf("일", "월", "화", "수", "목", "금", "토")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        if (showWeek) Spacer(Modifier.width(WEEK_COLUMN_DP.dp))
        labels.forEachIndexed { i, label ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = when (i) {
                        0 -> MaterialTheme.colorScheme.error
                        6 -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun WeekRow(
    week: CalendarMonth.Week,
    monthKey: String,
    today: String,
    selected: String,
    categories: List<EventCategory>,
    kinds: KindColors,
    showWeek: Boolean,
    weekLabel: String,
    holidays: Map<String, String>,
    terms: Map<String, String>,
    onDayTap: (String) -> Unit,
    onEventClick: (Event) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp),
    ) {
        // 주차(v1.1.7) — 주 맨 왼쪽에 `1주차`. 설정에서 끄면 자리도 차지하지 않는다.
        // (주차가 없는 경계 주에도 같은 폭을 비워 두어 날짜 칸이 어긋나지 않게 한다.)
        if (showWeek) {
            Box(
                Modifier
                    .width(WEEK_COLUMN_DP.dp)
                    .height(26.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = weekLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp).tnum(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth()) {
                week.cells.forEach { cell ->
                    val isSelected = cell.key == selected
                    val isToday = cell.key == today
                    val isHoliday = holidays.containsKey(cell.key)
                    val cellShape = RoundedCornerShape(7.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .padding(horizontal = 1.dp)
                            .clip(cellShape)
                            // 오늘(v1.2.4) — 숫자만 감싸는 작은 원 대신 **칸 전체에 파스텔 반투명 배경**을 깐다.
                            // 고른 날짜는 한 단계 진한 채움 + 1dp 테두리로 구분한다(오늘은 둘 다일 때 함께 보인다).
                            .background(
                                when {
                                    isSelected -> MaterialTheme.colorScheme.primaryContainer
                                    isToday -> MaterialTheme.colorScheme.primary.copy(alpha = TodayStyle.FILL_ALPHA)
                                    else -> Color.Transparent
                                },
                                cellShape,
                            )
                            .then(
                                if (isSelected) {
                                    Modifier.border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = TodayStyle.SELECTED_RING_ALPHA),
                                        cellShape,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            // 한 번 탭 = 날짜 고르기(즉시) · 더블탭 = 새 일정 시트(v1.2.9, [MonthScreen] 의 tapDay).
                            .clickable { onDayTap(cell.key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = cell.day.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                isToday -> MaterialTheme.colorScheme.primary
                                cell.out -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                // 공휴일(v1.1.7)은 요일과 상관없이 빨간 글씨로 표시한다.
                                isHoliday -> MaterialTheme.colorScheme.error
                                cell.sun -> MaterialTheme.colorScheme.error
                                cell.sat -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
            // 공휴일 이름·24절기 — 그 주에 하나라도 있으면 날짜 아래 한 줄로 붙인다.
            if (week.cells.any { holidays.containsKey(it.key) || terms.containsKey(it.key) }) {
                Row(Modifier.fillMaxWidth()) {
                    week.cells.forEach { cell ->
                        val holiday = holidays[cell.key]
                        val term = terms[cell.key]
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (holiday != null || term != null) {
                                Text(
                                    text = holiday ?: term.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (holiday != null) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.tertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            for (lane in 0 until week.lanes) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp),
                ) {
                    var col = 0
                    while (col < 7) {
                        // 규칙(v1.2.0) — [BarStyle.isPill] 이 참이면 둥근 색 막대, 거짓이면 `|` + 글자.
                        // 막대는 한 주 안에서 시작일~종료일이 통째로 이어져 글자가 잘리지 않는다.
                        val bar = week.bars.firstOrNull { it.lane == lane && it.c0 == col }
                        if (bar != null) {
                            val barColor = kindBarColor(Categories.resolve(categories, bar.event.kind.wire), kinds)
                            // 이 달 밖 칸만 지나는 막대는 살짝 흐리게(0.55), 완료한 일정도 흐리게 — v1.1.8.
                            val outsideAlpha = if (bar.outside) 0.55f else 1f
                            val barAlpha = outsideAlpha * DoneStyle.alpha(bar.event.done, 0.6f)
                            if (BarStyle.isPill(bar.event)) {
                                // 규칙 1·2 (v1.2.0) — 여러 날 일정과 시각 없는 하루 일정은 **칸을 감싸는 둥근 색 막대**.
                                // 글자는 언제나 선명한 흰색: 바탕을 흰 글자가 읽히는 밝기로 맞춘다([BarStyle.pillFill]).
                                Box(
                                    modifier = Modifier
                                        .weight(bar.span.toFloat())
                                        .fillMaxSize()
                                        .padding(horizontal = 1.dp, vertical = 1.dp)
                                        .background(
                                            Color(BarStyle.pillFill(barColor.toArgb())).copy(alpha = barAlpha),
                                            RoundedCornerShape(
                                                topStart = if (bar.contLeft) 2.dp else 4.dp,
                                                bottomStart = if (bar.contLeft) 2.dp else 4.dp,
                                                topEnd = if (bar.contRight) 2.dp else 4.dp,
                                                bottomEnd = if (bar.contRight) 2.dp else 4.dp,
                                            ),
                                        )
                                        .clickable { onEventClick(bar.event) }
                                        .padding(horizontal = 2.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = bar.event.title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            lineHeight = 13.sp,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                                            textAlign = TextAlign.Center,
                                        ).tnum(),
                                        color = Color(BarStyle.PILL_TEXT).copy(alpha = DoneStyle.alpha(bar.event.done, 0.7f)),
                                        textDecoration = if (bar.event.done) TextDecoration.LineThrough else TextDecoration.None,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else {
                                // 규칙 3 (v1.2.0) — 시각이 정해진 하루 일정은 **배경 없이 앞쪽 세로 색 막대(`|`) + 글자**.
                                Row(
                                    modifier = Modifier
                                        .weight(bar.span.toFloat())
                                        .fillMaxSize()
                                        .clickable { onEventClick(bar.event) }
                                        .padding(horizontal = 1.dp, vertical = 1.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .padding(start = 1.dp)
                                            .size(width = 2.dp, height = 10.dp)
                                            .background(barColor.copy(alpha = barAlpha), RoundedCornerShape(1.dp)),
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = bar.event.title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            lineHeight = 13.sp,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        ).tnum(),
                                        color = MaterialTheme.colorScheme.onSurface.copy(
                                            alpha = outsideAlpha * DoneStyle.alpha(bar.event.done, 0.7f),
                                        ),
                                        textDecoration = if (bar.event.done) TextDecoration.LineThrough else TextDecoration.None,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            col += bar.span
                        } else {
                            Spacer(Modifier.weight(1f))
                            col++
                        }
                    }
                }
            }
            if (week.overflow.any { it > 0 }) {
                Row(Modifier.fillMaxWidth()) {
                    week.overflow.forEach { n ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            if (n > 0) {
                                Text(
                                    text = "+$n",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp).tnum(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

/** 주차 칸 폭 — 머리 요일 줄과 주차 줄이 같은 폭을 비운다. */
private const val WEEK_COLUMN_DP = 30   // v1.2.15 — 주차 글자 최소 10sp 에 맞춰 22 → 30dp

@Composable
private fun DayEventRow(
    event: Event,
    category: EventCategory,
    badge: String,
    kinds: KindColors,
    today: String,
    onTap: () -> Unit,
    onToggleDone: () -> Unit,
    /** 검색 결과에서 건너온 일정 — 잠깐 바탕을 깔아 어느 일정인지 보여 준다(v1.2.10). */
    highlighted: Boolean = false,
) {
    val (fg, bg) = categoryColors(category, kinds)
    // v1.2.17 — 완료 체크에 가벼운 진동(할일관리 앱과 같은 패턴).
    val haptic = LocalHapticFeedback.current
    // 완료한 일정은 제목 취소선 + 글자·막대·배지 흐림 — v1.1.8.
    val dim = DoneStyle.alpha(event.done)
    val fadedFg = fg.copy(alpha = dim)
    val fadedText = MaterialTheme.colorScheme.onSurface.copy(alpha = dim)
    val fadedSub = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent,
            )
            .clickable(onClick = onTap)
            .padding(start = 22.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.dp, height = 34.dp)
                .background(fadedFg, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (event.isTimed) Dates.formatTime(event.time) else "종일",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = fadedFg,
                    modifier = Modifier.width(58.dp),
                )
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (event.important) FontWeight.SemiBold else FontWeight.Normal,
                    textDecoration = if (event.done) TextDecoration.LineThrough else TextDecoration.None,
                    color = fadedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = category.label(),
                    style = MaterialTheme.typography.labelSmall,
                    color = fadedFg,
                    modifier = Modifier
                        .background(bg.copy(alpha = dim), RoundedCornerShape(999.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            val sub = buildList {
                if (event.isMultiDay) add("${Dates.formatShortDay(event.date)}~${Dates.formatShortDay(event.endKey)}")
                if (event.memo.isNotEmpty()) add(event.memo.replace('\n', ' '))
                if (badge.isNotEmpty()) add(badge)
            }.joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = fadedSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp, start = 58.dp),
                )
            }
        }
        // 완료 체크 — 목록 탭과 같은 모양으로 상태가 한눈에 보이게(v1.1.8).
        Checkbox(
            checked = event.done,
            onCheckedChange = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onToggleDone()
            },
            modifier = Modifier.size(48.dp),
            colors = CheckboxDefaults.colors(
                checkedColor = MaterialTheme.colorScheme.tertiary,
                checkmarkColor = MaterialTheme.colorScheme.onTertiary,
                uncheckedColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
            ),
        )
    }
    HorizontalDivider(
        modifier = Modifier.padding(start = 35.dp, end = 18.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
