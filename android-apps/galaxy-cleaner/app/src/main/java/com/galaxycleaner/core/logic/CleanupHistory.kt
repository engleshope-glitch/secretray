package com.galaxycleaner.core.logic

import com.galaxycleaner.core.model.CleanupRecord

/**
 * 최근 정리 기록 목록과 저장 문자열 변환(순수 로직).
 *
 * 저장 형식(한 줄에 한 건):
 *   `finishedAt|freedBytes|removedCount|trash(0/1)|sectionLabel`
 * 값 안에 구분자·줄바꿈이 들어가도 깨지지 않도록 %, |, 줄바꿈을 이스케이프한다.
 */
object CleanupHistory {

    const val MAX_ENTRIES = 10

    /** 새 기록을 맨 앞에 넣고 최신순으로 [max]개까지만 남긴다. */
    fun add(
        existing: List<CleanupRecord>,
        record: CleanupRecord,
        max: Int = MAX_ENTRIES,
    ): List<CleanupRecord> {
        if (max <= 0) return emptyList()
        return (existing + record)
            .sortedByDescending { it.finishedAt }
            .take(max)
    }

    fun encode(records: List<CleanupRecord>): String =
        records.joinToString("\n") { record ->
            listOf(
                record.finishedAt.toString(),
                record.freedBytes.toString(),
                record.removedCount.toString(),
                if (record.trash) "1" else "0",
                escape(record.sectionLabel),
            ).joinToString("|")
        }

    /** 깨진 줄·값이 있으면 그 줄만 건너뛴다. */
    fun decode(raw: String?): List<CleanupRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line -> decodeLine(line) }
            .sortedByDescending { it.finishedAt }
            .take(MAX_ENTRIES)
    }

    private fun decodeLine(line: String): CleanupRecord? {
        val parts = line.split('|')
        if (parts.size < 5) return null
        val finishedAt = parts[0].toLongOrNull() ?: return null
        val freedBytes = parts[1].toLongOrNull() ?: return null
        val removedCount = parts[2].toIntOrNull() ?: return null
        val trash = when (parts[3]) {
            "1" -> true
            "0" -> false
            else -> return null
        }
        if (finishedAt <= 0L || freedBytes < 0L || removedCount < 0) return null
        val label = unescape(parts.subList(4, parts.size).joinToString("|"))
        return CleanupRecord(
            finishedAt = finishedAt,
            freedBytes = freedBytes,
            removedCount = removedCount,
            sectionLabel = label,
            trash = trash,
        )
    }

    private fun escape(value: String): String = buildString {
        for (ch in value) {
            when (ch) {
                '%' -> append("%25")
                '|' -> append("%7C")
                '\n' -> append("%0A")
                else -> append(ch)
            }
        }
    }

    private fun unescape(value: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '%' && i + 2 < value.length) {
                val code = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar())
                    i += 3
                    continue
                }
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }
}
