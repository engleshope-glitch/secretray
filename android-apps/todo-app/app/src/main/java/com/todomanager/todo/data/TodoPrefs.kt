package com.todomanager.todo.data

import android.annotation.SuppressLint
import android.content.Context
import com.todomanager.todo.core.TodoDocument
import com.todomanager.todo.core.TodoFilter
import com.todomanager.todo.core.TodoSort
import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.Todos
import com.todomanager.todo.core.WidgetStyle
import com.todomanager.todo.core.WidgetTabs
import com.todomanager.todo.core.json.Json
import com.todomanager.todo.core.json.JsonValue

/**
 * 앱 전용 저장소(SharedPreferences).
 *
 * 계정마다 문서를 따로 둔다. 한 기기에서 여러 사람이 각자의 계정으로 써도
 * 서로의 할 일이 섞이지 않게 하기 위해서다.
 *
 * - `doc.v1`              : 로그인하지 않은 상태(이 기기)의 문서
 * - `doc.v1.{userId}`     : 그 계정으로 마지막에 받은/올린 문서
 * - `active_user.v1`      : 지금 화면이 보여 주는 문서의 계정(없으면 기기 문서)
 * - `session.v1`          : Supabase 로그인 세션(토큰·사용자·마지막 동기화 시각)
 *
 * 위젯은 앱 프로세스가 떠 있지 않아도 이 저장소를 직접 읽어 그린다.
 */
class TodoPrefs(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** 로그인 토큰은 문서와 다른 파일에 둔다(기기 백업에서 빠지도록). */
    private val sessionPrefs = context.applicationContext.getSharedPreferences(SESSION_NAME, Context.MODE_PRIVATE)

    // ------------------------------ 문서 ------------------------------

    fun activeUserId(): String? = prefs.getString(KEY_ACTIVE_USER, null)?.takeIf { it.isNotBlank() }

    fun setActiveUserId(userId: String?) {
        prefs.edit().apply {
            if (userId.isNullOrBlank()) remove(KEY_ACTIVE_USER) else putString(KEY_ACTIVE_USER, userId)
        }.apply()
    }

    private fun docKey(userId: String?): String = if (userId.isNullOrBlank()) KEY_DOC else "$KEY_DOC.$userId"

    /** 지금 화면(위젯)이 보여 줄 문서. 없으면 새 빈 문서. */
    fun loadDoc(): JsonValue.Obj = loadDocFor(activeUserId()) ?: TodoDocument.empty(Todos.nowIso())

    fun hasDocFor(userId: String?): Boolean = prefs.getString(docKey(userId), null) != null

    fun loadDocFor(userId: String?): JsonValue.Obj? =
        Json.parseObjectOrNull(prefs.getString(docKey(userId), null))

    /** 지금 활성 계정의 문서로 저장한다. */
    @SuppressLint("ApplySharedPref")
    fun saveDoc(doc: JsonValue.Obj) {
        saveDocFor(activeUserId(), doc)
    }

    /**
     * 문서는 위젯이 곧바로 읽으므로 확실히 기록될 때까지 기다린다(commit).
     * 앱 전용 저장소의 작은 JSON 한 장이라 지연이 무시할 만하다.
     */
    @SuppressLint("ApplySharedPref")
    fun saveDocFor(userId: String?, doc: JsonValue.Obj) {
        prefs.edit().putString(docKey(userId), Json.encode(doc)).commit()
    }

    // ------------------------------ 세션 ------------------------------

    fun loadSession(): AuthSession? = AuthSession.fromJson(Json.parseObjectOrNull(sessionPrefs.getString(KEY_SESSION, null)))

    fun saveSession(session: AuthSession) {
        sessionPrefs.edit().putString(KEY_SESSION, Json.encode(session.toJson())).apply()
    }

    fun clearSession() {
        sessionPrefs.edit().remove(KEY_SESSION).apply()
    }

    // ------------------------------ 화면 설정 ------------------------------

    var filter: TodoFilter
        get() = TodoFilter.of(prefs.getString(KEY_FILTER, null))
        set(value) = prefs.edit().putString(KEY_FILTER, value.wire).apply()

    /** 목록 순서 — `최근순`(기본) / `마감순`. */
    var sort: TodoSort
        get() = TodoSort.of(prefs.getString(KEY_SORT, null))
        set(value) = prefs.edit().putString(KEY_SORT, value.wire).apply()

    /** 새 할 일의 기본 분류 id — 마지막으로 고른 분류(없으면 `업무`). */
    var addKind: String
        get() = prefs.getString(KEY_ADD_KIND, null)?.trim()?.takeIf { it.isNotEmpty() } ?: Categories.WORK
        set(value) = prefs.edit().putString(KEY_ADD_KIND, value).apply()

    var addPinned: Boolean
        get() = prefs.getBoolean(KEY_ADD_PINNED, false)
        set(value) = prefs.edit().putBoolean(KEY_ADD_PINNED, value).apply()

    /**
     * 홈 화면 위젯마다 고른 탭(`전체`/분류) — 위젯 id 별로 기억한다.
     * 위젯은 앱이 떠 있지 않아도 이 값을 읽어 그 탭의 목록만 그린다.
     */
    var widgetTabs: WidgetTabs.State
        get() = WidgetTabs.decode(prefs.getString(KEY_WIDGET_TABS, null))
        set(value) = prefs.edit().putString(KEY_WIDGET_TABS, WidgetTabs.encode(value)).apply()

    /**
     * 홈 화면 위젯의 배경 투명도·테마·글자색·글자 크기. 위젯은 앱이 떠 있지 않아도 이 값을 직접 읽어 그린다.
     * 모르는 값이 저장돼 있으면 [WidgetStyle.Style.DEFAULT] 로 돌아간다.
     * (v1.0.3 전에 저장된 값에는 글자 크기 키가 없으므로 `보통` 으로 읽힌다.)
     */
    var widgetStyle: WidgetStyle.Style
        get() = WidgetStyle.Style(
            transparency = WidgetStyle.Transparency.of(prefs.getString(KEY_WIDGET_TRANSPARENCY, null)),
            theme = WidgetStyle.Theme.of(prefs.getString(KEY_WIDGET_THEME, null)),
            textColor = WidgetStyle.TextColor.of(prefs.getString(KEY_WIDGET_TEXT_COLOR, null)),
            fontSize = WidgetStyle.FontSize.of(prefs.getString(KEY_WIDGET_FONT_SIZE, null)),
        )
        set(value) = prefs.edit()
            .putString(KEY_WIDGET_TRANSPARENCY, value.transparency.wire)
            .putString(KEY_WIDGET_THEME, value.theme.wire)
            .putString(KEY_WIDGET_TEXT_COLOR, value.textColor.wire)
            .putString(KEY_WIDGET_FONT_SIZE, value.fontSize.wire)
            .apply()

    companion object {
        private const val NAME = "todo_state"
        private const val SESSION_NAME = "todo_session"
        private const val KEY_DOC = "doc.v1"
        private const val KEY_SESSION = "session.v1"
        private const val KEY_ACTIVE_USER = "active_user.v1"
        private const val KEY_FILTER = "filter.v1"
        private const val KEY_SORT = "sort.v1"
        private const val KEY_ADD_KIND = "add_kind.v1"
        private const val KEY_ADD_PINNED = "add_pinned.v1"
        private const val KEY_WIDGET_TRANSPARENCY = "widget_transparency.v1"
        private const val KEY_WIDGET_THEME = "widget_theme.v1"
        private const val KEY_WIDGET_TEXT_COLOR = "widget_text_color.v1"
        private const val KEY_WIDGET_FONT_SIZE = "widget_font_size.v1"
        private const val KEY_WIDGET_TABS = WidgetTabs.KEY
    }
}
