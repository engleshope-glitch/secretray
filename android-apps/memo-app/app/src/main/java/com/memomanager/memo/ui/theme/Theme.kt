package com.memomanager.memo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.memomanager.memo.core.MemoThemePalette

/**
 * 분류 칩·배지 대비 검증에 쓰는 색은 `core/MemoPalette.kt` 의 [MemoThemePalette] 와 같은 값이다(v1.1.4).
 */
private val Light = MemoThemePalette.light
private val Dark = MemoThemePalette.dark

/**
 * 담백한 목록형 화면에 맞춘 색.
 * - primary: 차분한 인디고(업무 배지·고정 표시)
 * - tertiary: 초록(개인 배지)
 */
private val LightColors = lightColorScheme(
    // 2026-12-18 디자인 1차 — 웹 일정수첩과 같은 인디고(#4F46E5)로 통일(보고서 ⑨).
    primary = Color(Light.primary),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(Light.primaryContainer),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF5A5F72),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDEFF5),
    onSecondaryContainer = Color(0xFF2A2E3A),
    tertiary = Color(Light.tertiary),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(Light.tertiaryContainer),
    onTertiaryContainer = Color(0xFF073B29),
    background = Color(0xFFFCFCFD),
    onBackground = Color(0xFF1B1B1F),
    surface = Color(Light.surface),
    onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(Light.surfaceVariant),
    onSurfaceVariant = Color(Light.onSurfaceVariant),
    surfaceContainerHigh = Color(0xFFF7F7FB),
    outline = Color(Light.outline),
    outlineVariant = Color(0xFFE3E3EA),
    error = Color(0xFFC0263C),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(Dark.primary),
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(Dark.primaryContainer),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFC3C7D6),
    onSecondary = Color(0xFF2A2E3A),
    secondaryContainer = Color(0xFF2C2F3A),
    onSecondaryContainer = Color(0xFFE3E6F0),
    tertiary = Color(Dark.tertiary),
    onTertiary = Color(0xFF073B29),
    tertiaryContainer = Color(Dark.tertiaryContainer),
    onTertiaryContainer = Color(0xFFDDF3E9),
    background = Color(0xFF121216),
    onBackground = Color(0xFFF0F0F4),
    surface = Color(Dark.surface),
    onSurface = Color(0xFFF0F0F4),
    surfaceVariant = Color(Dark.surfaceVariant),
    onSurfaceVariant = Color(Dark.onSurfaceVariant),
    surfaceContainerHigh = Color(0xFF202027),
    outline = Color(Dark.outline),
    outlineVariant = Color(0xFF2E2E36),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF4A0A16),
)

@Composable
fun MemoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
