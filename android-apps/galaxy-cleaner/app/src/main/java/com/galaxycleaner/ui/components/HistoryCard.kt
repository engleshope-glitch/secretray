package com.galaxycleaner.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galaxycleaner.core.logic.SizeFormatter
import com.galaxycleaner.core.model.CleanupRecord
import com.galaxycleaner.ui.formatDateTime

/**
 * 화면 맨 위에 붙는 "최근 정리 기록" 카드(v1.0.3).
 * 각 줄은 일시 · 확보 용량 · 건수 · 정리한 곳 · 휴지통/삭제 를 보여 준다.
 * 기록이 여러 건이면 펼치기로 최근 10건까지 본다.
 */
@Composable
fun CleanupHistoryCard(
    history: List<CleanupRecord>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "최근 정리 기록",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                if (history.isNotEmpty()) {
                    TextButton(onClick = onClear) {
                        Text("기록 지우기", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (history.size > 1) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(
                            if (expanded) "접기" else "전체 ${history.size}건",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            if (history.isEmpty()) {
                Text(
                    text = "아직 정리 기록이 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            } else {
                val shown = if (expanded) history else history.take(1)
                shown.forEach { record ->
                    Text(
                        text = recordLine(record),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

fun recordLine(record: CleanupRecord): String {
    val action = if (record.trash) "휴지통" else "삭제"
    return "${formatDateTime(record.finishedAt)} · ${SizeFormatter.format(record.freedBytes)} · " +
        "${record.removedCount}개 · ${record.sectionLabel} · $action"
}
