package com.ledgermanager.ledger.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ledgermanager.ledger.card.CardGateway
import com.ledgermanager.ledger.data.CardPrefs
import java.util.concurrent.TimeUnit

/**
 * 인터넷이 없거나 로그인이 잠시 끊겨 못 보낸 카드 알림을 다시 보낸다.
 * 네트워크가 연결되면 한 번, 실패하면 점점 간격을 늘려 다시 시도한다.
 */
class CardDrainWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = CardPrefs(applicationContext)
        if (!prefs.enabled) return Result.success()
        if (prefs.loadQueue().isEmpty()) return Result.success()
        val sent = try {
            CardGateway(prefs).drainQueue(prefs)
        } catch (t: Throwable) {
            0
        }
        val remaining = prefs.loadQueue().size
        return when {
            remaining == 0 -> Result.success()
            sent > 0 -> Result.success()
            else -> if (runAttemptCount >= MAX_ATTEMPTS) Result.success() else Result.retry()
        }
    }

    companion object {
        private const val MAX_ATTEMPTS = 8
    }
}

object CardDrainScheduler {

    private const val WORK_NAME = "ledger-card-drain"

    /** 대기열이 남았을 때 한 번 예약한다(이미 예약돼 있으면 그대로 둔다). */
    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<CardDrainWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }
}
