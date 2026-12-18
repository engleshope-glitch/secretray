package com.galaxycleaner.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galaxycleaner.audio.PreviewState
import com.galaxycleaner.core.logic.CustomFilter
import com.galaxycleaner.core.logic.RecordingNameParser
import com.galaxycleaner.core.logic.SizeFormatter
import com.galaxycleaner.core.model.MediaFile
import com.galaxycleaner.core.model.RecordingBucket
import com.galaxycleaner.data.PermissionState
import com.galaxycleaner.data.ThumbnailLoader
import com.galaxycleaner.ui.RecordingState
import com.galaxycleaner.ui.components.CustomFilterPanel
import com.galaxycleaner.ui.components.EmptyState
import com.galaxycleaner.ui.components.InfoCard
import com.galaxycleaner.ui.components.MediaRow
import com.galaxycleaner.ui.components.PermissionCard
import com.galaxycleaner.ui.components.ProgressRow
import com.galaxycleaner.ui.components.SummaryCard
import com.galaxycleaner.ui.formatDateTime

/**
 * 통화 녹음 정리 화면.
 * 기간 칩 · 고급 필터 · 미리 듣기(재생/정지 · 진행 막대 · 시간) · 체크.
 */
@Composable
fun RecordingsScreen(
    state: RecordingState,
    permissions: PermissionState,
    preview: PreviewState,
    loader: ThumbnailLoader,
    customFilter: CustomFilter,
    onRequestMedia: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onBucketChange: (RecordingBucket) -> Unit,
    onCustomFilterChange: ((CustomFilter) -> CustomFilter) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onTogglePreview: (MediaFile) -> Unit,
) {
    if (!permissions.readAudio) {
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
                    title = "통화 녹음 읽기 권한이 필요합니다",
                    description = "권한을 허용하면 통화 녹음 폴더의 오디오 파일을 기간별로 살펴봅니다.",
                )
            }
        }
        return
    }

    val visible = remember(state.items, state.bucket, state.scannedAt, customFilter) {
        state.items
            .filter {
                state.bucket.matches(it.lastModified, state.scannedAt) &&
                    customFilter.matches(it, state.scannedAt)
            }
            .sortedByDescending { it.lastModified }
    }
    val bucketCounts = remember(state.items, state.scannedAt, customFilter) {
        RecordingBucket.entries.associateWith { bucket ->
            state.items.count {
                bucket.matches(it.lastModified, state.scannedAt) &&
                    customFilter.matches(it, state.scannedAt)
            }
        }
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
        if (preview.failed) {
            item(key = "preview-failed") {
                InfoCard(
                    title = "재생할 수 없는 파일",
                    message = "이 기기에서 미리 듣기를 지원하지 않는 형식이거나 파일에 접근할 수 없습니다.",
                )
            }
        }

        item(key = "buckets") {
            FilterChipGroup(title = "정리 기간") {
                RecordingBucket.entries.forEach { bucket ->
                    val count = bucketCounts[bucket] ?: 0
                    FilterChip(
                        selected = state.bucket == bucket,
                        onClick = { onBucketChange(bucket) },
                        label = { Text("${bucketLabel(bucket)} · $count", style = MaterialTheme.typography.labelMedium) },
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
                    title = "표시할 통화 녹음이 없습니다",
                    description = if (customFilter.isActive) {
                        "고급 필터를 끄거나 기간을 바꿔 보세요."
                    } else {
                        "선택한 기간에 해당하는 통화 녹음이 없습니다. 통화 녹음이 켜져 있는지도 확인해 보세요."
                    },
                )
            }
        }

        items(items = visible, key = { it.id }) { file ->
            val playingThis = preview.fileId == file.id && preview.playing
            Column {
                MediaRow(
                    file = file,
                    checked = file.id !in state.deselected,
                    onCheckedChange = { onToggleSelection(file.id) },
                    subtitle = "${formatDateTime(file.lastModified)} · " +
                        "${SizeFormatter.format(file.sizeBytes)} · ${file.folder}",
                    loader = loader,
                    title = RecordingNameParser.shortLabel(file.displayName),
                    trailing = {
                        IconButton(onClick = { onTogglePreview(file) }) {
                            Text(
                                text = if (playingThis) "■" else "▶",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
                if (preview.fileId == file.id) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 56.dp, end = 16.dp, bottom = 6.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { preview.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${preview.positionLabel()} / ${preview.durationLabel()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

fun bucketLabel(bucket: RecordingBucket): String = when (bucket) {
    RecordingBucket.OVER_30 -> "30일 이상"
    RecordingBucket.OVER_90 -> "90일 이상"
    RecordingBucket.OVER_180 -> "6개월 이상"
    RecordingBucket.OVER_365 -> "1년 이상"
    RecordingBucket.ALL -> "전체"
}
