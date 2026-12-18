package com.gamelauncher.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gamelauncher.app.core.game.GameSearch
import com.gamelauncher.app.core.game.InstalledGame
import com.gamelauncher.app.core.options.DndMode
import com.gamelauncher.app.core.options.FrameLimit
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.options.PerformanceMode
import com.gamelauncher.app.core.options.ResolutionMode
import com.gamelauncher.app.core.options.RotationMode
import com.gamelauncher.app.core.profile.GameProfile
import com.gamelauncher.app.core.snapshot.SettingsSnapshot
import com.gamelauncher.app.core.snapshot.SnapshotSummary
import com.gamelauncher.app.core.status.DeviceStatus
import com.gamelauncher.app.core.values.Formatters
import com.gamelauncher.app.ui.theme.AmberTertiary
import com.gamelauncher.app.ui.theme.DangerRed
import com.gamelauncher.app.ui.theme.MintPrimary
import com.gamelauncher.app.ui.theme.SkySecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameLauncherScreen(
    state: UiState,
    onRefresh: () -> Unit,
    onOptionsChange: ((LaunchOptions) -> LaunchOptions) -> Unit,
    onLaunch: () -> Unit,
    onRestore: () -> Unit,
    onSelectGame: (InstalledGame) -> Unit,
    onSelectProfile: (String) -> Unit,
    onRemoveProfile: (String) -> Unit,
    onRenameProfile: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleExcluded: (String) -> Unit,
    onAddWidget: (Boolean) -> Unit,
    onAddShortcut: () -> Unit,
    onOpenIntent: (android.content.Intent) -> Unit,
    onRequestNotifications: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showPicker by remember { mutableStateOf(false) }
    var showExcluded by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var pendingRemove by remember { mutableStateOf<String?>(null) }
    var bannerHidden by remember(state.snapshot?.capturedAtMillis) { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            onMessageShown()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Header(state = state, onOpenPicker = { showPicker = true })
            StatusCard(status = state.status, loading = state.loading, onRefresh = onRefresh)
            if (state.snapshot != null && !bannerHidden) {
                RestoreBanner(
                    snapshot = state.snapshot,
                    onRestore = onRestore,
                    onDismiss = { bannerHidden = true },
                )
            }
            ProfilesSection(
                state = state,
                onSelectProfile = onSelectProfile,
                onRename = { showRename = true },
                onRemove = { state.activeProfile?.packageName?.let { pendingRemove = it } },
                onAddGame = { showPicker = true },
            )
            LaunchPanel(state = state, onLaunch = onLaunch)
            OptionsSection(
                state = state,
                onOptionsChange = onOptionsChange,
                onOpenAccessibility = { onOpenIntent(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onManageExcluded = { showExcluded = true },
            )
            PermissionSection(
                state = state,
                onOpenIntent = onOpenIntent,
                onRequestNotifications = onRequestNotifications,
            )
            HomeScreenSection(onAddWidget = onAddWidget, onAddShortcut = onAddShortcut)
        }
    }

    if (showPicker) {
        GamePickerSheet(
            games = state.games,
            targetPackage = state.targetPackage,
            registered = state.profiles.map { it.packageName }.toSet(),
            onSelect = { game ->
                onSelectGame(game)
                showPicker = false
            },
            onToggleFavorite = onToggleFavorite,
            onDismiss = { showPicker = false },
        )
    }

    if (showExcluded) {
        ExcludedAppsDialog(
            games = state.games,
            excluded = state.excludedPackages,
            targetPackage = state.targetPackage,
            onToggle = onToggleExcluded,
            onDismiss = { showExcluded = false },
        )
    }

    if (showRename) {
        RenameProfileDialog(
            initial = state.activeProfile?.profileName ?: GameProfile.DEFAULT_PROFILE_NAME,
            onConfirm = { name ->
                onRenameProfile(name)
                showRename = false
            },
            onDismiss = { showRename = false },
        )
    }

    val removeTarget = pendingRemove
    if (removeTarget != null) {
        val targetProfile = state.profiles.firstOrNull { it.packageName == removeTarget }
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("프로필을 삭제할까요?", fontSize = 16.sp) },
            text = {
                Text(
                    "${targetProfile?.displayName ?: removeTarget} 프로필과 그 설정이 삭제됩니다.",
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveProfile(removeTarget)
                    pendingRemove = null
                }) { Text("삭제", color = DangerRed) }
            },
            dismissButton = { TextButton(onClick = { pendingRemove = null }) { Text("취소") } },
        )
    }
}

// ------------------------------------------------------------------ 머리말

@Composable
private fun Header(state: UiState, onOpenPicker: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "원터치 게임 런처",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "활성 프로필 · ${state.activeProfile?.displayName ?: state.targetLabel}",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onOpenPicker) { Text("게임 추가") }
    }
}

// ------------------------------------------------------------------ 기기 상태

@Composable
private fun StatusCard(status: DeviceStatus?, loading: Boolean, onRefresh: () -> Unit) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "기기 상태",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (status != null) {
                Text(
                    text = "${Formatters.clockTime(status.capturedAtMillis)} 기준",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "새로고침",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (status == null) {
            Text(
                text = if (loading) "기기 상태를 읽는 중…" else "기기 상태를 읽지 못했습니다.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            return@SectionCard
        }

        MetricRow(
            label = "배터리",
            value = "${status.batteryText} · ${status.temperatureText}",
            valueColor = when (status.heatLevel) {
                DeviceStatus.HeatLevel.HOT, DeviceStatus.HeatLevel.VERY_HOT -> DangerRed
                DeviceStatus.HeatLevel.WARM -> AmberTertiary
                else -> MaterialTheme.colorScheme.onSurface
            },
            hint = when (status.heatLevel) {
                DeviceStatus.HeatLevel.VERY_HOT -> "매우 뜨거움 · 게임 전 냉각 권장"
                DeviceStatus.HeatLevel.HOT -> "뜨거움"
                DeviceStatus.HeatLevel.WARM -> "조금 따뜻함"
                DeviceStatus.HeatLevel.NORMAL -> "정상 범위"
                DeviceStatus.HeatLevel.UNKNOWN -> "온도 정보 없음"
            },
        )

        MetricRow(
            label = "RAM",
            value = status.ramText,
            hint = "사용 ${status.ramUsedPercent}%",
            progress = status.ramUsedPercent,
        )

        MetricRow(
            label = "저장공간",
            value = status.storageText,
            hint = "사용 ${status.storageUsedPercent}%",
            progress = status.storageUsedPercent,
        )
    }
}

@Composable
private fun MetricRow(
    label: String,
    value: String,
    hint: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    progress: Int? = null,
) {
    Column(modifier = Modifier.padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(72.dp),
            )
            Text(
                text = value,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = valueColor,
                modifier = Modifier.weight(1f),
            )
            if (hint != null) {
                Text(
                    text = hint,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (progress != null) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
                color = if (progress >= 90) DangerRed else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------------ 복원 배너

@Composable
private fun RestoreBanner(
    snapshot: SettingsSnapshot,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "게임 실행 전 설정을 저장해 두었어요",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = SnapshotSummary.compact(snapshot),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Text(
                text = SnapshotSummary.capturedAtText(snapshot),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("닫기") }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onRestore) { Text("설정 복원", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ------------------------------------------------------------------ 게임 프로필

@Composable
private fun ProfilesSection(
    state: UiState,
    onSelectProfile: (String) -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
    onAddGame: () -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "게임 프로필",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "등록한 게임 ${state.profiles.size}개 · 게임마다 설정을 따로 저장합니다. 눌러서 전환하세요.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onAddGame) { Text("+ 게임 추가", fontSize = 12.sp) }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.profiles.forEach { profile ->
                FilterChip(
                    selected = profile.packageName == state.targetPackage,
                    onClick = { onSelectProfile(profile.packageName) },
                    label = { Text(profile.displayName, fontSize = 12.sp) },
                )
            }
        }
        val active = state.activeProfile
        if (active != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "이 프로필의 설정 · ${active.options.profileSummary()}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            active.options.recommendationSummary()?.let { recommended ->
                Text(
                    text = "권장 설정(게임 내에서 맞추기) · $recommended",
                    fontSize = 11.sp,
                    color = MintPrimary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "프로필 이름 · ${active.profileName}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRename) { Text("이름 바꾸기", fontSize = 12.sp) }
                TextButton(onClick = onRemove, enabled = state.profiles.size > 1) {
                    Text("프로필 삭제", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun RenameProfileDialog(
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("프로필 이름 바꾸기", fontSize = 16.sp) },
        text = {
            Column {
                Text(
                    text = "예: 고성능, 절전, 주말용",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(GameProfile.MAX_NAME_LENGTH) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        },
    )
}

// ------------------------------------------------------------------ 실행 버튼

@Composable
private fun LaunchPanel(state: UiState, onLaunch: () -> Unit) {
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            if (state.targetInstalled) MintPrimary else SkySecondary,
                            if (state.targetInstalled) SkySecondary else MintPrimary,
                        ),
                    ),
                )
                .clickable(enabled = !state.launching) { onLaunch() }
                .padding(horizontal = 20.dp, vertical = 22.dp),
        ) {
            Column {
                Text(
                    text = if (state.launching) "실행 준비 중…" else "▶  원터치 실행",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF06121A),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (state.targetInstalled) {
                        "${state.targetLabel} · ${state.options.profileSummary()}"
                    } else {
                        "${state.targetLabel} 이(가) 설치되어 있지 않습니다"
                    },
                    fontSize = 12.sp,
                    color = Color(0xFF06121A).copy(alpha = 0.8f),
                )
                val guide = state.options.launchGuide()
                if (state.targetInstalled && guide != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "권장 설정 · $guide",
                        fontSize = 11.sp,
                        color = Color(0xFF06121A).copy(alpha = 0.9f),
                    )
                }
                if (!state.targetInstalled) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "게임 선택에서 설치된 게임을 골라 주세요",
                        fontSize = 11.sp,
                        color = Color(0xFF06121A),
                    )
                }
            }
        }
        if (state.lastLaunchMillis > 0L) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "마지막 실행 · ${Formatters.clockTime(state.lastLaunchMillis)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ 옵션

@Composable
private fun OptionsSection(
    state: UiState,
    onOptionsChange: ((LaunchOptions) -> LaunchOptions) -> Unit,
    onOpenAccessibility: () -> Unit,
    onManageExcluded: () -> Unit,
) {
    val options = state.options
    SectionCard {
        Text(
            text = "실행 전 자동 적용",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "켠 항목만 실행할 때 한 번에 적용됩니다.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))

        OptionSwitchRow(
            title = "방해 금지 모드",
            subtitle = if (state.dndAccess) {
                if (options.dndEnabled) "실행 시 ${options.dndMode.label}" else "실행 시 알림을 정리합니다"
            } else {
                "권한이 필요합니다 · 아래 권한 안내 참고"
            },
            checked = options.dndEnabled,
            onCheckedChange = { checked -> onOptionsChange { it.copy(dndEnabled = checked) } },
        )
        if (options.dndEnabled) {
            ChoiceChipsRow(
                title = "방해 금지 강도",
                choices = DndMode.entries,
                selected = options.dndMode,
                label = { it.label },
                onSelect = { mode -> onOptionsChange { it.copy(dndMode = mode) } },
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        OptionSwitchRow(
            title = "화면 밝기 맞추기",
            subtitle = if (options.brightnessEnabled) {
                "자동 밝기를 끄고 ${options.brightnessPercent}% 로"
            } else {
                "꺼짐 · 현재 밝기 유지"
            },
            checked = options.brightnessEnabled,
            onCheckedChange = { checked -> onOptionsChange { it.copy(brightnessEnabled = checked) } },
        )
        if (options.brightnessEnabled) {
            PercentSlider(
                value = options.brightnessPercent,
                onChange = { percent -> onOptionsChange { it.copy(brightnessPercent = percent) } },
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        OptionSwitchRow(
            title = "미디어 음량 맞추기",
            subtitle = if (options.volumeEnabled) {
                if (options.volumePercent == 0) "무음(0%)" else "미디어 음량 ${options.volumePercent}%"
            } else {
                "꺼짐 · 현재 음량 유지"
            },
            checked = options.volumeEnabled,
            onCheckedChange = { checked -> onOptionsChange { it.copy(volumeEnabled = checked) } },
        )
        if (options.volumeEnabled) {
            PercentSlider(
                value = options.volumePercent,
                onChange = { percent -> onOptionsChange { it.copy(volumePercent = percent) } },
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        OptionSwitchRow(
            title = "화면 회전 고정",
            subtitle = if (options.rotationEnabled) options.rotationMode.label else "꺼짐 · 자동 회전 유지",
            checked = options.rotationEnabled,
            onCheckedChange = { checked -> onOptionsChange { it.copy(rotationEnabled = checked) } },
        )
        if (options.rotationEnabled) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RotationMode.entries.forEach { mode ->
                    FilterChip(
                        selected = options.rotationMode == mode,
                        onClick = { onOptionsChange { it.copy(rotationMode = mode) } },
                        label = { Text(mode.label, fontSize = 12.sp) },
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        OptionSwitchRow(
            title = "백그라운드 앱 정리",
            subtitle = if (options.cleanBackgroundEnabled) {
                "제외 ${state.excludedPackages.size}개 · 실행 전 정리"
            } else {
                "꺼짐 · 메모리를 건드리지 않음"
            },
            checked = options.cleanBackgroundEnabled,
            onCheckedChange = { checked -> onOptionsChange { it.copy(cleanBackgroundEnabled = checked) } },
        )
        if (options.cleanBackgroundEnabled) {
            if (!state.accessibilityEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "접근성 서비스를 켜면 전경 앱을 지키며 정리합니다(선택).",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenAccessibility) { Text("접근성 설정") }
                }
            } else {
                Text(
                    text = "접근성 서비스 연결됨 · 전경 앱은 건드리지 않습니다.",
                    fontSize = 11.sp,
                    color = MintPrimary,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "런처와 대상 게임은 항상 제외됩니다.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onManageExcluded) { Text("제외 앱 관리") }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        Text(
            text = "게임 권장 설정 (게임 내에서 맞추기)",
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "안드로이드는 다른 앱의 해상도·프레임·성능을 직접 바꿀 수 없습니다. 여기 저장한 값을 프로필과 실행 안내에 보여 줍니다.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChoiceChipsRow(
            title = "해상도",
            choices = ResolutionMode.entries,
            selected = options.resolution,
            label = { it.label },
            onSelect = { mode -> onOptionsChange { it.copy(resolution = mode) } },
        )
        ChoiceChipsRow(
            title = "프레임 상한",
            choices = FrameLimit.entries,
            selected = options.frameLimit,
            label = { it.label },
            onSelect = { limit -> onOptionsChange { it.copy(frameLimit = limit) } },
        )
        ChoiceChipsRow(
            title = "성능 모드",
            choices = PerformanceMode.entries,
            selected = options.performanceMode,
            label = { it.label },
            onSelect = { mode -> onOptionsChange { it.copy(performanceMode = mode) } },
        )
        OptionSwitchRow(
            title = "실행 시 권장 설정 안내",
            subtitle = if (options.showGuideOnLaunch) {
                "실행 메시지에 권장 설정을 함께 보여 줍니다"
            } else {
                "꺼짐 · 실행 메시지에 넣지 않습니다"
            },
            checked = options.showGuideOnLaunch,
            onCheckedChange = { checked -> onOptionsChange { it.copy(showGuideOnLaunch = checked) } },
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        OptionSwitchRow(
            title = "게임 종료 후 설정 복원",
            subtitle = if (options.restoreAfterGame) {
                if (state.notificationsGranted) {
                    "실행 중 알림의 [설정 복원] 또는 복귀 배너로 되돌립니다"
                } else {
                    "알림 권한이 없어 복귀 배너로만 되돌릴 수 있습니다"
                }
            } else {
                "꺼짐 · 실행 전 값을 저장하지 않습니다"
            },
            checked = options.restoreAfterGame,
            onCheckedChange = { checked -> onOptionsChange { it.copy(restoreAfterGame = checked) } },
        )
    }
}

@Composable
private fun <T> ChoiceChipsRow(
    title: String,
    choices: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = title,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            choices.forEach { choice ->
                FilterChip(
                    selected = choice == selected,
                    onClick = { onSelect(choice) },
                    label = { Text(label(choice), fontSize = 12.sp) },
                )
            }
        }
    }
}

@Composable
private fun OptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PercentSlider(value: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Slider(
            value = value.toFloat(),
            onValueChange = { raw -> onChange((raw / 5f).roundToInt() * 5) },
            valueRange = 0f..100f,
            steps = 19,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "$value%",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(48.dp),
        )
    }
}

// ------------------------------------------------------------------ 권한

@Composable
private fun PermissionSection(
    state: UiState,
    onOpenIntent: (android.content.Intent) -> Unit,
    onRequestNotifications: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    SectionCard {
        Text(
            text = "권한 상태",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "필요한 권한만 허용하면 됩니다. 허용하지 않은 항목은 적용 단계에서 조용히 건너뜁니다.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))

        PermissionRow(
            title = "방해 금지 접근",
            detail = "방해 금지 모드를 켜려면 필요",
            granted = state.dndAccess,
            actionLabel = "설정 열기",
            onAction = {
                onOpenIntent(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            },
        )
        PermissionRow(
            title = "시스템 설정 쓰기",
            detail = "밝기·화면 회전을 바꾸려면 필요",
            granted = state.writeSettings,
            actionLabel = "설정 열기",
            onAction = {
                onOpenIntent(
                    android.content.Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS)
                        .setData(android.net.Uri.parse("package:${context.packageName}")),
                )
            },
        )
        PermissionRow(
            title = "알림",
            detail = "실행 중 [설정 복원] 알림 표시",
            granted = state.notificationsGranted,
            actionLabel = "허용",
            onAction = onRequestNotifications,
        )
        PermissionRow(
            title = "접근성 서비스 (선택)",
            detail = "백그라운드 정리 보조 · 없어도 정리 가능",
            granted = state.accessibilityEnabled,
            actionLabel = "설정 열기",
            onAction = {
                onOpenIntent(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    detail: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (granted) MintPrimary else AmberTertiary),
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (granted) "허용됨" else detail,
                fontSize = 11.sp,
                color = if (granted) MintPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!granted) {
            TextButton(onClick = onAction) { Text(actionLabel, fontSize = 12.sp) }
        }
    }
}

// ------------------------------------------------------------------ 홈 화면

@Composable
private fun HomeScreenSection(onAddWidget: (Boolean) -> Unit, onAddShortcut: () -> Unit) {
    SectionCard {
        Text(
            text = "홈 화면에서 바로 실행",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "위젯이나 바로가기를 탭하면 설정 적용과 게임 실행이 한 번에 됩니다.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onAddWidget(false) }, modifier = Modifier.weight(1f)) {
                Text("1×1 위젯", fontSize = 12.sp)
            }
            OutlinedButton(onClick = { onAddWidget(true) }, modifier = Modifier.weight(1f)) {
                Text("2×1 위젯", fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onAddShortcut, modifier = Modifier.fillMaxWidth()) {
            Text("홈 화면 바로가기 추가", fontSize = 12.sp)
        }
    }
}

// ------------------------------------------------------------------ 게임 선택

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GamePickerSheet(
    games: List<InstalledGame>,
    targetPackage: String,
    registered: Set<String>,
    onSelect: (InstalledGame) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(games, query) { GameSearch.filter(games, query) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = "게임 추가 · 프로필 전환",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "설치된 실행 앱 ${games.size}개 · 앱을 탭하면 프로필을 추가하고 선택합니다(이미 있으면 전환). 별을 누르면 즐겨찾기에 남습니다",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("이름 또는 패키지명 검색", fontSize = 13.sp) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Column(modifier = Modifier.heightIn(max = 420.dp)) {
                if (filtered.isEmpty()) {
                    Text(
                        text = if (games.isEmpty()) {
                            "설치된 실행 앱 목록을 읽지 못했습니다. 잠시 후 새로고침해 주세요."
                        } else {
                            "검색 결과가 없습니다."
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                } else {
                    androidx.compose.foundation.lazy.LazyColumn {
                        items(filtered.size) { index ->
                            val game = filtered[index]
                            GamePickerRow(
                                game = game,
                                isTarget = game.packageName == targetPackage,
                                isRegistered = game.packageName in registered,
                                onSelect = { onSelect(game) },
                                onToggleFavorite = { onToggleFavorite(game.packageName) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GamePickerRow(
    game: InstalledGame,
    isTarget: Boolean,
    isRegistered: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = game.label,
                    fontSize = 14.sp,
                    fontWeight = if (isTarget) FontWeight.Bold else FontWeight.Normal,
                    color = if (isTarget) MintPrimary else MaterialTheme.colorScheme.onSurface,
                )
                if (isTarget) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "사용 중",
                        fontSize = 10.sp,
                        color = MintPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MintPrimary.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                } else if (isRegistered) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "등록됨",
                        fontSize = 10.sp,
                        color = SkySecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(SkySecondary.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = game.packageName,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (game.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = "즐겨찾기",
                tint = if (game.isFavorite) AmberTertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
}

// ------------------------------------------------------------------ 제외 앱

@Composable
private fun ExcludedAppsDialog(
    games: List<InstalledGame>,
    excluded: Set<String>,
    targetPackage: String,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("정리에서 제외할 앱", fontSize = 16.sp) },
        text = {
            Column {
                Text(
                    text = "체크한 앱은 백그라운드 정리에서 건너뜁니다. 런처와 대상 게임은 항상 제외됩니다.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Column(modifier = Modifier.heightIn(max = 360.dp)) {
                    androidx.compose.foundation.lazy.LazyColumn {
                        items(games.size) { index ->
                            val game = games[index]
                            val isProtected = game.packageName == targetPackage
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isProtected) { onToggle(game.packageName) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isProtected || game.packageName in excluded,
                                    enabled = !isProtected,
                                    onCheckedChange = { onToggle(game.packageName) },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(game.label, fontSize = 13.sp)
                                    Text(
                                        text = if (isProtected) "대상 게임 · 항상 제외" else game.packageName,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
    )
}

// ------------------------------------------------------------------ 공통 카드

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) { content() }
    }
}
