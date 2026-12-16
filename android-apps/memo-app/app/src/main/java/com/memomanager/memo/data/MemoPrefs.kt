package com.memomanager.memo.data

import android.annotation.SuppressLint
import android.content.Context
import com.memomanager.memo.core.MemoDocument
import com.memomanager.memo.core.MemoFilter
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.Memos
import com.memomanager.memo.core.WidgetStyle
import com.memomanager.memo.core.WidgetTabs
import com.memomanager.memo.core.json.Json
import com.memomanager.memo.core.json.JsonValue

/**
 * 앱 전용 저장소(SharedPreferences).
 *
 * 계정마다 문서를 따로 둔다. 한 기기에서 여러 사람이 각자의 계정으로 써도
 * 서로의 메모가 섞이지 않게 하기 위해서다.
 *
 * - `doc.v1`              : 로그인하지 않은 상태(이 기기)의 문서
 * - `doc.v1.{userId}`     : 그 계정으로 마지막에 받은/올린 문서
 * - `active_user.v1`      : 지금 화면이 보여 주는 문서의 계정(없으면 기기 문서)
 * - `session.v1`          : Supabase 로그인 세션(토큰·사용자·마지막 동기화 시각)
 *
 * 위젯은 앱 프로세스가 떠 있지 않아도 이 저장소를 직접 읽어 그린다.
 */
class MemoPrefs(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    // ------------------------------ 문서 ------------------------------

    fun activeUserId(): String? = prefs.getString(KEY_ACTIVE_USER, null)?.takeIf { it.isNotBlank() }

    fun setActiveUserId(userId: String?) {
        prefs.edit().apply {
            if (userId.isNullOrBlank()) remove(KEY_ACTIVE_USER) else putString(KEY_ACTIVE_USER, userId)
        }.apply()
    }

    private fun docKey(userId: String?): String = if (userId.isNullOrBlank()) KEY_DOC else "$KEY_DOC.$userId"

    /** 지금 화면(위젯)이 보여 줄 문서. 없으면 새 빈 문서. */
    fun loadDoc(): JsonValue.Obj = loadDocFor(activeUserId()) ?: MemoDocument.empty(Memos.nowIso())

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

    fun deleteDocFor(userId: String?) {
        prefs.edit().remove(docKey(userId)).apply()
    }

    // ------------------------------ 세션 ------------------------------

    fun loadSession(): AuthSession? = AuthSession.fromJson(Json.parseObjectOrNull(prefs.getString(KEY_SESSION, null)))

    fun saveSession(session: AuthSession) {
        prefs.edit().putString(KEY_SESSION, Json.encode(session.toJson())).apply()
    }

    fun clearSession() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    // ------------------------------ 화면 설정 ------------------------------

    /** 보던 분류 필터. `all` 또는 분류 id 로 저장한다(v1.0.6 의 `ALL`/`WORK`/`PERSONAL` 도 읽힌다). */
    var filter: MemoFilter
        get() = MemoFilter.of(prefs.getString(KEY_FILTER, null))
        set(value) = prefs.edit().putString(KEY_FILTER, MemoFilter.store(value)).apply()

    /** 새 메모에 미리 골라 둔 분류 id(마지막 선택). */
    var addKind: String
        get() = prefs.getString(KEY_ADD_KIND, null)?.trim()?.takeIf { it.isNotEmpty() } ?: MemoKinds.WORK
        set(value) = prefs.edit().putString(KEY_ADD_KIND, value).apply()

    // ------------------------------ 위젯 탭 ------------------------------

    /**
     * 위젯마다 고른 분류 탭(전체 / 한 분류). v1.0.8 — `할일관리` 위젯과 같은 방식이다.
     * 위젯은 앱 프로세스 없이도 이 값을 읽어 그리므로 앱 전용 저장소에 둔다.
     */
    var widgetTabs: WidgetTabs.State
        get() = WidgetTabs.decode(prefs.getString(WidgetTabs.KEY, null))
        set(value) = prefs.edit().putString(WidgetTabs.KEY, WidgetTabs.encode(value)).apply()

    // ------------------------------ 위젯 스타일 ------------------------------

    /**
     * 홈 화면 위젯의 배경 투명도·테마·글자색·글자 크기. 계정과 상관없이 이 기기의 위젯 모양이다.
     * 위젯은 앱 프로세스 없이도 이 값을 읽어 그리므로 앱 전용 저장소에 둔다.
     */
    var widgetStyle: WidgetStyle
        get() = WidgetStyle.of(
            transparency = prefs.getString(KEY_WIDGET_TRANSPARENCY, null),
            theme = prefs.getString(KEY_WIDGET_THEME, null),
            textColor = prefs.getString(KEY_WIDGET_TEXT_COLOR, null),
            fontSize = prefs.getString(KEY_WIDGET_FONT_SIZE, null),
        )
        set(value) {
            prefs.edit()
                .putString(KEY_WIDGET_TRANSPARENCY, value.transparency.wire)
                .putString(KEY_WIDGET_THEME, value.theme.wire)
                .putString(KEY_WIDGET_TEXT_COLOR, value.textColor.wire)
                .putString(KEY_WIDGET_FONT_SIZE, value.fontSize.wire)
                .apply()
        }

    companion object {
        private const val NAME = "memo_state"
        private const val KEY_DOC = "doc.v1"
        private const val KEY_SESSION = "session.v1"
        private const val KEY_ACTIVE_USER = "active_user.v1"
        private const val KEY_FILTER = "filter.v1"
        private const val KEY_ADD_KIND = "add_kind.v1"
        private const val KEY_WIDGET_TRANSPARENCY = "widget_transparency.v1"
        private const val KEY_WIDGET_THEME = "widget_theme.v1"
        private const val KEY_WIDGET_TEXT_COLOR = "widget_text_color.v1"
        private const val KEY_WIDGET_FONT_SIZE = "widget_font_size.v1"
    }
}
