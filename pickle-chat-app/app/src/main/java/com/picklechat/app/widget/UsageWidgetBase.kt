package com.picklechat.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.picklechat.app.MainActivity
import com.picklechat.app.R
import com.picklechat.app.alarm.HttpUrlGet
import com.picklechat.app.core.UsageBoard
import com.picklechat.app.core.UsageCell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 📊 피클 사용량 위젯의 공통 뼈대 (v1.3.0).
 *
 * 값은 네 피클이 단톡방 화면(오른쪽 위 📊)에서 적고, 위젯은 Supabase `pickle_usage` 를 읽어 온다.
 * 같은 값을 보여 주는 위젯을 **크기별로 세 가지** 두었다(홈 화면 위젯 목록에서 골라 놓는다).
 *
 * - [CompactUsageWidgetProvider] — 4×1 한 줄(이모지 + %) : 가장 간략
 * - [UsageWidgetProvider] — 4×2 동그란 링 네 개 : 기본
 * - [DetailUsageWidgetProvider] — 4×3 링 + 이름 + 마지막 기록 시각 : 자세히
 *
 * 그리는 순서는 셋이 같다.
 * ① 기기에 저장해 둔 마지막 값으로 바로 그린다(인터넷이 없어도 지난 값이 보인다)
 * ② 백그라운드에서 새 값을 읽어 ③ 다시 그린다. 1분 안에 읽은 값이 있으면 ②는 건너뛴다.
 */
abstract class UsageWidgetBase : AppWidgetProvider() {

    /** 이 위젯이 쓰는 레이아웃. */
    abstract val layoutId: Int

    /** [layoutId] 의 뷰에 값·시각·안내를 채운다. */
    abstract fun fill(views: RemoteViews, context: Context, cells: List<UsageCell?>, footnote: String)

    final override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        render(context, appWidgetManager, appWidgetIds)
    }

    final override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                refresh(context, tellResult = true)
                return
            }
            AppWidgetManager.ACTION_APPWIDGET_UPDATE,
            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED,
            Intent.ACTION_CONFIGURATION_CHANGED -> {
                refresh(context, tellResult = false)
                return
            }
        }
        super.onReceive(context, intent)
    }

    /**
     * 저장된 값으로 그린 뒤, 백그라운드에서 새 값을 읽어 다시 그린다.
     *
     * 방송 리시버는 메인 스레드에서 돌기 때문에 `goAsync()` 로 붙잡고 작업 스레드에 맡긴다
     * (읽는 동안 앱 프로세스가 먼저 죽지 않게).
     */
    private fun refresh(context: Context, tellResult: Boolean) {
        val app = context.applicationContext
        val manager = AppWidgetManager.getInstance(app)
        val ids = manager.getAppWidgetIds(ComponentName(app, javaClass))
        if (ids.isEmpty()) return

        val cache = UsageCache(app)
        val saved = cache.load()
        render(app, manager, ids, saved)

        // 방금 읽은 값이 있으면(다른 크기 위젯이 먼저 읽었으면) 서버를 또 부르지 않는다.
        val fresh = saved != null && System.currentTimeMillis() - saved.fetchedAt in 0..FRESH_MS
        if (fresh) {
            if (tellResult) toast(app, saved!!.status)
            return
        }

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val fetch = try {
                UsageFetcher(HttpUrlGet()).fetch(cache.api())
            } catch (t: Throwable) {
                Log.w(TAG, "사용량을 읽지 못했어요", t)
                UsageFetch(UsageStatus.OFFLINE, fetchedAt = System.currentTimeMillis())
            }
            try {
                cache.save(fetch)
                render(app, manager, ids, fetch)
                if (tellResult) toast(app, fetch.status)
            } finally {
                pending.finish()
            }
        }
    }

    /** 값으로 위젯을 그린다. [saved] 가 없으면 "불러오는 중" 으로 그린다. */
    private fun render(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
        saved: UsageFetch? = UsageCache(context).load(),
    ) {
        val cells = UsageBoard.cells(saved?.rows ?: emptyList())
        val footnote = footnoteText(context, saved)
        ids.forEach { id ->
            runCatching {
                val views = RemoteViews(context.packageName, layoutId)
                fill(views, context, cells, footnote)
                views.setOnClickPendingIntent(R.id.usage_root, openApp(context))
                manager.updateAppWidget(id, views)
            }.onFailure { Log.w(TAG, "위젯을 그리지 못했어요", it) }
        }
    }

    /** ↻ 버튼에 달 PendingIntent — 이 위젯(클래스)에게만 새로고침 방송을 보낸다. */
    protected fun refreshPending(context: Context): PendingIntent {
        val intent = Intent(context, javaClass).setAction(ACTION_REFRESH)
        return PendingIntent.getBroadcast(
            context,
            REQ_REFRESH,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 칸 색 — 그 피클의 색, 70% 이상이면 주황, 90% 이상이면 빨강. */
    protected fun slotColorRes(index: Int, pct: Int?): Int = when {
        pct != null && UsageBoard.level(pct) >= 2 -> R.color.usage_danger
        pct != null && UsageBoard.level(pct) >= 1 -> R.color.usage_warn
        else -> SLOT_COLORS[index % SLOT_COLORS.size]
    }

    /** 70/90% 를 넘었을 때 글자를 강조할 색. 보통이면 null(기본 색). */
    protected fun alertColorRes(pct: Int?): Int? = when {
        pct != null && UsageBoard.level(pct) >= 2 -> R.color.usage_danger
        pct != null && UsageBoard.level(pct) >= 1 -> R.color.usage_warn
        else -> null
    }

    /** 마지막 기록 시각(상대). 없으면 "아직 없음". */
    protected fun subText(context: Context, cell: UsageCell?, now: Long): String {
        val ago = cell?.let { UsageBoard.agoLabel(it.updatedAt, now) }.orEmpty()
        return if (ago.isEmpty()) context.getString(R.string.widget_usage_never) else ago
    }

    /** 맨 아래 한 줄 — 마지막으로 읽은 때·상태. */
    private fun footnoteText(context: Context, saved: UsageFetch?): String {
        if (saved == null) return context.getString(R.string.widget_usage_loading)
        val whenText = UsageBoard.agoLabelMillis(saved.fetchedAt, System.currentTimeMillis())
        return when (saved.status) {
            UsageStatus.OK -> context.getString(R.string.widget_usage_ok)
            UsageStatus.MISSING -> context.getString(R.string.widget_usage_missing)
            UsageStatus.AUTH -> context.getString(R.string.widget_usage_auth)
            UsageStatus.OFFLINE -> context.getString(R.string.widget_usage_offline)
            UsageStatus.FAILED -> context.getString(R.string.widget_usage_failed)
        }.let { text ->
            if (saved.status == UsageStatus.OK && whenText.isNotEmpty()) {
                context.getString(R.string.widget_usage_updated, whenText)
            } else {
                text
            }
        }
    }

    /** 위젯을 누르면 앱이 열린다. */
    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQ_OPEN,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 사용자가 ↻ 를 눌렀을 때만 결과를 짧게 알린다(주기 갱신은 조용히). */
    private fun toast(context: Context, status: UsageStatus) {
        val text = when (status) {
            UsageStatus.OK -> context.getString(R.string.widget_usage_toast_ok)
            UsageStatus.MISSING -> context.getString(R.string.widget_usage_missing)
            UsageStatus.AUTH -> context.getString(R.string.widget_usage_auth)
            UsageStatus.OFFLINE -> context.getString(R.string.widget_usage_toast_offline)
            UsageStatus.FAILED -> context.getString(R.string.widget_usage_failed)
        }
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
        }
    }

    companion object {
        /** ↻ 버튼이 보내는 방송. */
        const val ACTION_REFRESH = "com.picklechat.app.widget.REFRESH_USAGE"

        /** 이 시간 안에 읽은 값이 있으면 서버를 다시 부르지 않는다. */
        private const val FRESH_MS = 60_000L

        private const val TAG = "PickleUsageWidget"
        private const val REQ_OPEN = 41
        private const val REQ_REFRESH = 42

        /** 네 칸의 색(왼쪽부터). 단톡방 멤버 아바타 색과 같다. */
        private val SLOT_COLORS = intArrayOf(
            R.color.usage_main, R.color.usage_bangul, R.color.usage_sub, R.color.usage_malang,
        )
    }
}
