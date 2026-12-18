package com.todomanager.todo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.todomanager.todo.core.TodoDue

/**
 * 기간 줄·`⏰` 칩이 함께 쓰는 **높이 34dp** 와 **작은 체크박스(16dp)** (v1.0.16).
 *
 * 김진현님 피드백(2026-12-17) `"체크박스 크기크고 하루종일 버튼 위치 정렬 안됐고"` 에 대한 수정입니다.
 * Material `Checkbox` 는 최소 터치 여백 48dp 를 스스로 두어 글자보다 크게 보이고 줄 높이를 밀어 올립니다.
 * 그래서 **보이는 네모는 16dp** 로 그리고, 누르는 자리는 [CHECK_TOUCH] 30dp 로 따로 두었습니다
 * (손가락에는 충분하고, 글자와의 간격은 [CHECK_GAP] 5dp 로 붙습니다).
 *
 * 기간 칩·`⏰` 칩이 **같은 높이([CHIP_HEIGHT])** 를 쓰므로 한 줄에 나란히 서도 위아래가 어긋나지 않습니다.
 */
internal val CHIP_HEIGHT = 40.dp   // v1.0.20 — 34dp → 40dp (터치 타깃 최소 40dp)

/** 체크박스를 누르는 자리(보이는 네모 16dp + 손가락 여유). */
internal val CHECK_TOUCH = 40.dp   // v1.0.20 — 30dp → 40dp (보이는 네모 16dp 는 그대로)

/** 체크박스와 글자 사이 간격. */
internal val CHECK_GAP = 5.dp

/** 보이는 네모의 한 변. */
private val CHECK_BOX = 16.dp

/**
 * 작은 체크박스 — 보이는 네모만 16dp 이고 누르는 자리는 [CHECK_TOUCH] 로 넓힌다.
 *
 * 체크 표시는 글자(`✓`)로 그린다(이미지 자원을 늘리지 않으려고). 색은 테마의 강조색·외곽선을 따른다.
 * [onClick] 을 주면 누를 수 있고, 없으면 표시만 한다.
 */
@Composable
internal fun CompactCheckBox(
    checked: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    Box(
        modifier = modifier
            .size(CHECK_TOUCH)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Checkbox, onClickLabel = onClickLabel, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(CHECK_BOX)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) accent else Color.Transparent)
                .border(
                    width = 1.5.dp,
                    color = if (checked) accent else outline.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(4.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Text(
                    text = "✓",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 11.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * 종료일의 **반복·알림** 칩 — 빠른 입력과 수정 시트가 **같은 모양·같은 높이**를 쓴다(v1.0.16).
 *
 * 아무것도 정하지 않았으면 `⏰ 반복 · 알림`, 정했으면 `⏰ 매일 · 08:30 알림` 처럼 요약한다
 * (요약 규칙은 [TodoDue.extraLabel]).
 */
@Composable
internal fun ExtrasChip(
    due: TodoDue,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (due.hasExtras) accent.copy(alpha = 0.10f) else Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (due.hasExtras) accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier.height(CHIP_HEIGHT),
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "⏰ " + due.extraLabel(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (due.hasExtras) FontWeight.SemiBold else FontWeight.Normal,
                color = if (due.hasExtras) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}
