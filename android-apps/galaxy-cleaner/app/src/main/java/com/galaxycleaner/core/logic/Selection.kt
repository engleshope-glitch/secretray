package com.galaxycleaner.core.logic

/** 체크 상태 조작(순수 함수). 화면 상태를 예측 가능하게 유지한다. */
object Selection {

    fun toggle(current: Set<String>, id: String): Set<String> =
        if (id in current) current - id else current + id

    fun selectAll(current: Set<String>, ids: Collection<String>): Set<String> = current + ids

    fun deselectAll(current: Set<String>, ids: Collection<String>): Set<String> = current - ids.toSet()

    /** 사라진 항목(재스캔 후)을 선택 상태에서 제거한다. */
    fun retain(current: Set<String>, ids: Collection<String>): Set<String> {
        val available = ids.toSet()
        return current.filterTo(LinkedHashSet()) { it in available }
    }
}
