package com.customkeyboard.danmoum.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WordDeleteTest {
    @Test
    fun `빈 문자열은 지울 것이 없다`() {
        assertEquals(0, WordDelete.countToDelete(""))
        assertEquals("", WordDelete.afterDelete(""))
    }

    @Test
    fun `한글 단어 하나를 지운다`() {
        assertEquals(2, WordDelete.countToDelete("안녕 세계"))
        assertEquals("안녕 ", WordDelete.afterDelete("안녕 세계"))
    }

    @Test
    fun `끝 공백은 앞 단어와 함께 지운다`() {
        assertEquals(3, WordDelete.countToDelete("안녕 세계 "))
        assertEquals("안녕 ", WordDelete.afterDelete("안녕 세계 "))
    }

    @Test
    fun `단어가 하나뿐이면 공백까지 지운다`() {
        assertEquals(3, WordDelete.countToDelete("안녕 "))
        assertEquals("", WordDelete.afterDelete("안녕 "))
        assertEquals(2, WordDelete.countToDelete("안녕"))
        assertEquals("", WordDelete.afterDelete("안녕"))
    }

    @Test
    fun `공백만 있으면 공백을 모두 지운다`() {
        assertEquals(3, WordDelete.countToDelete("   "))
        assertEquals("", WordDelete.afterDelete("   "))
    }

    @Test
    fun `여러 단어를 연달아 지운다`() {
        var text = "가나다 라마바 사아자"
        text = WordDelete.afterDelete(text)
        assertEquals("가나다 라마바 ", text)
        text = WordDelete.afterDelete(text)
        assertEquals("가나다 ", text)
        text = WordDelete.afterDelete(text)
        assertEquals("", text)
    }

    @Test
    fun `줄바꿈 공백도 경계로 본다`() {
        assertEquals("첫째 줄\n", WordDelete.afterDelete("첫째 줄\n둘째"))
        assertEquals("첫째 줄\n", WordDelete.afterDelete("첫째 줄\n둘째\n"))
    }

    @Test
    fun `영문과 문장부호도 한 단어로 본다`() {
        assertEquals(5, WordDelete.countToDelete("hello, world"))
        assertEquals("hello, ", WordDelete.afterDelete("hello, world"))
        assertEquals(6, WordDelete.countToDelete("hello, world!"))
        assertEquals("hello, ", WordDelete.afterDelete("hello, world!"))
        assertEquals("hello, ", WordDelete.afterDelete("hello, world! "))
        assertEquals("", WordDelete.afterDelete("hello, "))
    }
}
