package com.gamelauncher.app.core.profile

import com.gamelauncher.app.core.options.DndMode
import com.gamelauncher.app.core.options.FrameLimit
import com.gamelauncher.app.core.options.LaunchOptions
import com.gamelauncher.app.core.options.PerformanceMode
import com.gamelauncher.app.core.options.ResolutionMode
import com.gamelauncher.app.core.options.RotationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileCodecTest {

    private val zzz = GameProfile(
        packageName = "com.HoYoverse.Nap",
        label = "젠레스 존 제로",
        profileName = "고성능",
        options = LaunchOptions(
            dndEnabled = true,
            dndMode = DndMode.TOTAL_SILENCE,
            brightnessEnabled = true,
            brightnessPercent = 80,
            volumeEnabled = true,
            volumePercent = 25,
            rotationEnabled = true,
            rotationMode = RotationMode.LANDSCAPE,
            cleanBackgroundEnabled = true,
            restoreAfterGame = true,
            resolution = ResolutionMode.QHD,
            frameLimit = FrameLimit.FPS_120,
            performanceMode = PerformanceMode.MAX,
            showGuideOnLaunch = true,
        ),
        updatedAtMillis = 1_700_000_000_000L,
    )

    private val genshin = GameProfile(
        packageName = "com.miHoYo.GenshinImpact",
        label = "원신",
        profileName = "기본",
        options = LaunchOptions(
            dndEnabled = false,
            brightnessEnabled = false,
            volumeEnabled = false,
            rotationEnabled = false,
            rotationMode = RotationMode.AUTO,
            cleanBackgroundEnabled = false,
            restoreAfterGame = false,
            resolution = ResolutionMode.AUTO,
            frameLimit = FrameLimit.FPS_60,
            performanceMode = PerformanceMode.BALANCED,
            showGuideOnLaunch = false,
        ),
        updatedAtMillis = 123L,
    )

    @Test
    fun `프로필 여러 개와 활성 프로필을 왕복해도 그대로다`() {
        val raw = ProfileCodec.encode(listOf(zzz, genshin), "com.HoYoverse.Nap")
        val decoded = ProfileCodec.decode(raw)

        assertEquals(2, decoded.profiles.size)
        assertEquals("com.HoYoverse.Nap", decoded.activePackage)
        assertEquals(zzz.normalized(), decoded.profiles[0])
        assertEquals(genshin.normalized(), decoded.profiles[1])
        assertEquals(DndMode.TOTAL_SILENCE, decoded.profiles[0].options.dndMode)
        assertEquals(ResolutionMode.QHD, decoded.profiles[0].options.resolution)
        assertEquals(FrameLimit.FPS_120, decoded.profiles[0].options.frameLimit)
        assertEquals(PerformanceMode.MAX, decoded.profiles[0].options.performanceMode)
        assertEquals(PerformanceMode.BALANCED, decoded.profiles[1].options.performanceMode)
        assertEquals(123L, decoded.profiles[1].updatedAtMillis)
    }

    @Test
    fun `구분자와 퍼센트가 든 이름도 깨지지 않는다`() {
        val weird = GameProfile(
            packageName = "com.test.game",
            label = "게임|이름 100%\n줄바꿈",
            profileName = "A|B%C",
            options = LaunchOptions(),
            updatedAtMillis = 5L,
        )
        val decoded = ProfileCodec.decode(ProfileCodec.encode(listOf(weird), "com.test.game"))
        assertEquals(1, decoded.profiles.size)
        assertEquals("게임|이름 100%\n줄바꿈", decoded.profiles[0].label)
        assertEquals("A|B%C", decoded.profiles[0].profileName)
        assertEquals("com.test.game", decoded.activePackage)
    }

    @Test
    fun `모르는 enum 이름은 기본값으로 바꾸고 깨진 줄은 건너뛴다`() {
        val raw = listOf(
            "v1",
            "active=com.ok",
            "깨진줄",
            "|라벨|기본|1|PRIORITY|1|60|1|40|1|LANDSCAPE|0|1|AUTO|AUTO|AUTO|1|0",
            "com.bad|라벨|기본|X|PRIORITY|1|60|1|40|1|LANDSCAPE|0|1|AUTO|AUTO|AUTO|1|0",
            "com.ok|정상|이름|1|UNKNOWN_MODE|1|70|1|40|1|UNKNOWN_ROT|0|1|UNKNOWN_RES|UNKNOWN_FPS|UNKNOWN_PERF|0|42",
            "com.ok|중복|무시|1|PRIORITY|1|10|1|10|1|AUTO|0|1|AUTO|AUTO|AUTO|1|0",
        ).joinToString("\n")

        val decoded = ProfileCodec.decode(raw)
        assertEquals(1, decoded.profiles.size)
        val profile = decoded.profiles[0]
        assertEquals("com.ok", profile.packageName)
        assertEquals("정상", profile.label)
        assertEquals("이름", profile.profileName)
        assertEquals(DndMode.PRIORITY, profile.options.dndMode)
        assertEquals(RotationMode.LANDSCAPE, profile.options.rotationMode)
        assertEquals(ResolutionMode.AUTO, profile.options.resolution)
        assertEquals(FrameLimit.AUTO, profile.options.frameLimit)
        assertEquals(PerformanceMode.AUTO, profile.options.performanceMode)
        assertEquals(70, profile.options.brightnessPercent)
        assertEquals(false, profile.options.showGuideOnLaunch)
        assertEquals(42L, profile.updatedAtMillis)
        assertEquals("com.ok", decoded.activePackage)
    }

    @Test
    fun `활성 패키지가 목록에 없으면 null 이다`() {
        val raw = ProfileCodec.encode(listOf(zzz), "com.not.registered")
        val decoded = ProfileCodec.decode(raw)
        assertEquals(1, decoded.profiles.size)
        assertNull(decoded.activePackage)
    }

    @Test
    fun `빈 문자열이나 이상한 값은 빈 목록이다`() {
        assertTrue(ProfileCodec.decode(null).profiles.isEmpty())
        assertTrue(ProfileCodec.decode("").profiles.isEmpty())
        assertTrue(ProfileCodec.decode("v1\nactive=com.x").profiles.isEmpty())
        assertTrue(ProfileCodec.decode("garbage|only").profiles.isEmpty())
    }

    @Test
    fun `프로필 정규화는 빈 이름을 기본으로 바꾸고 길이를 제한한다`() {
        val p = GameProfile(
            packageName = "  com.a  ",
            label = "  ",
            profileName = "  ",
            options = LaunchOptions(brightnessPercent = 999),
        ).normalized()
        assertEquals("com.a", p.packageName)
        assertEquals("com.a", p.label)
        assertEquals(GameProfile.DEFAULT_PROFILE_NAME, p.profileName)
        assertEquals(LaunchOptions.DEFAULT_BRIGHTNESS, p.options.brightnessPercent)

        val longName = GameProfile("com.a", "게임", "가".repeat(100)).normalized()
        assertEquals(GameProfile.MAX_NAME_LENGTH, longName.profileName.length)

        val named = GameProfile("com.a", "게임", "고성능").normalized()
        assertEquals("게임 · 고성능", named.displayName)
        assertEquals("게임", GameProfile("com.a", "게임").normalized().displayName)
    }
}
