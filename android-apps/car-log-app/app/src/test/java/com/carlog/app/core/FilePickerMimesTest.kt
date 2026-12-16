package com.carlog.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 페이지의 `<input type="file" accept=".json">` 를 안드로이드 문서 선택기 MIME 으로 바꾸는 규칙. */
class FilePickerMimesTest {

    @Test
    fun jsonAcceptGetsJsonAndOctetStream() {
        val mimes = FilePickerMimes.mimeTypes(arrayOf(".json,application/json")).toList()
        assertTrue(mimes.contains("application/json"))
        assertTrue(mimes.contains("application/octet-stream"))
    }

    @Test
    fun csvAcceptGetsCsv() {
        val mimes = FilePickerMimes.mimeTypes(arrayOf(".csv")).toList()
        assertTrue(mimes.contains("text/csv"))
    }

    @Test
    fun unknownAcceptOpensEverything() {
        assertEquals(listOf(FilePickerMimes.ALL), FilePickerMimes.mimeTypes(arrayOf(".bogus")).toList())
    }

    @Test
    fun noAcceptOpensEverything() {
        assertEquals(listOf(FilePickerMimes.ALL), FilePickerMimes.mimeTypes(null).toList())
    }
}
