package com.gamelauncher.app.data

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.gamelauncher.app.core.options.LaunchAction
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.snapshot.SettingsSnapshot
import com.gamelauncher.app.core.values.Conversions

/** 원터치 실행 한 번의 결과(화면 안내 문구 포함). */
data class LaunchOutcome(
    val installed: Boolean,
    val started: Boolean,
    val targetLabel: String,
    val targetPackage: String,
    val snapshotCaptured: Boolean,
    val applied: List<LaunchAction>,
    val blocked: List<BlockedAction>,
    val cleanup: CleanupResult?,
    val message: String,
)

/**
 * 원터치 실행의 전체 순서를 담당한다.
 * ① (옵션) 백그라운드 정리 → ② 실행 직전 설정 스냅샷 저장 → ③ 켠 설정만 일괄 적용
 * → ④ 복원 알림 표시 → ⑤ 대상 게임 실행.
 * 앱 본체(MainActivity)와 위젯/바로가기(trampoline)가 같은 순서를 쓴다.
 */
class LaunchCoordinator(private val context: Context) {

    private val prefs = GameLauncherPrefs(context)
    private val settings = SystemSettingsController(context)
    private val catalog = AppCatalog(context)
    private val cleaner = CleanupRunner(context, catalog)
    private val notifier = RestoreNotifier(context)

    fun launchNow(settingOverrides: LaunchOptions? = null): LaunchOutcome {
        val profile = prefs.activeProfile()
        val options = (settingOverrides ?: profile.options).normalized()
        val targetPackage = profile.packageName
        val targetLabel = profile.label

        if (!catalog.isInstalled(targetPackage)) {
            return LaunchOutcome(
                installed = false,
                started = false,
                targetLabel = targetLabel,
                targetPackage = targetPackage,
                snapshotCaptured = false,
                applied = emptyList(),
                blocked = emptyList(),
                cleanup = null,
                message = "$targetLabel 이(가) 설치되어 있지 않습니다. 게임 선택에서 다른 앱을 골라 주세요.",
            )
        }

        // ① 백그라운드 앱 정리(켰을 때만)
        val cleanup = if (options.cleanBackgroundEnabled) {
            cleaner.run(
                selfPackage = context.packageName,
                targetPackage = targetPackage,
                userExcluded = prefs.excludedPackages,
            )
        } else {
            null
        }

        // ② 실행 직전 스냅샷
        val snapshot: SettingsSnapshot? = if (options.shouldCaptureSnapshot()) {
            settings.captureSnapshot().also {
                prefs.snapshot = it
                prefs.sessionActive = true
            }
        } else {
            prefs.snapshot = null
            prefs.sessionActive = false
            null
        }

        // ③ 켠 설정만 적용
        val report = settings.apply(options)

        // ④ 복원 알림
        if (snapshot != null) {
            notifier.show(snapshot, targetLabel)
        } else {
            notifier.cancel()
        }

        // ⑤ 게임 실행
        val intent = catalog.launchIntent(targetPackage)
        val started = if (intent != null) {
            try {
                context.startActivity(intent)
                prefs.lastLaunchMillis = System.currentTimeMillis()
                true
            } catch (e: Exception) {
                false
            }
        } else {
            false
        }

        return LaunchOutcome(
            installed = true,
            started = started,
            targetLabel = targetLabel,
            targetPackage = targetPackage,
            snapshotCaptured = snapshot != null,
            applied = report.applied,
            blocked = report.blocked,
            cleanup = cleanup,
            message = buildMessage(
                targetLabel = targetLabel,
                applied = report,
                options = options,
                cleanup = cleanup,
                started = started,
            ),
        )
    }

    /** 실행 전 값으로 되돌리고 저장된 스냅샷을 지운다. */
    fun restoreSettings(): RestoreReport {
        val snapshot = prefs.snapshot ?: return RestoreReport(emptyList(), listOf("저장된 스냅샷 없음"))
        val report = settings.restore(snapshot)
        prefs.snapshot = null
        prefs.sessionActive = false
        notifier.cancel()
        return report
    }

    private fun buildMessage(
        targetLabel: String,
        applied: ApplyReport,
        options: LaunchOptions,
        cleanup: CleanupResult?,
        started: Boolean,
    ): String {
        if (!started) return "$targetLabel 실행 화면을 열지 못했습니다."
        val parts = mutableListOf<String>()
        if (applied.applied.isNotEmpty()) {
            val detail = applied.applied.joinToString(" · ") { action ->
                when (action) {
                    LaunchAction.BRIGHTNESS ->
                        "밝기 ${options.brightnessPercent}%"
                    LaunchAction.VOLUME ->
                        "음량 ${options.volumePercent}%"
                    LaunchAction.ROTATION -> options.rotationMode.label
                    else -> action.label
                }
            }
            parts += detail
        } else if (cleanup == null) {
            parts += "설정 변경 없이 실행"
        }
        cleanup?.let { parts += it.summary }
        options.launchGuide()?.let { guide -> parts += "권장 $guide" }
        val head = "${targetLabel} 실행"
        val body = if (parts.isEmpty()) "" else " · " + parts.joinToString(" · ")
        val blockedNote = if (applied.blocked.isEmpty()) "" else
            " (미적용: ${applied.blocked.joinToString(", ") { it.action.label }})"
        return head + body + blockedNote
    }

    companion object {
        /** 배터리 잔량을 퍼센트로 보여 줄 때 쓰는 변환(화면 안내 공용). */
        fun brightnessPercentFor(value: Int): Int = Conversions.brightnessToPercent(value)
    }
}

/** 토스트로 결과를 짧게 알린다(액티비티·트램폴린 공용). */
fun Context.toastShort(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

/** 위젯/바로가기에서 넘어올 때 쓰는 실행 인텐트. */
fun launchProxyIntent(context: Context): Intent =
    Intent(context, com.gamelauncher.app.LaunchProxyActivity::class.java)
