package com.galaxycleaner.core

import com.galaxycleaner.core.logic.CameraGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraGuardTest {

    @Test
    fun `DCIM Camera 아래 파일은 보호된다`() {
        assertTrue(CameraGuard.isProtected("DCIM/Camera/IMG_20260101_101010.jpg"))
        assertTrue(CameraGuard.isProtected("/storage/emulated/0/DCIM/Camera/2026/IMG_1.jpg"))
        assertTrue(CameraGuard.isProtected("dcim/camera/IMG_1.jpg"))
        assertTrue(CameraGuard.isProtected("DCIM/Camera"))
        assertTrue(CameraGuard.isProtected("DCIM/Camera/"))
    }

    @Test
    fun `비슷한 이름의 다른 폴더는 보호하지 않는다`() {
        assertFalse(CameraGuard.isProtected("DCIM/Camera2/IMG_1.jpg"))
        assertFalse(CameraGuard.isProtected("DCIM/Screenshots/Screenshot_1.png"))
        assertFalse(CameraGuard.isProtected("Pictures/Screenshots/Screenshot_1.png"))
        assertFalse(CameraGuard.isProtected("Download/DCIM/Camera/IMG_1.jpg"))
        assertFalse(CameraGuard.isProtected("DCIM/CameraRawBackup/IMG_1.jpg"))
    }

    @Test
    fun `보호 대상은 목록에서 빠지고 개수로 보고된다`() {
        val safeFile = TestFixtures.file("a.png", "Pictures/Screenshots/a.png")
        val cameraFile = TestFixtures.file("b.jpg", "DCIM/Camera/b.jpg")
        val cameraNested = TestFixtures.file("c.jpg", "/storage/emulated/0/DCIM/Camera/2026/c.jpg")

        val (safe, blocked) = CameraGuard.partition(listOf(safeFile, cameraFile, cameraNested))

        assertEquals(listOf(safeFile), safe)
        assertEquals(2, blocked.size)
        assertEquals(listOf(safeFile), CameraGuard.filterDeletable(listOf(safeFile, cameraFile)))
    }

    @Test
    fun `저장소 절대 경로를 상대 경로로 바꾼다`() {
        assertEquals(
            "Download/update.apk",
            CameraGuard.toRelativePath("/storage/emulated/0/Download/update.apk"),
        )
        assertEquals(
            "Recordings/Call/a.m4a",
            CameraGuard.toRelativePath("/sdcard/Recordings/Call/a.m4a"),
        )
        assertEquals("DCIM/Camera/a.jpg", CameraGuard.toRelativePath("DCIM/Camera/a.jpg"))
    }
}
