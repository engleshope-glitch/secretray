package com.submaterialinventory.app.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

/**
 * 백업·내보내기 파일을 조각으로 나눠 받는 [ChunkedSave] 검증.
 *
 * JS 훅은 파일을 48KB(3의 배수) 조각으로 잘라 **조각마다 따로 base64** 로 만들어 보낸다.
 * 여기서는 그와 똑같이 조각별로 인코딩한 값을 appendBase64 로 이어 붙여, 원본 바이트와
 * 정확히 같아지는지(한글 UTF-8 JSON 포함) 확인한다.
 */
class ChunkedSaveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun base64Chunks(bytes: ByteArray, chunk: Int): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < bytes.size) {
            val end = minOf(i + chunk, bytes.size)
            out.add(Base64.getEncoder().encodeToString(bytes.copyOfRange(i, end)))
            i = end
        }
        return out
    }

    @Test
    fun `조각으로 나눠 받은 백업 JSON 이 원본 바이트와 같아진다`() {
        val text = buildString {
            append("{\"app\":\"sub-material-inventory\",\"kind\":\"backup\",\"items\":[")
            for (i in 1..400) {
                if (i > 1) append(',')
                append("{\"id\":\"it-$i\",\"company\":\"대한알미늄\",\"site\":\"김천현장\",\"color\":\"화이트\",\"note\":\"비고 메모 $i\"}")
            }
            append("]}")
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        val chunks = base64Chunks(bytes, 16 * 1024)
        assertTrue("청크가 여러 개여야 한다", chunks.size > 1)

        val save = ChunkedSave("부자재재고_백업_20261219_0745.json", File(tmp.root, "a.part"))
        chunks.forEach { assertTrue(save.appendBase64(it)) }
        save.close()

        assertFalse(save.failed)
        assertEquals(bytes.size.toLong(), save.size)
        assertArrayEquals(bytes, save.file.readBytes())
    }

    @Test
    fun `청크 크기가 3의 배수라 조각마다 base64 가 깔끔하게 떨어진다`() {
        assertEquals(0, ChunkedSave.CHUNK_BYTES % 3)
        val raw = ByteArray(200_000) { (it % 251).toByte() }
        val save = ChunkedSave("big.json", File(tmp.root, "b.part"))
        base64Chunks(raw, ChunkedSave.CHUNK_BYTES).forEach { assertTrue(save.appendBase64(it)) }
        save.close()
        assertArrayEquals(raw, save.file.readBytes())
    }

    @Test
    fun `조각 크기가 3의 배수가 아니어도 각 조각이 온전한 base64 면 그대로 이어 쓴다`() {
        val raw = "부자재재고 백업 테스트 ".repeat(20).toByteArray(Charsets.UTF_8)
        val save = ChunkedSave("x.json", File(tmp.root, "c.part"))
        base64Chunks(raw, 7).forEach { assertTrue(save.appendBase64(it)) }
        save.close()
        assertArrayEquals(raw, save.file.readBytes())
    }

    @Test
    fun `빈 조각은 아무것도 쓰지 않고 성공으로 본다`() {
        val save = ChunkedSave("x.json", File(tmp.root, "d.part"))
        assertTrue(save.appendBase64(""))
        assertEquals(0L, save.size)
        assertTrue(save.isEmpty())
        save.close()
    }

    @Test
    fun `깨진 base64 를 받으면 실패로 표시하고 더 받지 않는다`() {
        val save = ChunkedSave("x.json", File(tmp.root, "e.part"))
        assertTrue(save.appendBase64(Base64.getEncoder().encodeToString("앞부분".toByteArray())))
        assertFalse(save.appendBase64("!!!not-base64!!!"))
        assertTrue(save.failed)
        // 실패한 뒤에는 올바른 조각도 받지 않는다.
        assertFalse(save.appendBase64(Base64.getEncoder().encodeToString("뒷부분".toByteArray())))
        save.discard()
        assertFalse(save.file.exists())
    }

    @Test
    fun `null 조각도 깨진 값으로 막는다`() {
        val save = ChunkedSave("x.json", File(tmp.root, "f.part"))
        assertFalse(save.appendBase64(null))
        assertTrue(save.failed)
        save.discard()
    }

    @Test
    fun `상한을 넘으면 거부하고 실패로 표시한다`() {
        val save = ChunkedSave("x.json", File(tmp.root, "g.part"), maxBytes = 10)
        assertTrue(save.appendBase64(Base64.getEncoder().encodeToString("12345".toByteArray())))
        // 5 + 6 = 11 > 10 → 거부
        assertFalse(save.appendBase64(Base64.getEncoder().encodeToString("123456".toByteArray())))
        assertTrue(save.failed)
        assertEquals(5L, save.size)
        assertEquals(5L, save.file.length())
        save.discard()
    }

    @Test
    fun `취소하면 받던 파일을 지운다`() {
        val file = File(tmp.root, "h.part")
        val save = ChunkedSave("x.json", File(tmp.root, "h.part"))
        assertTrue(save.appendBase64(Base64.getEncoder().encodeToString("내용".toByteArray())))
        save.discard()
        assertFalse(file.exists())
    }

    @Test
    fun `상한은 64MB 다`() {
        assertEquals(64L * 1024 * 1024, ChunkedSave.MAX_BYTES)
    }
}
