package com.ledgermanager.ledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ledgermanager.ledger.ui.SettingsScreen
import com.ledgermanager.ledger.ui.theme.LedgerTheme

/**
 * 가계부 웹앱의 `⚙ 설정 › ⚡ 카드 알림 자동 입력 › ⚙ 알림 권한 · 자동 입력 설정`에서 열리는 화면.
 *
 * v1.0.8 — 위젯 모양 설정은 [WidgetStyleActivity] 로 완전히 빠졌다. 이 화면에는 카드 알림
 * 자동 입력에 관한 것만 남는다.
 */
class SettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            LedgerTheme {
                SettingsScreen(onBack = { finish() })
            }
        }
    }
}
