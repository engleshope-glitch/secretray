package com.galaxycleaner.data

import android.content.Context
import com.galaxycleaner.core.logic.CleanerSettingsCodec
import com.galaxycleaner.core.logic.CleanupHistory
import com.galaxycleaner.core.logic.CustomFilter
import com.galaxycleaner.core.model.CleanupRecord
import com.galaxycleaner.core.model.PeriodFilter
import com.galaxycleaner.core.model.RecordingBucket
import com.galaxycleaner.core.model.ScanFolder

/**
 * v1.0.3 — 재시작해도 유지해야 하는 선택 값을한곳에 저장한다.
 *  - 마지막 정리 기간(스크린샷·다운로드), 대상 폴더
 *  - 마지막 통화 녹음 기간
 *  - 사용자 추가 필터(최소 크기·제외 확장자·최소 경과 일수)
 *  - 최근 정리 기록(일시·확보 용량·건수)
 *
 * 값 변환·복구는 [CleanerSettingsCodec]·[CleanupHistory] 의 순수 함수가 맡아 단위 테스트로 고정한다.
 */
class CleanerPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var screenshotFilter: PeriodFilter
        get() = CleanerSettingsCodec.parsePeriod(prefs.getString(KEY_SCREENSHOT_FILTER, null))
        set(value) {
            prefs.edit().putString(KEY_SCREENSHOT_FILTER, value.name).apply()
        }

    var screenshotFolders: Set<ScanFolder>
        get() = CleanerSettingsCodec.parseFolders(prefs.getString(KEY_SCREENSHOT_FOLDERS, null))
        set(value) {
            if (value.isEmpty()) return
            prefs.edit().putString(KEY_SCREENSHOT_FOLDERS, CleanerSettingsCodec.encodeFolders(value)).apply()
        }

    var recordingBucket: RecordingBucket
        get() = CleanerSettingsCodec.parseBucket(prefs.getString(KEY_RECORDING_BUCKET, null))
        set(value) {
            prefs.edit().putString(KEY_RECORDING_BUCKET, value.name).apply()
        }

    var customFilter: CustomFilter
        get() = CleanerSettingsCodec.parseCustomFilter(prefs.getString(KEY_CUSTOM_FILTER, null))
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_FILTER, CleanerSettingsCodec.encodeCustomFilter(value)).apply()
        }

    var history: List<CleanupRecord>
        get() = CleanupHistory.decode(prefs.getString(KEY_HISTORY, null))
        set(value) {
            prefs.edit().putString(KEY_HISTORY, CleanupHistory.encode(value)).apply()
        }

    fun addHistory(record: CleanupRecord): List<CleanupRecord> {
        val updated = CleanupHistory.add(history, record)
        history = updated
        return updated
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    private companion object {
        const val PREFS_NAME = "cleaner_prefs"
        const val KEY_SCREENSHOT_FILTER = "screenshot_filter"
        const val KEY_SCREENSHOT_FOLDERS = "screenshot_folders"
        const val KEY_RECORDING_BUCKET = "recording_bucket"
        const val KEY_CUSTOM_FILTER = "custom_filter"
        const val KEY_HISTORY = "cleanup_history"
    }
}
