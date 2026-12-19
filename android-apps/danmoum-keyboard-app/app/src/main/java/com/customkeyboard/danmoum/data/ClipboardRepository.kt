package com.customkeyboard.danmoum.data

import com.customkeyboard.danmoum.core.ClipEntry
import com.customkeyboard.danmoum.core.ClipboardStore

/** 클립보드 히스토리·고정 문구를 SharedPreferences 에 영구 저장한다. */
class ClipboardRepository(private val prefs: Prefs) {
    private val store = ClipboardStore()

    init {
        reload()
    }

    /** 설정 화면에서 직접 고친 내용을 반영할 때 다시 읽는다. */
    fun reload() {
        store.loadHistory(prefs.clipboardHistoryRaw)
        store.loadPinned(prefs.clipboardPinnedRaw)
    }

    fun history(): List<ClipEntry> = store.history()
    fun pinned(): List<String> = store.pinned()
    fun historyCount(): Int = store.historyCount()
    fun pinnedCount(): Int = store.pinnedCount()
    fun isPinned(text: String): Boolean = store.isPinned(text)

    fun addHistory(text: String, now: Long): Boolean {
        val changed = store.addHistory(text, now)
        if (changed) save()
        return changed
    }

    fun removeHistoryAt(index: Int): Boolean {
        val changed = store.removeHistoryAt(index)
        if (changed) save()
        return changed
    }

    fun clearHistory(): Boolean {
        val changed = store.clearHistory()
        if (changed) save()
        return changed
    }

    fun pin(text: String): Boolean {
        val changed = store.pin(text)
        if (changed) save()
        return changed
    }

    fun unpin(text: String): Boolean {
        val changed = store.unpin(text)
        if (changed) save()
        return changed
    }

    private fun save() {
        prefs.clipboardHistoryRaw = store.encodeHistory()
        prefs.clipboardPinnedRaw = store.encodePinned()
    }
}
