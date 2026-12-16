package com.galaxycleaner.core

import com.galaxycleaner.core.logic.DeletePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 삭제 경로 선택(직접 삭제 vs 시스템 확인 창)과 대량 안내 조건. */
class DeletePolicyTest {

    @Test
    fun `전체 파일 접근 권한이 없으면 영구 삭제도 시스템 확인 창을 쓴다`() {
        assertTrue(DeletePolicy.useSystemRequests(sdkInt = 34, allFilesAccess = false, trash = false))
        assertTrue(DeletePolicy.useSystemRequests(sdkInt = 34, allFilesAccess = false, trash = true))
    }

    @Test
    fun `전체 파일 접근 권한이 있으면 영구 삭제는 직접 지운다`() {
        assertFalse(DeletePolicy.useSystemRequests(sdkInt = 34, allFilesAccess = true, trash = false))
    }

    @Test
    fun `휴지통 이동은 권한이 있어도 시스템 확인이 필요하다`() {
        assertTrue(DeletePolicy.useSystemRequests(sdkInt = 34, allFilesAccess = true, trash = true))
    }

    @Test
    fun `Android 10 이하는 항상 직접 삭제`() {
        assertFalse(DeletePolicy.useSystemRequests(sdkInt = 29, allFilesAccess = false, trash = false))
        assertFalse(DeletePolicy.useSystemRequests(sdkInt = 26, allFilesAccess = true, trash = true))
    }

    @Test
    fun `200개를 넘는 시스템 확인 작업에만 대량 안내를 띄운다`() {
        assertFalse(DeletePolicy.needsBulkGuide(200, 34, allFilesAccess = false, trash = false))
        assertTrue(DeletePolicy.needsBulkGuide(201, 34, allFilesAccess = false, trash = false))
        assertTrue(DeletePolicy.needsBulkGuide(19_882, 34, allFilesAccess = false, trash = false))
        // 직접 삭제 경로면 안내가 필요 없다.
        assertFalse(DeletePolicy.needsBulkGuide(19_882, 34, allFilesAccess = true, trash = false))
        // 휴지통은 권한이 있어도 확인 창이 필요하다.
        assertTrue(DeletePolicy.needsBulkGuide(19_882, 34, allFilesAccess = true, trash = true))
    }

    @Test
    fun `19,882개는 시스템 확인 창이 100번`() {
        assertEquals(100, DeletePolicy.requestCount(19_882))
        assertEquals(1, DeletePolicy.requestCount(200))
    }
}
