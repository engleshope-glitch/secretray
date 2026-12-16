package com.galaxycleaner.core

import com.galaxycleaner.core.logic.EmptyFolderFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmptyFolderFinderTest {

    @Test
    fun `파일이 하나도 없는 폴더와 그 상위 폴더를 찾는다`() {
        val dirs = listOf(
            "Download",
            "Download/tmp",
            "Download/tmp/cache",
            "Download/keep",
            "Download/keep/sub",
        )
        val withFiles = setOf("Download/keep/sub")

        val empty = EmptyFolderFinder.findEmptyFolders(dirs, withFiles)

        assertEquals(listOf("Download/tmp", "Download/tmp/cache"), empty)
    }

    @Test
    fun `자식이 모두 비었으면 부모도 빈 폴더로 본다`() {
        val dirs = listOf("Download", "Download/a", "Download/a/b", "Download/a/b/c")

        val empty = EmptyFolderFinder.findEmptyFolders(dirs, emptySet())

        // 루트를 포함한 4개 모두 파일이 없다. 루트 제외는 호출부(스캐너)가 담당한다.
        assertEquals(4, empty.size)
        assertTrue(empty.contains("Download/a/b/c"))
        assertTrue(empty.contains("Download"))
    }

    @Test
    fun `파일을 직접 담은 폴더는 제외한다`() {
        val dirs = listOf("Download", "Download/one", "Download/two")
        val withFiles = setOf("Download/two")

        val empty = EmptyFolderFinder.findEmptyFolders(dirs, withFiles)

        assertEquals(listOf("Download/one"), empty)
    }

    @Test
    fun `폴더가 없으면 빈 목록`() {
        assertTrue(EmptyFolderFinder.findEmptyFolders(emptyList(), emptyList()).isEmpty())
    }
}
