package com.gamelauncher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.gamelauncher.app.data.LaunchCoordinator
import com.gamelauncher.app.data.toastShort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 위젯·바로가기가 여는 중간 화면(투명). 화면 없이 실행 순서만 처리하고 바로 사라진다.
 * 홈 화면 탭 한 번으로 "설정 적용 → 게임 실행"이 되도록 하는 통로다.
 */
class LaunchProxyActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            // 화면 회전 등으로 다시 만들어진 경우 중복 실행을 막는다.
            finish()
            return
        }
        val appContext = applicationContext
        lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                LaunchCoordinator(appContext).launchNow()
            }
            toastShort(outcome.message)
            finish()
        }
    }
}
