package com.calendarmanager.calendar.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calendarmanager.calendar.core.Categories

/**
 * 설정 → 일정 분류 관리 (v1.2.4).
 *
 * 목록·추가·수정·삭제·순서 이동은 탭 줄에서 여는 [CategoryManageBody] 와 **같은 몸통**이라
 * 두 화면의 규칙이 어긋나지 않는다. 여기서는 설정 화면의 카드 틀만 씌운다.
 */
@Composable
internal fun CategorySettingsSection(viewModel: CalendarViewModel) {
    SectionCard(
        title = "일정 분류",
        subtitle = "분류를 더하고 순서·이름·이모지·색을 고칩니다 (최대 ${Categories.MAX_CUSTOM}개)",
    ) {
        // 카드가 이미 안쪽 여백(18dp)을 주므로 몸통의 좌우 여백은 0.
        CategoryManageBody(viewModel = viewModel, horizontalPadding = 0.dp)
    }
}

/** 설정 화면의 카드 틀 — 설정 항목을 같은 모양으로 묶는다. */
@Composable
internal fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
