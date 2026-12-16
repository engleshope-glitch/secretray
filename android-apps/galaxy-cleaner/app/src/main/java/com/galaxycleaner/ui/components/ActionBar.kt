package com.galaxycleaner.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galaxycleaner.core.logic.SizeFormatter

/**
 * 화면 아래 고정 실행 바. 선택 개수·용량과 두 가지 실행(휴지통/삭제)을 보여 준다.
 *
 * 엣지투엣지 화면에서는 이 바가 윈도우 맨 아래에 놓이므로, 배경(Surface)은 화면 끝까지 채우되
 * 내용은 [WindowInsets.safeDrawing] 의 하단(내비게이션 바·제스처 영역)·가로(디스플레이 컷아웃)
 * 인셋만큼 안쪽으로 들여 놓는다. 이렇게 해야 3버튼 내비게이션·제스처 내비게이션·태블릿 가로/세로
 * 어느 경우에도 '휴지통'/'삭제' 버튼이 잘리지 않는다.
 */
@Composable
fun ActionBar(
    selectedCount: Int,
    selectedBytes: Long,
    onTrash: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    trashLabel: String = "휴지통",
    deleteLabel: String = "삭제",
    trashEnabled: Boolean = selectedCount > 0,
    deleteEnabled: Boolean = selectedCount > 0,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "선택 $selectedCount 개 · ${SizeFormatter.format(selectedBytes)}",
                    style = MaterialTheme.typography.titleSmall,
                )
                if (hint != null) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(160.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onTrash,
                    enabled = trashEnabled,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(trashLabel)
                }
                Button(
                    onClick = onDelete,
                    enabled = deleteEnabled,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(deleteLabel)
                }
            }
        }
    }
}
