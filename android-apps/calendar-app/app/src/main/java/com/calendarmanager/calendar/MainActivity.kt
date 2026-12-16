package com.calendarmanager.calendar

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.calendarmanager.calendar.core.LaunchTarget
import com.calendarmanager.calendar.core.StartRouting
import com.calendarmanager.calendar.ui.CalendarApp
import com.calendarmanager.calendar.ui.CalendarViewModel
import com.calendarmanager.calendar.ui.theme.CalendarTheme

/**
 * 앱의 유일한 액티비티.
 *
 * 첫 화면:
 * - 런처 아이콘으로 연 **일반 실행**이면 설정에 저장된 시작 화면(`목록`/`달력`)으로 연다.
 * - 위젯 날짜 칸·일정 알림처럼 목적지가 정해진 인텐트(콜드 스타트·`onNewIntent`)면
 *   그 목적지(날짜의 달력)를 먼저 보여 준다 — 시작 화면 설정을 쓰지 않는다.
 * - 위젯 `+`(v1.2.8)는 [EXTRA_ADD] 를 함께 보낸다 — 시작 화면 설정과 무관하게
 *   **새 일정 추가 시트**를 바로 연다(콜드 스타트·백그라운드 복귀 모두, 중복 실행은 ViewModel 이 막는다).
 */
class MainActivity : ComponentActivity() {

    private val viewModel: CalendarViewModel by viewModels {
        CalendarViewModel.Factory((application as CalendarApplication).repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 화면 회전 등으로 다시 만들어질 때는 액티비티의 인텐트가 런처 인텐트로 남아 있어도
        // 지금 보던 화면을 유지한다(ViewModel 이 탭을 들고 있다) — 첫 생성에만 목적지를 적용한다.
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            CalendarTheme {
                CalendarApp(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** 인텐트의 목적지를 화면으로 옮긴다. 목적지가 없으면 저장된 시작 화면으로 연다. */
    private fun handleIntent(intent: Intent?) {
        viewModel.applyLaunchTarget(launchTargetOf(intent))
    }

    private fun launchTargetOf(intent: Intent?): LaunchTarget = LaunchTarget(
        dateKey = intent?.getStringExtra(EXTRA_DATE),
        tab = intent?.getStringExtra(EXTRA_TAB),
        mainAction = intent?.action == StartRouting.ACTION_MAIN,
        addNow = intent?.getBooleanExtra(EXTRA_ADD, false) == true,
    )

    companion object {
        const val EXTRA_DATE = "com.calendarmanager.calendar.extra.DATE"
        const val EXTRA_TAB = "com.calendarmanager.calendar.extra.TAB"

        /** 위젯 `+` — 새 일정 추가 시트를 바로 연다(v1.2.8). 이름은 [StartRouting] 과 같은 값을 쓴다. */
        const val EXTRA_ADD = StartRouting.EXTRA_ADD
        const val TAB_CALENDAR = StartRouting.TAB_CALENDAR
        const val TAB_LIST = StartRouting.TAB_LIST
    }
}
