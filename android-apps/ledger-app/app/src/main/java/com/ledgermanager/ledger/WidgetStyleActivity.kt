package com.ledgermanager.ledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ledgermanager.ledger.ui.WidgetStyleScreen
import com.ledgermanager.ledger.ui.theme.LedgerTheme

/**
 * 가계부 웹앱 `⚙ 설정 › 🎨 위젯 설정`에서 **바로** 열리는 화면.
 *
 * v1.0.8 — 전에는 `⚡ 카드 알림 자동 입력`의 앱 설정([SettingsActivity]) 안에 위젯 스타일 카드가
 * 섞여 있어 찾기 어려웠다. 위젯 모양만 따로 다루는 독립 화면으로 갈랐다.
 */
class WidgetStyleActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            LedgerTheme {
                WidgetStyleScreen(onBack = { finish() })
            }
        }
    }
}
