package com.gamelauncher.app.ui

import com.gamelauncher.app.core.game.DefaultGame
import com.gamelauncher.app.core.game.InstalledGame
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.snapshot.SettingsSnapshot
import com.gamelauncher.app.core.status.DeviceStatus

/** 화면이 그리는 데 필요한 모든 값. ViewModel 이 단일 소스로 관리한다. */
data class UiState(
    val loading: Boolean = true,
    val status: DeviceStatus? = null,
    val options: LaunchOptions = LaunchOptions.DEFAULT,
    val targetPackage: String = DefaultGame.PACKAGE,
    val targetLabel: String = DefaultGame.LABEL,
    val targetInstalled: Boolean = false,
    val games: List<InstalledGame> = emptyList(),
    val excludedPackages: Set<String> = emptySet(),
    val snapshot: SettingsSnapshot? = null,
    val sessionActive: Boolean = false,
    val dndAccess: Boolean = false,
    val writeSettings: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val notificationsGranted: Boolean = false,
    val launching: Boolean = false,
    val message: String? = null,
    val lastLaunchMillis: Long = 0L,
) {
    val usingAccessibilityOnly: Boolean
        get() = options.cleanBackgroundEnabled && !accessibilityEnabled
}
