package com.daedong.dispatchsms.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 업무용 문자 앱에 맞춘 차분한 청색 계열. */
private val LightColors = lightColorScheme(
    primary = Color(0xFF0F5C8C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDEEF8),
    onPrimaryContainer = Color(0xFF04283D),
    secondary = Color(0xFF4F6272),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8EEF3),
    onSecondaryContainer = Color(0xFF1B2730),
    tertiary = Color(0xFFB25E00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE3C2),
    onTertiaryContainer = Color(0xFF3A1D00),
    background = Color(0xFFFBFCFE),
    onBackground = Color(0xFF15191D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF15191D),
    surfaceVariant = Color(0xFFF1F4F7),
    onSurfaceVariant = Color(0xFF5A6772),
    surfaceContainerHigh = Color(0xFFF6F8FA),
    outline = Color(0xFF8A97A2),
    outlineVariant = Color(0xFFDFE5EB),
    error = Color(0xFFC0263C),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8ECBF0),
    onPrimary = Color(0xFF00344F),
    primaryContainer = Color(0xFF0B4A6E),
    onPrimaryContainer = Color(0xFFD3ECFA),
    secondary = Color(0xFFB9C7D4),
    onSecondary = Color(0xFF1B2730),
    secondaryContainer = Color(0xFF2A343D),
    onSecondaryContainer = Color(0xFFE3EAF0),
    tertiary = Color(0xFFF0B060),
    onTertiary = Color(0xFF3A1D00),
    tertiaryContainer = Color(0xFF5A3200),
    onTertiaryContainer = Color(0xFFFFE3C2),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE6EBEF),
    surface = Color(0xFF171C21),
    onSurface = Color(0xFFE6EBEF),
    surfaceVariant = Color(0xFF222A31),
    onSurfaceVariant = Color(0xFFA5B1BB),
    surfaceContainerHigh = Color(0xFF1D2329),
    outline = Color(0xFF7C8995),
    outlineVariant = Color(0xFF2E3740),
    error = Color(0xFFFF9AA6),
    onError = Color(0xFF4A0A16),
)

@Composable
fun DispatchTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content,
    )
}
