package com.gamelauncher.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gamelauncher.app.core.game.InstalledGame
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.profile.GameProfile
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
                val active = prefs.activeProfile()
                RunSnapshot(
                    status = statusReader.read(),
                    games = catalog.installedGames(prefs.favorites, active.packageName),
                    targetInstalled = catalog.isInstalled(active.packageName),
                    active = active,
                    profiles = prefs.profiles(),
                )
            }
            _state.update {
                it.copy(
                    loading = false,
                    status = snapshot.status,
                    games = snapshot.games,
                    targetInstalled = snapshot.targetInstalled,
                    options = snapshot.active.options,
                    profiles = snapshot.profiles,
                    targetPackage = snapshot.active.packageName,
                    targetLabel = snapshot.active.label,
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

    /** 활성 게임 프로필의 옵션을 바꾸고 저장한다. */
    fun updateOptions(transform: (LaunchOptions) -> LaunchOptions) {
        prefs.updateActiveOptions(transform)
        val active = prefs.activeProfile()
        _state.update {
            it.copy(
                options = active.options,
                profiles = prefs.profiles(),
            )
        }
    }

    /** 게임을 새로 등록하거나(없으면) 이미 있으면 그 프로필로 전환한다. */
    fun selectGame(game: InstalledGame) {
        val existing = prefs.profiles().firstOrNull { it.packageName == game.packageName }
        if (existing == null) {
            prefs.upsertProfile(
                GameProfile(
                    packageName = game.packageName,
                    label = game.label,
                    options = LaunchOptions.DEFAULT,
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
            prefs.setActive(game.packageName)
        } else {
            prefs.setActive(game.packageName)
        }
        HomeScreenHelper.refreshDynamicShortcut(getApplication())
        WidgetUpdater.updateAll(getApplication())
        _state.update {
            it.copy(
                targetPackage = game.packageName,
                targetLabel = game.label,
                targetInstalled = true,
                message = if (existing == null) {
                    "${game.label} 프로필을 추가하고 선택했습니다."
                } else {
                    "${game.label} 프로필로 전환했습니다."
                },
            )
        }
        refresh()
    }

    /** 이미 등록된 다른 게임의 프로필로 전환한다. */
    fun selectProfile(packageName: String) {
        val target = prefs.profiles().firstOrNull { it.packageName == packageName } ?: return
        if (packageName == prefs.activePackage) return
        prefs.setActive(packageName)
        HomeScreenHelper.refreshDynamicShortcut(getApplication())
        WidgetUpdater.updateAll(getApplication())
        _state.update {
            it.copy(message = "${target.displayName} 프로필로 전환했습니다.")
        }
        refresh()
    }

    /** 활성 프로필의 이름을 바꾼다(예: 기본 → 고성능). */
    fun renameProfile(name: String) {
        prefs.renameActiveProfile(name)
        val active = prefs.activeProfile()
        _state.update {
            it.copy(
                profiles = prefs.profiles(),
                message = "프로필 이름을 '${active.profileName}' 로 바꿨습니다.",
            )
        }
        refresh()
    }

    /** 등록한 프로필을 지운다. 마지막 하나는 지우지 않는다. */
    fun removeProfile(packageName: String) {
        val target = prefs.profiles().firstOrNull { it.packageName == packageName } ?: return
        val ok = prefs.removeProfile(packageName)
        if (!ok) {
            _state.update { it.copy(message = "프로필은 최소 1개는 남겨야 합니다.") }
            return
        }
        HomeScreenHelper.refreshDynamicShortcut(getApplication())
        WidgetUpdater.updateAll(getApplication())
        _state.update {
            it.copy(message = "${target.displayName} 프로필을 삭제했습니다.")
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
        val active: GameProfile,
        val profiles: List<GameProfile>,
    )
}
