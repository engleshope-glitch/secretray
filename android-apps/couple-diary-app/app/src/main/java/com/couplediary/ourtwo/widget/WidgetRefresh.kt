package com.couplediary.ourtwo.widget

import android.content.Context
import android.util.Log

/**
 * 세 위젯(월간 달력 · D-day · 1×1 D-day)이 **함께** 다시 그려지도록 묶는 곳.
 *
 * 앱에서 D-day 나 일정을 고치면 브리지가 [CouplePrefs] 의 사본을 바꾸고 세 위젯을 한 번에 다시 그린다.
 * `↻` 도 어느 위젯에서 눌러도 서버에서 한 번만 받아 세 위젯을 함께 맞춘다.
 */
object WidgetRefresh {

    private const val TAG = "CoupleWidgetRefresh"

    /** `↻` 인텐트 액션 — 위젯들이 같은 액션을 받는다. */
    const val ACTION_REFRESH = "com.couplediary.ourtwo.action.WIDGET_REFRESH"

    fun updateAll(context: Context) {
        MonthWidgetProvider.updateAll(context)
        DdayWidgetProvider.updateAll(context)
        DdayTinyWidgetProvider.updateAll(context)
    }

    /** `↻` 직후 안내 — 제목 줄이 있는 위젯(월간·D-day)을 "동기화 중…" 으로. */
    fun showSyncing(context: Context) {
        MonthWidgetProvider.showSyncing(context)
        DdayWidgetProvider.showSyncing(context)
    }

    /**
     * 서버(`couple_state`)에서 최신 사본을 받아 세 위젯을 다시 그리고, 결과를 토스트로 알린다.
     * 네트워크를 타므로 리시버의 작업 스레드에서 부른다.
     */
    fun run(context: Context): WidgetSync.Result {
        showSyncing(context)
        val result = try {
            WidgetSync.pull(context)
        } catch (t: Throwable) {
            Log.w(TAG, "위젯 새로고침에 실패했어요", t)
            WidgetSync.Result(WidgetSync.Status.ERROR, "동기화하지 못했어요")
        }
        updateAll(context)
        WidgetSync.showMessage(context, result)
        return result
    }
}
