package com.ledgermanager.ledger.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 가계부 웹앱과 같은 파란 계열. */
private val LightColors = lightColorScheme(
    primary = Color(0xFF3182F6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE8F3FF),
    onPrimaryContainer = Color(0xFF0B3D8A),
    secondary = Color(0xFF4E5968),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDF0F3),
    onSecondaryContainer = Color(0xFF2A313B),
    tertiary = Color(0xFF0CA678),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF2F4F6),
    onBackground = Color(0xFF191F28),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF191F28),
    surfaceVariant = Color(0xFFF7F8FA),
    onSurfaceVariant = Color(0xFF4E5968),
    surfaceContainerHigh = Color(0xFFF7F8FA),
    outline = Color(0xFF8B95A1),
    outlineVariant = Color(0xFFE5E8EB),
    error = Color(0xFFF04452),
    onError = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4E9BFB),
    onPrimary = Color(0xFF06213F),
    primaryContainer = Color(0xFF152B45),
    onPrimaryContainer = Color(0xFFD6E7FF),
    secondary = Color(0xFFB0B8C1),
    onSecondary = Color(0xFF1B2027),
    secondaryContainer = Color(0xFF2C323B),
    onSecondaryContainer = Color(0xFFE3E8EF),
    tertiary = Color(0xFF3DD9A4),
    onTertiary = Color(0xFF04271C),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFF2F4F6),
    surface = Color(0xFF191C22),
    onSurface = Color(0xFFF2F4F6),
    surfaceVariant = Color(0xFF22262E),
    onSurfaceVariant = Color(0xFFB0B8C1),
    surfaceContainerHigh = Color(0xFF22262E),
    outline = Color(0xFF8B95A1),
    outlineVariant = Color(0xFF2C323B),
    error = Color(0xFFFF6B75),
    onError = Color(0xFF2A0509),
)

@Composable
fun LedgerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = Typography(),
        content = content,
    )
}
