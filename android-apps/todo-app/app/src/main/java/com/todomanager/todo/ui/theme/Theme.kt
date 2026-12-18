package com.todomanager.todo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 담백한 목록형 화면에 맞춘 색.
 * - primary: 차분한 인디고(업무 배지·고정 표시)
 * - tertiary: 초록(개인 배지)
 */
private val LightColors = lightColorScheme(
    // 2026-12-18 디자인 1차 — 웹 일정수첩과 같은 인디고(#4F46E5)로 통일(보고서 ⑨).
    primary = Color(0xFF4F46E5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF5A5F72),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDEFF5),
    onSecondaryContainer = Color(0xFF2A2E3A),
    tertiary = Color(0xFF1B8A63),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDDF3E9),
    onTertiaryContainer = Color(0xFF073B29),
    background = Color(0xFFFCFCFD),
    onBackground = Color(0xFF1B1B1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFFF3F3F8),
    onSurfaceVariant = Color(0xFF6B6B78),
    surfaceContainerHigh = Color(0xFFF7F7FB),
    outline = Color(0xFF8E8E9A),
    outlineVariant = Color(0xFFE3E3EA),
    error = Color(0xFFC0263C),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFC3C7D6),
    onSecondary = Color(0xFF2A2E3A),
    secondaryContainer = Color(0xFF2C2F3A),
    onSecondaryContainer = Color(0xFFE3E6F0),
    tertiary = Color(0xFF7FD6B4),
    onTertiary = Color(0xFF073B29),
    tertiaryContainer = Color(0xFF1B4B39),
    onTertiaryContainer = Color(0xFFDDF3E9),
    background = Color(0xFF121216),
    onBackground = Color(0xFFF0F0F4),
    surface = Color(0xFF1A1A20),
    onSurface = Color(0xFFF0F0F4),
    surfaceVariant = Color(0xFF24242B),
    onSurfaceVariant = Color(0xFFA0A0AC),
    surfaceContainerHigh = Color(0xFF202027),
    outline = Color(0xFF8A8A96),
    outlineVariant = Color(0xFF2E2E36),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF4A0A16),
)

@Composable
fun TodoTheme(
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
