package com.customkeyboard.danmoum.core

/** 백스페이스 '단어 삭제' 계산(순수 Kotlin). */
object WordDelete {
    /**
     * 커서 앞 텍스트에서 단어 삭제로 지울 글자 수.
     * 끝의 공백과 그 앞의 단어 한 덩어리를 함께 지운다.
     * 예: "안녕 세계" -> 2("세계"), "안녕 세계 " -> 3("세계 "), "안녕 " -> 3.
     */
    fun countToDelete(textBeforeCursor: String): Int {
        if (textBeforeCursor.isEmpty()) return 0
        var end = textBeforeCursor.length
        while (end > 0 && textBeforeCursor[end - 1].isWhitespace()) end--
        if (end == 0) return textBeforeCursor.length
        var start = end
        while (start > 0 && !textBeforeCursor[start - 1].isWhitespace()) start--
        return textBeforeCursor.length - start
    }

    /** [textBeforeCursor]에서 단어 삭제로 지워진 뒤 남는 텍스트(테스트·미리보기용). */
    fun afterDelete(textBeforeCursor: String): String {
        val count = countToDelete(textBeforeCursor)
        return if (count <= 0) textBeforeCursor else textBeforeCursor.dropLast(count)
    }
}
