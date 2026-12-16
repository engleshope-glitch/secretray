package com.gamelauncher.app.core.cleanup

/**
 * 백그라운드 정리 대상 계산. 런처 자신, 대상 게임, 사용자가 제외한 앱은 절대 건드리지 않는다.
 */
object CleanupPlanner {

    /**
     * @param installedLaunchable 기기에 실행 아이콘이 있는 앱 패키지 목록
     * @param selfPackage 게임 런처 자신
     * @param targetGamePackage 지금 실행할 게임
     * @param userExcluded 사용자가 직접 제외한 앱
     * @param keepSystem 시스템 핵심 앱 등 추가로 남길 패키지
     */
    fun targets(
        installedLaunchable: Collection<String>,
        selfPackage: String,
        targetGamePackage: String?,
        userExcluded: Collection<String>,
        keepSystem: Collection<String> = emptyList(),
    ): List<String> {
        val protected = buildSet {
            add(selfPackage)
            targetGamePackage?.let { add(it) }
            addAll(userExcluded)
            addAll(keepSystem)
        }
        return installedLaunchable
            .asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .filter { it !in protected }
            .sorted()
            .toList()
    }

    /** 정리 결과를 사람이 읽는 말로. */
    fun resultText(killed: Int, excluded: Int): String = when {
        killed <= 0 && excluded > 0 -> "정리할 백그라운드 앱이 없습니다 (제외 ${excluded}개 유지)"
        killed <= 0 -> "정리할 백그라운드 앱이 없습니다"
        excluded > 0 -> "${killed}개 앱 정리 · 제외 ${excluded}개 유지"
        else -> "${killed}개 앱 정리"
    }
}
