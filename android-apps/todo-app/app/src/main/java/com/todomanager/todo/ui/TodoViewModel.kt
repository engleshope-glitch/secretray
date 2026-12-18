package com.todomanager.todo.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.todomanager.todo.core.Categories
import com.todomanager.todo.core.RealtimeState
import com.todomanager.todo.core.CategoryColor
import com.todomanager.todo.core.CategoryEdits
import com.todomanager.todo.core.Todo
import com.todomanager.todo.core.TodoCategory
import com.todomanager.todo.core.TodoDue
import com.todomanager.todo.core.TodoFilter
import com.todomanager.todo.core.TodoSort
import com.todomanager.todo.core.TrashedTodo
import com.todomanager.todo.core.WidgetStyle
import com.todomanager.todo.data.SyncState
import com.todomanager.todo.data.TodoRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

class TodoViewModel(private val repo: TodoRepository) : ViewModel() {

    val todos: StateFlow<List<Todo>> = repo.todos
    val sync: StateFlow<SyncState> = repo.sync

    /** 사용자가 만든 분류까지 포함한 탭 목록(기본 업무·개인). */
    val categories: StateFlow<List<TodoCategory>> = repo.categories

    /** 보관함(휴지통) — 최근에 지운 것이 먼저. */
    val trash: StateFlow<List<TrashedTodo>> = repo.trash

    /** v1.0.18: 실시간(WebSocket) 연결 상태 — 설정의 '연결' 줄이 본다. */
    val realtime: StateFlow<RealtimeState> = repo.realtimeState

    private val _filter = MutableStateFlow(repo.filter)
    val filter: StateFlow<TodoFilter> = _filter.asStateFlow()

    private val _addKind = MutableStateFlow(repo.addKind)
    val addKind: StateFlow<String> = _addKind.asStateFlow()

    private val _addPinned = MutableStateFlow(repo.addPinned)
    val addPinned: StateFlow<Boolean> = _addPinned.asStateFlow()

    /** 목록 순서 — `최근순`(기본) / `마감순`. 바꾸면 기기에 기억한다. */
    private val _sort = MutableStateFlow(repo.sort)
    val sort: StateFlow<TodoSort> = _sort.asStateFlow()

    private val _widgetStyle = MutableStateFlow(repo.widgetStyle)
    val widgetStyle: StateFlow<WidgetStyle.Style> = _widgetStyle.asStateFlow()

    /**
     * 탭을 고른다. 분류 탭으로 가면 **새 할 일의 기본 분류도 그 분류**로 맞춘다
     * (업무 탭에서 적으면 업무로 들어가야 자연스럽다).
     */
    fun setFilter(value: TodoFilter) {
        if (_filter.value == value && (value !is TodoFilter.Category || _addKind.value == value.id)) return
        _filter.value = value
        repo.filter = value
        if (value is TodoFilter.Category) setAddKind(value.id)
    }

    fun setAddKind(value: String) {
        if (_addKind.value == value) return
        _addKind.value = value
        repo.addKind = value
    }

    fun setAddPinned(value: Boolean) {
        if (_addPinned.value == value) return
        _addPinned.value = value
        repo.addPinned = value
    }

    fun setSort(value: TodoSort) {
        if (_sort.value == value) return
        _sort.value = value
        repo.sort = value
    }

    /** 설정에서 고른 위젯 스타일 — 저장과 위젯 다시 그리기는 저장소가 맡는다. */
    fun setWidgetStyle(value: WidgetStyle.Style) {
        if (_widgetStyle.value == value) return
        _widgetStyle.value = value
        repo.widgetStyle = value
    }

    /** 빈 내용이면 null(추가하지 않음). 마감·반복·알림은 [due], 시작일은 [startDate] 로 함께 넘긴다. */
    fun add(text: String, due: TodoDue? = null, startDate: LocalDate? = null): Todo? {
        val kind = effectiveAddKind()
        val todo = repo.add(text, kind, _addPinned.value, due, startDate) ?: return null
        if (_addPinned.value) setAddPinned(false)
        if (_filter.value != TodoFilter.All && (_filter.value as? TodoFilter.Category)?.id != todo.kind) {
            setFilter(TodoFilter.Category(todo.kind))
        }
        return todo
    }

    /** 지금 고른 분류가 사라졌으면 첫 분류로. */
    private fun effectiveAddKind(): String {
        val cats = categories.value
        if (cats.isEmpty()) return Categories.WORK
        return cats.firstOrNull { it.id == _addKind.value }?.id ?: cats.first().id
    }

    fun update(
        id: String,
        text: String,
        kind: String,
        pinned: Boolean,
        due: TodoDue?,
        startDate: LocalDate? = null,
    ): Boolean = repo.update(id, text, kind, pinned, due, startDate) != null

    fun toggleDone(id: String): Todo? = repo.toggleDone(id)

    fun togglePin(id: String) {
        repo.togglePin(id)
    }

    fun delete(id: String): TrashedTodo? = repo.delete(id)

    fun restoreFromTrash(id: String): Todo? = repo.restoreFromTrash(id)

    fun purgeFromTrash(id: String): Boolean = repo.purgeFromTrash(id)

    fun emptyTrash(): Int = repo.emptyTrash()

    fun trashCount(): Int = repo.trashCount()

    fun todoById(id: String): Todo? = repo.todoById(id)

    // ------------------------------ 분류 관리 ------------------------------

    fun addCategory(name: String, emoji: String, color: CategoryColor?): TodoCategory? =
        repo.addCategory(name, emoji, color)

    fun updateCategory(id: String, name: String, emoji: String, color: CategoryColor): Boolean =
        repo.updateCategory(id, name, emoji, color)

    fun deleteCategory(id: String, moveToId: String? = null): CategoryEdits.Outcome? =
        repo.deleteCategory(id, moveToId)

    fun reorderCategories(orderedIds: List<String>): Boolean = repo.reorderCategories(orderedIds)

    fun syncNow() = repo.syncNow()

    fun autoSync() = repo.autoSync()

    /** 화면이 보이기 시작/가려질 때 — 실시간 연결을 열고 닫는다(배터리). */
    fun setForeground(active: Boolean) = repo.setForeground(active)

    /** 지금 실시간으로 붙어 있는가 — 화면의 폴링 주기를 이 값으로 고른다. */
    fun isRealtimeLive(): Boolean = repo.isRealtimeLive()

    fun signIn(email: String, password: String) {
        viewModelScope.launch { repo.signIn(email, password) }
    }

    fun signUp(email: String, password: String) {
        viewModelScope.launch { repo.signUp(email, password) }
    }

    fun signOut() = repo.signOut()

    // ------------------------------ JSON 백업 · 복원 (v1.0.19) ------------------------------

    /** 설정 → 백업 내보내기 — 지금 할 일·분류·보관함을 JSON 한 장으로. */
    fun backupJson(): String = repo.exportBackup()

    /** 백업 파일 내용을 받아 없는 것만 더하고, 화면에 보여 줄 한국어 결과를 돌려준다. */
    fun importBackup(text: String): String {
        val result = repo.importBackup(text)
        return when {
            result == null -> "백업 파일을 읽지 못했어요. 할일관리 백업 JSON인지 확인해 주세요."
            !result.changed -> "가져올 새 할 일이 없어요" +
                if (result.skippedTodos > 0) " (이미 있는 ${result.skippedTodos}건은 그대로 두었어요)" else ""
            else -> "백업에서 할 일 ${result.addedTodos}건" +
                (if (result.addedTrash > 0) " · 보관함 ${result.addedTrash}개" else "") +
                (if (result.addedCategories > 0) " · 분류 ${result.addedCategories}개" else "") +
                "를 가져왔어요" +
                (if (result.skippedTodos > 0) " (이미 있던 ${result.skippedTodos}건은 유지)" else "")
        }
    }

    fun refreshWidget() = repo.refreshWidget()

    class Factory(private val repo: TodoRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(TodoViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return TodoViewModel(repo) as T
        }
    }
}
