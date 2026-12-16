package com.gamelauncher.app.data

import android.app.ActivityManager
import android.content.Context
import com.gamelauncher.app.core.cleanup.CleanupPlanner
import com.gamelauncher.app.service.CleanerAccessibilityService

/** 정리 실행 결과. */
data class CleanupResult(
    val killedCount: Int,
    val keptCount: Int,
    val availableMemoryBefore: Long,
    val availableMemoryAfter: Long,
    val usedAccessibility: Boolean,
    val foregroundPackage: String?,
) {
    val freedBytes: Long get() = (availableMemoryAfter - availableMemoryBefore).coerceAtLeast(0L)
    val summary: String get() = CleanupPlanner.resultText(killedCount, keptCount)
}

/**
 * 백그라운드 앱 정리.
 * - 기본: KILL_BACKGROUND_PROCESSES 권한으로 제외 목록 외 실행 중 앱의 백그라운드 프로세스를 종료.
 * - 접근성 서비스가 켜져 있으면: 전경 앱을 읽어 대상 게임을 확실히 보호하고, 홈으로 나가
 *   사용자가 게임을 켜기 전 화면을 정리한다. (앱 강제 종료는 OS 가 허용하지 않아 하지 않는다.)
 */
class CleanupRunner(
    private val context: Context,
    private val catalog: AppCatalog = AppCatalog(context),
) {

    fun run(
        selfPackage: String,
        targetPackage: String?,
        userExcluded: Set<String>,
    ): CleanupResult {
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val before = availableMemory(activityManager)
        val launchable = catalog.launchablePackages().map { it.first }

        val candidates = CleanupPlanner.targets(
            installedLaunchable = launchable,
            selfPackage = selfPackage,
            targetGamePackage = targetPackage,
            userExcluded = userExcluded,
        )

        val accessibility = CleanerAccessibilityService.instance
        val foreground = accessibility?.foregroundPackage
        var killed = 0
        candidates.forEach { pkg ->
            // 접근성 서비스가 전경 앱을 알려 주면 그 앱은 건드리지 않는다(사용자가 보던 화면 보호).
            val isForegroundOther = foreground != null && foreground == pkg
            if (isForegroundOther) return@forEach
            try {
                activityManager?.killBackgroundProcesses(pkg)
                killed++
            } catch (e: SecurityException) {
                // 권한이 없으면 조용히 건너뛴다(정리 옵션은 부가 기능).
            }
        }

        // 정리 직후에는 메모리 회수가 늦게 반영되므로 잠깐 기다려 다시 읽는다.
        try {
            Thread.sleep(MEMORY_SETTLE_MILLIS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        val after = availableMemory(activityManager)

        return CleanupResult(
            killedCount = killed,
            keptCount = candidates.size - killed,
            availableMemoryBefore = before,
            availableMemoryAfter = after,
            usedAccessibility = accessibility != null,
            foregroundPackage = foreground,
        )
    }

    private fun availableMemory(manager: ActivityManager?): Long {
        if (manager == null) return 0L
        val info = ActivityManager.MemoryInfo()
        return try {
            manager.getMemoryInfo(info)
            info.availMem
        } catch (e: Exception) {
            0L
        }
    }

    private companion object {
        const val MEMORY_SETTLE_MILLIS = 350L
    }
}
