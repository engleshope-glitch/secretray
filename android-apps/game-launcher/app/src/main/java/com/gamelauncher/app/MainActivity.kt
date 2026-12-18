package com.gamelauncher.app

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gamelauncher.app.ui.GameLauncherScreen
import com.gamelauncher.app.ui.GameLauncherViewModel
import com.gamelauncher.app.ui.theme.GameLauncherTheme

/**
 * 메인 화면.
 * Android 15(갤럭시 S25 울트라)에서도 상단 상태바·하단 내비게이션 바가 UI 를 가리지 않도록
 * edge-to-edge 를 쓰지 않고 시스템 창 안쪽에 내용을 배치한다.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: GameLauncherViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.postMessage(
            if (granted) "알림이 허용되었습니다. 실행 중 [설정 복원] 버튼이 표시됩니다."
            else "알림이 꺼져 있어 복원은 앱으로 돌아왔을 때 배너로 안내합니다.",
        )
        viewModel.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ① edge-to-edge 를 쓰지 않고, 내용을 시스템 바 안쪽에 맞춘다.
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = 0xFF0A0E13.toInt()
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            GameLauncherTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                GameLauncherScreen(
                    state = state,
                    onRefresh = viewModel::refresh,
                    onOptionsChange = viewModel::updateOptions,
                    onLaunch = viewModel::launchNow,
                    onRestore = viewModel::restoreNow,
                    onSelectGame = viewModel::selectGame,
                    onSelectProfile = viewModel::selectProfile,
                    onRemoveProfile = viewModel::removeProfile,
                    onRenameProfile = viewModel::renameProfile,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onToggleExcluded = viewModel::toggleExcluded,
                    onAddWidget = viewModel::requestWidget,
                    onAddShortcut = viewModel::requestShortcut,
                    onOpenIntent = { intent -> openSettingsIntent(intent) },
                    onRequestNotifications = ::requestNotificationPermission,
                    onMessageShown = viewModel::clearMessage,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 앱 진입/포그라운드 복귀 시 기기 상태와 권한 상태를 자동 갱신한다.
        viewModel.refresh()
    }

    private fun openSettingsIntent(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            viewModel.postMessage("해당 설정 화면을 열 수 없습니다. 설정 앱에서 직접 찾아 주세요.")
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.postMessage("이 안드로이드 버전은 알림 권한이 자동 허용됩니다.")
        }
    }
}
