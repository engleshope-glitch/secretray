package com.galaxycleaner.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galaxycleaner.core.logic.DeleteChunking
import com.galaxycleaner.core.logic.DeletePolicy
import com.galaxycleaner.core.logic.DeleteSummary
import com.galaxycleaner.core.logic.SizeFormatter
import com.galaxycleaner.ui.DeleteMode
import com.galaxycleaner.ui.DeletePhase
import com.galaxycleaner.ui.DeleteUiState

/**
 * 대량 삭제 진행 다이얼로그.
 * 진행 바·개수·확보 용량을 보여 주고 `중단` 버튼으로 멈출 수 있다.
 * 바깥을 눌러도 닫히지 않는다(작업이 계속 돌고 있으므로).
 */
@Composable
fun DeleteProgressDialog(
    state: DeleteUiState,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(state.title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = state.progressLabel,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { state.fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "${DeleteChunking.formatCount(state.chunkIndex)} / " +
                        "${DeleteChunking.formatCount(state.chunkCount)}묶음 · " +
                        "확보 ${SizeFormatter.format(state.freedBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (state.mode == DeleteMode.MEDIA_STORE) {
                        "${DeleteChunking.formatCount(state.chunkSize)}개씩 시스템 확인 창이 차례로 표시됩니다."
                    } else {
                        "${DeleteChunking.formatCount(state.chunkSize)}개씩 백그라운드에서 처리합니다."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.phase == DeletePhase.AWAITING_CONFIRM) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "시스템 확인 창에서 '허용'을 눌러 주세요.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                state.message?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel, enabled = state.phase == DeletePhase.RUNNING) {
                Text("중단", color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

/** 완료·중단 후 요약. 실제로 남은 개수·용량을 보여 준다. */
@Composable
fun DeleteSummaryDialog(
    summary: DeleteSummary,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(summary.title) },
        text = {
            Column {
                summary.lines().forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("확인") }
        },
    )
}

/**
 * 시스템 확인 창이 여러 번 뜨는 대량 작업 안내.
 * - 영구 삭제: `모든 파일 접근`을 켜면 확인 창 없이 한 번에 처리된다는 안내와 함께 설정으로 보낸다.
 * - 휴지통 이동: 권한과 무관하게 확인 창이 필요하므로 횟수만 알린다.
 */
@Composable
fun BulkDeleteGuideDialog(
    count: Int,
    bytes: Long,
    trash: Boolean,
    onOpenAllFiles: () -> Unit,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val requests = DeletePolicy.requestCount(count)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (trash) "휴지통으로 이동" else "대량 삭제") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${DeleteChunking.formatCount(count)}개 · ${SizeFormatter.format(bytes)}",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(8.dp))
                if (trash) {
                    Text(
                        text = "안드로이드 시스템 확인 창이 " +
                            "${DeleteChunking.formatCount(DeleteChunking.DEFAULT_CHUNK_SIZE)}개마다 한 번씩, " +
                            "모두 ${DeleteChunking.formatCount(requests)}번 표시됩니다.\n" +
                            "창이 뜰 때마다 '허용'을 눌러 주세요. 중간에 '취소'를 누르면 거기서 멈춥니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "지금은 '미디어 정리 모드'라 시스템 확인 창이 " +
                            "${DeleteChunking.formatCount(DeleteChunking.DEFAULT_CHUNK_SIZE)}개마다 한 번씩, " +
                            "모두 ${DeleteChunking.formatCount(requests)}번 표시됩니다.\n" +
                            "'모든 파일 접근'을 켜면 확인 창 없이 백그라운드에서 한 번에 처리하고, " +
                            "진행률을 보며 중간에 멈출 수도 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (!trash) {
                    TextButton(onClick = onOpenAllFiles) {
                        Text("모든 파일 접근 켜기")
                    }
                }
                TextButton(onClick = onContinue) {
                    Text("${DeleteChunking.formatCount(DeleteChunking.DEFAULT_CHUNK_SIZE)}개씩 계속")
                }
                TextButton(onClick = onDismiss) {
                    Text("취소")
                }
            }
        },
    )
}
