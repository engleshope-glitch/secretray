package com.calendarmanager.calendar.core.json

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonTest {

    @Test
    fun `객체 키 순서를 그대로 지킨다`() {
        val text = """{"z":1,"a":2,"m":{"y":true,"b":null}}"""
        val encoded = Json.encode(Json.parse(text))
        assertEquals(text, encoded)
    }

    @Test
    fun `숫자는 원문 표기를 그대로 보관한다`() {
        val text = """{"a":1.50,"b":1e21,"c":-0.0,"d":9007199254740993,"e":0}"""
        val encoded = Json.encode(Json.parse(text))
        assertEquals(text, encoded)
    }

    @Test
    fun `문자열 이스케이프를 왕복해도 값이 같다`() {
        val original = "줄\n바꿈 \"따옴표\" \\역슬래시\t탭 이모지 📌"
        val encoded = Json.encode(JsonValue.Str(original))
        val parsed = Json.parse(encoded) as JsonValue.Str
        assertEquals(original, parsed.value)
        assertTrue(encoded.contains("\\n"))
        assertTrue(encoded.contains("\\\""))
    }

    @Test
    fun `유니코드 이스케이프를 읽는다`() {
        val parsed = Json.parse("\"\\ud83d\\udccc \\u0041\"") as JsonValue.Str
        assertEquals("📌 A", parsed.value)
    }

    @Test
    fun `깊은 구조도 값이 유지된다`() {
        val text = """{"a":[1,{"b":[true,false,null,"x"]}],"c":{}}"""
        val value = Json.parse(text)
        assertTrue(jsonEquals(value, Json.parse(Json.encode(value))))
    }

    @Test
    fun `잘못된 JSON 은 null 로 돌려준다`() {
        assertNull(Json.parseObjectOrNull("{"))
        assertNull(Json.parseObjectOrNull("""{"a":1} 뒤에 쓰레기"""))
        assertNull(Json.parseObjectOrNull(""))
        assertNull(Json.parseObjectOrNull(null))
    }

    @Test(expected = JsonParseException::class)
    fun `잘린 배열은 예외`() {
        Json.parse("[1,2")
    }

    @Test
    fun `객체 깊은 복사는 원본을 건드리지 않는다`() {
        val original = Json.parse("""{"a":{"b":1},"memos":[]}""") as JsonValue.Obj
        val copy = original.deepCopy()
        copy.obj("a")!!.put("b", JsonValue.Num("2"))
        copy.put("memos", JsonValue.Str("바뀜"))
        assertEquals("1", (original.obj("a")!!["b"] as JsonValue.Num).raw)
        assertTrue(original["memos"] is JsonValue.Arr)
    }
}
