package com.customkeyboard.danmoum.core

import java.util.Base64

/** 클립보드 최근 항목 한 건 */
data class ClipEntry(val text: String, val time: Long = 0L)

/**
 * 클립보드 히스토리(최대 50건)와 고정 문구 목록을 관리한다(순수 Kotlin).
 * 저장 문자열은 줄 단위 + URL-safe Base64 라 어떤 문자도 안전하게 왕복한다.
 */
class ClipboardStore(
    private val historyLimit: Int = DEFAULT_HISTORY_LIMIT,
    private val pinnedLimit: Int = DEFAULT_PINNED_LIMIT,
    private val maxTextLength: Int = DEFAULT_MAX_TEXT_LENGTH,
) {
    private val historyList = ArrayList<ClipEntry>()
    private val pinnedList = ArrayList<String>()

    fun history(): List<ClipEntry> = historyList.toList()
    fun pinned(): List<String> = pinnedList.toList()
    fun historyCount(): Int = historyList.size
    fun pinnedCount(): Int = pinnedList.size

    /** 최근 히스토리에 추가. 같은 내용이 있으면 맨 앞으로 끌어올린다. 공백뿐이면 무시(false). */
    fun addHistory(text: String, now: Long): Boolean {
        val clean = sanitize(text) ?: return false
        val existing = historyList.indexOfFirst { it.text == clean }
        if (existing >= 0) historyList.removeAt(existing)
        historyList.add(0, ClipEntry(clean, now))
        while (historyList.size > historyLimit) historyList.removeAt(historyList.size - 1)
        return true
    }

    fun removeHistoryAt(index: Int): Boolean {
        if (index !in historyList.indices) return false
        historyList.removeAt(index)
        return true
    }

    fun clearHistory(): Boolean {
        if (historyList.isEmpty()) return false
        historyList.clear()
        return true
    }

    /** 고정 문구 추가. 이미 있으면 false. */
    fun pin(text: String): Boolean {
        val clean = sanitize(text) ?: return false
        if (pinnedList.contains(clean)) return false
        pinnedList.add(0, clean)
        while (pinnedList.size > pinnedLimit) pinnedList.removeAt(pinnedList.size - 1)
        return true
    }

    fun unpin(text: String): Boolean = pinnedList.remove(text)

    fun unpinAt(index: Int): Boolean {
        if (index !in pinnedList.indices) return false
        pinnedList.removeAt(index)
        return true
    }

    /** 고정 문구 내용 수정. 같은 내용이 다른 자리에 있으면 그쪽을 지워 중복을 없앤다. */
    fun updatePinnedAt(index: Int, newText: String): Boolean {
        val clean = sanitize(newText) ?: return false
        if (index !in pinnedList.indices) return false
        pinnedList[index] = clean
        var i = pinnedList.size - 1
        while (i >= 0) {
            if (i != index && pinnedList[i] == clean) pinnedList.removeAt(i)
            i--
        }
        return true
    }

    fun isPinned(text: String): Boolean = pinnedList.contains(text)

    // ---- 저장 문자열 직렬화 ----

    fun encodeHistory(): String = historyList.joinToString("\n") { entry ->
        "${entry.time.toString(36)}.${encode(entry.text)}"
    }

    fun loadHistory(encoded: String) {
        historyList.clear()
        if (encoded.isEmpty()) return
        for (line in encoded.split('\n')) {
            if (line.isEmpty()) continue
            val dot = line.indexOf('.')
            if (dot <= 0) continue
            val time = line.substring(0, dot).toLongOrNull(36) ?: 0L
            val text = decode(line.substring(dot + 1)) ?: continue
            if (text.isNotBlank()) historyList.add(ClipEntry(text, time))
        }
        while (historyList.size > historyLimit) historyList.removeAt(historyList.size - 1)
    }

    fun encodePinned(): String = pinnedList.joinToString("\n") { encode(it) }

    fun loadPinned(encoded: String) {
        pinnedList.clear()
        if (encoded.isEmpty()) return
        for (line in encoded.split('\n')) {
            if (line.isEmpty()) continue
            val text = decode(line) ?: continue
            if (text.isNotBlank() && !pinnedList.contains(text)) pinnedList.add(text)
        }
        while (pinnedList.size > pinnedLimit) pinnedList.removeAt(pinnedList.size - 1)
    }

    private fun sanitize(text: String): String? {
        if (text.isBlank()) return null
        return if (text.length > maxTextLength) text.substring(0, maxTextLength) else text
    }

    private fun encode(text: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))

    private fun decode(text: String): String? = try {
        String(Base64.getUrlDecoder().decode(text), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        null
    }

    companion object {
        const val DEFAULT_HISTORY_LIMIT = 50
        const val DEFAULT_PINNED_LIMIT = 100
        const val DEFAULT_MAX_TEXT_LENGTH = 4000
    }
}
