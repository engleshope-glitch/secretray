package com.galaxycleaner.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galaxycleaner.core.logic.CustomFilter
import com.galaxycleaner.core.logic.FileGroup
import com.galaxycleaner.core.logic.FileGrouper
import com.galaxycleaner.core.logic.SizeFormatter
import com.galaxycleaner.core.model.PeriodFilter
import com.galaxycleaner.core.model.ScanFolder
import com.galaxycleaner.data.PermissionState
import com.galaxycleaner.data.ThumbnailLoader
import com.galaxycleaner.ui.ScreenshotState
import com.galaxycleaner.ui.components.CustomFilterPanel
import com.galaxycleaner.ui.components.EmptyState
import com.galaxycleaner.ui.components.InfoCard
import com.galaxycleaner.ui.components.MediaRow
import com.galaxycleaner.ui.components.PermissionCard
import com.galaxycleaner.ui.components.ProgressRow
import com.galaxycleaner.ui.components.SummaryCard
import com.galaxycleaner.ui.formatDateTime

/**
 * 스크린샷·다운로드 정리 화면.
 * 폴더 칩 · 기간 칩(개수 표시) · 고급 필터(최소 크기/직접 기간/확장자 제외) · 목록 체크.
 */
@Composable
fun ScreenshotsScreen(
    state: ScreenshotState,
    permissions: PermissionState,
    loader: ThumbnailLoader,
    customFilter: CustomFilter,
    onRequestMedia: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onToggleFolder: (ScanFolder) -> Unit,
    onFilterChange: (PeriodFilter) -> Unit,
    onCustomFilterChange: ((CustomFilter) -> CustomFilter) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
) {
    if (!permissions.readImages) {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                PermissionCard(
                    permissions = permissions,
                    onRequestMedia = onRequestMedia,
                    onOpenAllFiles = onOpenAllFiles,
                )
            }
            item {
                EmptyState(
                    title = "사진 접근 권한이 필요합니다",
                    description = "권한을 허용하면 스크린샷과 다운로드 폴더를 기간별로 살펴봅니다.",
                )
            }
        }
        return
    }

    val visible = remember(state.items, state.filter, state.scannedAt, customFilter) {
        FileGrouper.filter(
            files = state.items,
            filter = state.filter,
            now = state.scannedAt,
            custom = customFilter,
        )
    }
    val groups = remember(state.items, state.scannedAt, customFilter) {
        FileGrouper.groups(state.items, state.scannedAt, custom = customFilter)
    }
    val selected = remember(visible, state.deselected) {
        visible.filterNot { it.id in state.deselected }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (state.loading) {
            item(key = "loading") { ProgressRow(progress = state.progress) }
        }
        state.error?.let { error ->
            item(key = "error") { InfoCard(title = "스캔 오류", message = error) }
        }

        item(key = "folders") {
            FilterChipGroup(
                title = "대상 폴더 (눌러서 켜고 끄기 · 최소 하나는 켜야 함)",
            ) {
                ScanFolder.entries.forEach { folder ->
                    FilterChip(
                        selected = folder in state.folders,
                        onClick = { onToggleFolder(folder) },
                        label = { Text(folder.title, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        }

        item(key = "periods") {
            FilterChipGroup(title = "정리 기간") {
                val byFilter: Map<PeriodFilter, FileGroup> = groups.associateBy { it.filter }
                PeriodFilter.entries.forEach { filter ->
                    val count = byFilter[filter]?.files?.size ?: 0
                    FilterChip(
                        selected = state.filter == filter,
                        onClick = { onFilterChange(filter) },
                        label = { Text("${periodLabel(filter)} · $count", style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        }

        item(key = "custom") {
            CustomFilterPanel(filter = customFilter, onChange = onCustomFilterChange)
        }

        item(key = "summary") {
            SummaryCard(
                totalCount = visible.size,
                totalBytes = visible.sumOf { it.sizeBytes },
                selectedCount = selected.size,
                selectedBytes = selected.sumOf { it.sizeBytes },
            )
        }

        if (state.hasScanned && visible.isNotEmpty()) {
            item(key = "selection-actions") {
                SelectionActionRow(
                    visibleCount = visible.size,
                    onSelectAll = onSelectAll,
                    onClearSelection = onClearSelection,
                )
            }
        }

        if (visible.isEmpty() && state.hasScanned && !state.loading) {
            item(key = "empty") {
                EmptyState(
                    title = "표시할 파일이 없습니다",
                    description = if (customFilter.isActive) {
                        "고급 필터를 끄거나 기간을 바꿔 보세요."
                    } else {
                        "선택한 기간·폴더에 해당하는 파일이 없습니다."
                    },
                )
            }
        }

        items(items = visible, key = { it.id }) { file ->
            MediaRow(
                file = file,
                checked = file.id !in state.deselected,
                onCheckedChange = { onToggleSelection(file.id) },
                subtitle = "${formatDateTime(file.lastModified)} · " +
                    "${SizeFormatter.format(file.sizeBytes)} · ${file.folder}",
                loader = loader,
            )
        }
    }
}

@Composable
internal fun FilterChipGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
internal fun SelectionActionRow(
    visibleCount: Int,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(
            text = "목록 ${visibleCount}개",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp),
        )
        TextButton(onClick = onSelectAll) { Text("전체 선택") }
        TextButton(onClick = onClearSelection) { Text("선택 해제") }
    }
}

internal fun periodLabel(filter: PeriodFilter): String = when (filter) {
    PeriodFilter.TODAY -> "오늘"
    PeriodFilter.THIS_WEEK -> "이번 주"
    PeriodFilter.OVER_7_DAYS -> "7일 이상"
    PeriodFilter.OVER_30_DAYS -> "30일 이상"
    PeriodFilter.ALL -> "전체"
}
