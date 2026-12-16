package com.carlog.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** 내보내기 파일 이름·MIME·base64 되돌리기 — 다운로드 폴더에 안전한 이름으로 저장되는지. */
class ExportFileTest {

    @Test
    fun jsonNameStaysJson() {
        assertEquals("차계부-백업-2026-12-14.json", ExportFile.safeName("차계부-백업-2026-12-14.json"))
        assertEquals("차계부-가계부호환-2026-12-14.csv", ExportFile.safeName("차계부-가계부호환-2026-12-14.csv"))
    }

    @Test
    fun pathTraversalIsCut() {
        assertEquals("x.json", ExportFile.safeName("../../x.json"))
        assertEquals("evil.json", ExportFile.safeName("C:\\Users\\evil.json"))
    }

    @Test
    fun illegalCharactersAreReplaced() {
        val name = ExportFile.safeName("차계부:백업*2026?.json")
        assertEquals("차계부_백업_2026_.json", name)
    }

    @Test
    fun missingOrUnknownExtensionFallsBack() {
        assertEquals("backup.json", ExportFile.safeName("backup"))
        assertEquals("backup.json", ExportFile.safeName("backup.exe"))
        assertEquals(ExportFile.FALLBACK_NAME, ExportFile.safeName(null))
        assertEquals(ExportFile.FALLBACK_NAME, ExportFile.safeName("   "))
        assertEquals("data.csv", ExportFile.safeName("data", "차계부-가계부호환.csv"))
    }

    @Test
    fun longNameIsTrimmed() {
        val long = "가".repeat(200) + ".json"
        val name = ExportFile.safeName(long)
        assertTrue(name.length <= 85)
        assertTrue(name.endsWith(".json"))
    }

    @Test
    fun mimeFollowsExtension() {
        assertEquals("application/json", ExportFile.mimeOf("a.json"))
        assertEquals("text/csv", ExportFile.mimeOf("a.CSV"))
        assertEquals(ExportFile.OCTET_MIME, ExportFile.mimeOf("a.unknown"))
        assertTrue(ExportFile.isDataFile("a.json"))
        assertTrue(ExportFile.isDataFile("A.CSV"))
        assertFalse(ExportFile.isDataFile("a.xlsx"))
    }

    @Test
    fun base64RoundTripKeepsKoreanText() {
        val text = """{"app":"car-log","data":{"vehicles":[{"name":"아반떼"}]}}"""
        val encoded = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
        assertEquals(text, ExportFile.decodeBase64Text(encoded))
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyBase64IsRejected() {
        ExportFile.decodeBase64("   ")
    }
}
