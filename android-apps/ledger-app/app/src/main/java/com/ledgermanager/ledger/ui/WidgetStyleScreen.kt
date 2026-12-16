package com.ledgermanager.ledger.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledgermanager.ledger.core.WidgetStyle
import com.ledgermanager.ledger.core.WidgetTextColor
import com.ledgermanager.ledger.core.WidgetTextSize
import com.ledgermanager.ledger.core.WidgetTheme
import com.ledgermanager.ledger.core.WidgetTransparency
import com.ledgermanager.ledger.data.CardPrefs
import com.ledgermanager.ledger.widget.QuickEntryWidgetProvider
import com.ledgermanager.ledger.widget.WallpaperContrast

/**
 * 홈 화면 `＋ 빠른 기록` 위젯의 모양 설정 화면 (APK 전용).
 *
 * 가계부 웹앱 `⚙ 설정 › 🎨 위젯 설정`을 누르면 이 화면이 **바로** 열린다
 * (`MainActivity.Bridge.openWidgetStyleSettings` → `WidgetStyleActivity`).
 *
 * v1.0.8 — 예전에는 `⚡ 카드 알림 자동 입력 › ⚙ 알림 권한 · 자동 입력 설정` 화면([SettingsScreen]) 안에
 * 이 카드가 섞여 있어 찾기 어렵다는 지적을 받았다. 카드 알림 설정과 완전히 갈라 **독립된 메뉴**로 옮겼다.
 *
 * - 고른 값은 저장 즉시 [QuickEntryWidgetProvider.updateAll] 로 홈 화면 위젯에 반영된다.
 * - 미리보기는 위젯과 **같은 색 계산**([WidgetStyle])을 쓰므로 화면과 홈 화면이 어긋나지 않는다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetStyleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { CardPrefs(context) }
    var widgetStyle by remember { mutableStateOf(prefs.widgetStyle) }
    val scroll = rememberScrollState()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("위젯 설정", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Text("←", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "＋ 빠른 기록 위젯 모양",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "홈 화면의 ＋ 빠른 기록 위젯 모양입니다. 메모·할일·일정 위젯과 같은 바탕색을 써요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    StyleLabel("배경 투명도")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        WidgetTransparency.entries.forEachIndexed { index, item ->
                            SegmentedButton(
                                selected = widgetStyle.transparency == item,
                                onClick = {
                                    widgetStyle = widgetStyle.copy(transparency = item)
                                    applyWidgetStyle(context, prefs, widgetStyle)
                                },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = WidgetTransparency.entries.size,
                                ),
                                label = {
                                    Text(
                                        item.optionLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }

                    StyleLabel("배경 테마")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        WidgetTheme.entries.forEachIndexed { index, item ->
                            SegmentedButton(
                                selected = widgetStyle.theme == item,
                                onClick = {
                                    widgetStyle = widgetStyle.copy(theme = item)
                                    applyWidgetStyle(context, prefs, widgetStyle)
                                },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = WidgetTheme.entries.size,
                                ),
                                label = {
                                    Text(
                                        item.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        "시스템은 홈 화면이 라이트/다크일 때 그에 맞춰 그립니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    StyleLabel("글자/아이콘 색")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        WidgetTextColor.entries.forEachIndexed { index, item ->
                            SegmentedButton(
                                selected = widgetStyle.textColor == item,
                                onClick = {
                                    widgetStyle = widgetStyle.copy(textColor = item)
                                    applyWidgetStyle(context, prefs, widgetStyle)
                                },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = WidgetTextColor.entries.size,
                                ),
                                label = {
                                    Text(
                                        item.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        "자동은 배경 테마에 맞춰 읽기 좋은 색을 고릅니다. 투명(0%)이면 어두운 배경화면까지 보고 흰색/검정을 고릅니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        "미리보기 (예시)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    WidgetStylePreview(widgetStyle)
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("이렇게 적용돼요", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("• 고른 모양은 저장하는 즉시 홈 화면 위젯에 반영됩니다.", style = MaterialTheme.typography.bodySmall)
                    Text("• 위젯을 아직 안 올렸다면 홈 화면 빈 곳을 길게 눌러 위젯 › 가계부 › 빠른 기록을 골라 주세요.", style = MaterialTheme.typography.bodySmall)
                    Text("• 바탕색은 메모·할일·일정 위젯과 같아 홈 화면에서 한 벌처럼 보입니다.", style = MaterialTheme.typography.bodySmall)
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StyleLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * 고른 스타일을 저장하고 떠 있는 위젯을 바로 다시 그린다(홈 화면에 나가기 전에도 반영).
 */
private fun applyWidgetStyle(context: Context, prefs: CardPrefs, style: WidgetStyle) {
    prefs.widgetStyle = style
    QuickEntryWidgetProvider.updateAll(context)
}

/**
 * 지금 고른 위젯 스타일을 위젯과 **같은 색 계산**(`WidgetStyle`)으로 보여 주는 1×1 미리보기.
 *
 * - 투명(0%)이면 아래에 홈 화면 배경화면 예시를 깔고 **테두리도 그리지 않는다**(실제 위젯과 같다).
 * - `자동` 글자색은 위젯과 같은 [WallpaperContrast] 로 배경화면 밝기를 읽어 같은 색이 나온다.
 * - 글자 크기·여백은 위젯 레이아웃(`widget_quick_entry.xml`)과 같은 값(26sp / 11sp)을 쓴다.
 */
@Composable
private fun WidgetStylePreview(style: WidgetStyle) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val wallpaperDark = remember(context) { WallpaperContrast.isDarkWallpaper(context) }
    val fakeWallpaperDark = wallpaperDark ?: systemDark
    val shape = RoundedCornerShape(22.dp)
    val transparent = style.transparency == WidgetTransparency.TRANSPARENT
    val textColor = Color(style.textArgb(systemDark, wallpaperDark))

    Box(
        Modifier
            .size(96.dp)
            .clip(shape)
            .then(
                // 0% 면 아래 배경이 그대로 비친다 — 홈 화면 배경화면을 비슷하게 깔아 준다.
                if (transparent) {
                    Modifier.background(
                        Brush.linearGradient(
                            listOf(
                                if (fakeWallpaperDark) Color(0xFF2E3440) else Color(0xFFDCE3EC),
                                if (fakeWallpaperDark) Color(0xFF101318) else Color(0xFFF6FAFE),
                            ),
                        ),
                    )
                } else {
                    Modifier
                },
            )
            .background(Color(style.backgroundArgb(systemDark, wallpaperDark)), shape)
            .then(
                if (transparent) Modifier
                else Modifier.border(1.dp, Color(style.strokeArgb(systemDark, wallpaperDark)), shape),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "＋",
                color = textColor,
                fontSize = WidgetTextSize.PLUS_SP.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = (WidgetTextSize.PLUS_SP + 2).sp,
            )
            Text(
                text = "빠른 기록",
                color = textColor,
                fontSize = WidgetTextSize.LABEL_SP.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
