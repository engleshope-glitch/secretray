package com.memomanager.memo.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.memomanager.memo.R
import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.Memos
import com.memomanager.memo.core.WidgetTextSize
import com.memomanager.memo.data.MemoPrefs

/**
 * 홈 화면 위젯 목록의 **스크롤 데이터**를 만든다 (v1.0.8).
 *
 * 위젯의 `ListView` 는 RemoteViews 만으로는 줄을 만들 수 없어, 안드로이드가 이 서비스를 불러
 * [MemoWidgetFactory] 로 줄마다 RemoteViews 를 받아 그린다. 그래서 `4×2` 처럼 작은 위젯에서도
 * 메모가 많으면 **위젯 안에서 위아래로 밀어** 모두 볼 수 있다(줄 수 제한 없음).
 *
 * 위젯마다 하나씩 불리며, 어느 위젯인지는 [AppWidgetManager.EXTRA_APPWIDGET_ID] 로 받는다 —
 * 그 위젯이 고른 탭([MemoPrefs.widgetTabs])만 목록에 그린다.
 */
class MemoWidgetService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        return MemoWidgetFactory(applicationContext, appWidgetId)
    }
}

/**
 * 위젯 하나의 목록 줄을 만드는 공장.
 *
 * - 목록은 **그 위젯이 고른 탭**(전체 / 분류)만, 📌 고정 먼저 · 최근 것 위로 그린다.
 * - 데이터는 매번 [MemoPrefs] 의 기기 저장분에서 읽는다(`onDataSetChanged`). 그래서 앱에서 고치거나
 *   동기화를 받아 [MemoWidgetProvider.updateAll] 이 불리면 목록도 저절로 바뀐다.
 * - 색·글자 크기는 리시버와 같은 [WidgetLook] 으로 계산해 머리 줄과 목록이 어긋나지 않는다.
 * - 줄을 누르면 **메모관리 앱이 열린다** — ListView 의 PendingIntent 템플릿
 *   ([MemoWidgetProvider.itemTemplate])에 fill-in intent 로 메모 id 를 실어 보낸다.
 */
class MemoWidgetFactory(
    private val context: Context,
    private val appWidgetId: Int,
) : RemoteViewsService.RemoteViewsFactory {

    private val prefs = MemoPrefs(context)

    private var memos: List<Memo> = emptyList()
    private var kinds: List<MemoKindDef> = emptyList()
    private var look: WidgetLook.Look = WidgetLook.of(context, prefs)

    override fun onCreate() {
        reload()
    }

    override fun onDataSetChanged() {
        reload()
    }

    override fun onDestroy() {
        memos = emptyList()
    }

    /** 이 위젯의 탭·스타일 설정으로 목록을 다시 읽는다(가벼운 SharedPreferences 읽기 + JSON 파싱). */
    private fun reload() {
        val doc = prefs.loadDoc()
        val all = Memos.fromDocument(doc)
        kinds = MemoKinds.visible(MemoKinds.parse(doc), all)
        val filter = prefs.widgetTabs.filterFor(appWidgetId, kinds)
        memos = Memos.filter(all, filter).take(MAX_ROWS)
        look = WidgetLook.of(context, prefs)
    }

    override fun getCount(): Int = memos.size

    override fun getViewAt(position: Int): RemoteViews? {
        val memo = memos.getOrNull(position) ?: return null
        val views = RemoteViews(context.packageName, R.layout.widget_memo_row)
        val kind = kinds.firstOrNull { it.id == memo.kind }
        val custom = kind != null && !kind.builtIn

        views.setViewVisibility(
            R.id.widget_row_pin,
            if (memo.pinned) View.VISIBLE else View.INVISIBLE,
        )
        views.setTextViewText(R.id.widget_row_title, memo.displayTitle)
        val summary = memo.summary.replace('\n', ' ').trim()
        views.setTextViewText(R.id.widget_row_summary, summary)
        views.setViewVisibility(R.id.widget_row_summary, if (summary.isEmpty()) View.GONE else View.VISIBLE)
        // 사용자가 만든 분류만 배지로 보여 준다(기본 분류는 탭으로 고를 수 있어 줄을 깔끔하게).
        views.setTextViewText(R.id.widget_row_kind, if (custom) kind.label else "")
        views.setViewVisibility(R.id.widget_row_kind, if (custom) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.widget_row_date, Memos.shortStamp(memo.createdAt))

        views.setTextColor(R.id.widget_row_title, look.text())
        views.setTextColor(R.id.widget_row_summary, look.sub())
        // 분류 배지는 고른 색으로 칠한다(v1.0.11 24색) — 다만 바탕과 대비가 모자라면 [WidgetLook] 이 다듬은 값을 쓴다.
        val kindTint = kind?.let { if (custom) look.kindArgb(it.color) else look.sub() } ?: look.sub()
        views.setTextColor(R.id.widget_row_kind, kindTint)
        views.setTextColor(R.id.widget_row_date, look.sub())
        // `📌` 은 컬러 이모지라 보통은 글자색이 먹지 않지만, 흑백으로 그리는 기기에서도 묻히지 않게 맞춘다.
        views.setTextColor(R.id.widget_row_pin, look.sub())

        views.setTextViewTextSize(
            R.id.widget_row_title,
            TypedValue.COMPLEX_UNIT_SP,
            look.scaledSp(WidgetTextSize.MEMO_SP),
        )
        views.setTextViewTextSize(
            R.id.widget_row_summary,
            TypedValue.COMPLEX_UNIT_SP,
            look.scaledSp(WidgetTextSize.SUMMARY_SP),
        )
        views.setTextViewTextSize(
            R.id.widget_row_kind,
            TypedValue.COMPLEX_UNIT_SP,
            look.scaledSp(WidgetTextSize.KIND_SP),
        )
        views.setTextViewTextSize(
            R.id.widget_row_date,
            TypedValue.COMPLEX_UNIT_SP,
            look.scaledSp(WidgetTextSize.DATE_SP),
        )
        views.setTextViewTextSize(
            R.id.widget_row_pin,
            TypedValue.COMPLEX_UNIT_SP,
            look.scaledSp(WidgetTextSize.PIN_SP),
        )

        views.setContentDescription(R.id.widget_row_root, "‘${memo.displayTitle}’ 메모 열기")
        views.setOnClickFillInIntent(R.id.widget_row_root, fillIn(memo.id))
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = memos.getOrNull(position)?.id?.hashCode()?.toLong() ?: 0L

    override fun hasStableIds(): Boolean = true

    private fun fillIn(memoId: String): Intent = Intent().apply {
        putExtra(MemoWidgetProvider.EXTRA_MEMO_ID, memoId)
    }

    companion object {
        /**
         * 위젯 목록에 그리는 최대 줄 수 — 사실상 제한 없음.
         * (아주 많은 메모에서 리시버가 한 번에 만드는 양을 묶어 두는 안전 한도다.)
         */
        const val MAX_ROWS = 500
    }
}
