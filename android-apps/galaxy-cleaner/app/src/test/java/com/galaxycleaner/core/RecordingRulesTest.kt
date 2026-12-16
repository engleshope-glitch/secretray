package com.galaxycleaner.core

import com.galaxycleaner.core.logic.RecordingRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingRulesTest {

    @Test
    fun `삼성 기본 통화 녹음 폴더를 알아본다`() {
        assertTrue(RecordingRules.isCallRecordingPath("Recordings/Call/01012345678_20260101_101010.m4a"))
        assertTrue(RecordingRules.isCallRecordingPath("Call/01012345678_20260101_101010.m4a"))
        assertTrue(RecordingRules.isCallRecordingPath("Recordings/Call recordings/a.m4a"))
        assertTrue(RecordingRules.isCallRecordingPath("Sounds/Call/a.m4a"))
        assertTrue(RecordingRules.isCallRecordingPath("/storage/emulated/0/Recordings/Call/a.m4a"))
    }

    @Test
    fun `통화와 무관한 오디오 폴더는 제외한다`() {
        assertFalse(RecordingRules.isCallRecordingPath("Recordings/Voice Recorder/memo.m4a"))
        assertFalse(RecordingRules.isCallRecordingPath("Music/Call Me Maybe.mp3"))
        assertFalse(RecordingRules.isCallRecordingPath("Download/podcast.mp3"))
        assertFalse(RecordingRules.isCallRecordingPath("Recordings/a.m4a"))
    }

    @Test
    fun `오디오 파일만 통화 녹음으로 인정한다`() {
        val audio = TestFixtures.file("a.m4a", "Recordings/Call/a.m4a", mime = "audio/mp4")
        val image = TestFixtures.file("a.jpg", "Recordings/Call/a.jpg", mime = "image/jpeg")

        assertTrue(RecordingRules.isCallRecording(audio))
        assertFalse(RecordingRules.isCallRecording(image))
    }

    @Test
    fun `Recordings 루트 판별은 대체 스캔에만 쓴다`() {
        assertTrue(RecordingRules.isUnderRecordingsRoot("Recordings/anything.m4a"))
        assertFalse(RecordingRules.isUnderRecordingsRoot("Music/anything.m4a"))
    }
}
