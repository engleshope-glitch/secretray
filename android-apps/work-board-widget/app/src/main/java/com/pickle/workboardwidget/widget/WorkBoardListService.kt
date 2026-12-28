package com.pickle.workboardwidget.widget

import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.pickle.workboardwidget.R
import com.pickle.workboardwidget.data.SubLineMode
import com.pickle.workboardwidget.data.WidgetRow
import com.pickle.workboardwidget.data.WidgetSettings
import com.pickle.workboardwidget.data.WidgetVisuals
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkBoardSettingsStore
import com.pickle.workboardwidget.data.WorkBoardStore

/**
 * 업무현황판 위젯의 스크롤 목록 서비스(v1.2.0).
 *
 * 위젯 레이아웃의 `ListView(wb_list_view)` 에 `setRemoteAdapter` 로 연결되어, 선택한 탭의 **전체 항목**을
 * 줄 수 제한 없이 위아래로 스크롤할 수 있게 한다(Android 공식 `ListView` + `RemoteViewsService` 패턴).
 *
 *  - `onDataSetChanged` 는 캐시(SharedPreferences `workboard-widget-v1`)만 **동기적으로** 읽어
 *    네트워크 대기·ANR 위험이 없다(서버 갱신은 Provider 의 새로고침이 담당).
 *  - 각 행(`item_wb_row.xml`)도 글자 크기(4단계) · 보조 줄 3단계(숨김/담당만/세부 내용) ·
 *    테두리 표시 ON/OFF · 태그 색을 위젯과 같은 규칙으로 그린다.
 *  - 행 클릭: `setOnClickFillInIntent` → Provider 의 `setPendingIntentTemplate`(→ 웹 현황판 열기).
 */
class WorkBoardListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        WorkBoardListFactory(applicationContext)
}

/** `RemoteViewsFactory` — 설정·선택 탭·캐시 사본으로 목록 행을 만든다. */
private class WorkBoardListFactory(private val app: Context) : RemoteViewsService.RemoteViewsFactory {

    /** 목록을 그릴 때 쓰는 한 벌 — onDataSetChanged 에서 통째로 새로 읽는다. */
    private data class Snapshot(
        val rows: List<WidgetRow> = emptyList(),
        val settings: WidgetSettings = WidgetSettings.DEFAULT,
    )

    @Volatile
    private var snapshot = Snapshot()

    override fun onCreate() {
        reload()
    }

    override fun onDataSetChanged() {
        reload()
    }

    private fun reload() {
        val settingsStore = WorkBoardSettingsStore(app)
        val settings = settingsStore.load()
        val tab = settingsStore.loadTab()
        val state = WorkBoardStore(app).state()
        snapshot = Snapshot(
            rows = WorkBoardLogic.allRowsForTab(state.tasks, tab),
            settings = settings,
        )
    }

    override fun onDestroy() {
        snapshot = Snapshot()
    }

    override fun getCount(): Int = snapshot.rows.size

    override fun getViewAt(position: Int): RemoteViews? {
        val snap = snapshot
        val row = snap.rows.getOrNull(position) ?: return null
        val settings = snap.settings
        val fonts = settings.fontScale
        val subMode = settings.subLineMode

        val views = RemoteViews(app.packageName, R.layout.item_wb_row)

        // 왼쪽 태그 칩 — 태그별 고대비 색, 테두리 ON/OFF 는 칩 배경 drawable 로.
        views.setTextViewText(R.id.wb_row_item_tag, row.chip)
        views.setTextColor(R.id.wb_row_item_tag, row.chipColor)
        views.setTextViewTextSize(R.id.wb_row_item_tag, TypedValue.COMPLEX_UNIT_SP, fonts.chipSp)
        views.setInt(
            R.id.wb_row_item_tag,
            "setBackgroundResource",
            WidgetVisuals.tagBackgroundRes(settings.showBorder),
        )

        // 제목 — 보조 줄을 숨기면 2줄까지, 아니면 1줄.
        views.setTextViewText(R.id.wb_row_item_title, row.title)
        views.setTextColor(R.id.wb_row_item_title, WidgetVisuals.COLOR_TEXT)
        views.setTextViewTextSize(R.id.wb_row_item_title, TypedValue.COMPLEX_UNIT_SP, fonts.titleSp)
        views.setInt(R.id.wb_row_item_title, "setMaxLines", WidgetVisuals.titleMaxLines(settings))

        // 보조 줄 — 숨김 / 담당만 / 세부 내용.
        views.setTextViewText(
            R.id.wb_row_item_sub,
            WorkBoardLogic.subLineFor(subMode, row.ownerLine, row.subLine),
        )
        views.setTextColor(R.id.wb_row_item_sub, WidgetVisuals.COLOR_SUB)
        views.setTextViewTextSize(R.id.wb_row_item_sub, TypedValue.COMPLEX_UNIT_SP, fonts.subSp)
        views.setViewVisibility(
            R.id.wb_row_item_sub,
            if (subMode == SubLineMode.NONE) View.GONE else View.VISIBLE,
        )

        // 행 클릭 → Provider 의 PendingIntent 템플릿(웹 현황판 열기)으로 채워진다.
        views.setOnClickFillInIntent(R.id.wb_row_item, Intent())

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = false
}
