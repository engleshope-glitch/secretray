package com.galaxycleaner.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galaxycleaner.core.logic.SizeFormatter
import com.galaxycleaner.core.model.JunkCategory
import com.galaxycleaner.data.EmptyFolder
import com.galaxycleaner.data.PermissionState
import com.galaxycleaner.data.ThumbnailLoader
import com.galaxycleaner.ui.JunkState
import com.galaxycleaner.ui.components.EmptyState
import com.galaxycleaner.ui.components.InfoCard
import com.galaxycleaner.ui.components.MediaRow
import com.galaxycleaner.ui.components.PermissionCard
import com.galaxycleaner.ui.components.ProgressRow
import com.galaxycleaner.ui.components.SectionHeader
import com.galaxycleaner.ui.components.SummaryCard
import com.galaxycleaner.ui.formatDateTime

/**
 * 찌꺼기·빈 폴더 정리 화면.
 * 기본은 전부 미선택이며, 사용자가 체크한 항목만 정리된다.
 */
@Composable
fun JunkScreen(
    state: JunkState,
    permissions: PermissionState,
    loader: ThumbnailLoader,
    onRequestMedia: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onToggleFile: (String) -> Unit,
    onToggleCategory: (JunkCategory) -> Unit,
    onToggleFolder: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val checkedFiles = state.groups.values.flatten().filter { it.id in state.checked }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (!permissions.allFiles) {
            item(key = "permission") {
                PermissionCard(
                    permissions = permissions,
                    onRequestMedia = onRequestMedia,
                    onOpenAllFiles = onOpenAllFiles,
                )
            }
            item(key = "permission-hint") {
                InfoCard(
                    title = "모든 파일 접근이 꺼져 있습니다",
                    message = "지금은 미디어 목록에 잡히는 파일만 찾습니다. Download 폴더의 .tmp·.log·빈 폴더까지 찾으려면 '모든 파일 접근'을 허용해 주세요.",
                )
            }
        }

        if (state.loading) {
            item(key = "loading") { ProgressRow(progress = state.progress) }
        }
        state.error?.let { error ->
            item(key = "error") { InfoCard(title = "스캔 오류", message = error) }
        }

        item(key = "summary") {
            SummaryCard(
                totalCount = state.fileCount,
                totalBytes = state.totalBytes,
                selectedCount = checkedFiles.size,
                selectedBytes = checkedFiles.sumOf { it.sizeBytes },
            )
        }

        if (state.hasScanned && (state.fileCount > 0 || state.emptyFolders.isNotEmpty())) {
            item(key = "selection-actions") {
                SelectionActionRow(
                    visibleCount = state.fileCount + state.emptyFolders.size,
                    onSelectAll = onSelectAll,
                    onClearSelection = onClearSelection,
                )
            }
        }

        if (state.hasScanned && !state.loading && state.fileCount == 0 && state.emptyFolders.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = "찾은 찌꺼기가 없습니다",
                    description = "오래된 APK·임시 파일·0바이트 파일·대용량 다운로드·빈 폴더가 없습니다.",
                )
            }
        }

        JunkCategory.entries.forEach { category ->
            val files = state.groups[category].orEmpty()
            if (files.isNotEmpty()) {
                val allChecked = files.all { it.id in state.checked }
                item(key = "category-${category.name}") {
                    JunkCategoryHeader(
                        category = category,
                        filesCount = files.size,
                        totalBytes = files.sumOf { it.sizeBytes },
                        allChecked = allChecked,
                        onToggleCategory = { onToggleCategory(category) },
                    )
                }
                items(items = files, key = { it.id }) { file ->
                    MediaRow(
                        file = file,
                        checked = file.id in state.checked,
                        onCheckedChange = { onToggleFile(file.id) },
                        subtitle = "${formatDateTime(file.lastModified)} · " +
                            "${SizeFormatter.format(file.sizeBytes)} · ${file.folder}",
                        loader = loader,
                    )
                }
            }
        }

        if (state.emptyFolders.isNotEmpty()) {
            item(key = "empty-folders-header") {
                SectionHeader(
                    title = "빈 폴더 ${state.emptyFolders.size}개",
                    subtitle = "파일이 하나도 없는 폴더 · '삭제'에서 함께 정리됩니다(휴지통 거치지 않음)",
                )
            }
            items(items = state.emptyFolders, key = { "folder-${it.relativePath}" }) { folder ->
                EmptyFolderRow(
                    folder = folder,
                    checked = folder.relativePath in state.checkedFolders,
                    onToggle = { onToggleFolder(folder.relativePath) },
                )
            }
        }
    }
}

@Composable
private fun JunkCategoryHeader(
    category: JunkCategory,
    filesCount: Int,
    totalBytes: Long,
    allChecked: Boolean,
    onToggleCategory: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleCategory() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = allChecked, onCheckedChange = { onToggleCategory() })
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = junkCategoryLabel(category),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "${filesCount}개 · ${SizeFormatter.format(totalBytes)} · ${junkCategoryDescription(category)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyFolderRow(
    folder: EmptyFolder,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(folder.displayName, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = folder.relativePath,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun junkCategoryLabel(category: JunkCategory): String = when (category) {
    JunkCategory.ZERO_BYTE -> "0바이트 파일"
    JunkCategory.OLD_APK -> "오래된 APK 설치 파일"
    JunkCategory.LARGE_OLD_DOWNLOAD -> "오래된 대용량 다운로드"
    JunkCategory.TEMP_FILE -> "임시·찌꺼기 파일"
}

fun junkCategoryDescription(category: JunkCategory): String = when (category) {
    JunkCategory.ZERO_BYTE -> "내용이 없는 빈 파일 (1일 이상)"
    JunkCategory.OLD_APK -> "7일 이상 지난 .apk"
    JunkCategory.LARGE_OLD_DOWNLOAD -> "50MB 이상 · 30일 이상"
    JunkCategory.TEMP_FILE -> ".tmp .temp .log .bak (1일 이상)"
}
