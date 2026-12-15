package com.picklechat.app.alarm

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * 새 메시지 점검 작업을 겁니다.
 *
 * 주기는 15분 — WorkManager 가 허용하는 최소값이라 이보다 자주는 안드로이드가 깨워 주지 않습니다.
 * 앱을 열어 둔 동안의 실시간 동기화는 웹앱이 직접 하므로, 이 작업은 앱 밖일 때만 의미가 있습니다.
 */
object MessageScheduler {

    const val WORK_NAME = "pickle_chat_message_check"

    /** 알림을 켜고 끌 때 부른다. [replace] 가 참이면 주기를 새로 잡는다. */
    fun schedule(context: Context, enabled: Boolean, replace: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<MessageCheckWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /** '지금 확인' — 실제 점검을 한 번 돌려 본다(새 글이 있으면 알림이 뜬다). */
    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<MessageCheckWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("$WORK_NAME-now", ExistingWorkPolicy.REPLACE, request)
    }
}
