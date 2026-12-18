package com.submaterialinventory.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `<input type="file" accept=".xlsx,.xls,.csv">` 를 안드로이드 문서 선택기 MIME 으로 바꾸는 규칙. */
class FilePickerMimesTest {

    private val xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    @Test
    fun `엑셀과 csv 확장자를 MIME 으로 바꾼다`() {
        val mimes = FilePickerMimes.mimeTypes(arrayOf(".xlsx", ".xls", ".csv"))
        assertTrue(mimes.contains(xlsx))
        assertTrue(mimes.contains("application/vnd.ms-excel"))
        assertTrue(mimes.contains("text/csv"))
        // 기기가 엑셀을 octet-stream 으로 알려도 목록에서 사라지지 않게 함께 넣는다.
        assertTrue(mimes.contains("application/octet-stream"))
    }

    @Test
    fun `accept 가 한 문자열로 와도 나눈다`() {
        val mimes = FilePickerMimes.mimeTypes(arrayOf(".xlsx,.xls,.csv"))
        assertTrue(mimes.contains(xlsx))
        assertTrue(mimes.contains("text/csv"))
    }

    @Test
    fun `json 백업 파일도 문서 선택기에서 보이게 한다`() {
        val mimes = FilePickerMimes.mimeTypes(arrayOf(".json", "application/json"))
        assertTrue(mimes.contains("application/json"))
        assertTrue(mimes.contains("text/json"))
        // 기기가 json 을 octet-stream 으로 알려도 목록에서 사라지지 않게.
        assertTrue(mimes.contains("application/octet-stream"))
        assertTrue(!mimes.contains(xlsx))
    }

    @Test
    fun `accept 가 없으면 모든 파일을 연다`() {
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(null))
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(emptyArray()))
    }

    @Test
    fun `모르는 확장자만 있으면 모든 파일을 연다`() {
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(arrayOf(".hwp")))
    }

    @Test
    fun `별표는 그대로 모든 파일`() {
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(arrayOf("*/*")))
    }

    @Test
    fun `중복은 한 번만 넣는다`() {
        val mimes = FilePickerMimes.mimeTypes(arrayOf(".xlsx", xlsx, ".XLSX"))
        assertTrue(mimes.size <= 3) // xlsx + xls? 없음 + octet-stream
        assertTrue(mimes.count { it == xlsx } == 1)
    }
}
