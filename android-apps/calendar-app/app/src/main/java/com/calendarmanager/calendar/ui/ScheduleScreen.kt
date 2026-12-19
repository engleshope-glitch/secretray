package com.calendarmanager.calendar.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.AnniversaryDisplay
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.DoneStyle
import com.calendarmanager.calendar.core.Event
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventCounts
import com.calendarmanager.calendar.core.EventFilter
import com.calendarmanager.calendar.core.EventKind
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.Series
import com.calendarmanager.calendar.data.SyncState
import com.calendarmanager.calendar.data.SyncStatus
import com.calendarmanager.calendar.ui.theme.KindColors
import com.calendarmanager.calendar.ui.theme.categoryColors
import com.calendarmanager.calendar.ui.theme.darkKindColors
import com.calendarmanager.calendar.ui.theme.lightKindColors
import com.calendarmanager.calendar.ui.theme.tnum

/**
 * 분류 탭 줄 — v1.2.7 에서 v1.2.6 의 1.2배를 걷어 내고 v1.2.4·v1.2.5 크기(칩 높이 32dp · 글자 14sp · 칩 사이 6dp)로 되돌렸다.
 * 줄 위아래 여백은 위·아래 같은 값([TAB_ROW_PADDING])을 주어, 탭이 아래 요일 줄·목록에 붙어 보이지 않게 한다.
 */
private val TAB_CHIP_HEIGHT = 40.dp   // v1.2.15 — 32 → 40dp (터치 타깃)
private const val TAB_TEXT_SP = 14f
private val TAB_GAP = 6.dp

/** 분류 탭 줄의 위·아래 여백 — v1.2.7 에서 위아래를 같은 값으로 맞췄다(요일 줄 쪽 4dp 와 합쳐 아래도 여유). */
private val TAB_ROW_PADDING = 10.dp

/** 일정 목록 탭 — 오늘 / 다가오는 일정 / 지난 일정(접이식). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScheduleScreen(
    viewModel: CalendarViewModel,
    onOpenSettings: () -> Unit,
) {
    val events by viewModel.events.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val display by viewModel.displayOptions.collectAsStateWithLifecycle()
    val pastOpen by viewModel.pastOpen.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val today = remember { Dates.todayKey() }
    val kinds = if (isSystemInDarkTheme()) darkKindColors else lightKindColors

    val seriesIndex = remember(events, today) { Series.index(events, today) }
    val groupedAll = remember(events, today) { Series.group(Events.sort(events), today) }
    val counts = remember(groupedAll) { Events.counts(groupedAll) }
    // 머리 요약은 **지금 `전체` 탭에 보이는 일정**을 센다(기념일 표시 설정과 일치).
    val visibleCounts = remember(groupedAll, display.anniversary) {
        Events.counts(Events.filter(groupedAll, EventFilter.ALL, display.anniversary))
    }
    val grouped = remember(groupedAll, filter, display.anniversary) {
        Events.filter(groupedAll, filter, display.anniversary)
    }
    val buckets = remember(grouped, today) {
        val t = ArrayList<Event>()
        val u = ArrayList<Event>()
        val p = ArrayList<Event>()
        for (e in grouped) {
            when {
                e.date <= today && e.endKey >= today -> t.add(e)
                e.date > today -> u.add(e)
                else -> p.add(e)
            }
        }
        Triple(t, u, p)
    }
    val (todayRows, upcomingRows, pastRows) = buckets
    val upcomingByDate = remember(upcomingRows) { upcomingRows.groupBy { it.date }.toSortedMap() }
    val pastByDate = remember(pastRows) { pastRows.groupBy { it.date }.toSortedMap() }

    Column(Modifier.fillMaxSize()) {
        Header(
            counts = visibleCounts,
            hasAnyEvent = counts.all > 0,
            anniversary = display.anniversary,
            categories = categories,
            sync = sync,
            onOpenSearch = viewModel::openSearch,
            onOpenSettings = onOpenSettings,
        )
        CategoryTabs(
            viewModel = viewModel,
            filter = filter,
            categories = categories,
            counts = counts,
            anniversary = display.anniversary,
        )

        if (selection.isNotEmpty()) {
            SelectionBar(
                count = selection.size,
                categories = categories,
                onSelectAll = {
                    viewModel.selectAll(Series.Buckets(todayRows, upcomingRows, pastRows).ids)
                },
                onKind = { viewModel.bulkKind(it) },
                onDelete = { viewModel.deleteSelected() },
                onCancel = viewModel::clearSelection,
            )
        }

        val empty = todayRows.isEmpty() && upcomingRows.isEmpty() && pastRows.isEmpty()
        if (empty) {
            EmptyState(
                filter = filter,
                categories = categories,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onAdd = { viewModel.startAdd(today) },
            )
        } else {
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                if (todayRows.isNotEmpty()) {
                    item(key = "label_today") { SectionLabel("오늘 · ${Dates.formatShortDay(today)}") }
                    items(todayRows.size, key = { "today_" + todayRows[it].id }) { i ->
                        val event = todayRows[i]
                        ScheduleRow(
                            event = event,
                            category = Categories.resolve(categories, event.kind.wire),
                            badge = seriesIndex[event.seriesKey]?.badge.orEmpty(),
                            kinds = kinds,
                            today = today,
                            selected = selection.contains(event.id),
                            selectionMode = selection.isNotEmpty(),
                            showDivider = i != todayRows.lastIndex,
                            onTap = { if (selection.isEmpty()) viewModel.startEdit(event.id) else viewModel.toggleSelection(event.id) },
                            onLongPress = { viewModel.beginSelection(event.id) },
                            onToggleDone = { viewModel.toggleDone(event.id) },
                            onToggleSelect = { viewModel.toggleSelection(event.id) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                if (upcomingByDate.isNotEmpty()) {
                    item(key = "label_upcoming") { SectionLabel("다가오는 일정 ${upcomingRows.size}") }
                    upcomingByDate.forEach { (date, list) ->
                        item(key = "hdr_$date") { DateHeader(date = date, today = today, count = list.size) }
                        items(list.size, key = { "up_" + list[it].id }) { i ->
                            val event = list[i]
                            ScheduleRow(
                                event = event,
                                category = Categories.resolve(categories, event.kind.wire),
                                badge = seriesIndex[event.seriesKey]?.badge.orEmpty(),
                                kinds = kinds,
                                today = today,
                                selected = selection.contains(event.id),
                                selectionMode = selection.isNotEmpty(),
                                showDivider = i != list.lastIndex,
                                onTap = { if (selection.isEmpty()) viewModel.startEdit(event.id) else viewModel.toggleSelection(event.id) },
                                onLongPress = { viewModel.beginSelection(event.id) },
                                onToggleDone = { viewModel.toggleDone(event.id) },
                                onToggleSelect = { viewModel.toggleSelection(event.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
                if (pastRows.isNotEmpty()) {
                    item(key = "past_header") {
                        PastHeader(
                            count = pastRows.size,
                            expanded = pastOpen,
                            onToggle = { viewModel.setPastOpen(!pastOpen) },
                        )
                    }
                    if (pastOpen) {
                        pastByDate.forEach { (date, list) ->
                            item(key = "phdr_$date") { DateHeader(date = date, today = today, count = list.size, past = true) }
                            items(list.size, key = { "past_" + list[it].id }) { i ->
                                val event = list[i]
                                ScheduleRow(
                                    event = event,
                                    category = Categories.resolve(categories, event.kind.wire),
                                    badge = seriesIndex[event.seriesKey]?.badge.orEmpty(),
                                    kinds = kinds,
                                    today = today,
                                    selected = selection.contains(event.id),
                                    selectionMode = selection.isNotEmpty(),
                                    showDivider = i != list.lastIndex,
                                    onTap = { if (selection.isEmpty()) viewModel.startEdit(event.id) else viewModel.toggleSelection(event.id) },
                                    onLongPress = { viewModel.beginSelection(event.id) },
                                    onToggleDone = { viewModel.toggleDone(event.id) },
                                    onToggleSelect = { viewModel.toggleSelection(event.id) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
                if (todayRows.isEmpty() && upcomingRows.isEmpty() && !filter.isAll) {
                    item(key = "filter_empty") {
                        Text(
                            text = "‘${Categories.resolve(categories, filter.id).name}’ 일정이 앞으로 없어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(
    counts: EventCounts,
    hasAnyEvent: Boolean,
    anniversary: AnniversaryDisplay,
    categories: List<EventCategory>,
    sync: SyncState,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "일정",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = when {
                    !hasAnyEvent -> "달력에 한 줄씩 적어 두세요"
                    // `기념일 탭에서만` 인데 전체에 보이는 일정이 없으면 어디로 가면 되는지 알려 준다.
                    counts.all == 0 && anniversary == AnniversaryDisplay.ANNIVERSARY_ONLY ->
                        "기념일 일정은 ‘기념일’ 탭에서 볼 수 있어요"
                    else -> {
                        val detail = counts.summary(categories)
                        if (detail.isEmpty()) "전체 ${counts.all}" else "전체 ${counts.all} · $detail"
                    }
                },
                style = MaterialTheme.typography.bodySmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SyncDot(sync)
        // 검색(v1.2.10) — 목록·달력 두 화면의 헤더 같은 자리(⚙ 왼쪽)에 둔다.
        IconButton(onClick = onOpenSearch) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "일정 검색",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(21.dp),
            )
        }
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "설정",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SyncDot(sync: SyncState) {
    val color: Color = when {
        !sync.loggedIn -> MaterialTheme.colorScheme.outlineVariant
        sync.status == SyncStatus.SYNCED -> MaterialTheme.colorScheme.tertiary
        sync.status == SyncStatus.ERROR -> MaterialTheme.colorScheme.error
        sync.status == SyncStatus.SYNCING -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    val label = if (sync.loggedIn) "클라우드 ${sync.statusLabel}" else "기기 저장"
    Box(
        Modifier
            .padding(end = 4.dp)
            .size(8.dp)
            .background(color, CircleShape)
            .semantics { contentDescription = label },
    )
}

@Composable
fun FilterRow(
    filter: EventFilter,
    categories: List<EventCategory>,
    counts: EventCounts,
    anniversary: AnniversaryDisplay = AnniversaryDisplay.DEFAULT,
    onSelect: (EventFilter) -> Unit,
    /** 탭 줄 끝 `＋` — 분류 추가(v1.2.4). null 이면 칩을 그리지 않는다. */
    onAddCategory: (() -> Unit)? = null,
    /** 탭 줄 끝 `관리` — 분류 관리 시트(이름·색·순서·삭제)(v1.2.4). */
    onManageCategories: (() -> Unit)? = null,
) {
    // 분류 탭 줄 — v1.2.7: 칩 32dp · 14sp · 간격 6dp(v1.2.4·v1.2.5)로 원복, 위아래 여백은 같게.
    // 탭이 많으면 이 줄을 **좌우로 드래그**(가로 스크롤)해 모두 볼 수 있다(＋·관리 칩 포함).
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = TAB_ROW_PADDING),
        horizontalArrangement = Arrangement.spacedBy(TAB_GAP),
    ) {
        val live = Categories.live(categories)
        EventFilter.tabs(live).forEach { item ->
            val selected = filter == item
            val category = if (item.isAll) null else Categories.find(live, item.id)
            val tone = if (category != null) {
                categoryColors(category, if (isSystemInDarkTheme()) darkKindColors else lightKindColors).first
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            }
            FilterChip(
                selected = selected,
                onClick = { onSelect(item) },
                modifier = Modifier.height(TAB_CHIP_HEIGHT),
                label = {
                    Text(
                        text = "${if (category == null) "전체" else category.label()} ${counts.of(item, anniversary)}",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = TAB_TEXT_SP.sp),
                        maxLines = 1,
                    )
                },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = if (category == null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    selectedLabelColor = tone,
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }

        // 탭 줄에서 바로 분류를 관리한다(v1.2.4) — 스크롤 끝에 `＋`(추가)와 `관리` 칩을 둔다.
        if (onAddCategory != null) {
            FilterChip(
                selected = false,
                onClick = onAddCategory,
                modifier = Modifier.height(TAB_CHIP_HEIGHT),
                label = { Text("＋", style = MaterialTheme.typography.labelLarge.copy(fontSize = TAB_TEXT_SP.sp)) },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
        if (onManageCategories != null) {
            FilterChip(
                selected = false,
                onClick = onManageCategories,
                modifier = Modifier.height(TAB_CHIP_HEIGHT),
                label = { Text("관리", style = MaterialTheme.typography.labelLarge.copy(fontSize = TAB_TEXT_SP.sp)) },
                shape = RoundedCornerShape(999.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    categories: List<EventCategory>,
    onSelectAll: () -> Unit,
    onKind: (EventKind) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$count 개 선택",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onSelectAll) { Text("전체 선택") }
                TextButton(onClick = onCancel) { Text("취소") }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "분류",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Categories.live(categories).forEach { category ->
                    TextButton(onClick = { onKind(EventKind(category.id)) }) {
                        Text(category.label(), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete) {
                    Text("삭제", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.tnum(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 2.dp),
    )
}

@Composable
private fun DateHeader(date: String, today: String, count: Int, past: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = Dates.formatShortDay(date),
            style = MaterialTheme.typography.labelMedium.tnum(),
            fontWeight = FontWeight.SemiBold,
            color = if (past) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (past) "지남" else Dates.ddayLabel(date, today),
            style = MaterialTheme.typography.labelSmall.tnum(),
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PastHeader(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onToggle)
                .padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "지난 일정 $count",
                style = MaterialTheme.typography.labelMedium.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (expanded) "접기 ▴" else "보기 ▾",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 22.dp),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScheduleRow(
    event: Event,
    category: EventCategory,
    badge: String,
    kinds: KindColors,
    today: String,
    selected: Boolean,
    selectionMode: Boolean,
    showDivider: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onToggleDone: () -> Unit,
    onToggleSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (fg, bg) = categoryColors(category, kinds)
    // v1.2.17 — 완료·선택 체크에 가벼운 진동.
    val haptic = LocalHapticFeedback.current
    // 완료한 일정은 글자·분류 배지를 살짝 흐리게(제목은 취소선) — v1.1.8.
    val dim = DoneStyle.alpha(event.done)
    val fadedFg = fg.copy(alpha = dim)
    val fadedText = MaterialTheme.colorScheme.onSurface.copy(alpha = dim)
    val fadedSub = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim)
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
                .combinedClickable(onClick = onTap, onLongClick = onLongPress)
                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleSelect()
                    },
                    modifier = Modifier.size(48.dp),
                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary),
                )
            } else {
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
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 2.dp, end = 2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                        fontWeight = FontWeight.SemiBold,
                        color = fadedFg,
                        modifier = Modifier
                            .background(bg.copy(alpha = dim), RoundedCornerShape(999.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = whenLabel(event, today),
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = fadedSub,
                    )
                    if (event.isTimed) {
                        Text(
                            text = " · ${Dates.formatTime(event.time)}",
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = fadedSub,
                        )
                    }
                    if (event.isMultiDay) {
                        Text(
                            text = " · ${Dates.formatShortDay(event.date)}~${Dates.formatShortDay(event.endKey)}",
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = fadedSub,
                        )
                    }
                    if (event.important) {
                        Text(
                            text = "  ★",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (event.memo.isNotEmpty()) {
                    Text(
                        text = event.memo.replace('\n', ' '),
                        style = MaterialTheme.typography.labelSmall,
                        color = fadedSub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                if (badge.isNotEmpty()) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = dim),
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
        if (showDivider) {
            // 체크박스(48dp) 오른쪽 글자 시작선(10 + 48 + 2 = 60dp)에 구분선을 맞춘다.
            HorizontalDivider(
                modifier = Modifier.padding(start = 60.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

private fun whenLabel(event: Event, today: String): String {
    val diff = Dates.dayDiff(today, event.date) ?: 0
    return when {
        event.covers(today) -> "오늘"
        diff > 0 -> "D-$diff · ${Dates.formatShortDay(event.date)}"
        else -> "지남 · ${Dates.formatShortDay(event.date)}"
    }
}

@Composable
private fun EmptyState(
    filter: EventFilter,
    categories: List<EventCategory>,
    modifier: Modifier = Modifier,
    onAdd: () -> Unit,
) {
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.padding(top = 64.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("📅", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (filter.isAll) {
                    "아직 일정이 없어요"
                } else {
                    "‘${Categories.resolve(categories, filter.id).name}’ 일정이 없어요"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "아래 + 를 눌러 첫 일정을 적어 보세요. 반복 일정은 한 번만 적으면 회차가 자동으로 펼쳐집니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onAdd) { Text("일정 추가") }
        }
    }
}
