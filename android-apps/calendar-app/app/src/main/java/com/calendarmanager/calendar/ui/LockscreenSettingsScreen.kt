package com.calendarmanager.calendar.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.LockscreenBackground
import com.calendarmanager.calendar.core.LockscreenInput
import com.calendarmanager.calendar.core.LockscreenMode
import com.calendarmanager.calendar.core.LockscreenSettings
import com.calendarmanager.calendar.lockscreen.LockscreenManager
import com.calendarmanager.calendar.lockscreen.LockscreenRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 설정 → 잠금화면 배경 (v1.2.20).
 *
 * 화면 위쪽에서 바로 미리보기를 보며 카드 2 모드 · 위쪽 시계 여백 · 카드 진하기 · 배경 · 카드 4종을 고치고
 * `지금 잠금화면에 적용하기` 로 잠금화면 배경(`WallpaperManager.FLAG_LOCK`)만 바꾼다.
 * 미리보기와 실제 배경은 **같은 장면**(`LockscreenScene`)을 같은 렌더러로 그린다 — 보이는 그대로 적용된다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockscreenSettingsScreen(viewModel: CalendarViewModel, onBack: () -> Unit) {
    val settings by viewModel.lockscreenSettings.collectAsStateWithLifecycle()
    val events by viewModel.events.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val todos by viewModel.lockscreenTodos.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var applying by remember { mutableStateOf(false) }

    // 화면 비율(세로/가로) — 미리보기 상자를 실제 잠금화면과 같은 비율로.
    val ratio = remember {
        val (w, h) = LockscreenManager.screenSize(context)
        h.toFloat() / w.coerceAtLeast(1).toFloat()
    }

    // 실시간 미리보기 — 설정·일정·할 일이 바뀌면 잠깐(60ms) 모았다가 다시 그린다.
    val preview by produceState<ImageBitmap?>(null, settings, events, categories, todos) {
        delay(60)
        value = withContext(Dispatchers.Default) {
            runCatching {
                val pw = 540
                val ph = (pw * ratio).roundToInt().coerceAtLeast(1)
                val input = LockscreenInput(
                    todayKey = Dates.todayKey(),
                    events = events,
                    categories = categories,
                    todos = todos,
                    settings = settings,
                    width = pw,
                    height = ph,
                )
                LockscreenRenderer.render(context, input).asImageBitmap()
            }.getOrNull()
        }
    }

    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.setLockscreenSettings(
                settings.copy(background = LockscreenBackground.PHOTO, photoUri = uri.toString()),
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 22.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "뒤로",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = "잠금화면 배경",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 2.dp),
                )
            }

            // ① 미리보기 + 지금 적용하기
            SectionCard(
                title = "미리보기",
                subtitle = "지금 설정으로 만들어지는 잠금화면 배경 — 보이는 그대로 적용돼요",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xFF0B0C10),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        val boxModifier = Modifier
                            .width(188.dp)
                            .aspectRatio(1f / ratio)
                        val image = preview
                        if (image != null) {
                            Image(
                                bitmap = image,
                                contentDescription = "잠금화면 배경 미리보기",
                                contentScale = ContentScale.Fit,
                                modifier = boxModifier,
                            )
                        } else {
                            Box(boxModifier, contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "위쪽 빈 자리에는 잠금화면 시계가, 맨 아래에는 ‘밀어서 잠금해제’와 바로가기 아이콘이 놓여요. " +
                        "그 자리를 비워 두고 카드를 배치합니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        if (applying) return@Button
                        applying = true
                        scope.launch {
                            val message = viewModel.applyLockscreenNow()
                            applying = false
                            viewModel.notice(message)
                        }
                    },
                    enabled = !applying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Text(if (applying) "적용 중…" else "지금 잠금화면에 적용하기", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "• 잠금화면 배경만 바꿔요 — 홈 화면 배경은 그대로예요.\n" +
                        "• 적용한 뒤 잠금화면을 껐다 켜면 새 배경이 보여요.\n" +
                        "• 배경은 이 기기에서 그려요(사진·설정은 다른 기기로 넘어가지 않아요).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ② 자동 업데이트
            SectionCard(
                title = "자동 업데이트",
                subtitle = "일정·할 일이 바뀔 때와 매일 0시 1분에 다시 만들기",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("자동 업데이트", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "켜면 일정·할 일이 바뀐 뒤(할일관리 앱에서 바꾼 것도 동기화되면)와 매일 0시 1분에 " +
                                "잠금화면 배경을 다시 그려요. 정적 이미지 한 장이라 배터리·데이터를 거의 쓰지 않아요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = settings.autoUpdate,
                        onCheckedChange = { viewModel.setLockscreenSettings(settings.copy(autoUpdate = it)) },
                    )
                }
            }

            // ③ 카드 2 — 진행률 / 3개월 점 달력
            SectionCard(
                title = "두 번째 카드",
                subtitle = "연도 진행률 바 또는 3개월 점 달력 중 고르기",
            ) {
                val modes = LockscreenMode.entries
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = settings.mode == option,
                            onClick = { viewModel.setLockscreenSettings(settings.copy(mode = option)) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                            label = { Text(option.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "• 연도 진행률 바 — 2026 · 올해 몇 %가 지났는지와 남은 날\n" +
                        "• 3개월 점 달력 — 지난달 · 이번 달 · 다음 달 점 달력(오늘은 흰 테두리 원)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ④ 카드 켜기 / 끄기
            SectionCard(
                title = "표시할 카드",
                subtitle = "카드마다 켜고 끌 수 있어요 — 끈 카드는 배경에서 빠집니다",
            ) {
                CardToggle(
                    title = "D-Day 배너",
                    detail = "가장 가까운 기념일·중요 일정과 D-N / D-Day / D+N",
                    checked = settings.showDday,
                    onChange = { viewModel.setLockscreenSettings(settings.copy(showDday = it)) },
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                CardToggle(
                    title = "진행률 · 3개월 달력",
                    detail = "위에서 고른 두 번째 카드",
                    checked = settings.showProgress,
                    onChange = { viewModel.setLockscreenSettings(settings.copy(showProgress = it)) },
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                CardToggle(
                    title = "이번 주 일정 (일~토)",
                    detail = "이번 주 일정 — 반복 일정의 제외 날짜(exdates)도 그대로 따릅니다",
                    checked = settings.showWeek,
                    onChange = { viewModel.setLockscreenSettings(settings.copy(showWeek = it)) },
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                CardToggle(
                    title = "할 일 2×2 (아이젠하워)",
                    detail = "중요 × 급함 네 칸",
                    checked = settings.showTodos,
                    onChange = { viewModel.setLockscreenSettings(settings.copy(showTodos = it)) },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "할 일 카드는 할일관리 앱과 같은 문서의 할 일을 **읽기만** 합니다(이 앱이 고쳐 쓰지 않아요). " +
                        "따로 중요·긴급 표시가 없어서 **중요 = 📌 상단 고정한 할 일**, **급함 = 마감이 지났거나 모레까지 마감**으로 나눠요. " +
                        "끝난 할 일은 넣지 않습니다.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ⑤ 배경
            SectionCard(
                title = "배경",
                subtitle = "기본 다크 그라데이션 또는 갤러리 사진(어둡게 덮어 카드가 잘 읽히게)",
            ) {
                val bgs = LockscreenBackground.entries
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    bgs.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = settings.background == option,
                            onClick = {
                                if (option == LockscreenBackground.PHOTO && settings.photoUri.isBlank()) {
                                    // 아직 사진이 없으면 바로 사진 고르기 창을 연다.
                                    photoLauncher.launch(arrayOf("image/*"))
                                } else {
                                    viewModel.setLockscreenSettings(settings.copy(background = option))
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = bgs.size),
                            label = { Text(option.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
                if (settings.background == LockscreenBackground.PHOTO) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { photoLauncher.launch(arrayOf("image/*")) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text(if (settings.photoUri.isBlank()) "사진 고르기" else "사진 바꾸기") }
                        if (settings.photoUri.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    viewModel.setLockscreenSettings(
                                        settings.copy(background = LockscreenBackground.DARK, photoUri = ""),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("기본 다크로") }
                        }
                    }
                    Text(
                        text = if (settings.photoUri.isBlank()) {
                            "고른 사진이 없어 지금은 기본 다크로 그려요."
                        } else {
                            "고른 사진 위에 어두운 막을 씌워 카드·글자가 늘 읽히도록 해요. 사진은 이 기기에만 머물러요."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            // ⑥ 여백 · 진하기
            SectionCard(
                title = "여백 · 진하기",
                subtitle = "잠금화면 시계 자리와 카드 바탕 농도",
            ) {
                Text(
                    "위쪽 시계 여백 — ${settings.topMarginPct}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = settings.topMarginPct.toFloat(),
                    onValueChange = { viewModel.setLockscreenSettings(settings.copy(topMarginPct = it.roundToInt())) },
                    valueRange = LockscreenSettings.TOP_MIN.toFloat()..LockscreenSettings.TOP_MAX.toFloat(),
                )
                Text(
                    "갤럭시 One UI 잠금화면의 큰 시계 아래에 첫 카드가 오도록 맞춘 기본값은 34% 예요. " +
                        "시계가 카드와 겹치면 숫자를 올리고, 아래가 비면 내리세요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "카드 진하기 — ${settings.cardOpacityPct}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = settings.cardOpacityPct.toFloat(),
                    onValueChange = { viewModel.setLockscreenSettings(settings.copy(cardOpacityPct = it.roundToInt())) },
                    valueRange = LockscreenSettings.OPACITY_MIN.toFloat()..LockscreenSettings.OPACITY_MAX.toFloat(),
                )
                Text(
                    "값이 클수록 카드가 진해요. 사진 배경에서는 85~100%를 권해요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { viewModel.setLockscreenSettings(LockscreenSettings.DEFAULT.copy(autoUpdate = settings.autoUpdate)) },
                ) { Text("여백·진하기·카드 배치 기본값으로") }
            }

            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun CardToggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
