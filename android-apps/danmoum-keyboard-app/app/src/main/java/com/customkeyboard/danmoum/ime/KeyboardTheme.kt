package com.customkeyboard.danmoum.ime

import android.graphics.Color
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset

/** 테마 프리셋이 실제로 쓰는 색 묶음 */
data class Palette(
    val background: Int,
    val keyBackground: Int,
    val keyPressed: Int,
    val keyText: Int,
    val subText: Int,
    val specialBackground: Int,
    val specialPressed: Int,
    val specialText: Int,
    val accent: Int,
    val accentText: Int,
    val toolbarBackground: Int,
    val toolbarText: Int,
    val toolbarButton: Int,
    val popupBackground: Int,
    val popupText: Int,
    val panelBackground: Int,
    val panelText: Int,
    val panelSubText: Int,
    val panelDivider: Int,
    val panelPressed: Int,
)

object KeyboardTheme {
    /**
     * v1.0.9: 설정과 시스템 라이트/다크 여부로 지금 적용할 프리셋을 결정한다.
     * '시스템 설정 따르기'가 켜져 있으면 시스템이 다크일 때 [KeyboardSettings.darkTheme],
     * 라이트일 때 [KeyboardSettings.lightTheme] 을 쓰고, 꺼져 있으면 수동 [KeyboardSettings.theme] 을 쓴다.
     */
    fun resolve(settings: KeyboardSettings, systemDark: Boolean): ThemePreset =
        if (settings.themeFollowSystem) {
            if (systemDark) settings.darkTheme else settings.lightTheme
        } else {
            settings.theme
        }

    fun palette(preset: ThemePreset): Palette = when (preset) {
        ThemePreset.LIGHT -> Palette(
            background = Color.parseColor("#F2F4F8"),
            keyBackground = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#D9E1F2"),
            keyText = Color.parseColor("#1B1F27"),
            subText = Color.parseColor("#8A93A3"),
            specialBackground = Color.parseColor("#E3E8F1"),
            specialPressed = Color.parseColor("#C7D2E6"),
            specialText = Color.parseColor("#333C4E"),
            accent = Color.parseColor("#4F6BFF"),
            accentText = Color.parseColor("#FFFFFF"),
            toolbarBackground = Color.parseColor("#E8ECF5"),
            toolbarText = Color.parseColor("#333C4E"),
            toolbarButton = Color.parseColor("#FFFFFF"),
            popupBackground = Color.parseColor("#2C3340"),
            popupText = Color.parseColor("#FFFFFF"),
            panelBackground = Color.parseColor("#FFFFFF"),
            panelText = Color.parseColor("#1B1F27"),
            panelSubText = Color.parseColor("#6D7686"),
            panelDivider = Color.parseColor("#E5E9F0"),
            panelPressed = Color.parseColor("#EAF0FF"),
        )

        ThemePreset.DARK -> Palette(
            background = Color.parseColor("#14171C"),
            keyBackground = Color.parseColor("#2A2F38"),
            keyPressed = Color.parseColor("#3F4859"),
            keyText = Color.parseColor("#F2F4F8"),
            subText = Color.parseColor("#8B95A7"),
            specialBackground = Color.parseColor("#1F242C"),
            specialPressed = Color.parseColor("#333C4A"),
            specialText = Color.parseColor("#C9D2E0"),
            accent = Color.parseColor("#7C93FF"),
            accentText = Color.parseColor("#0E1116"),
            toolbarBackground = Color.parseColor("#1A1F27"),
            toolbarText = Color.parseColor("#E6EAF2"),
            toolbarButton = Color.parseColor("#262C36"),
            popupBackground = Color.parseColor("#F2F5FA"),
            popupText = Color.parseColor("#1B1F27"),
            panelBackground = Color.parseColor("#1A1E25"),
            panelText = Color.parseColor("#F0F2F6"),
            panelSubText = Color.parseColor("#9AA4B5"),
            panelDivider = Color.parseColor("#2C333E"),
            panelPressed = Color.parseColor("#273040"),
        )

        ThemePreset.SOFT_INDIGO -> Palette(
            background = Color.parseColor("#EDEFFB"),
            keyBackground = Color.parseColor("#FFFFFF"),
            keyPressed = Color.parseColor("#D6DBFA"),
            keyText = Color.parseColor("#1E2350"),
            subText = Color.parseColor("#7E85B3"),
            specialBackground = Color.parseColor("#DCE1FA"),
            specialPressed = Color.parseColor("#C3CCF5"),
            specialText = Color.parseColor("#343C7C"),
            accent = Color.parseColor("#5B67E8"),
            accentText = Color.parseColor("#FFFFFF"),
            toolbarBackground = Color.parseColor("#E2E6FB"),
            toolbarText = Color.parseColor("#343C7C"),
            toolbarButton = Color.parseColor("#FFFFFF"),
            popupBackground = Color.parseColor("#3A45B5"),
            popupText = Color.parseColor("#FFFFFF"),
            panelBackground = Color.parseColor("#FFFFFF"),
            panelText = Color.parseColor("#1E2350"),
            panelSubText = Color.parseColor("#6C73A5"),
            panelDivider = Color.parseColor("#E3E6F8"),
            panelPressed = Color.parseColor("#EEF0FD"),
        )

        ThemePreset.DEEP_GREEN -> Palette(
            background = Color.parseColor("#10241E"),
            keyBackground = Color.parseColor("#1E3B31"),
            keyPressed = Color.parseColor("#2E5A4A"),
            keyText = Color.parseColor("#EAF5EF"),
            subText = Color.parseColor("#8FB2A4"),
            specialBackground = Color.parseColor("#163027"),
            specialPressed = Color.parseColor("#27503F"),
            specialText = Color.parseColor("#BCD8CB"),
            accent = Color.parseColor("#4CD08A"),
            accentText = Color.parseColor("#082018"),
            toolbarBackground = Color.parseColor("#0C1C17"),
            toolbarText = Color.parseColor("#D7EDE2"),
            toolbarButton = Color.parseColor("#1B362D"),
            popupBackground = Color.parseColor("#2E5A4A"),
            popupText = Color.parseColor("#FFFFFF"),
            panelBackground = Color.parseColor("#142C25"),
            panelText = Color.parseColor("#EAF5EF"),
            panelSubText = Color.parseColor("#93B4A6"),
            panelDivider = Color.parseColor("#24453A"),
            panelPressed = Color.parseColor("#1D3B32"),
        )

        ThemePreset.WARM_SAND -> Palette(
            background = Color.parseColor("#F6F1E9"),
            keyBackground = Color.parseColor("#FFFDF9"),
            keyPressed = Color.parseColor("#EBDFCF"),
            keyText = Color.parseColor("#3B3227"),
            subText = Color.parseColor("#9A8D7B"),
            specialBackground = Color.parseColor("#EDE4D6"),
            specialPressed = Color.parseColor("#DFD1BC"),
            specialText = Color.parseColor("#5C4D3A"),
            accent = Color.parseColor("#C98A4B"),
            accentText = Color.parseColor("#FFFFFF"),
            toolbarBackground = Color.parseColor("#EFE7DA"),
            toolbarText = Color.parseColor("#5C4D3A"),
            toolbarButton = Color.parseColor("#FFFDF9"),
            popupBackground = Color.parseColor("#6B563F"),
            popupText = Color.parseColor("#FFFFFF"),
            panelBackground = Color.parseColor("#FFFDF9"),
            panelText = Color.parseColor("#3B3227"),
            panelSubText = Color.parseColor("#8C7F6D"),
            panelDivider = Color.parseColor("#EEE6D8"),
            panelPressed = Color.parseColor("#F5EEE2"),
        )

        ThemePreset.MIDNIGHT -> Palette(
            background = Color.parseColor("#0E1626"),
            keyBackground = Color.parseColor("#1C2A44"),
            keyPressed = Color.parseColor("#2C4269"),
            keyText = Color.parseColor("#EAF1FF"),
            subText = Color.parseColor("#94A6C8"),
            specialBackground = Color.parseColor("#152036"),
            specialPressed = Color.parseColor("#24375A"),
            specialText = Color.parseColor("#B9C8E4"),
            accent = Color.parseColor("#62A8FF"),
            accentText = Color.parseColor("#06121F"),
            toolbarBackground = Color.parseColor("#0B1220"),
            toolbarText = Color.parseColor("#DCE6FA"),
            toolbarButton = Color.parseColor("#182640"),
            popupBackground = Color.parseColor("#2B4168"),
            popupText = Color.parseColor("#FFFFFF"),
            panelBackground = Color.parseColor("#132038"),
            panelText = Color.parseColor("#EAF1FF"),
            panelSubText = Color.parseColor("#94A6C8"),
            panelDivider = Color.parseColor("#223453"),
            panelPressed = Color.parseColor("#1B2D4C"),
        )
    }
}
