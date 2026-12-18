package com.galaxycleaner.core.model

/** 정리 한 번의 결과 기록. 화면 맨 위 "최근 정리 기록"에 보여 준다. */
data class CleanupRecord(
    /** 정리가 끝난 시각(epoch millis). */
    val finishedAt: Long,
    /** 실제로 확보한 용량(byte). */
    val freedBytes: Long,
    /** 정리한 파일 수(빈 폴더만 지운 경우는 폴더 수). */
    val removedCount: Int,
    /** 어느 탭에서 정리했는지(화면에 보여 줄 이름). */
    val sectionLabel: String,
    /** 휴지통으로 이동했는지(true) 완전히 삭제했는지(false). */
    val trash: Boolean = false,
)
