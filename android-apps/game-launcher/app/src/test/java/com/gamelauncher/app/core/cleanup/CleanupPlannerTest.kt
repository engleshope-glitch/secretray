package com.gamelauncher.app.core.cleanup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupPlannerTest {

    private val self = "com.gamelauncher.app"
    private val target = "com.HoYoverse.Nap"

    @Test
    fun `런처 자신과 대상 게임은 정리 대상에서 빠진다`() {
        val result = CleanupPlanner.targets(
            installedLaunchable = listOf(self, target, "com.kakao.talk", "com.android.chrome"),
            selfPackage = self,
            targetGamePackage = target,
            userExcluded = emptySet(),
        )
        assertEquals(listOf("com.android.chrome", "com.kakao.talk"), result)
    }

    @Test
    fun `사용자가 제외한 앱도 빠진다`() {
        val result = CleanupPlanner.targets(
            installedLaunchable = listOf("com.a", "com.b", "com.c"),
            selfPackage = self,
            targetGamePackage = target,
            userExcluded = setOf("com.b"),
        )
        assertEquals(listOf("com.a", "com.c"), result)
    }

    @Test
    fun `대상 게임이 없어도 동작한다`() {
        val result = CleanupPlanner.targets(
            installedLaunchable = listOf("com.a", self),
            selfPackage = self,
            targetGamePackage = null,
            userExcluded = emptySet(),
        )
        assertEquals(listOf("com.a"), result)
    }

    @Test
    fun `중복 패키지는 한 번만 남는다`() {
        val result = CleanupPlanner.targets(
            installedLaunchable = listOf("com.a", "com.a", "com.b", "com.a"),
            selfPackage = self,
            targetGamePackage = target,
            userExcluded = emptySet(),
        )
        assertEquals(listOf("com.a", "com.b"), result)
    }

    @Test
    fun `빈 문자열은 대상이 아니다`() {
        val result = CleanupPlanner.targets(
            installedLaunchable = listOf("", "  ", "com.a"),
            selfPackage = self,
            targetGamePackage = target,
            userExcluded = emptySet(),
        )
        assertEquals(listOf("com.a"), result)
    }

    @Test
    fun `시스템 보호 목록도 남긴다`() {
        val result = CleanupPlanner.targets(
            installedLaunchable = listOf("com.a", "com.android.systemui"),
            selfPackage = self,
            targetGamePackage = target,
            userExcluded = emptySet(),
            keepSystem = listOf("com.android.systemui"),
        )
        assertEquals(listOf("com.a"), result)
    }

    @Test
    fun `정리 결과 문장`() {
        assertEquals("3개 앱 정리", CleanupPlanner.resultText(3, 0))
        assertEquals("3개 앱 정리 · 제외 2개 유지", CleanupPlanner.resultText(3, 2))
        assertEquals("정리할 백그라운드 앱이 없습니다", CleanupPlanner.resultText(0, 0))
        assertEquals("정리할 백그라운드 앱이 없습니다 (제외 2개 유지)", CleanupPlanner.resultText(0, 2))
    }

    @Test
    fun `모두 보호 대상이면 빈 목록`() {
        val result = CleanupPlanner.targets(
            installedLaunchable = listOf(self, target, "com.excluded"),
            selfPackage = self,
            targetGamePackage = target,
            userExcluded = setOf("com.excluded"),
        )
        assertTrue(result.isEmpty())
    }
}
