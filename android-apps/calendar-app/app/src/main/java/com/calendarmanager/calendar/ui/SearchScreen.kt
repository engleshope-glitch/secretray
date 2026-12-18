package com.calendarmanager.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.Event
import com.calendarmanager.calendar.core.EventCategory
import com.calendarmanager.calendar.core.EventSearch
import com.calendarmanager.calendar.ui.theme.KindColors
import com.calendarmanager.calendar.ui.theme.categoryColors
import com.calendarmanager.calendar.ui.theme.darkKindColors
import com.calendarmanager.calendar.ui.theme.lightKindColors
import com.calendarmanager.calendar.ui.theme.tnum

/** 검색칸 높이 — 검색어 입력 전후 같은 값으로 **고정**한다(Material 기본 TextField 높이 56dp). */
private val SEARCH_BAR_HEIGHT = 56.dp

/** 지우기 `×` 자리 — 검색어가 없을 때도 이 크기를 비워 두어 칸 폭·높이가 바뀌지 않게 한다. */
private val TRAILING_ICON_BOX = 48.dp

/**
 * 일정 검색 화면 — v1.2.10.
 *
 * 위 칸에 검색어를 적으면 **적는 동안 바로**(실시간) 제목·메모·장소 등·분류 이름에서 찾아 보여 준다.
 * 결과 한 줄은 **날짜·시각·분류·제목·일치 내용 미리보기**이고, 누르면 **그 날짜의 달력**으로 이동해
 * 아래 일정 목록에서 그 일정을 짚어 준다([CalendarViewModel.openSearchResult]).
 *
 * 검색칸은 **검색어를 넣기 전에도 넣은 뒤와 같은 높이**다([SEARCH_BAR_HEIGHT], `×` 자리 [TRAILING_ICON_BOX] 는 항상 비워 둠).
 *
 * 판단·정렬·미리보기는 화면이 아니라 순수 Kotlin [EventSearch] 가 한다(단위 테스트).
 */
@Composable
fun SearchScreen(
    viewModel: CalendarViewModel,
    onBack: () -> Unit,
) {
    val events by viewModel.events.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val today = remember { Dates.todayKey() }
    val kinds = if (isSystemInDarkTheme()) darkKindColors else lightKindColors
    val tokens = remember(query) { EventSearch.tokens(query) }
    val hits = remember(events, query, categories, today) {
        EventSearch.search(events, query, categories, today)
    }

    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // 검색 화면에 들어오면 바로 적을 수 있게 — 칸에 포커스, 키보드 올리기.
        focus.requestFocus()
        keyboard?.show()
    }

    Column(
        Modifier
            .fillMaxSize()
            // 상태바·내비게이션 바·**키보드** 높이만큼 비운다 — 두 탭 화면(Scaffold safeDrawing)과 같은 기준.
            // 검색 화면은 Scaffold 밖에 겹쳐 열리므로 여기서 직접 준다(키보드가 결과 목록을 가리지 않게).
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // v1.2.10 — 검색칸은 **검색어를 넣기 전에도 넣은 뒤와 같은 높이**로 고정한다.
                // (`×` 지우기 버튼이 나타날 때 칸이 커지거나 얇아지지 않게 높이를 바꾸지 않는다)
                .height(SEARCH_BAR_HEIGHT)
                .padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "검색 닫기",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            TextField(
                value = query,
                onValueChange = viewModel::setSearchQuery,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRequester(focus),
                placeholder = {
                    Text(
                        "제목·메모·장소 검색",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon = {
                    // v1.2.10 — `×` 자리는 **검색어가 없을 때도 같은 크기로 비워 둔다**.
                    // (아이콘을 조건 없이 넣으면 글자를 칠 때 칸 높이가 달라져 손끝이 튄다 — 할일관리 v1.0.8 실기기 제보와 같은 문제)
                    Box(
                        Modifier.size(TRAILING_ICON_BOX),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(
                            onClick = viewModel::clearSearchQuery,
                            enabled = query.isNotEmpty(),
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "검색어 지우기",
                                tint = if (query.isEmpty()) {
                                    Color.Transparent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }

        if (tokens.isEmpty()) {
            SearchHint(total = events.size)
        } else if (hits.isEmpty()) {
            NoResult(query = query, total = events.size)
        } else {
            Text(
                text = "‘${query.trim()}’ ${hits.size}건 · 관련도 순",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 4.dp),
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 28.dp),
            ) {
                items(hits.size, key = { hits[it].event.id }) { index ->
                    val hit = hits[index]
                    ResultRow(
                        hit = hit,
                        category = Categories.resolve(categories, hit.event.kind.wire),
                        kinds = kinds,
                        today = today,
                        tokens = tokens,
                        showDivider = index != hits.lastIndex,
                        onTap = { viewModel.openSearchResult(hit.event) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchHint(total: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp, start = 32.dp, end = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🔍", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(10.dp))
        Text(
            text = "제목·메모·장소로 일정을 찾아보세요",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "적는 동안 바로 찾습니다. 낱말을 띄어 여러 개 적으면 모두 들어 있는 일정만 보여 줘요." +
                (if (total > 0) " 지금 이 기기의 일정 ${total}개에서 찾습니다." else ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NoResult(query: String, total: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp, start = 32.dp, end = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🔍", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(10.dp))
        Text(
            text = "‘${query.trim()}’ 로 찾은 일정이 없어요",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (total > 0) {
                "제목·메모·장소에 들어 있는 낱말로 다시 찾아보세요. 낱말을 줄이면 더 많이 나옵니다."
            } else {
                "아직 이 기기에 일정이 없어요. 일정을 적은 뒤 다시 찾아보세요."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ResultRow(
    hit: EventSearch.Hit,
    category: EventCategory,
    kinds: KindColors,
    today: String,
    tokens: List<String>,
    showDivider: Boolean,
    onTap: () -> Unit,
) {
    val event = hit.event
    val (fg, bg) = categoryColors(category, kinds)
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onTap)
                .padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 3.dp, height = 40.dp)
                    .background(fg.copy(alpha = if (event.done) 0.55f else 1f), RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = metaLine(event, today),
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = category.label(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                        modifier = Modifier
                            .background(bg, RoundedCornerShape(999.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = marked(event.title, tokens),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (event.important) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
                if (hit.preview.isNotEmpty()) {
                    Text(
                        text = if (hit.label.isEmpty()) hit.preview else "${hit.label} · ${hit.preview}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 30.dp, end = 16.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/** `12.03 (목) · D-3 · 오후 2:30` — 여러 날 일정은 `~12.05`, 시각이 없으면 `종일`. */
private fun metaLine(event: Event, today: String): String {
    val parts = ArrayList<String>(4)
    val start = Dates.parseDateKey(event.date)
    val base = if (start != null && start.year != (Dates.parseDateKey(today)?.year ?: start.year)) {
        "${start.year}.${Dates.formatShortDay(event.date)}"
    } else {
        Dates.formatShortDay(event.date)
    }
    parts.add(if (event.isMultiDay) "$base~${Dates.formatShortDay(event.endKey)}" else base)
    if (event.covers(today)) {
        parts.add("오늘")
    } else {
        Dates.ddayLabel(event.date, today).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
    }
    parts.add(if (event.isTimed) Dates.formatTime(event.time) else "종일")
    return parts.joinToString(" · ")
}

/** 제목에서 검색어가 걸린 부분만 굵고 강조색으로 — 어디가 맞았는지 한눈에. */
@Composable
private fun marked(text: String, tokens: List<String>): AnnotatedString {
    val ranges = remember(text, tokens) { EventSearch.ranges(text, tokens) }
    if (ranges.isEmpty()) return AnnotatedString(text)
    val accent = MaterialTheme.colorScheme.primary
    return remember(text, tokens, accent) {
        buildAnnotatedString {
            append(text)
            for (range in ranges) {
                addStyle(
                    SpanStyle(color = accent, fontWeight = FontWeight.Bold),
                    range.first,
                    range.last + 1,
                )
            }
        }
    }
}
