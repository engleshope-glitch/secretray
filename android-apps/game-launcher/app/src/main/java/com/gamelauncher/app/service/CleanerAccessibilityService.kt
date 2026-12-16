package com.gamelauncher.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import com.gamelauncher.app.data.SystemSettingsController

/**
 * 백그라운드 정리 "보조" 서비스.
 *
 * 이 서비스는 앱을 강제로 종료하지 않는다(안드로이드가 허용하지 않음). 대신
 *  - 화면에 떠 있는 전경 앱 패키지를 읽어 정리 대상에서 확실히 제외하고,
 *  - 필요할 때 홈 화면으로 돌아가는 동작을 제공한다.
 * 사용자가 '백그라운드 앱 정리' 옵션을 켰을 때만 안내하며, 켜지 않아도 앱의 다른 기능은 모두 동작한다.
 */
class CleanerAccessibilityService : AccessibilityService() {

    @Volatile
    var foregroundPackage: String? = null
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val packageName = event.packageName?.toString() ?: return
        if (packageName == "com.android.systemui") return
        foregroundPackage = packageName
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** 홈 화면으로 나간다(게임 실행 직전 화면 정리용). */
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        @Volatile
        var instance: CleanerAccessibilityService? = null
            private set

        /**
         * 설정에 접근성 서비스가 켜져 있는지. 서비스가 아직 붙지 않았어도 사용 설정 여부는 알 수 있다.
         */
        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = ComponentName(context, CleanerAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val name = splitter.next()
                if (name.equals(expected.flattenToString(), ignoreCase = true) ||
                    name.equals(expected.flattenToShortString(), ignoreCase = true)
                ) {
                    return true
                }
            }
            return false
        }

        fun isRunning(): Boolean = instance != null

        fun accessibilityIntent(context: Context) = SystemSettingsController(context)
            .accessibilitySettingsIntent()
    }
}
