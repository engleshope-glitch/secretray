package com.gamelauncher.app.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GameSearchTest {

    private val games = listOf(
        InstalledGame("com.HoYoverse.Nap", "젠레스 존 제로", isFavorite = true),
        InstalledGame("com.kakao.talk", "카카오톡"),
        InstalledGame("com.supercell.brawlstars", "브롤스타즈", isFavorite = true),
        InstalledGame("com.android.chrome", "Chrome"),
    )

    @Test
    fun `빈 검색어는 즐겨찾기 우선 정렬로 모두 보여 준다`() {
        val result = GameSearch.filter(games, "")
        assertEquals(games.size, result.size)
        assertTrue(result[0].isFavorite)
        assertTrue(result[1].isFavorite)
    }

    @Test
    fun `이름으로 찾는다`() {
        val result = GameSearch.filter(games, "젠레스")
        assertEquals(1, result.size)
        assertEquals("com.HoYoverse.Nap", result[0].packageName)
    }

    @Test
    fun `패키지명으로 찾는다`() {
        val result = GameSearch.filter(games, "hoyoverse")
        assertEquals(1, result.size)
        assertEquals("젠레스 존 제로", result[0].label)
    }

    @Test
    fun `대소문자를 구분하지 않는다`() {
        assertEquals(1, GameSearch.filter(games, "chrome").size)
        assertEquals(1, GameSearch.filter(games, "CHROME").size)
    }

    @Test
    fun `앞뒤 공백은 무시한다`() {
        assertEquals(1, GameSearch.filter(games, "  카카오  ").size)
    }

    @Test
    fun `결과가 없으면 빈 목록`() {
        assertTrue(GameSearch.filter(games, "없는게임").isEmpty())
    }

    @Test
    fun `대상 게임을 목록 맨 앞으로 올린다`() {
        val result = GameSearch.prioritize(games, "com.kakao.talk")
        assertEquals("com.kakao.talk", result[0].packageName)
        assertEquals(games.size, result.size)
    }

    @Test
    fun `대상이 없으면 즐겨찾기 우선 정렬`() {
        val result = GameSearch.prioritize(games, null)
        assertTrue(result[0].isFavorite)
    }

    @Test
    fun `기본 대상 게임은 젠레스 존 제로`() {
        assertEquals("com.HoYoverse.Nap", DefaultGame.PACKAGE)
        assertEquals("젠레스 존 제로", DefaultGame.LABEL)
    }
}
