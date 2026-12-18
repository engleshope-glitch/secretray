package com.gamelauncher.app.data

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Surface
import androidx.core.content.ContextCompat
import com.gamelauncher.app.core.options.DndMode
import com.gamelauncher.app.core.options.LaunchAction
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.snapshot.SettingsSnapshot
import com.gamelauncher.app.core.values.Conversions
import com.gamelauncher.app.service.CleanerAccessibilityService

/** 적용하지 못한 동작과 그 이유. */
data class BlockedAction(val action: LaunchAction, val reason: String)

/** 실행 시 적용 결과. */
data class ApplyReport(
    val applied: List<LaunchAction>,
    val blocked: List<BlockedAction>,
    val brightnessValue: Int? = null,
    val volumeIndex: Int? = null,
) {
    fun blockedReason(action: LaunchAction): String? = blocked.firstOrNull { it.action == action }?.reason
    val isClean: Boolean get() = blocked.isEmpty()
}

/** 복원 결과. */
data class RestoreReport(
    val restored: List<String>,
    val failed: List<String>,
) {
    val isClean: Boolean get() = failed.isEmpty()
}

/**
 * 방해 금지·밝기·음량·회전을 실제 시스템에 적용하고 되돌린다.
 * 권한이 없으면 예외를 밖으로 던지지 않고 "적용 못 함 + 이유"로 돌려준다.
 */
class SystemSettingsController(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager = appContext.getSystemService(NotificationManager::class.java)
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val resolver = appContext.contentResolver

    // ---------------------------------------------------------------- 권한 상태

    fun hasDndAccess(): Boolean =
        notificationManager?.isNotificationPolicyAccessGranted == true

    fun canWriteSettings(): Boolean = Settings.System.canWrite(appContext)

    fun canPostNotifications(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun isAccessibilityEnabled(): Boolean = CleanerAccessibilityService.isEnabled(appContext)

    // ---------------------------------------------------------------- 이동 화면

    fun dndSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun writeSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)
            .setData(Uri.parse("package:${appContext.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun accessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun appDetailsIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // ---------------------------------------------------------------- 스냅샷

    fun captureSnapshot(nowMillis: Long = System.currentTimeMillis()): SettingsSnapshot {
        val autoBrightness = Settings.System.getInt(
            resolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        val brightness = Settings.System.getInt(
            resolver,
            Settings.System.SCREEN_BRIGHTNESS,
            Conversions.percentToBrightness(50),
        )
        val autoRotate = Settings.System.getInt(
            resolver,
            Settings.System.ACCELEROMETER_ROTATION,
            1,
        ) == 1
        val userRotation = Settings.System.getInt(
            resolver,
            Settings.System.USER_ROTATION,
            Surface.ROTATION_0,
        )
        val volumeMax = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
        val volume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        return SettingsSnapshot(
            capturedAtMillis = nowMillis,
            interruptionFilter = notificationManager?.currentInterruptionFilter ?: 1,
            autoBrightness = autoBrightness,
            brightness = brightness.coerceIn(0, Conversions.BRIGHTNESS_MAX),
            mediaVolume = volume.coerceIn(0, volumeMax.coerceAtLeast(0)),
            mediaVolumeMax = volumeMax,
            autoRotate = autoRotate,
            userRotation = userRotation,
        )
    }

    // ---------------------------------------------------------------- 적용

    fun apply(options: LaunchOptions): ApplyReport {
        val safe = options.normalized()
        val applied = mutableListOf<LaunchAction>()
        val blocked = mutableListOf<BlockedAction>()
        var brightnessValue: Int? = null
        var volumeIndex: Int? = null

        if (safe.dndEnabled) {
            when {
                !hasDndAccess() -> blocked += BlockedAction(
                    LaunchAction.DND,
                    "방해 금지 접근 권한이 없어 적용하지 못했습니다.",
                )
                else -> try {
                    notificationManager?.setInterruptionFilter(dndFilter(safe.dndMode))
                    applied += LaunchAction.DND
                } catch (e: SecurityException) {
                    blocked += BlockedAction(LaunchAction.DND, "방해 금지 설정이 거부되었습니다.")
                }
            }
        }

        if (safe.brightnessEnabled) {
            val value = Conversions.percentToBrightness(safe.brightnessPercent)
            brightnessValue = value
            when {
                !canWriteSettings() -> blocked += BlockedAction(
                    LaunchAction.BRIGHTNESS,
                    "시스템 설정 쓰기 권한이 없어 밝기를 바꾸지 못했습니다.",
                )
                else -> try {
                    Settings.System.putInt(
                        resolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                    )
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value)
                    applied += LaunchAction.BRIGHTNESS
                } catch (e: SecurityException) {
                    blocked += BlockedAction(LaunchAction.BRIGHTNESS, "밝기 변경이 거부되었습니다.")
                }
            }
        }

        if (safe.volumeEnabled) {
            val max = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
            val index = Conversions.percentToVolumeIndex(safe.volumePercent, max)
            volumeIndex = index
            when {
                audioManager == null || max <= 0 -> blocked += BlockedAction(
                    LaunchAction.VOLUME,
                    "이 기기에서 미디어 음량을 읽지 못했습니다.",
                )
                else -> try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0)
                    applied += LaunchAction.VOLUME
                } catch (e: SecurityException) {
                    blocked += BlockedAction(LaunchAction.VOLUME, "음량 변경이 거부되었습니다.")
                }
            }
        }

        if (safe.rotationEnabled) {
            when {
                !canWriteSettings() -> blocked += BlockedAction(
                    LaunchAction.ROTATION,
                    "시스템 설정 쓰기 권한이 없어 회전을 고정하지 못했습니다.",
                )
                else -> try {
                    Settings.System.putInt(
                        resolver,
                        Settings.System.ACCELEROMETER_ROTATION,
                        if (safe.rotationMode.lockRotation) 0 else 1,
                    )
                    if (safe.rotationMode.lockRotation) {
                        Settings.System.putInt(
                            resolver,
                            Settings.System.USER_ROTATION,
                            safe.rotationMode.userRotation,
                        )
                    }
                    applied += LaunchAction.ROTATION
                } catch (e: SecurityException) {
                    blocked += BlockedAction(LaunchAction.ROTATION, "회전 고정이 거부되었습니다.")
                }
            }
        }

        return ApplyReport(applied, blocked, brightnessValue, volumeIndex)
    }

    // ---------------------------------------------------------------- 복원

    /** 방해 금지 강도(프로필의 [DndMode])를 안드로이드 필터 값으로 바꿉니다. */
    private fun dndFilter(mode: DndMode): Int = when (mode) {
        DndMode.PRIORITY -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        DndMode.TOTAL_SILENCE -> NotificationManager.INTERRUPTION_FILTER_NONE
        // INTERRUPTION_FILTER_ALARMS 는 API 28 부터 있습니다. 그 아래에서는 우선 순위 알림으로 대신합니다.
        DndMode.ALARMS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            NotificationManager.INTERRUPTION_FILTER_ALARMS
        } else {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        }
    }

    fun restore(snapshot: SettingsSnapshot): RestoreReport {
        val restored = mutableListOf<String>()
        val failed = mutableListOf<String>()

        // 방해 금지
        if (hasDndAccess()) {
            try {
                notificationManager?.setInterruptionFilter(snapshot.interruptionFilter)
                restored += "방해 금지"
            } catch (e: SecurityException) {
                failed += "방해 금지"
            }
        } else {
            failed += "방해 금지"
        }

        // 밝기(모드 + 값)
        if (canWriteSettings()) {
            try {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    if (snapshot.autoBrightness) {
                        Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                    } else {
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    },
                )
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    snapshot.brightness.coerceIn(0, Conversions.BRIGHTNESS_MAX),
                )
                restored += "밝기"
            } catch (e: SecurityException) {
                failed += "밝기"
            }
        } else {
            failed += "밝기"
        }

        // 미디어 음량
        try {
            audioManager?.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                snapshot.mediaVolume.coerceIn(0, snapshot.mediaVolumeMax.coerceAtLeast(0)),
                0,
            )
            if (audioManager != null) restored += "음량" else failed += "음량"
        } catch (e: SecurityException) {
            failed += "음량"
        }

        // 화면 회전
        if (canWriteSettings()) {
            try {
                Settings.System.putInt(
                    resolver,
                    Settings.System.ACCELEROMETER_ROTATION,
                    if (snapshot.autoRotate) 1 else 0,
                )
                if (!snapshot.autoRotate) {
                    Settings.System.putInt(
                        resolver,
                        Settings.System.USER_ROTATION,
                        snapshot.userRotation,
                    )
                }
                restored += "화면 회전"
            } catch (e: SecurityException) {
                failed += "화면 회전"
            }
        } else {
            failed += "화면 회전"
        }

        return RestoreReport(restored, failed)
    }

    /** 세션(실행 후 복원 전) 상태를 정리한다. */
    fun clearSession(prefs: GameLauncherPrefs) {
        prefs.snapshot = null
        prefs.sessionActive = false
    }

    companion object {
        /** 접근성 서비스 컴포넌트 이름(안내 문구에 씀). */
        fun accessibilityComponent(context: Context): ComponentName =
            ComponentName(context, CleanerAccessibilityService::class.java)
    }
}
