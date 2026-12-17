package com.daedong.dispatchsms.core

/**
 * 백업 권유 판단.
 *
 * 현장에서 쓰는 앱이라 JSON 내보내기를 잊기 쉽습니다. 그래서 내역이 쌓였는데
 * 마지막 내보내기가 오래됐으면(또는 한 번도 안 했으면) 화면에 짧게 권합니다.
 * 모두 기기 안에서만 계산합니다.
 */
object BackupReminder {

    /** 이 일수가 지나면 다시 백업하도록 권합니다. */
    const val NUDGE_DAYS = 7L

    private const val DAY_MILLIS = 24L * 60 * 60 * 1000

    /** 마지막 내보내기로부터 지난 날 수. 한 번도 내보낸 적이 없으면 null. */
    fun daysSince(lastBackupAt: Long, now: Long = System.currentTimeMillis()): Long? {
        if (lastBackupAt <= 0L) return null
        val diff = now - lastBackupAt
        if (diff <= 0L) return 0L
        return diff / DAY_MILLIS
    }

    /**
     * 지금 백업을 권할지.
     * 내역이 없으면 권하지 않습니다(잃을 것이 없음). 내역이 있는데 내보낸 적이 없거나
     * [NUDGE_DAYS] 일 이상 지났으면 권합니다.
     */
    fun shouldNudge(
        lastBackupAt: Long,
        historyCount: Int,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (historyCount <= 0) return false
        val days = daysSince(lastBackupAt, now) ?: return true
        return days >= NUDGE_DAYS
    }

    /** 화면에 넣을 한 줄 문구. 권할 때가 아니면 null. */
    fun message(
        lastBackupAt: Long,
        historyCount: Int,
        now: Long = System.currentTimeMillis(),
    ): String? {
        if (!shouldNudge(lastBackupAt, historyCount, now)) return null
        val days = daysSince(lastBackupAt, now)
            ?: return "내역 ${historyCount}건이 기기 안에만 있습니다. 한 번도 백업하지 않았어요."
        return when (days) {
            0L -> null
            1L -> "마지막 백업이 어제입니다. 내역 ${historyCount}건을 JSON으로 내보내 두세요."
            else -> "마지막 백업이 ${days}일 전입니다. 내역 ${historyCount}건을 JSON으로 내보내 두세요."
        }
    }
}
