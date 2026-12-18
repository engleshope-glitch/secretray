package com.submaterialinventory.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** 엑셀 저장 이름·내용 변환 — 파일 입출력에서 앱이 넘겨받는 값을 지키는 규칙. */
class ExportFileTest {

    @Test
    fun `페이지가 준 이름을 그대로 쓴다`() {
        assertEquals("부자재재고_20261219_0745.csv", ExportFile.safeName("부자재재고_20261219_0745.csv"))
    }

    @Test
    fun `경로가 섞여 들어와도 파일 이름만 남긴다`() {
        assertEquals("재고.xlsx", ExportFile.safeName("../../etc/재고.xlsx"))
        assertEquals("재고.xlsx", ExportFile.safeName("C:\\Users\\a\\재고.xlsx"))
    }

    @Test
    fun `쓸 수 없는 글자는 밑줄로 바꾼다`() {
        assertEquals("부자_재고_1.xlsx", ExportFile.safeName("부자:재고|1.xlsx"))
        assertEquals("a_b.xlsx", ExportFile.safeName("a?b.xlsx"))
    }

    @Test
    fun `이름이 비면 기본 이름을 쓴다`() {
        assertEquals(ExportFile.FALLBACK_NAME, ExportFile.safeName(null))
        assertEquals(ExportFile.FALLBACK_NAME, ExportFile.safeName(""))
        assertEquals(ExportFile.FALLBACK_NAME, ExportFile.safeName("   "))
        assertEquals(ExportFile.FALLBACK_NAME, ExportFile.safeName("..."))
    }

    @Test
    fun `확장자가 없으면 엑셀 확장자를 붙인다`() {
        assertEquals("부자재재고.csv", ExportFile.safeName("부자재재고"))
        assertEquals("backup.csv", ExportFile.safeName("backup.txt"))
    }

    @Test
    fun `xls·csv·json 이름은 그대로 둔다`() {
        assertEquals("sheet.xls", ExportFile.safeName("sheet.xls"))
        assertEquals("list.csv", ExportFile.safeName("list.csv"))
        assertEquals("LIST.CSV", ExportFile.safeName("LIST.CSV"))
        assertEquals("부자재재고_백업_20261219_1010.json", ExportFile.safeName("부자재재고_백업_20261219_1010.json"))
        assertEquals("BACKUP.JSON", ExportFile.safeName("BACKUP.JSON"))
    }

    @Test
    fun `너무 긴 이름은 80자에서 자른다`() {
        val long = "가".repeat(200) + ".xlsx"
        val out = ExportFile.safeName(long)
        assertTrue(out.length <= 86)
        assertTrue(out.endsWith(".xlsx"))
    }

    @Test
    fun `base64 를 파일 바이트로 되돌린다`() {
        val text = "부자재재고 테스트"
        val b64 = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
        assertEquals(text, ExportFile.decodeBase64Text(b64))
        // 줄바꿈이 섞인 base64(브라우저 btoa 결과를 여러 줄로 넘길 때)도 읽는다.
        val wrapped = b64.chunked(4).joinToString("\n")
        assertEquals(text, ExportFile.decodeBase64Text(wrapped))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `빈 base64 는 거부한다`() {
        ExportFile.decodeBase64("   ")
    }

    @Test
    fun `확장자로 MIME 을 고른다`() {
        assertEquals(ExportFile.XLSX_MIME, ExportFile.mimeOf("부자재재고_20261219.xlsx"))
        assertEquals(ExportFile.XLS_MIME, ExportFile.mimeOf("old.xls"))
        assertEquals(ExportFile.CSV_MIME, ExportFile.mimeOf("list.csv"))
        assertEquals(ExportFile.JSON_MIME, ExportFile.mimeOf("부자재재고_백업_20261219.json"))
        // 모르는 이름이면 CSV 기본값(이 앱이 저장하는 기본은 CSV).
        assertEquals(ExportFile.CSV_MIME, ExportFile.mimeOf("파일"))
    }

    @Test
    fun `저장하는 파일인지 구분한다`() {
        assertTrue(ExportFile.isSupportedFile("a.xlsx"))
        assertTrue(ExportFile.isSupportedFile("a.CSV"))
        assertTrue(ExportFile.isSupportedFile("백업.json"))
        assertFalse(ExportFile.isSupportedFile("a.pdf"))
        assertFalse(ExportFile.isSupportedFile("a"))
    }

    @Test
    fun `엑셀 파일인지 구분한다`() {
        assertTrue(ExportFile.isSpreadsheet("a.xlsx"))
        assertTrue(ExportFile.isSpreadsheet("a.XLS"))
        assertTrue(ExportFile.isSpreadsheet("a.csv"))
        assertFalse(ExportFile.isSpreadsheet("a.pdf"))
        assertFalse(ExportFile.isSpreadsheet("백업.json"))
        assertFalse(ExportFile.isSpreadsheet("a"))
    }

    @Test
    fun `저장 완료 제목은 파일 종류에 맞춘다`() {
        // v1.1.1까지는 JSON 백업에도 "엑셀을 저장했어요" 가 떴다.
        assertEquals("백업 파일을 저장했어요", ExportFile.savedTitle("부자재재고_백업_20261219_0745.json"))
        assertEquals("엑셀을 저장했어요", ExportFile.savedTitle("부자재재고_20261219_0745.xlsx"))
        assertEquals("CSV 파일을 저장했어요", ExportFile.savedTitle("부자재재고_20261219_0745.csv"))
        assertEquals("엑셀을 저장했어요", ExportFile.savedTitle("old.xls"))
        assertEquals("파일을 저장했어요", ExportFile.savedTitle("이름없음"))
    }

    @Test
    fun `JSON 백업 파일인지 구분한다`() {
        assertTrue(ExportFile.isBackupFile("부자재재고_백업_20261219_0745.json"))
        assertTrue(ExportFile.isBackupFile("BACKUP.JSON"))
        assertFalse(ExportFile.isBackupFile("원판재고_20261218_1735.xlsx"))
        assertFalse(ExportFile.isBackupFile("json"))
    }

    @Test
    fun `페이지가 준 한글 이름을 바꾸지 않는다`() {
        // 웹앱은 `부자재재고_YYYYMMDD_HHmm.csv` 로 넘긴다. 앱은 이름을 손대지 않고 그대로 저장한다.
        val name = ExportFile.safeName("부자재재고_20261219_0745.csv")
        assertTrue(name.matches(Regex("부자재재고_\\d{8}_\\d{4}\\.csv")))
    }
}
