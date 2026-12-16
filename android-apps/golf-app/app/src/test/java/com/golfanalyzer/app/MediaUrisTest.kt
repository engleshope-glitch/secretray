package com.golfanalyzer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 포토 피커 URI → 갤러리 항목 ID 변환 검증.
 *
 * Android 13+ 사진 선택기는 `content://media/picker/...` 모양의 읽기 전용 URI 를 주기 때문에,
 * 휴지통 이동 요청에 쓰려면 안에 든 MediaStore `_ID` 를 꺼내야 합니다.
 */
class MediaUrisTest {

    @Test
    fun `포토 피커 URI 경로에서 MediaStore ID 를 꺼낸다`() {
        assertEquals(
            1_000_004_877L,
            MediaUris.mediaIdFromPickerPath(
                "/picker/0/com.android.providers.media.photopicker/media/1000004877",
            ),
        )
        assertEquals(
            1234L,
            MediaUris.mediaIdFromPickerPath("/picker/0/media/1234"),
        )
    }

    @Test
    fun `갤러리·문서 URI 경로는 피커 ID 로 보지 않는다`() {
        assertNull(MediaUris.mediaIdFromPickerPath("/external/images/media/123"))
        assertNull(MediaUris.mediaIdFromPickerPath("/external_primary/images/media/123"))
        assertNull(MediaUris.mediaIdFromPickerPath(""))
        assertNull(MediaUris.mediaIdFromPickerPath(null))
        assertNull(MediaUris.mediaIdFromPickerPath("/picker/0/not-a-number"))
    }
}
