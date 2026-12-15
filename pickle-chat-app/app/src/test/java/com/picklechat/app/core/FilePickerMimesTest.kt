package com.picklechat.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FilePickerMimesTest {

    @Test
    fun `accept 가 없으면 전체 파일`() {
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(null))
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(emptyArray()))
    }

    @Test
    fun `이미지는 image 로 연다`() {
        assertArrayEquals(arrayOf("image/*"), FilePickerMimes.mimeTypes(arrayOf(".png,.jpg")))
    }

    @Test
    fun `JSON 은 octet-stream 도 함께`() {
        val mimes = FilePickerMimes.mimeTypes(arrayOf("application/json")).toList()
        assertEquals(listOf("application/json", "text/json", "application/octet-stream"), mimes)
    }

    @Test
    fun `모르는 확장자만 있으면 전체 파일`() {
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(arrayOf(".xyz")))
    }

    @Test
    fun `전체 허용은 그대로`() {
        assertArrayEquals(arrayOf("*/*"), FilePickerMimes.mimeTypes(arrayOf("*/*,.png")))
    }
}
