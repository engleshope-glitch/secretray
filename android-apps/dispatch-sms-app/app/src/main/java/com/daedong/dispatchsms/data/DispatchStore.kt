package com.daedong.dispatchsms.data

import android.content.Context
import com.daedong.dispatchsms.core.AppData
import com.daedong.dispatchsms.core.Defaults
import com.daedong.dispatchsms.core.ImportResult
import com.daedong.dispatchsms.core.StoreJson
import java.io.File
import java.io.IOException

/**
 * 앱 데이터를 기기 안 파일 하나에 저장합니다.
 * 인터넷을 쓰지 않으므로 서버·계정·동기화가 없습니다.
 */
class DispatchStore(private val context: Context) {

    private val file = File(context.filesDir, FILE_NAME)

    /** 불러오기(복원) 직전 데이터를 잠시 남겨 두는 파일. 되돌리기에만 씁니다. */
    private val preImportFile = File(context.filesDir, PRE_IMPORT_FILE_NAME)

    @Volatile
    private var savedSeq = 0L

    fun load(): AppData {
        if (!file.exists()) return Defaults.seed()
        val text = try {
            file.readText()
        } catch (e: IOException) {
            return Defaults.seed()
        }
        return when (val result = StoreJson.decode(text)) {
            is ImportResult.Success -> result.data
            is ImportResult.Failure -> {
                // 읽지 못한 파일은 지우지 않고 옆에 남겨 둡니다(사용자가 직접 되살릴 수 있게).
                runCatching { file.copyTo(File(context.filesDir, "$FILE_NAME.broken-${System.currentTimeMillis()}")) }
                Defaults.seed()
            }
        }
    }

    /** [seq] 가 작은(먼저 시작한) 저장은 건너뛰어, 늦게 끝난 옛 내용이 새 내용을 덮지 않게 합니다. */
    @Synchronized
    fun save(data: AppData, seq: Long = 0L) {
        if (seq in 1..savedSeq) return
        if (seq > savedSeq) savedSeq = seq
        try {
            val tmp = File(context.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(StoreJson.encode(data))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: IOException) {
            // 저장 실패는 앱을 멈추지 않습니다. 다음 수정 때 다시 저장됩니다.
        }
    }

    /**
     * 지금 데이터를 `불러오기 직전` 사본으로 남깁니다.
     * 백업 파일을 잘못 골라도 되돌릴 수 있게 하기 위한 것입니다(앱 안에만 보관).
     */
    fun savePreImport(data: AppData, at: Long = System.currentTimeMillis()) {
        try {
            preImportFile.writeText(StoreJson.encode(data, exportedAt = at))
        } catch (e: IOException) {
            // 사본을 못 남겨도 불러오기 자체를 막지는 않습니다.
        }
    }

    /** 불러오기 직전 사본과 그 시각. 없으면 null. */
    fun preImport(): Pair<AppData, Long>? {
        if (!preImportFile.exists()) return null
        val text = try {
            preImportFile.readText()
        } catch (e: IOException) {
            return null
        }
        return when (val result = StoreJson.decode(text)) {
            is ImportResult.Success -> result.data to result.exportedAt
            is ImportResult.Failure -> null
        }
    }

    /** 남겨 둔 사본을 지웁니다(되돌리기를 마쳤거나 사용자가 지울 때). */
    fun clearPreImport() {
        runCatching { preImportFile.delete() }
    }

    companion object {
        const val FILE_NAME = "dispatch_state.json"
        const val PRE_IMPORT_FILE_NAME = "dispatch_state.before-import.json"
    }
}
