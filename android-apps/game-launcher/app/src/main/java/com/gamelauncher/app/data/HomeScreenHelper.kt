package com.gamelauncher.app.data

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import com.gamelauncher.app.LaunchProxyActivity
import com.gamelauncher.app.R
import com.gamelauncher.app.widget.BaseLaunchWidgetProvider
import com.gamelauncher.app.widget.LaunchWidgetProvider
import com.gamelauncher.app.widget.WideLaunchWidgetProvider

/**
 * 홈 화면 위젯 고정과 앱 바로가기(Pinned Shortcut).
 * 지원하지 않는 기기에서는 false 를 돌려 화면에서 안내 문구를 보여 준다.
 */
object HomeScreenHelper {

    fun requestWidgetPin(context: Context, wide: Boolean): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(
            context,
            if (wide) WideLaunchWidgetProvider::class.java else LaunchWidgetProvider::class.java,
        )
        return try {
            manager.requestPinAppWidget(provider, null, null)
        } catch (e: Exception) {
            false
        }
    }

    fun requestShortcutPin(context: Context): Boolean {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!manager.isRequestPinShortcutSupported) return false
        return try {
            manager.requestPinShortcut(buildShortcut(context), null)
        } catch (e: Exception) {
            false
        }
    }

    /** 앱 아이콘을 길게 눌렀을 때 보이는 동적 바로가기를 최신 대상으로 갱신한다. */
    fun refreshDynamicShortcut(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val shortcut = buildShortcut(context)
        try {
            manager.dynamicShortcuts = listOf(shortcut)
        } catch (e: Exception) {
            // 바로가기 개수 제한 등으로 실패해도 앱 동작에는 영향이 없다.
        }
    }

    private fun buildShortcut(context: Context): ShortcutInfo {
        val prefs = GameLauncherPrefs(context)
        val label = prefs.targetLabel
        val intent = Intent(context, LaunchProxyActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return ShortcutInfo.Builder(context, SHORTCUT_ID)
            .setShortLabel("${label.take(10)} 실행")
            .setLongLabel("$label 원터치 실행")
            .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_launcher))
            .setIntent(intent)
            .setRank(0)
            .build()
    }

    /** 위젯/바로가기 추가 화면을 여는 PendingIntent 가 필요할 때(현재는 직접 호출). */
    fun widgetUpdateIntent(context: Context): PendingIntent {
        val intent = Intent(context, LaunchWidgetProvider::class.java)
            .setAction(BaseLaunchWidgetProvider.ACTION_TARGET_CHANGED)
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    const val SHORTCUT_ID = "launch_target"
}
