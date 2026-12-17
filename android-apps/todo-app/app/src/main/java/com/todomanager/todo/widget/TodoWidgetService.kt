package com.todomanager.todo.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.todomanager.todo.R
import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.DueFormat
import com.todomanager.todo.core.TodoPeriod
import com.todomanager.todo.core.DueTone
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoCategory
import com.todomanager.todo.core.Todos
import com.todomanager.todo.core.WidgetRows
import com.todomanager.todo.data.TodoPrefs

/**
 * 홈 화면 위젯 목록의 **스크롤 데이터**를 만든다.
 *
 * 위젯의 `ListView` 는 RemoteViews 만으로는 줄을 만들 수 없어, 안드로이드가 이 서비스를 불러
 * [TodoWidgetFactory] 로 줄마다 RemoteViews 를 받아 그린다. 그래서 `4×2` 처럼 작은 위젯에서도
 * 남은 할 일이 많으면 **위젯 안에서 위아래로 밀어** 모두 볼 수 있다(줄 수 제한 없음).
 *
 * 위젯마다 하나씩 불리며, 어느 위젯인지는 [AppWidgetManager.EXTRA_APPWIDGET_ID] 로 받는다.
 */
class TodoWidgetService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        return TodoWidgetFactory(applicationContext, appWidgetId)
    }
}

/**
 * 위젯 하나의 목록 줄을 만드는 공장.
 *
 * - 목록은 **그 위젯이 고른 탭**(전체 / 분류)만, 📌 고정 먼저 · 최근 것 위로 그린다.
 * - 데이터는 매번 [TodoPrefs] 의 기기 저장분에서 읽는다(`onDataSetChanged`). 그래서 앱에서 고치거나
 *   동기화를 받아 [TodoWidgetProvider.updateAll] 이 불리면 목록도 저절로 바뀐다.
 * - 줄의 동그라미를 누르면 **완료**, 줄 본문을 누르면 **앱 열기** — 둘 다 ListView 의
 *   PendingIntent 템플릿([TodoWidgetProvider.itemTemplate])에 fill-in intent 로 실어 보낸다.
 */
class TodoWidgetFactory(
    private val context: Context,
    private val appWidgetId: Int,
) : RemoteViewsService.RemoteViewsFactory {

    private val prefs = TodoPrefs(context)

    private var rows: List<Todo> = emptyList()
    private var categories: List<TodoCategory> = emptyList()
    private var look: WidgetRender.Look = WidgetRender.look(context, prefs)

    override fun onCreate() {
        reload()
    }

    override fun onDataSetChanged() {
        reload()
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    /** 이 위젯의 탭·스타일 설정으로 목록을 다시 읽는다(가벼운 SharedPreferences 읽기 + JSON 파싱). */
    private fun reload() {
        val doc = prefs.loadDoc()
        val all = Todos.fromDocument(doc)
        categories = Categories.ensureKnown(Categories.fromDocument(doc), all)
        val filter = prefs.widgetTabs.filterFor(appWidgetId, categories)
        // 앱에서 고른 목록 순서(최근순·마감순)를 위젯도 그대로 따른다.
        rows = WidgetRows.snapshot(doc, MAX_ROWS, filter, prefs.sort).rows
        look = WidgetRender.look(context, prefs)
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews? {
        val todo = rows.getOrNull(position) ?: return null
        val views = RemoteViews(context.packageName, R.layout.widget_todo_row)
        val category = categories.firstOrNull { it.id == todo.kind }
            ?: Categories.resolve(categories, todo.kind)

        views.setImageViewResource(
            R.id.widget_row_check,
            if (todo.done) R.drawable.ic_todo_check_on else R.drawable.ic_todo_check_off,
        )
        views.setContentDescription(R.id.widget_row_check, "‘${todo.text}’ 완료 처리")
        views.setTextViewText(
            R.id.widget_row_text,
            (if (todo.pinned) "📌 " else "") + todo.text.replace('\n', ' '),
        )
        views.setTextColor(R.id.widget_row_text, look.colors.text)
        views.setTextViewTextSize(
            R.id.widget_row_text,
            android.util.TypedValue.COMPLEX_UNIT_SP,
            look.sizes.text,
        )
        views.setTextViewText(R.id.widget_row_kind, category.shortLabel())
        views.setTextColor(R.id.widget_row_kind, category.color.argb(look.colors.dark))
        views.setTextViewTextSize(
            R.id.widget_row_kind,
            android.util.TypedValue.COMPLEX_UNIT_SP,
            look.sizes.kind,
        )

        // 마감·기간 배지 — 기간이 있으면 `12.18~`·`12.18~12.20`, 없으면 `오늘 14:30`·`D-2`·`기한 지남`(빨강).
        // 반복은 앞에 `매일 ·`·`격일 ·`·`월·수·금 ·` 를 붙인다(v1.0.15 — `↻` 대신 이름으로).
        val due = todo.due
        val now = System.currentTimeMillis()
        val periodLabel = TodoPeriod.label(todo.startDate, due)
        if (due != null || periodLabel.isNotEmpty()) {
            val label = if (periodLabel.isNotEmpty()) periodLabel else DueFormat.badge(due, now)
            val tone = if (periodLabel.isNotEmpty()) {
                TodoPeriod.tone(todo.startDate, due, now)
            } else {
                DueFormat.tone(due!!, now)
            }
            views.setViewVisibility(R.id.widget_row_due, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_row_due,
                DueFormat.repeatTag(due) + label,
            )
            views.setTextColor(
                R.id.widget_row_due,
                when (tone) {
                    DueTone.OVERDUE -> if (look.colors.dark) OVERDUE_DARK else OVERDUE_LIGHT
                    DueTone.TODAY -> look.colors.accent
                    else -> look.colors.sub
                },
            )
            views.setTextViewTextSize(
                R.id.widget_row_due,
                android.util.TypedValue.COMPLEX_UNIT_SP,
                look.sizes.kind,
            )
        } else {
            views.setViewVisibility(R.id.widget_row_due, View.GONE)
        }
        // 동그라미도 글자색 설정을 따르고, 완료된 줄만 강조색으로 채운다.
        views.setInt(
            R.id.widget_row_check,
            "setColorFilter",
            if (todo.done) look.colors.checkOn else look.colors.icon,
        )
        views.setViewVisibility(R.id.widget_row_check, View.VISIBLE)

        // 동그라미 = 바로 완료, 나머지(본문) = 앱 열기. (ListView 템플릿에 실어 보낸다.)
        views.setOnClickFillInIntent(R.id.widget_row_check, fillIn(todo.id, openApp = false))
        views.setOnClickFillInIntent(R.id.widget_row_root, fillIn(todo.id, openApp = true))
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = rows.getOrNull(position)?.id?.hashCode()?.toLong() ?: 0L

    override fun hasStableIds(): Boolean = true

    private fun fillIn(todoId: String, openApp: Boolean): Intent = Intent().apply {
        putExtra(TodoWidgetProvider.EXTRA_TODO_ID, todoId)
        putExtra(TodoWidgetProvider.EXTRA_OPEN_APP, openApp)
    }

    companion object {
        /** 위젯 목록에 그리는 최대 줄 수 — 사실상 제한 없음(아주 많은 목록에서만 잘린다). */
        const val MAX_ROWS = 200

        /** 기한 지남 — 어두운 위젯 배경에서도 잘 보이는 빨강. */
        private const val OVERDUE_DARK = 0xFFFF8A80.toInt()
        private const val OVERDUE_LIGHT = 0xFFD32F2F.toInt()
    }
}
