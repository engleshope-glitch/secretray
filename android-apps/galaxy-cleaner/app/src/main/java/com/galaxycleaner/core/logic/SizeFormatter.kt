package com.galaxycleaner.core.logic

import java.util.Locale

/** 용량 표기. 화면마다 같은 규칙으로 보이도록 한 곳에서 처리한다. */
object SizeFormatter {

    private const val KB = 1024.0
    private const val MB = 1024.0 * 1024.0
    private const val GB = 1024.0 * 1024.0 * 1024.0

    fun format(bytes: Long): String {
        val value = if (bytes < 0L) 0L else bytes
        val kilobytes = value / KB
        val megabytes = value / MB
        val gigabytes = value / GB

        return when {
            value < 1024L -> "$value B"
            // 반올림으로 "1024 KB" 처럼 보이지 않도록 한 단계 위 단위로 넘긴다.
            kilobytes < 999.95 -> String.format(Locale.KOREA, "%.0f KB", kilobytes)
            megabytes < 999.95 -> String.format(Locale.KOREA, "%.1f MB", megabytes)
            else -> String.format(Locale.KOREA, "%.2f GB", gigabytes)
        }
    }

    /** "12.3 MB (12,894,208 bytes)" 처럼 상세 값을 함께 보여줄 때. */
    fun formatWithBytes(bytes: Long): String {
        val value = if (bytes < 0L) 0L else bytes
        return "${format(value)} (${String.format(Locale.KOREA, "%,d", value)} bytes)"
    }
}
