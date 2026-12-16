package com.gamelauncher.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkScheme = darkColorScheme(
    primary = MintPrimary,
    onPrimary = MintOnPrimary,
    primaryContainer = MintContainer,
    onPrimaryContainer = MintOnContainer,
    secondary = SkySecondary,
    onSecondary = Color(0xFF10233F),
    secondaryContainer = SkyContainer,
    onSecondaryContainer = SkyOnContainer,
    tertiary = AmberTertiary,
    onTertiary = Color(0xFF3A2A0F),
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    error = DangerRed,
    onError = Color(0xFF3A0A0A),
    errorContainer = DangerContainer,
    onErrorContainer = DangerOnContainer,
    background = DeepBackground,
    onBackground = SoftText,
    surface = DeepSurface,
    onSurface = SoftText,
    surfaceVariant = DeepSurfaceHigh,
    onSurfaceVariant = MutedText,
    outline = DeepOutline,
    outlineVariant = DeepOutline,
)

/** 다크 모드 기반 테마(밝은 테마로 바뀌지 않는다). */
@Composable
fun GameLauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
