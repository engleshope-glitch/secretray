package com.gamelauncher.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gamelauncher.app.core.game.InstalledGame
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.data.AppCatalog
import com.gamelauncher.app.data.DeviceStatusReader
import com.gamelauncher.app.data.GameLauncherPrefs
import com.gamelauncher.app.data.HomeScreenHelper
import com.gamelauncher.app.data.LaunchCoordinator
import com.gamelauncher.app.data.SystemSettingsController
import com.gamelauncher.app.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GameLauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = GameLauncherPrefs(application)
    private val statusReader = DeviceStatusReader(application)
    private val settings = SystemSettingsController(application)
    private val catalog = AppCatalog(application)
    private val coordinator = LaunchCoordinator(application)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        HomeScreenHelper.refreshDynamicShortcut(application)
        refresh()
    }

    /** 진입·포그라운드 복귀·수동 새로고침 때 기기 상태를 다시 읽는다. */
    fun refresh() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                RunSnapshot(
                    status = statusReader.read(),
                    games = catalog.installedGames(prefs.favorites, prefs.targetPackage),
                    targetInstalled = catalog.isInstalled(prefs.targetPackage),
                )
            }
            _state.update {
                it.copy(
                    loading = false,
                    status = snapshot.status,
                    games = snapshot.games,
                    targetInstalled = snapshot.targetInstalled,
                    options = prefs.options,
                    targetPackage = prefs.targetPackage,
                    targetLabel = prefs.targetLabel,
                    excludedPackages = prefs.excludedPackages,
                    snapshot = prefs.snapshot,
                    sessionActive = prefs.sessionActive,
                    dndAccess = settings.hasDndAccess(),
                    writeSettings = settings.canWriteSettings(),
                    accessibilityEnabled = settings.isAccessibilityEnabled(),
                    notificationsGranted = settings.canPostNotifications(),
                    lastLaunchMillis = prefs.lastLaunchMillis,
                )
            }
        }
    }

    fun updateOptions(transform: (LaunchOptions) -> LaunchOptions) {
        val updated = transform(prefs.options).normalized()
        prefs.options = updated
        _state.update { it.copy(options = updated) }
    }

    fun selectGame(game: InstalledGame) {
        prefs.targetPackage = game.packageName
        prefs.targetLabel = game.label
        HomeScreenHelper.refreshDynamicShortcut(getApplication())
        WidgetUpdater.updateAll(getApplication())
        _state.update {
            it.copy(
                targetPackage = game.packageName,
                targetLabel = game.label,
                targetInstalled = true,
                message = "${game.label} 을(를) 실행 대상으로 정했습니다.",
            )
        }
        refresh()
    }

    fun toggleFavorite(packageName: String) {
        val favorites = prefs.favorites.toMutableSet()
        if (!favorites.add(packageName)) favorites.remove(packageName)
        prefs.favorites = favorites
        _state.update { it.copy(games = it.games.map { game -> game.copy(isFavorite = game.packageName in favorites) }) }
        refresh()
    }

    fun toggleExcluded(packageName: String) {
        val excluded = prefs.excludedPackages.toMutableSet()
        if (!excluded.add(packageName)) excluded.remove(packageName)
        prefs.excludedPackages = excluded
        _state.update { it.copy(excludedPackages = excluded) }
    }

    fun launchNow() {
        if (_state.value.launching) return
        _state.update { it.copy(launching = true) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { coordinator.launchNow() }
            _state.update { it.copy(launching = false, message = outcome.message) }
            refresh()
        }
    }

    fun restoreNow() {
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) { coordinator.restoreSettings() }
            val message = when {
                report.restored.isEmpty() && report.failed.isEmpty() -> "복원할 설정이 없습니다."
                report.isClean -> "실행 전 설정으로 되돌렸습니다."
                report.restored.isEmpty() -> "복원하지 못했습니다: ${report.failed.joinToString(" · ")}"
                else -> "일부 복원: ${report.restored.joinToString(" · ")} (실패: ${report.failed.joinToString(" · ")})"
            }
            _state.update { it.copy(message = message) }
            refresh()
        }
    }

    fun requestWidget(wide: Boolean) {
        val application = getApplication<Application>()
        val ok = HomeScreenHelper.requestWidgetPin(application, wide)
        _state.update {
            it.copy(
                message = if (ok) {
                    "홈 화면에 ${if (wide) "2×1" else "1×1"} 위젯을 추가할 수 있어요. 확인 창에서 추가를 눌러 주세요."
                } else {
                    "이 기기에서는 위젯 고정 창을 열 수 없습니다. 홈 화면을 길게 눌러 위젯 목록에서 추가해 주세요."
                },
            )
        }
    }

    fun requestShortcut() {
        val application = getApplication<Application>()
        val ok = HomeScreenHelper.requestShortcutPin(application)
        _state.update {
            it.copy(
                message = if (ok) {
                    "홈 화면에 바로가기를 추가할 수 있어요. 확인 창에서 추가를 눌러 주세요."
                } else {
                    "이 기기에서는 바로가기 고정을 지원하지 않습니다. 앱 아이콘을 길게 눌러 '원터치 실행'을 골라 주세요."
                },
            )
        }
    }

    fun postMessage(message: String) {
        _state.update { it.copy(message = message) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private data class RunSnapshot(
        val status: com.gamelauncher.app.core.status.DeviceStatus,
        val games: List<InstalledGame>,
        val targetInstalled: Boolean,
    )
}
