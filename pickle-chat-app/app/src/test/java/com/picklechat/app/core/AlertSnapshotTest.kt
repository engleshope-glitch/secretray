package com.picklechat.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertSnapshotTest {

    private val good = """{"cursor":18,"mode":"live","sender":"bangul",""" +
        """"apiUrl":"https://zzrgjdzybrjemkorrlmj.supabase.co",""" +
        """"apiKey":"sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm"}"""

    @Test
    fun `페이지가 준 JSON 을 읽는다`() {
        val snap = AlertSnapshot.parse(good)!!
        assertEquals(18L, snap.cursor)
        assertEquals("bangul", snap.sender)
        assertEquals("https://zzrgjdzybrjemkorrlmj.supabase.co", snap.apiUrl)
        assertEquals("sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm", snap.apiKey)
        assertEquals("https://zzrgjdzybrjemkorrlmj.supabase.co", snap.api()!!.url)
    }

    @Test
    fun `깨진 값은 null`() {
        assertNull(AlertSnapshot.parse(null))
        assertNull(AlertSnapshot.parse(""))
        assertNull(AlertSnapshot.parse("not json"))
        assertNull(AlertSnapshot.parse("[]"))
    }

    @Test
    fun `접속 정보가 비어도 번호는 살린다`() {
        val snap = AlertSnapshot.parse("""{"cursor":7,"apiUrl":"","apiKey":""}""")!!
        assertEquals(7L, snap.cursor)
        assertNull(snap.api())
    }

    @Test
    fun `음수 번호는 0 으로`() {
        assertEquals(0L, AlertSnapshot.parse("""{"cursor":-5}""")!!.cursor)
    }

    @Test
    fun `supabase https 주소만 받는다`() {
        assertTrue(AlertSnapshot.isSupabaseUrl("https://zzrgjdzybrjemkorrlmj.supabase.co"))
        assertTrue(AlertSnapshot.isSupabaseUrl("https://abc.supabase.co/"))
        assertFalse(AlertSnapshot.isSupabaseUrl("http://abc.supabase.co"))
        assertFalse(AlertSnapshot.isSupabaseUrl("https://supabase.co"))
        assertFalse(AlertSnapshot.isSupabaseUrl("https://abc.supabase.co.evil.com"))
        assertFalse(AlertSnapshot.isSupabaseUrl("https://abc.supabase.co/rest/v1"))
        assertFalse(AlertSnapshot.isSupabaseUrl("https://a.b.supabase.co"))
        assertFalse(AlertSnapshot.isSupabaseUrl(""))
    }

    @Test
    fun `키가 비면 알림 점검에 쓸 수 없다`() {
        val snap = AlertSnapshot.parse(
            """{"cursor":3,"apiUrl":"https://abc.supabase.co","apiKey":"  "}""",
        )!!
        assertNull(snap.api())
    }

    @Test
    fun `주소 끝 슬래시는 떼어 낸다`() {
        val snap = AlertSnapshot.parse(
            """{"cursor":1,"apiUrl":"https://abc.supabase.co/","apiKey":"sb_publishable_x"}""",
        )!!
        assertEquals("https://abc.supabase.co", snap.api()!!.url)
    }
}
