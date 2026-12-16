package com.galaxycleaner.core

import com.galaxycleaner.core.logic.SizeFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class SizeFormatterTest {

    @Test
    fun `바이트 단위는 그대로 보여 준다`() {
        assertEquals("0 B", SizeFormatter.format(0))
        assertEquals("512 B", SizeFormatter.format(512))
        assertEquals("1023 B", SizeFormatter.format(1023))
    }

    @Test
    fun `킬로바이트와 메가바이트를 구분한다`() {
        assertEquals("1 KB", SizeFormatter.format(1024))
        assertEquals("600 KB", SizeFormatter.format(600L * 1024))
        assertEquals("5.0 MB", SizeFormatter.format(5L * 1024 * 1024))
        assertEquals("1.00 GB", SizeFormatter.format((1024L * 1024 * 1024) - 1))
    }

    @Test
    fun `기가바이트는 소수 둘째 자리까지`() {
        assertEquals("1.00 GB", SizeFormatter.format(1024L * 1024 * 1024))
        assertEquals("2.50 GB", SizeFormatter.format((5L * 1024 * 1024 * 1024) / 2))
    }

    @Test
    fun `음수는 0으로 처리한다`() {
        assertEquals("0 B", SizeFormatter.format(-100))
    }

    @Test
    fun `상세 표기는 천 단위 구분자를 쓴다`() {
        assertEquals("1.0 MB (1,048,576 bytes)", SizeFormatter.formatWithBytes(1_048_576))
    }
}
