package com.couplediary.ddaywidget.widget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.couplediary.ddaywidget.R

/**
 * **D-day 위젯**(4×2 · 1×1)을 홈 화면에 놓을 때와 길게 눌러 `설정`(reconfigure) 할 때 뜨는 간단한 선택 화면.
 * (기존 우리 둘 앱 `DdayPickerConfigureActivity` 를 가져와, 서버 D-day 목록 불러오기를 더했다.)
 *
 *  - 화면을 열면 먼저 서버(`couple_state`)에서 **최신 D-day 목록을 한 번 받아** 사본을 갱신한다
 *    (로그인 세션이 있을 때만, 실패해도 마지막 사본으로 진행).
 *  - D-day 가 **0개**(또는 아직 사본 없음): 아무것도 묻지 않고 바로 위젯을 놓는다(위젯이 안내를 그린다).
 *  - D-day 가 **1개**: 묻지 않고 바로 그 D-day 로 그려 준다.
 *  - D-day 가 **여러 개**: 어떤 D-day 를 띄울지 **목록**을 띄우고, 고르면 바로 `RESULT_OK` +
 *    위젯 업데이트로 끝나 홈 화면으로 돌아간다.
 *
 * 고른 D-day 는 **그 위젯 id 에만** 저장한다([CouplePrefs.setDdayPick]) — 홈 화면에 여러 개를 놓아
 * 서로 다른 D-day 를 동시에 띄울 수 있고, 길게 눌러 `설정` 이나 앱 화면(`LoginActivity`)에서 언제든 바꿀 수 있다.
 * 고른 D-day 가 서버에서 지워지면 [WidgetDdayPlan.items] 가 자동으로 가장 가까운 D-day(핀 고정 우선)로 돌아간다.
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
            // 위젯 id 가 없으면 붙일 수 없다 — 조용히 끝낸다.
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val app = applicationContext
        val prefs = CouplePrefs(app)
        if (prefs.session() == null) {
            // 로그인 전이면 서버에 물을 수 없다 — 있는 사본으로 바로 고른다.
            decide(id)
            return
        }
        // 로그인 세션이 있으면 서버의 **최신 D-day 목록**을 먼저 받아 온다(목록이 바뀌었을 수 있으므로).
        // 네트워크를 타므로 작업 스레드에서 하고, 끝나면 화면 스레드에서 목록 창을 띄운다.
        Thread {
            runCatching { WidgetSync.pull(app) }
                .onFailure { Log.w(TAG, "D-day 목록을 새로 받지 못했어요", it) }
            runOnUiThread { if (!isFinishing && !isDestroyed) decide(id) }
        }.apply { name = "couple-dday-picker-sync"; isDaemon = true }.start()
    }

    /** 최신 사본(위젯에 고른 D-day 포함)으로 무엇을 물을지 정한다. */
    private fun decide(id: Int) {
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
