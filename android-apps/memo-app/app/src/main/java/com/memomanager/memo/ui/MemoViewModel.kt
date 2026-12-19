package com.memomanager.memo.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.memomanager.memo.core.Memo
import com.memomanager.memo.core.MemoColor
import com.memomanager.memo.core.MemoFilter
import com.memomanager.memo.core.MemoKindDef
import com.memomanager.memo.core.MemoKinds
import com.memomanager.memo.core.TrashedMemo
import com.memomanager.memo.core.WidgetStyle
import com.memomanager.memo.data.MemoRepository
import com.memomanager.memo.data.RealtimeState
import com.memomanager.memo.data.SyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MemoViewModel(private val repo: MemoRepository) : ViewModel() {

    val memos: StateFlow<List<Memo>> = repo.memos
    val sync: StateFlow<SyncState> = repo.sync

    /** 실시간(WebSocket) 연결 상태 — 설정 화면 표시용(v1.1.1). */
    val realtime: StateFlow<RealtimeState> = repo.realtime

    /** 기본 `업무`·`개인` + 사용자가 만든 분류. */
    val kinds: StateFlow<List<MemoKindDef>> = repo.kinds

    /** 보관함(휴지통) — 최근에 지운 것이 먼저. */
    val trash: StateFlow<List<TrashedMemo>> = repo.trash

    private val _filter = MutableStateFlow(repo.filter)
    val filter: StateFlow<MemoFilter> = _filter.asStateFlow()

    private val _addKind = MutableStateFlow(repo.addKind)
    val addKind: StateFlow<String> = _addKind.asStateFlow()

    private val _widgetStyle = MutableStateFlow(repo.widgetStyle)
    val widgetStyle: StateFlow<WidgetStyle> = _widgetStyle.asStateFlow()

    /** 설정 화면에서 위젯 모양을 바꾸면 저장 + 위젯 즉시 갱신까지 저장소가 맡는다. */
    fun setWidgetStyle(value: WidgetStyle) {
        _widgetStyle.value = value
        repo.widgetStyle = value
    }

    fun setFilter(value: MemoFilter) {
        _filter.value = value
        repo.filter = value
    }

    /** 지워진 분류를 보던 중이면 `전체` 로, 지워진 분류가 마지막 선택이면 `업무` 로 돌린다. */
    fun ensureFilterExists() {
        val id = _filter.value.kindId
        if (id != null && kinds.value.none { it.id == id }) setFilter(MemoFilter.ALL)
        val add = _addKind.value
        if (kinds.value.none { it.id == add }) setAddKind(MemoKinds.WORK)
    }

    fun setAddKind(value: String) {
        _addKind.value = value
        repo.addKind = value
    }

    /** 빈 제목·본문이면 false(추가하지 않음). */
    fun add(title: String, body: String): Boolean = repo.add(title, body, _addKind.value) != null

    fun update(id: String, title: String, body: String, kindId: String, pinned: Boolean, color: MemoColor? = null): Boolean =
        repo.update(id, title, body, kindId, pinned, color) != null

    fun togglePin(id: String) {
        repo.togglePin(id)
    }

    fun delete(id: String): TrashedMemo? = repo.delete(id)

    fun restoreFromTrash(id: String): Memo? = repo.restoreFromTrash(id)

    fun purgeFromTrash(id: String): Boolean = repo.purgeFromTrash(id)

    fun emptyTrash(): Int = repo.emptyTrash()

    fun trashCount(): Int = repo.trashCount()

    fun memoById(id: String): Memo? = repo.memoById(id)

    // ------------------------------ 백업 · 복원 (v1.1.0) ------------------------------

    /** 설정 → 백업 · 복원 → 내보내기 — 지금 메모·분류·보관함을 JSON 한 장으로. */
    fun backupJson(): String = repo.backupJson()

    /** 설정 → 텍스트로 내보내기 — 사람이 읽는 Markdown 한 장으로. */
    fun backupMarkdown(): String = repo.backupMarkdown()

    /** 백업 파일 내용을 받아 없는 것만 더하고, 화면에 보여 줄 한국어 결과를 돌려준다. */
    fun importBackup(text: String): String = repo.importBackup(text)

    // ------------------------------ 분류 관리 ------------------------------

    fun addKind(name: String, emoji: String, color: MemoColor): KindEditResult {
        val check = checkKindName(name, exceptId = null)
        if (check != KindEditResult.OK) return check
        if (repo.kindCustomCount() >= MemoKinds.MAX_KINDS) return KindEditResult.LIMIT
        return if (repo.addKind(name, emoji, color) != null) KindEditResult.OK else KindEditResult.LIMIT
    }

    fun renameKind(id: String, name: String, emoji: String, color: MemoColor): KindEditResult {
        if (MemoKinds.isBuiltIn(id)) return KindEditResult.BUILT_IN
        val check = checkKindName(name, exceptId = id)
        if (check != KindEditResult.OK) return check
        return if (repo.renameKind(id, name, emoji, color) != null) KindEditResult.OK else KindEditResult.DUPLICATE
    }

    fun deleteKind(id: String): Boolean {
        val ok = repo.deleteKind(id)
        if (ok) ensureFilterExists()
        return ok
    }

    private fun checkKindName(name: String, exceptId: String?): KindEditResult {
        val v = MemoKinds.cleanName(name)
        if (v.isEmpty()) return KindEditResult.EMPTY_NAME
        if (MemoKinds.isDuplicate(v, kinds.value, exceptId)) return KindEditResult.DUPLICATE
        return KindEditResult.OK
    }

    fun syncNow() = repo.syncNow()

    fun autoSync() = repo.autoSync()

    /** 화면이 보이는 동안 실시간 구독을 연다(v1.1.1). */
    fun startRealtime() = repo.startRealtime()

    /** 화면을 벗어나면 구독을 닫는다. */
    fun stopRealtime() = repo.stopRealtime()

    fun signIn(email: String, password: String) {
        viewModelScope.launch { guarded("로그인") { repo.signIn(email, password) } }
    }

    fun signUp(email: String, password: String) {
        viewModelScope.launch { guarded("가입") { repo.signUp(email, password) } }
    }

    /**
     * 화면 코루틴에서 샌 예외까지 막아 앱이 강제 종료되지 않게 한다.
     * (v1.0.0 은 로그인 버튼을 누르면 오류 문구 없이 앱이 종료됐다.)
     * 사유는 저장소가 설정 화면 문구로 남긴다.
     */
    private suspend fun guarded(action: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            repo.reportUnexpected(action, e)
        }
    }

    fun signOut() = repo.signOut()

    fun refreshWidget() = repo.refreshWidget()

    class Factory(private val repo: MemoRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MemoViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return MemoViewModel(repo) as T
        }
    }
}

/** 분류 추가·이름 바꾸기 결과 — 화면이 한국어 문구로 바꿔 보여 준다. */
enum class KindEditResult {
    OK,
    EMPTY_NAME,
    DUPLICATE,
    LIMIT,
    BUILT_IN,
}
