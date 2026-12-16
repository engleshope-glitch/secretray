package com.galaxycleaner.core.logic

import java.util.Locale

/**
 * 대량 삭제를 몇 개 단위로 나눌지 정하는 규칙.
 *
 * 통화 녹음 2만 개(19,882개)를 한 번에 `MediaStore.createDeleteRequest` 에 넘기면
 * URI 목록이 Binder 트랜잭션 한도(1MB)를 넘어 앱이 응답 없음(ANR) 상태가 된다.
 * 그래서 삭제·휴지통 이동은 항상 [DEFAULT_CHUNK_SIZE] (200개, 최대 250개) 단위로
 * 나누어 순서대로 처리한다.
 */
object DeleteChunking {

    /** 한 번에 처리하는 기본 개수. */
    const val DEFAULT_CHUNK_SIZE = 200

    /** 시스템 요청 한 건에 넣을 수 있는 최대 개수. */
    const val MAX_CHUNK_SIZE = 250

    /** 너무 잘게 나누지 않도록 두는 최소 개수. */
    const val MIN_CHUNK_SIZE = 50

    /** 요청한 청크 크기를 안전한 범위로 맞춘다. 0 이하이면 기본값. */
    fun sanitizeChunkSize(requested: Int): Int = when {
        requested <= 0 -> DEFAULT_CHUNK_SIZE
        requested < MIN_CHUNK_SIZE -> MIN_CHUNK_SIZE
        requested > MAX_CHUNK_SIZE -> MAX_CHUNK_SIZE
        else -> requested
    }

    /** 목록을 순서를 유지한 채 정해진 개수씩 나눈다. 빈 목록은 빈 결과. */
    fun <T> split(items: List<T>, chunkSize: Int = DEFAULT_CHUNK_SIZE): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        return items.chunked(sanitizeChunkSize(chunkSize))
    }

    /** 전체 개수를 청크 크기로 나눈 묶음 수(올림). */
    fun chunkCount(total: Int, chunkSize: Int = DEFAULT_CHUNK_SIZE): Int {
        if (total <= 0) return 0
        val size = sanitizeChunkSize(chunkSize)
        return (total + size - 1) / size
    }

    /** 진행률 0.0~1.0. 처리 개수가 전체를 넘어도 1.0 으로 자른다. */
    fun progressFraction(processed: Int, total: Int): Float = when {
        total <= 0 -> 1f
        processed <= 0 -> 0f
        processed >= total -> 1f
        else -> processed.toFloat() / total
    }

    /** "19,882" 처럼 세 자리마다 쉼표를 넣는다. */
    fun formatCount(count: Int): String =
        String.format(Locale.KOREA, "%,d", count.coerceAtLeast(0))

    /** "1,250 / 19,882개 삭제 중…" 처럼 진행 문구를 만든다. */
    fun progressLabel(processed: Int, total: Int, verb: String = "삭제"): String =
        "${formatCount(processed)} / ${formatCount(total)}개 $verb 중…"
}
