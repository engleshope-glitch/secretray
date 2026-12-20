package com.customkeyboard.danmoum.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.MainActivity
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import com.customkeyboard.danmoum.data.Prefs
import com.customkeyboard.danmoum.ui.ToggleSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * v1.0.9 검증: 시스템 라이트/다크 모드 자동 전환과 라이트/다크 스킨 개별 설정.
 *  - KeyboardSettings: themeFollowSystem(기본 false), lightTheme(기본 LIGHT), darkTheme(기본 DARK)
 *  - KeyboardTheme.resolve: 따르기 ON이면 시스템 다크 여부로 lightTheme/darkTheme, OFF면 theme
 *  - Prefs: theme_follow_system · light_theme · dark_theme 저장·복원
 *  - DanmoumImeService: onCreate·reloadSettingsAndRefresh·onStartInputView·onConfigurationChanged
 *  - MainActivity: '시스템 설정 따르기' 토글, 라이트/다크 각각 6프리셋 그리드, 기존 theme 계열 이어받기
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeFollowSystemTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun rootBackgroundColor(root: View): Int = (root.background as ColorDrawable).color

    private fun collectViews(view: View): List<View> {
        val out = ArrayList<View>()
        fun walk(v: View) {
            out.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(view)
        return out
    }

    private fun launchActivity(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun activityViews(activity: MainActivity): List<View> =
        collectViews(activity.findViewById(android.R.id.content))

    private fun activityTexts(activity: MainActivity): List<String> =
        activityViews(activity).filterIsInstance<TextView>().map { it.text.toString() }

    private fun followSystemToggle(activity: MainActivity): ToggleSwitch =
        activityViews(activity).filterIsInstance<ToggleSwitch>()
            .first { it.contentDescription == "시스템 설정 따르기" }

    private fun nightConfig(base: Configuration, dark: Boolean): Configuration =
        Configuration(base).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }

    // ---- 1. 설정 모델과 resolve ----

    @Test
    fun `기본 설정은 시스템 따르기 꺼짐이고 라이트·다크 기본 스킨을 가진다`() {
        val d = KeyboardSettings.DEFAULT
        assertFalse(d.themeFollowSystem)
        assertEquals(ThemePreset.LIGHT, d.theme)
        assertEquals(ThemePreset.LIGHT, d.lightTheme)
        assertEquals(ThemePreset.DARK, d.darkTheme)

        assertEquals(true, ThemePreset.LIGHT.isLight)
        assertEquals(true, ThemePreset.SOFT_INDIGO.isLight)
        assertEquals(true, ThemePreset.WARM_SAND.isLight)
        assertEquals(false, ThemePreset.DARK.isLight)
        assertEquals(false, ThemePreset.DEEP_GREEN.isLight)
        assertEquals(false, ThemePreset.MIDNIGHT.isLight)
    }

    @Test
    fun `resolve는 수동 모드에서는 theme, 시스템 따르기에서는 시스템 모드별 스킨을 돌려준다`() {
        val manual = KeyboardSettings(
            theme = ThemePreset.SOFT_INDIGO,
            themeFollowSystem = false,
            lightTheme = ThemePreset.WARM_SAND,
            darkTheme = ThemePreset.MIDNIGHT,
        )
        assertEquals(ThemePreset.SOFT_INDIGO, KeyboardTheme.resolve(manual, systemDark = false))
        assertEquals(ThemePreset.SOFT_INDIGO, KeyboardTheme.resolve(manual, systemDark = true))

        val auto = manual.copy(themeFollowSystem = true)
        assertEquals(ThemePreset.WARM_SAND, KeyboardTheme.resolve(auto, systemDark = false))
        assertEquals(ThemePreset.MIDNIGHT, KeyboardTheme.resolve(auto, systemDark = true))

        // 라이트/다크에 같은 스킨을 골라도 그대로 따른다.
        val same = auto.copy(lightTheme = ThemePreset.DEEP_GREEN, darkTheme = ThemePreset.DEEP_GREEN)
        assertEquals(ThemePreset.DEEP_GREEN, KeyboardTheme.resolve(same, systemDark = false))
        assertEquals(ThemePreset.DEEP_GREEN, KeyboardTheme.resolve(same, systemDark = true))
    }

    @Test
    fun `토글을 켜면 기존 theme 계열을 라이트 또는 다크 스킨으로 이어받는다`() {
        // 밝은 계열: lightTheme 으로 이어받고 darkTheme 은 기본 DARK 유지
        for (light in listOf(ThemePreset.LIGHT, ThemePreset.SOFT_INDIGO, ThemePreset.WARM_SAND)) {
            val on = KeyboardSettings.DEFAULT.copy(theme = light).withThemeFollowSystem(true)
            assertTrue("$light", on.themeFollowSystem)
            assertEquals("$light -> lightTheme", light, on.lightTheme)
            assertEquals("$light -> darkTheme 기본값", ThemePreset.DARK, on.darkTheme)
            assertEquals("수동 theme 유지", light, on.theme)
        }
        // 어두운 계열: darkTheme 으로 이어받고 lightTheme 은 기본 LIGHT 유지
        for (dark in listOf(ThemePreset.DARK, ThemePreset.DEEP_GREEN, ThemePreset.MIDNIGHT)) {
            val on = KeyboardSettings.DEFAULT.copy(theme = dark).withThemeFollowSystem(true)
            assertTrue("$dark", on.themeFollowSystem)
            assertEquals("$dark -> darkTheme", dark, on.darkTheme)
            assertEquals("$dark -> lightTheme 기본값", ThemePreset.LIGHT, on.lightTheme)
            assertEquals("수동 theme 유지", dark, on.theme)
        }
        // 끄면 수동 theme 을 그대로 쓰고, 이미 고른 라이트/다크 스킨은 남는다.
        val custom = KeyboardSettings.DEFAULT.copy(
            theme = ThemePreset.MIDNIGHT,
            themeFollowSystem = true,
            lightTheme = ThemePreset.WARM_SAND,
            darkTheme = ThemePreset.MIDNIGHT,
        )
        val off = custom.withThemeFollowSystem(false)
        assertFalse(off.themeFollowSystem)
        assertEquals(ThemePreset.MIDNIGHT, off.theme)
        assertEquals(ThemePreset.WARM_SAND, off.lightTheme)
        assertEquals(ThemePreset.MIDNIGHT, off.darkTheme)

        // 이미 같은 상태면 그대로 돌려준다.
        assertEquals(custom, custom.withThemeFollowSystem(true))
        assertEquals(off, off.withThemeFollowSystem(false))
    }

    @Test
    fun `테마 관련 설정은 저장하고 다시 불러올 수 있다`() {
        val saved = KeyboardSettings.DEFAULT.copy(
            theme = ThemePreset.DEEP_GREEN,
            themeFollowSystem = true,
            lightTheme = ThemePreset.WARM_SAND,
            darkTheme = ThemePreset.MIDNIGHT,
        )
        Prefs(context).saveSettings(saved)

        // SharedPreferences 키 이름과 값 확인
        val sp = context.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        assertTrue(sp.getBoolean("theme_follow_system", false))
        assertEquals("WARM_SAND", sp.getString("light_theme", null))
        assertEquals("MIDNIGHT", sp.getString("dark_theme", null))
        assertEquals("DEEP_GREEN", sp.getString("theme", null))

        val loaded = Prefs(context).loadSettings()
        assertTrue(loaded.themeFollowSystem)
        assertEquals(ThemePreset.WARM_SAND, loaded.lightTheme)
        assertEquals(ThemePreset.MIDNIGHT, loaded.darkTheme)
        assertEquals(ThemePreset.DEEP_GREEN, loaded.theme)

        // 기본값으로 되돌리면 꺼짐·라이트·다크 기본값이 복원된다.
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val reset = Prefs(context).loadSettings()
        assertFalse(reset.themeFollowSystem)
        assertEquals(ThemePreset.LIGHT, reset.lightTheme)
        assertEquals(ThemePreset.DARK, reset.darkTheme)
        assertEquals(ThemePreset.LIGHT, reset.theme)
    }

    // ---- 2. 입력기 서비스: 시스템 모드 감지·자동 전환 ----

    @Test
    fun `시스템 라이트 모드에서는 lightTheme 스킨으로 시작한다`() {
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                themeFollowSystem = true,
                lightTheme = ThemePreset.SOFT_INDIGO,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        val root = service.onCreateInputView() as KeyboardRootView
        assertEquals(KeyboardTheme.palette(ThemePreset.SOFT_INDIGO).background, rootBackgroundColor(root))
        controller.destroy()
    }

    @Test
    @Config(sdk = [35], qualifiers = "night")
    fun `시스템 다크 모드에서는 darkTheme 스킨으로 시작한다`() {
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                themeFollowSystem = true,
                lightTheme = ThemePreset.SOFT_INDIGO,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        val root = service.onCreateInputView() as KeyboardRootView
        assertEquals(KeyboardTheme.palette(ThemePreset.MIDNIGHT).background, rootBackgroundColor(root))

        // onStartInputView 에서도 같은 스킨을 유지한다.
        service.onStartInputView(android.view.inputmethod.EditorInfo(), false)
        assertEquals(KeyboardTheme.palette(ThemePreset.MIDNIGHT).background, rootBackgroundColor(root))
        controller.destroy()
    }

    @Test
    @Config(sdk = [35], qualifiers = "night")
    fun `수동 모드에서는 시스템 다크 모드여도 theme 스킨을 그대로 쓴다`() {
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                theme = ThemePreset.WARM_SAND,
                themeFollowSystem = false,
                lightTheme = ThemePreset.SOFT_INDIGO,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        val root = service.onCreateInputView() as KeyboardRootView
        assertEquals(KeyboardTheme.palette(ThemePreset.WARM_SAND).background, rootBackgroundColor(root))
        controller.destroy()
    }

    @Test
    fun `onConfigurationChanged 로 시스템 다크 모드가 바뀌면 키보드가 떠 있는 동안 즉시 팔레트가 바뀐다`() {
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                themeFollowSystem = true,
                lightTheme = ThemePreset.SOFT_INDIGO,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        val root = service.onCreateInputView() as KeyboardRootView
        assertEquals(KeyboardTheme.palette(ThemePreset.SOFT_INDIGO).background, rootBackgroundColor(root))

        // 라이트 -> 다크: 즉시 다크 스킨으로
        service.onConfigurationChanged(nightConfig(service.resources.configuration, dark = true))
        assertEquals(KeyboardTheme.palette(ThemePreset.MIDNIGHT).background, rootBackgroundColor(root))

        // 다크 -> 라이트: 즉시 라이트 스킨으로 복귀
        service.onConfigurationChanged(nightConfig(service.resources.configuration, dark = false))
        assertEquals(KeyboardTheme.palette(ThemePreset.SOFT_INDIGO).background, rootBackgroundColor(root))

        controller.destroy()
    }

    @Test
    fun `수동 모드에서는 onConfigurationChanged 로 스킨이 바뀌지 않는다`() {
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                theme = ThemePreset.WARM_SAND,
                themeFollowSystem = false,
                lightTheme = ThemePreset.SOFT_INDIGO,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        val root = service.onCreateInputView() as KeyboardRootView
        assertEquals(KeyboardTheme.palette(ThemePreset.WARM_SAND).background, rootBackgroundColor(root))

        service.onConfigurationChanged(nightConfig(service.resources.configuration, dark = true))
        assertEquals(KeyboardTheme.palette(ThemePreset.WARM_SAND).background, rootBackgroundColor(root))
        controller.destroy()
    }

    @Test
    fun `설정 변경 리스너가 시스템 따르기 설정과 스킨 변경을 즉시 반영한다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT.copy(theme = ThemePreset.LIGHT))
        val controller = Robolectric.buildService(DanmoumImeService::class.java).create()
        val service = controller.get()
        val root = service.onCreateInputView() as KeyboardRootView
        assertEquals(KeyboardTheme.palette(ThemePreset.LIGHT).background, rootBackgroundColor(root))

        // 수동 -> 시스템 따르기 켜기: 지금 시스템은 라이트이므로 lightTheme 적용
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                themeFollowSystem = true,
                lightTheme = ThemePreset.SOFT_INDIGO,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(KeyboardTheme.palette(ThemePreset.SOFT_INDIGO).background, rootBackgroundColor(root))

        // 라이트 스킨 변경
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                themeFollowSystem = true,
                lightTheme = ThemePreset.WARM_SAND,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(KeyboardTheme.palette(ThemePreset.WARM_SAND).background, rootBackgroundColor(root))

        // 다시 수동 모드로: theme 적용
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                theme = ThemePreset.DEEP_GREEN,
                themeFollowSystem = false,
                lightTheme = ThemePreset.WARM_SAND,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(KeyboardTheme.palette(ThemePreset.DEEP_GREEN).background, rootBackgroundColor(root))

        controller.destroy()
    }

    // ---- 3. 설정 화면 ----

    @Test
    fun `기본 상태에서는 시스템 설정 따르기 토글이 꺼져 있고 기존 단일 그리드를 보여 준다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val activity = launchActivity()
        val views = activityViews(activity)
        val texts = activityTexts(activity)

        val toggle = followSystemToggle(activity)
        assertFalse(toggle.isChecked)
        assertTrue(texts.any { it == "시스템 설정 따르기" })
        assertTrue(texts.any { it == "폰의 라이트/다크 모드 설정에 맞춰 키보드 스킨이 자동으로 바뀝니다." })
        assertTrue("새 기능 설명 문구", texts.any { it.contains("라이트용·다크용 스킨을 각각 따로") })
        assertTrue(texts.none { it == "☀️ 라이트 모드일 때" })
        assertTrue(texts.none { it == "🌙 다크 모드일 때" })
        assertTrue(texts.none { it.startsWith("지금 폰 설정:") })

        val tiles = views.filter { it.contentDescription?.toString()?.startsWith("테마: ") == true }
        assertEquals(6, tiles.size)
    }

    @Test
    fun `토글을 켜면 라이트·다크 그리드 두 개와 현재 시스템 모드 표시가 나타난다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val activity = launchActivity()
        followSystemToggle(activity).performClick()

        assertTrue(Prefs(context).loadSettings().themeFollowSystem)

        val views = activityViews(activity)
        val texts = activityTexts(activity)
        assertTrue(followSystemToggle(activity).isChecked)
        assertTrue(texts.any { it == "☀️ 라이트 모드일 때" })
        assertTrue(texts.any { it == "🌙 다크 모드일 때" })
        assertTrue(
            "현재 시스템 모드 표시",
            texts.any { it.startsWith("지금 폰 설정:") && it.contains("라이트 모드") && it.contains("라이트 모드일 때") },
        )
        assertEquals(
            6,
            views.count { it.contentDescription?.toString()?.startsWith("라이트 모드 스킨: ") == true },
        )
        assertEquals(
            6,
            views.count { it.contentDescription?.toString()?.startsWith("다크 모드 스킨: ") == true },
        )
        assertTrue("켜져 있으면 수동 단일 그리드는 숨긴다", views.none { it.contentDescription?.toString()?.startsWith("테마: ") == true })
    }

    @Test
    @Config(sdk = [35], qualifiers = "night")
    fun `시스템이 다크 모드이면 설정 화면에 다크 모드 적용 중이라고 표시한다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT.copy(themeFollowSystem = true))
        val activity = launchActivity()
        val texts = activityTexts(activity)
        assertTrue(
            texts.any {
                it.startsWith("지금 폰 설정:") && it.contains("다크 모드") && it.contains("다크 모드일 때")
            },
        )
    }

    @Test
    fun `라이트 모드와 다크 모드 스킨을 각각 따로 선택해 저장한다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT.copy(themeFollowSystem = true))
        val activity = launchActivity()

        activityViews(activity).first { it.contentDescription == "라이트 모드 스킨: 웜 샌드" }.performClick()
        val afterLight = Prefs(context).loadSettings()
        assertEquals(ThemePreset.WARM_SAND, afterLight.lightTheme)
        assertEquals(ThemePreset.DARK, afterLight.darkTheme)

        activityViews(activity).first { it.contentDescription == "다크 모드 스킨: 미드나잇" }.performClick()
        val afterDark = Prefs(context).loadSettings()
        assertEquals(ThemePreset.WARM_SAND, afterDark.lightTheme)
        assertEquals(ThemePreset.MIDNIGHT, afterDark.darkTheme)
        assertTrue(afterDark.themeFollowSystem)
        assertEquals("수동 theme 은 건드리지 않는다", ThemePreset.LIGHT, afterDark.theme)

        // 선택 강조가 각 그리드에 남아 있는지(같은 선택을 다시 눌러도 값 유지)
        activityViews(activity).first { it.contentDescription == "라이트 모드 스킨: 웜 샌드" }.performClick()
        assertEquals(ThemePreset.WARM_SAND, Prefs(context).loadSettings().lightTheme)
    }

    @Test
    fun `밝은 계열 스킨을 쓰다 설정 화면에서 토글을 켜면 라이트 스킨으로 이어받는다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT.copy(theme = ThemePreset.SOFT_INDIGO))
        val activity = launchActivity()
        followSystemToggle(activity).performClick()

        val s = Prefs(context).loadSettings()
        assertTrue(s.themeFollowSystem)
        assertEquals(ThemePreset.SOFT_INDIGO, s.lightTheme)
        assertEquals(ThemePreset.DARK, s.darkTheme)
    }

    @Test
    fun `어두운 계열 스킨을 쓰다 설정 화면에서 토글을 켜면 다크 스킨으로 이어받는다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT.copy(theme = ThemePreset.MIDNIGHT))
        val activity = launchActivity()
        followSystemToggle(activity).performClick()

        val s = Prefs(context).loadSettings()
        assertTrue(s.themeFollowSystem)
        assertEquals(ThemePreset.LIGHT, s.lightTheme)
        assertEquals(ThemePreset.MIDNIGHT, s.darkTheme)
    }

    @Test
    fun `토글을 다시 끄면 수동 모드 단일 그리드로 돌아가고 theme 선택이 저장된다`() {
        Prefs(context).saveSettings(
            KeyboardSettings.DEFAULT.copy(
                themeFollowSystem = true,
                lightTheme = ThemePreset.SOFT_INDIGO,
                darkTheme = ThemePreset.MIDNIGHT,
            ),
        )
        val activity = launchActivity()
        followSystemToggle(activity).performClick()

        assertFalse(Prefs(context).loadSettings().themeFollowSystem)
        val views = activityViews(activity)
        val texts = activityTexts(activity)
        assertTrue(texts.none { it == "☀️ 라이트 모드일 때" })
        assertTrue(texts.none { it == "🌙 다크 모드일 때" })
        assertEquals(6, views.count { it.contentDescription?.toString()?.startsWith("테마: ") == true })

        views.first { it.contentDescription == "테마: 웜 샌드" }.performClick()
        assertEquals(ThemePreset.WARM_SAND, Prefs(context).loadSettings().theme)
    }

    @Test
    fun `테마 카드만 다시 채우고 화면 전체를 다시 조립하지 않는다`() {
        Prefs(context).saveSettings(KeyboardSettings.DEFAULT)
        val activity = launchActivity()
        val headerBefore = activityViews(activity)
            .filterIsInstance<TextView>()
            .first { it.text.toString() == "키보드 설정 2단계" }

        followSystemToggle(activity).performClick()

        val headerAfter = activityViews(activity)
            .filterIsInstance<TextView>()
            .first { it.text.toString() == "키보드 설정 2단계" }
        assertSame("스크롤이 튀지 않도록 테마 카드만 갱신한다", headerBefore, headerAfter)
    }
}
