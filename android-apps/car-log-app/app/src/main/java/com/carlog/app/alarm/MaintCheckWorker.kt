package com.carlog.app.alarm

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.carlog.app.core.AlertSnapshotCodec
import com.carlog.app.core.MaintAlert
import java.time.LocalDate

/**
 * 하루에 한 번 도는 소모품 점검.
 *
 * 페이지가 마지막으로 넘겨 준 요약([AlertSnapshotCodec])을 읽어, 오늘 날짜와 마지막으로 알려진
 * 주행거리로 "교체 필요 / 임박" 을 다시 계산한다. 알릴 것이 있으면 알림을 띄우고, 같은 날
 * 두 번 울리지 않도록 날짜를 남긴다.
 */
class MaintCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AlertPrefs(applicationContext)
        val settings = prefs.settings()
        if (!settings.enabled) return Result.success()

        val snapshot = AlertSnapshotCodec.decode(prefs.snapshotText)
        if (snapshot.items.isEmpty()) return Result.success()

        val today = LocalDate.now()
        val report = MaintAlert.evaluate(snapshot.items, settings, today)
        if (report.isEmpty) return Result.success()

        val day = today.toString()
        if (prefs.lastNotifiedDay == day) return Result.success()

        if (MaintNotifier.post(applicationContext, report, settings)) {
            prefs.lastNotifiedDay = day
        }
        return Result.success()
    }

    companion object {
        const val TAG_NAME = "carlog-maint"
    }
}
