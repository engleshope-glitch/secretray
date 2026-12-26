package com.couplediary.ddaywidget.widget

import android.content.Context
import android.util.Log

/**
 * 두 D-day 위젯(기본 4×2 · 1×1 초소형)이 **함께** 다시 그려지도록 묶는 곳.
 *
 * `↻` 를 어느 위젯에서 눌러도 서버(`couple_state`)에서 한 번만 받아 두 위젯을 함께 맞춘다.
 * (기존 우리 둘 앱과 달리 월간 달력 위젯은 이 초경량 앱에 넣지 않았다.)
 */
object WidgetRefresh {

    private const val TAG = "CoupleWidgetRefresh"

    /** `↻` 인텐트 액션 — 두 D-day 위젯이 같은 액션을 받는다. */
    const val ACTION_REFRESH = "com.couplediary.ddaywidget.action.WIDGET_REFRESH"

    fun updateAll(context: Context) {
        DdayWidgetProvider.updateAll(context)
        DdayTinyWidgetProvider.updateAll(context)
    }

    /** `↻` 직후 안내 — 제목 줄이 있는 기본 D-day 위젯을 "동기화 중…" 으로. */
    fun showSyncing(context: Context) {
        DdayWidgetProvider.showSyncing(context)
    }

    /**
     * 서버(`couple_state`)에서 최신 사본을 받아 두 위젯을 다시 그리고, 결과를 토스트로 알린다.
     * 네트워크를 타므로 리시버·액티비티의 작업 스레드에서 부른다.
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
