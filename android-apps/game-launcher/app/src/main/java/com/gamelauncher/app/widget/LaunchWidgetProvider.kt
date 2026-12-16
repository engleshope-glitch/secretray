package com.gamelauncher.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.gamelauncher.app.LaunchProxyActivity
import com.gamelauncher.app.R
import com.gamelauncher.app.data.GameLauncherPrefs

/** 위젯 공통 동작: 탭하면 선택한 게임을 설정과 함께 바로 실행한다. */
abstract class BaseLaunchWidgetProvider : AppWidgetProvider() {

    abstract val layoutId: Int

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { appWidgetId ->
            appWidgetManager.updateAppWidget(appWidgetId, buildViews(context, layoutId))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TARGET_CHANGED) {
            WidgetUpdater.updateAll(context)
        }
    }

    companion object {
        const val ACTION_TARGET_CHANGED = "com.gamelauncher.app.action.TARGET_CHANGED"
    }
}

/** 1×1 위젯. */
class LaunchWidgetProvider : BaseLaunchWidgetProvider() {
    override val layoutId: Int get() = R.layout.widget_launch_1x1
}

/** 2×1 위젯. */
class WideLaunchWidgetProvider : BaseLaunchWidgetProvider() {
    override val layoutId: Int get() = R.layout.widget_launch_2x1
}

private const val REQUEST_LAUNCH = 2101

/** 위젯에 보여 줄 RemoteViews 를 만든다(대상 게임 이름 포함). */
internal fun buildViews(context: Context, layoutId: Int): RemoteViews {
    val prefs = GameLauncherPrefs(context)
    val views = RemoteViews(context.packageName, layoutId)
    views.setTextViewText(R.id.widget_game_name, prefs.targetLabel)
    val launchIntent = Intent(context, LaunchProxyActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val pending = PendingIntent.getActivity(
        context,
        REQUEST_LAUNCH,
        launchIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    views.setOnClickPendingIntent(R.id.widget_root, pending)
    return views
}

/** 대상 게임을 바꿨을 때 모든 위젯의 이름을 갱신한다. */
object WidgetUpdater {

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        update(context, manager, LaunchWidgetProvider::class.java, R.layout.widget_launch_1x1)
        update(context, manager, WideLaunchWidgetProvider::class.java, R.layout.widget_launch_2x1)
    }

    private fun update(
        context: Context,
        manager: AppWidgetManager,
        provider: Class<out AppWidgetProvider>,
        layoutId: Int,
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, provider))
        ids.forEach { id -> manager.updateAppWidget(id, buildViews(context, layoutId)) }
    }
}
