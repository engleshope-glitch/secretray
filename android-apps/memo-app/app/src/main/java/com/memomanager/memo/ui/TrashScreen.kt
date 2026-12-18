package com.memomanager.memo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoTrash
import com.memomanager.memo.ui.theme.tnum
import com.memomanager.memo.core.TrashedMemo
import kotlinx.coroutines.launch

/**
 * 보관함(휴지통) 화면 — 지운 메모를 삭제 일시와 함께 보여 주고 항목별 **복구 · 영구 삭제**,
 * 그리고 **전체 비우기**를 할 수 있다.
 *
 * 영구 삭제·전체 비우기는 되돌릴 수 없어서 확인 창을 한 번 거친다.
 */
@Composable
fun TrashScreen(
    entries: List<TrashedMemo>,
    kinds: List<MemoKindDef>,
    onBack: () -> Unit,
    onRestore: (TrashedMemo) -> Boolean,
    onPurge: (TrashedMemo) -> Unit,
    onEmptyAll: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var purgeTarget by remember { mutableStateOf<TrashedMemo?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 14.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "뒤로",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "🗑 보관함",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (entries.isEmpty()) "지운 메모가 없어요" else "지운 메모 ${entries.size}개",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (entries.isNotEmpty()) {
                    TextButton(onClick = { confirmEmpty = true }) {
                        Text(
                            text = "전체 비우기",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            Text(
                text = "메모를 지우면 여기로 옮겨집니다. 복구하면 원래 목록으로 돌아가고, " +
                    "영구 삭제하면 완전히 사라집니다.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 8.dp),
            )

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier.padding(top = 56.dp, start = 32.dp, end = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("🗑", fontSize = 28.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "보관함이 비어 있어요",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "지운 메모는 여기에 잠시 모여 있다가, 복구하거나 완전히 지울 수 있어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
                ) {
                    items(entries, key = { it.id }) { entry ->
                        TrashRow(
                            entry = entry,
                            kind = kinds.firstOrNull { it.id == entry.memo.kind },
                            showDivider = entries.lastOrNull()?.id != entry.id,
                            onRestore = {
                                val restored = onRestore(entry)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (restored) "메모를 복구했어요" else "목록이 가득 차 복구하지 못했어요",
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            },
                            onPurge = { purgeTarget = entry },
                        )
                    }
                }
            }
        }
    }

    val target = purgeTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { purgeTarget = null },
            title = { Text("영구 삭제할까요?") },
            text = {
                Text(
                    "‘${target.memo.displayTitle}’ 메모를 완전히 지웁니다. " +
                        "이 작업은 되돌릴 수 없어요.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        purgeTarget = null
                        onPurge(target)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                "메모를 영구 삭제했어요",
                                duration = SnackbarDuration.Short,
                            )
                        }
                    },
                ) {
                    Text("영구 삭제", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { purgeTarget = null }) { Text("취소") }
            },
        )
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("보관함을 비울까요?") },
            text = {
                Text(
                    "보관함의 메모 ${entries.size}개를 모두 영구 삭제합니다. " +
                        "이 작업은 되돌릴 수 없어요.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEmpty = false
                        onEmptyAll()
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                "보관함을 비웠어요",
                                duration = SnackbarDuration.Short,
                            )
                        }
                    },
                ) {
                    Text("전체 비우기", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) { Text("취소") }
            },
        )
    }
}

/** 보관함 한 줄 — 제목·본문 요약·분류 배지·삭제 일시와 `복구`·`영구 삭제` 버튼. */
@Composable
private fun TrashRow(
    entry: TrashedMemo,
    kind: MemoKindDef?,
    showDivider: Boolean,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
        ) {
            Text(
                text = entry.memo.displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.memo.summary.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = entry.memo.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                KindBadge(kind = kind, kindId = entry.memo.kind)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "삭제 ${MemoTrash.deletedLabel(entry.deletedAt)}",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRestore,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text("복구", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onPurge,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text("영구 삭제", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 22.dp),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}
