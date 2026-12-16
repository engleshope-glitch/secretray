package com.ledgermanager.ledger.core

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 다운로드 폴더 저장 파일 이름·MIME 규칙 (v1.0.15).
 * 웹 화면이 넘긴 이름(한글·경로 문자·아주 긴 이름)이 MediaStore 에 안전하게 들어가는지 확인한다.
 */
class BackupFileTest {

    /* ---------------- 이름 다듬기 ---------------- */

    @Test
    fun keepsPlainKoreanName() {
        assertEquals("가계부-내역-20261216.csv", BackupFile.safeDownloadName("가계부-내역-20261216.csv", BackupFile.FALLBACK_CSV))
    }

    @Test
    fun replacesPathAndWildcardCharacters() {
        assertEquals("a_b_c_d_e_f_g_h_i_.csv", BackupFile.safeDownloadName("a/b\\c:d*e?f\"g<h>i|.csv", BackupFile.FALLBACK_CSV))
    }

    @Test
    fun nullNameUsesFallback() {
        assertEquals(BackupFile.FALLBACK_JSON, BackupFile.safeDownloadName(null, BackupFile.FALLBACK_JSON))
        assertEquals(BackupFile.FALLBACK_CSV, BackupFile.safeDownloadName(null, BackupFile.FALLBACK_CSV))
    }

    @Test
    fun blankOrOnlyUnsafeCharactersUseFallback() {
        assertEquals(BackupFile.FALLBACK_CSV, BackupFile.safeDownloadName("   ", BackupFile.FALLBACK_CSV))
        assertEquals(BackupFile.FALLBACK_CSV, BackupFile.safeDownloadName("///////", BackupFile.FALLBACK_CSV))
    }

    @Test
    fun trimsSurroundingSpaces() {
        assertEquals("백업.json", BackupFile.safeDownloadName("  백업.json  ", BackupFile.FALLBACK_JSON))
    }

    @Test
    fun truncatesLongNamesTo80() {
        val long = "가".repeat(200) + ".csv"
        assertEquals(80, BackupFile.safeDownloadName(long, BackupFile.FALLBACK_CSV).length)
    }

    @Test
    fun defaultFallbackIsJsonBackupName() {
        assertEquals(BackupFile.FALLBACK_JSON, BackupFile.safeDownloadName(null))
    }

    /* ---------------- MIME ---------------- */

    @Test
    fun csvMime() {
        assertEquals("text/csv", BackupFile.mimeFor("가계부-내역-20261216.csv"))
        assertEquals("text/csv", BackupFile.mimeFor("LEDGER.CSV"))
    }

    @Test
    fun jsonMimeForEverythingElse() {
        assertEquals("application/json", BackupFile.mimeFor("가계부-백업-20261216.json"))
        assertEquals("application/json", BackupFile.mimeFor("이름없음"))
    }

    /* ---------------- 토스트 이름 ---------------- */

    @Test
    fun kindLabelFollowsExtension() {
        assertEquals("CSV", BackupFile.kindLabel("가계부-내역.csv"))
        assertEquals("JSON", BackupFile.kindLabel("가계부-백업.json"))
        assertEquals("JSON", BackupFile.kindLabel("확장자없음"))
    }
}
