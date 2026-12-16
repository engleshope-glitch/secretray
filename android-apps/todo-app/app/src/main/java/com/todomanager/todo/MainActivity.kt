package com.todomanager.todo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.todomanager.todo.ui.TodoApp
import com.todomanager.todo.ui.TodoViewModel
import com.todomanager.todo.ui.theme.TodoTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TodoViewModel by viewModels {
        TodoViewModel.Factory((application as TodoApplication).repository)
    }

    /** 안드로이드 13+ 알림 권한 요청 — 마감 알림을 띄우려면 필요하다(거절해도 앱은 그대로 쓴다). */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        askNotificationPermission()
        setContent {
            TodoTheme {
                TodoApp(viewModel)
            }
        }
    }

    /** 알림 권한이 없으면 한 번 물어본다(이미 정했으면 안드로이드가 다시 묻지 않는다). */
    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
