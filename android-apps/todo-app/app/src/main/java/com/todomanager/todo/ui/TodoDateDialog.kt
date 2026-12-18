package com.todomanager.todo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.todomanager.todo.core.DueFormat
import com.todomanager.todo.core.TodoCalendar
import com.todomanager.todo.ui.theme.tnum
import java.time.LocalDate
import java.time.YearMonth

/**
 * 날짜 하나를 고르는 달력 창(v1.0.14) — **시작일과 종료일이 같은 창**을 씁니다.
 *
 * v1.0.13 까지는 시작일은 이 창, 종료일은 마감 시트(`오늘·내일·모레·날짜…`)로 **입력 방법이
 * 서로 달랐습니다**(김진현 님 지적). v1.0.14 부터는 둘 다 이 창으로 고르고, 종료일의
 * 시간·반복·알림은 날짜와 떼어 [DueExtraDialog] 에서 따로 고릅니다.
 *
 * - 제목은 창이 직접 그립니다 — v1.0.13 에서 Material `DatePicker` 의 제목이 창 위쪽에서
 *   잘려 보이던 문제를 없앴습니다(`시작일` 이 반쯤 잘려 보였습니다).
 * - `오늘 · 내일 · 모레` 빠른 선택 + 달력(일~토, 앞뒤 달 이동).
 * - 고른 날짜는 창을 열 때의 값(없으면 오늘)이고, `선택` 을 누르면 확정됩니다.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodoDateDialog(
    title: String,
    initial: LocalDate?,
    today: LocalDate = LocalDate.now(),
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    var picked by remember(initial, today) { mutableStateOf(initial ?: today) }
    var month by remember(initial, today) { mutableStateOf(YearMonth.from(initial ?: today)) }

    fun choose(date: LocalDate) {
        picked = date
        month = YearMonth.from(date)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "날짜를 골라 주세요",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickDay("오늘", today, picked, ::choose)
                    QuickDay("내일", today.plusDays(1), picked, ::choose)
                    QuickDay("모레", today.plusDays(2), picked, ::choose)
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = DueFormat.full(picked),
                    style = MaterialTheme.typography.bodyMedium.tnum(),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )

                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${month.year}년 ${month.monthValue}월",
                        style = MaterialTheme.typography.titleSmall.tnum(),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    MonthStep("‹") { month = month.minusMonths(1) }
                    MonthStep("›") { month = month.plusMonths(1) }
                }

                Row(Modifier.fillMaxWidth()) {
                    for (head in TodoCalendar.WEEKDAYS) {
                        Text(
                            text = head,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))

                for (row in TodoCalendar.rows(month)) {
                    Row(Modifier.fillMaxWidth()) {
                        for (cell in row) {
                            DayCell(
                                date = cell,
                                picked = picked,
                                today = today,
                                onPick = ::choose,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text("취소") }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = { onConfirm(picked) },
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("선택", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

/** `오늘 · 내일 · 모레` 빠른 선택 하나. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickDay(label: String, date: LocalDate, picked: LocalDate, onPick: (LocalDate) -> Unit) {
    FilterChip(
        selected = picked == date,
        onClick = { onPick(date) },
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = RoundedCornerShape(999.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

/** 앞뒤 달로 넘기는 작은 단추 — Material 아이콘 대신 글자라 어느 화면 크기에서도 잘리지 않는다. */
@Composable
private fun MonthStep(glyph: String, onClick: () -> Unit) {
    // v1.0.20 — 누르는 자리 32dp → 48dp(글자 크기는 그대로).
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Text(
            text = glyph,
            fontSize = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 달력 한 칸 — 날짜가 없으면 빈 칸, 고른 날은 강조색 동그라미, 오늘은 테두리.
 * 일요일은 빨강, 토요일은 파랑으로 칠해 한 주의 끝을 알아보게 한다.
 */
@Composable
private fun DayCell(
    date: LocalDate?,
    picked: LocalDate,
    today: LocalDate,
    onPick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // v1.0.20 — 보이는 동그라미 34dp 는 그대로 두고 누르는 자리만 44dp 로 넓힌다.
    Box(
        modifier = modifier.height(44.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (date == null) return@Box
        val selected = date == picked
        val isToday = date == today
        val weekend = TodoCalendar.column(date)
        val textColor = when {
            selected -> MaterialTheme.colorScheme.onPrimary
            isToday -> MaterialTheme.colorScheme.primary
            weekend == 0 -> MaterialTheme.colorScheme.error
            weekend == 6 -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.onSurface
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = { onPick(date) }),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        shape = CircleShape,
                    )
                    .then(
                        if (isToday && !selected) {
                            Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${date.dayOfMonth}",
                    style = MaterialTheme.typography.bodyMedium.tnum(),
                    fontWeight = if (selected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                    color = textColor,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
