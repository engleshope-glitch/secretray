package com.galaxycleaner.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import com.galaxycleaner.core.logic.CustomFilter

/**
 * v1.0.3 — 사용자가 직접 정하는 추가 필터(고급 필터).
 *  - 최소 파일 크기: 이보다 작은 파일은 목록에서 숨김
 *  - 직접 기간: 최근 N일 안의 파일은 목록에서 숨김
 *  - 제외할 확장자: 고른 확장자는 목록에서 숨김
 * 고른 값은 ViewModel 이 즉시 저장하므로 앱을 껐다 켜도 유지된다.
 */
@Composable
fun CustomFilterPanel(
    filter: CustomFilter,
    onChange: ((CustomFilter) -> CustomFilter) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "고급 필터 · 직접 고르기",
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = filter.summary() ?: "꺼짐 · 기간 필터만 적용",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (filter.isActive) {
                    TextButton(onClick = { onChange { CustomFilter.DEFAULT } }) {
                        Text("초기화", style = MaterialTheme.typography.labelMedium)
                    }
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(
                        if (expanded) "접기" else "펼치기",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            if (expanded) {
                Spacer(Modifier.height(4.dp))

                FilterGroupLabel("최소 파일 크기")
                ChipRow {
                    CustomFilter.SIZE_CHOICES.forEach { choice ->
                        FilterChip(
                            selected = filter.minSizeBytes == choice,
                            onClick = { onChange { it.copy(minSizeBytes = choice) } },
                            label = { Text(CustomFilter.sizeLabel(choice), style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                FilterGroupLabel("직접 기간 (지난 날짜만)")
                ChipRow {
                    CustomFilter.AGE_CHOICES.forEach { days ->
                        FilterChip(
                            selected = filter.minAgeDays == days,
                            onClick = { onChange { it.copy(minAgeDays = days) } },
                            label = { Text(CustomFilter.ageLabel(days), style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                FilterGroupLabel("제외할 확장자 (눌러서 제외)")
                ChipRow {
                    CustomFilter.EXTENSION_CHOICES.forEach { ext ->
                        val excluded = ext in filter.excludedExtensions
                        FilterChip(
                            selected = excluded,
                            onClick = {
                                onChange { current ->
                                    val next = current.excludedExtensions.toMutableSet()
                                    if (!next.add(ext)) next.remove(ext)
                                    current.copy(excludedExtensions = next)
                                }
                            },
                            label = {
                                Text(
                                    if (excluded) "$ext 제외" else ext,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun FilterGroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}
