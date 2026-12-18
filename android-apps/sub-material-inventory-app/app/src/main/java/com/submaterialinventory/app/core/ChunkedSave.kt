package com.submaterialinventory.app.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 페이지가 만든 파일(엑셀·CSV·JSON 백업)을 **조각으로 나눠** 받아 임시 파일에 차례로 쓰는 동안의 상태.
 *
 * v1.1.1까지는 파일 전체를 base64 문자열 하나로 만들어 JS 다리(`saveXlsx`)에 한 번에 넘겼다.
 * 백업 JSON이 커지면 (1) JS 쪽에서 전체를 이진 문자열 + base64 문자열로 두 번 복사하고,
 * (2) 그 큰 문자열이 JNI·브리지를 거쳐 Java 힙에도 통째로 올라와, 큰 백업에서 렌더러/앱이
 * 메모리 부족으로 종료될 수 있었다. 이제 JS는 48KB(3의 배수) 조각마다 base64를 따로 만들어
 * `appendSave`로 넘기고, 여기서는 조각을 받은 그대로 디코드해 임시 파일에 이어 쓴다.
 *
 * - 크기 상한을 넘거나 base64가 깨지면 그 자리에서 멈추고(false) 실패로 표시한다.
 * - [discard]는 쓰던 파일을 닫고 지운다(취소·실패 정리).
 * - 안드로이드 클래스에 기대지 않아 JVM 단위 테스트로 그대로 검증한다.
 */
class ChunkedSave(
    val name: String,
    val file: File,
    private val maxBytes: Long = MAX_BYTES,
) : AutoCloseable {

    private var out: FileOutputStream? = null
    private var closed = false
    private var broken = false

    /** 지금까지 받아 쓴 바이트 수. */
    var size: Long = 0
        private set

    /** base64가 깨졌거나 상한을 넘어 더 받을 수 없는 상태. */
    val failed: Boolean
        get() = broken

    init {
        file.parentFile?.mkdirs()
        out = FileOutputStream(file)
    }

    /**
     * base64 조각 하나를 이어 쓴다. 조각은 그 자체로 올바른 base64여야 한다(여러 조각을 합쳐
     * 다시 디코드하지 않는다 — JS가 조각마다 따로 `btoa` 해서 보낸다).
     * 잘못된 조각이거나 상한을 넘으면 false를 돌려주고 실패 상태로 바꾼다.
     */
    @Synchronized
    fun appendBase64(base64: String?): Boolean {
        if (closed || broken) return false
        if (base64 == null) {
            broken = true
            return false
        }
        if (base64.isBlank()) return true
        val bytes = try {
            ExportFile.decodeBase64(base64)
        } catch (e: IllegalArgumentException) {
            broken = true
            return false
        }
        if (bytes.isEmpty()) return true
        if (size + bytes.size > maxBytes) {
            broken = true
            return false
        }
        return try {
            val stream = out
            if (stream == null) {
                broken = true
                return false
            }
            stream.write(bytes)
            size += bytes.size
            true
        } catch (e: IOException) {
            broken = true
            false
        }
    }

    /** 내용이 하나도 없으면 저장할 것이 없다. */
    @Synchronized
    fun isEmpty(): Boolean = size <= 0L

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try {
            out?.close()
        } catch (_: IOException) {
        }
        out = null
    }

    /** 쓰던 파일을 닫고 지운다(취소·실패 정리). */
    @Synchronized
    fun discard() {
        close()
        try {
            file.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        /** 한 파일의 상한 — 백업 JSON이 이보다 클 일은 없고, 잘못된 입력으로 저장소를 채우지 않게 한다. */
        const val MAX_BYTES: Long = 64L * 1024 * 1024

        /** JS가 한 조각에 보내는 최대 바이트. 3의 배수라 조각마다 base64가 깔끔하게 떨어진다. */
        const val CHUNK_BYTES: Int = 48 * 1024
    }
}
