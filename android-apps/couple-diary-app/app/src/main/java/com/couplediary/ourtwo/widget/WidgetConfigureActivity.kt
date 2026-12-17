package com.couplediary.ourtwo.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.couplediary.ourtwo.MainActivity

/**
 * 홈 화면 위젯을 **길게 눌러 `설정`** 을 누르면 열리는 화면 (v1.1.5).
 *
 * 위젯마다 `appwidget-provider` XML(`month_widget_info.xml` · `dday_widget_info.xml`)의
 * `android:configure` 가 이 액티비티를 가리키고, `android:widgetFeatures="reconfigurable"` 이 붙어 있어
 * 삼성 One UI·Android 9+ 런처는 위젯을 길게 눌렀을 때 **`설정`** 메뉴를 보여 준다.
 * (위젯을 처음 추가할 때도 이 화면이 열린다 — 바로 앱의 위젯 설정 카드로 데려간다.)
 *
 * 이 액티비티는 화면을 그리지 않는다(투명 테마). 앱([MainActivity])을 열어 `⚙ 설정` 의 해당 위젯 카드로
 * 스크롤한 뒤 곧바로 끝나며, 새 위젯이면 `RESULT_OK` + 위젯 id 로 돌려줘 정상적으로 추가되게 한다.
 *
 * 위젯 종류는 액티비티를 둘로 나눠 정한다(설정 XML 마다 하나씩) — id 만으로는 새 위젯의 종류를
 * 알 수 없기 때문이다.
 */
abstract class WidgetConfigureActivity : Activity() {

    /** 어느 위젯의 설정으로 갈지 — [MainActivity.EXTRA_WIDGET_SETTINGS] 값. */
    protected abstract val section: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            // 위젯 id 가 없으면 설정 화면만 열어 준다(런처에 따라 붙지 않을 수 있다).
            openSettings()
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        // 새로 놓는 위젯이 설정 화면을 보는 동안에도 보이도록 지금 사본으로 한 번 그려 둔다.
        runCatching {
            if (section == MainActivity.WIDGET_SETTINGS_DDAY) {
                DdayWidgetProvider.updateAll(applicationContext)
                DdayTinyWidgetProvider.updateAll(applicationContext)
            } else {
                MonthWidgetProvider.updateAll(applicationContext)
            }
        }.onFailure { Log.w(TAG, "설정을 열며 위젯을 그리지 못했어요", it) }

        openSettings()
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        finish()
    }

    private fun openSettings() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MainActivity.EXTRA_WIDGET_SETTINGS, section)
                },
            )
        } catch (e: Exception) {
            Log.w(TAG, "설정 화면을 열지 못했어요", e)
        }
    }

    private companion object {
        const val TAG = "CoupleWidgetConfigure"
    }
}

/** 월간 달력 위젯의 `설정`. */
class MonthWidgetConfigureActivity : WidgetConfigureActivity() {
    override val section: String get() = MainActivity.WIDGET_SETTINGS_MONTH
}

/** D-day 위젯의 `설정`. */
class DdayWidgetConfigureActivity : WidgetConfigureActivity() {
    override val section: String get() = MainActivity.WIDGET_SETTINGS_DDAY
}

/** 1×1 전용 D-day 위젯의 `설정` — 같은 `🎯 홈 화면 D-day 위젯` 카드로 간다(모양·표시할 D-day 를 함께 쓴다). */
class DdayTinyWidgetConfigureActivity : WidgetConfigureActivity() {
    override val section: String get() = MainActivity.WIDGET_SETTINGS_DDAY
}
