package com.couplediary.ourtwo.widget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.couplediary.ourtwo.MainActivity
import com.couplediary.ourtwo.R

/**
 * 홈 화면 **월간 달력 위젯**을 길게 눌러 `설정` 을 누르면 열리는 화면 (v1.1.5).
 *
 * `appwidget-provider` XML(`month_widget_info.xml`)의 `android:configure` 가 이 액티비티를 가리키고,
 * `android:widgetFeatures="reconfigurable"` 이 붙어 있어 삼성 One UI·Android 9+ 런처는 위젯을 길게 눌렀을 때
 * **`설정`** 메뉴를 보여 준다. (월간 위젯을 처음 추가할 때도 이 화면이 열린다 — 바로 앱의 위젯 설정 카드로 데려간다.)
 *
 * 이 액티비티는 화면을 그리지 않는다(투명 테마). 앱([MainActivity])을 열어 `⚙ 설정` 의 해당 위젯 카드로
 * 스크롤한 뒤 곧바로 끝나며, 새 위젯이면 `RESULT_OK` + 위젯 id 로 돌려줘 정상적으로 추가되게 한다.
 *
 * v1.1.19 — **D-day 위젯**은 더 이상 이 화면으로 가지 않고 [DdayPickerConfigureActivity] 로 간다.
 * (새 위젯을 놓자마자 전체 설정 화면으로 들어가 나오기 불편했던 것을 고르는 창만 띄우도록 바꿨다.)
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

/**
 * v1.1.19 — **D-day 위젯**(4×2 · 1×1)을 홈 화면에 놓을 때와 길게 눌러 `설정` 할 때 뜨는 간단한 선택 화면.
 *
 * v1.1.18 까지는 새 위젯을 놓으면 곧바로 앱의 전체 위젯 설정 화면(꾸미기 카드)으로 들어갔다 —
 * 나가기도 불편하고, 위젯마다 다른 D-day 를 띄울 수도 없었다. 이제는 이렇게 동작한다.
 *  - D-day 가 **0개**(또는 아직 사본 없음): 아무것도 묻지 않고 바로 위젯을 놓는다(위젯이 안내를 그린다).
 *  - D-day 가 **1개**: 묻지 않고 바로 그 D-day 로 그려 준다.
 *  - D-day 가 **여러 개**: 어떤 D-day 를 띄울지 **간단한 목록**만 띄우고, 고르면 바로
 *    `RESULT_OK` + 위젯 업데이트로 끝나 홈 화면으로 돌아간다.
 *
 * 고른 D-day 는 그 위젯 id 에만 저장한다([CouplePrefs.setDdayPick]) — 4×2 위젯과 1×1 위젯이
 * 서로 다른 D-day 를 보여 줄 수 있고, 길게 눌러 `설정` 으로 언제든 바꿀 수 있다.
 * 꾸미기(파스텔·투명도·글자 크기·테마·글자색)는 앱 ⚙ 설정의 `🎯 홈 화면 D-day 위젯` 카드에서 한다.
 */
abstract class DdayPickerConfigureActivity : Activity() {

    private var dialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            // 위젯 id 가 없으면 붙일 수 없다 — 조용히 끝낸다(설정 화면으로 끌고 가지 않는다).
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val app = applicationContext
        val plan = WidgetDdayPlan.pickPlan(CouplePrefs(app).snapshot(), WidgetDates.today())
        when (plan.prompt) {
            // 고를 것이 없거나 하나뿐 — 화면 없이 바로 위젯을 놓는다.
            DdayPickPrompt.NONE,
            DdayPickPrompt.SINGLE,
            -> finishPicked(id, saveId = null)

            DdayPickPrompt.MULTI -> showPicker(id, plan.choices)
        }
    }

    /** 여러 개면 이 목록만 띄운다 — 고르면 저장·업데이트 후 곧바로 홈 화면으로. */
    private fun showPicker(appWidgetId: Int, choices: List<DdayItem>) {
        val prefs = CouplePrefs(applicationContext)
        val current = prefs.ddayPick(appWidgetId) ?: prefs.ddayStyle().pick
        val labels = choices.map { WidgetDdayPlan.pickerLine(it, it.id == current) }.toTypedArray()
        dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.widget_dday_picker_title)
            .setItems(labels) { _, which ->
                val picked = choices.getOrNull(which)
                if (picked != null) finishPicked(appWidgetId, picked.id) else cancelPicked()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> cancelPicked() }
            .setOnCancelListener { cancelPicked() }
            .create()
            .also { it.show() }
    }

    /** 고른 D-day 를 이 위젯 기억에 저장하고 위젯을 바로 다시 그린 뒤 `RESULT_OK` 로 끝낸다. */
    private fun finishPicked(appWidgetId: Int, saveId: String?) {
        val app = applicationContext
        if (saveId != null) CouplePrefs(app).setDdayPick(appWidgetId, saveId)
        runCatching {
            DdayWidgetProvider.updateAll(app)
            DdayTinyWidgetProvider.updateAll(app)
        }.onFailure { Log.w(TAG, "D-day 위젯을 그리지 못했어요", it) }
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        close()
    }

    /** 취소하면 새 위젯은 놓이지 않고(런처가 회수), 이미 있던 위젯은 그대로 둔다. */
    private fun cancelPicked() {
        setResult(RESULT_CANCELED)
        close()
    }

    private fun close() {
        dialog?.dismiss()
        dialog = null
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        dialog = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "CoupleDdayPicker"
    }
}

/** D-day 위젯(4×2 · 1×1 로 줄일 수 있는 기존 위젯)의 선택 화면. */
class DdayWidgetConfigureActivity : DdayPickerConfigureActivity()

/** 1×1 전용 D-day 위젯의 선택 화면 — 같은 선택 창을 쓴다(기억은 위젯 id 별로 따로). */
class DdayTinyWidgetConfigureActivity : DdayPickerConfigureActivity()
