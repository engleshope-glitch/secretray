package com.galaxycleaner.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galaxycleaner.data.PermissionState

/** 권한 안내 카드. 어떤 권한이 왜 필요한지, 지금 무엇이 되는지 보여 준다. */
@Composable
fun PermissionCard(
    permissions: PermissionState,
    onRequestMedia: () -> Unit,
    onOpenAllFiles: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("파일 접근 권한", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "이 앱은 기기 안의 파일을 읽어 정리 목록을 만들고, 사용자가 고른 항목만 삭제합니다.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(10.dp))

            PermissionLine(
                label = if (permissions.sdkInt >= 33) "사진·스크린샷 읽기" else "저장소 읽기",
                granted = permissions.readImages,
                note = if (permissions.partialImageAccess) "일부 사진만 허용됨" else null,
            )
            PermissionLine(
                label = if (permissions.sdkInt >= 33) "통화 녹음(오디오) 읽기" else "저장소 읽기",
                granted = permissions.readAudio,
            )
            PermissionLine(
                label = "모든 파일 접근 (선택)",
                granted = permissions.allFiles,
                note = "빈 폴더·.tmp/.log 찾기에 필요",
            )

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!permissions.readImages || !permissions.readAudio) {
                    Button(onClick = onRequestMedia) { Text("권한 허용") }
                    Spacer(Modifier.width(8.dp))
                }
                TextButton(onClick = onOpenAllFiles) { Text("모든 파일 접근 설정") }
            }
        }
    }
}

@Composable
private fun PermissionLine(label: String, granted: Boolean, note: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (granted) "✓" else "•",
            style = MaterialTheme.typography.titleSmall,
            color = if (granted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
            modifier = Modifier.width(20.dp),
        )
        Column {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}
