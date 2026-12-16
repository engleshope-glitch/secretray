package com.gamelauncher.app.core.game

/** 실행 가능한 앱 한 개. */
data class InstalledGame(
    val packageName: String,
    val label: String,
    val isFavorite: Boolean = false,
)

/** 게임 목록 검색·정렬 규칙(순수 함수). */
object GameSearch {

    /** 이름 또는 패키지명에 검색어가 들어가면 남긴다. 빈 검색어는 전부. */
    fun filter(games: List<InstalledGame>, query: String): List<InstalledGame> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return games.sortedByLabel()
        return games
            .filter {
                it.label.contains(trimmed, ignoreCase = true) ||
                    it.packageName.contains(trimmed, ignoreCase = true)
            }
            .sortedByLabel()
    }

    /** 즐겨찾기는 항상 위, 그다음 이름순(한글 우선). */
    fun List<InstalledGame>.sortedByLabel(): List<InstalledGame> =
        sortedWith(compareByDescending<InstalledGame> { it.isFavorite }.thenBy { it.label.lowercase() })

    /** 대상 게임을 목록 맨 앞으로 끌어올린다. */
    fun prioritize(games: List<InstalledGame>, targetPackage: String?): List<InstalledGame> {
        if (targetPackage == null) return games
        return games.sortedWith(
            compareByDescending<InstalledGame> { it.packageName == targetPackage }
                .thenByDescending { it.isFavorite }
                .thenBy { it.label.lowercase() },
        )
    }
}

/** 기본 대상 게임 정보. 기기에 없으면 목록에서 직접 고르면 된다. */
object DefaultGame {
    const val PACKAGE = "com.HoYoverse.Nap"
    const val LABEL = "젠레스 존 제로"
}
