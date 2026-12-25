package com.couplediary.ddaywidget.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.0.1 위젯 꾸미기 설정 — `#2459`("위젯 설정은 안되네") · `#2461`("배경이나 이런걸 바꾸고싶은데 안되서") 피드백 반영.
 *
 *  - [DdayStyle] 의 필드 6가지(파스텔 · 투명도 · 글자 크기 · 테마 · 글자색 · 표시할 D-day)를
 *    [WidgetStyleControls] 선택지가 빠짐없이 다루는지, 고르면 저장 JSON 으로 이어지는지 검증한다.
 *  - 꾸미기 화면(`WidgetStyleActivity`)이 **즉시 저장 + 미리보기 갱신 + 두 위젯 updateAll** 을 부르는지,
 *    `LoginActivity` 맨 위 버튼에서 바로 열리는지 확인한다.
 *  - 두 Provider 와 **가로 wide 레이아웃**(`widget_dday_wide.xml`)까지 같은 스타일이 적용되는지 확인한다.
 */
class WidgetStyleUiTest {

    private val choices = listOf(
        DdayItem(
            id = "dd-1",
            emoji = "🩷",
            label = "사귄 날",
            count = "D+100",
            days = -100L,
            tone = DdayTone.PAST,
            dateText = "2026.08.30",
            note = "매년",
            pinned = false,
            yearly = true,
        ),
        DdayItem(
            id = "dd-2",
            emoji = "✈️",
            label = "겨울 여행",
            count = "D-5",
            days = 5L,
            tone = DdayTone.SOON,
            dateText = "2026.12.30",
            note = "",
            pinned = false,
            yearly = false,
        ),
    )

    private fun main(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"), File("../app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun text(path: String): String = File(main(), path).readText()

    @Test
    fun `선택지가 DdayStyle 의 여섯 필드를 빠짐없이 다룬다`() {
        // 파스텔/심플 · 투명도 3단계 · 디데이 숫자/제목 크기 4단계 · 테마 3가지 · 글자색 3가지
        assertEquals(listOf(true, false), WidgetStyleControls.pastelModes)
        assertEquals(listOf(0, 50, 100), WidgetStyleControls.transparencySteps.map { it.percent })
        assertEquals(
            listOf("작게", "보통", "크게", "아주 크게"),
            WidgetStyleControls.fontSteps.map { it.label },
        )
        // v1.0.2 — 숫자 크기와 제목 크기가 같은 4단계를 각각 따로 고른다.
        assertEquals(
            listOf("작게", "보통", "크게", "아주 크게"),
            WidgetStyleControls.countFontSteps.map { it.label },
        )
        assertEquals(
            listOf("작게", "보통", "크게", "아주 크게"),
            WidgetStyleControls.titleFontSteps.map { it.label },
        )
        assertEquals(listOf("시스템", "라이트", "다크"), WidgetStyleControls.themes.map { it.label })
        assertEquals(listOf("자동", "흰색", "검정"), WidgetStyleControls.textColors.map { it.label })
        // 표시할 D-day 는 DdayStyle.pick — 요약 문구가 모든 선택을 보여 준다.
        val style = DdayStyle.DEFAULT.copy(pick = "dd-2")
        val summary = WidgetStyleControls.summary(style, choices)
        for (part in listOf("파스텔", "100%", "불투명", "시스템", "테마", "자동", "숫자 보통", "제목 보통", "겨울 여행")) {
            assertTrue("요약에 '$part' 가 있어야 한다: $summary", summary.contains(part))
        }
    }

    @Test
    fun `선택지를 고르면 해당 필드만 바뀌고 저장 JSON 으로 그대로 이어진다`() {
        var s = DdayStyle.DEFAULT

        s = WidgetStyleControls.withTransparency(s, 1)
        assertEquals(WidgetTransparency.HALF, s.transparency)
        s = WidgetStyleControls.withCountFont(s, 3)
        assertEquals(WidgetFontStep.XLARGE, s.countFont)
        assertEquals(WidgetFontStep.NORMAL, s.titleFont) // v1.0.2 — 제목 크기는 그대로
        s = WidgetStyleControls.withTitleFont(s, 0)
        assertEquals(WidgetFontStep.SMALL, s.titleFont)
        assertEquals(WidgetFontStep.XLARGE, s.countFont) // v1.0.2 — 숫자 크기는 그대로
        s = WidgetStyleControls.withTheme(s, 2)
        assertEquals(WidgetTheme.DARK, s.theme)
        s = WidgetStyleControls.withTextColor(s, 1)
        assertEquals(WidgetTextColor.WHITE, s.textColor)
        s = WidgetStyleControls.withPastel(s, 1)
        assertFalse(s.pastel)
        s = s.copy(pick = "dd-2")

        // 저장(JSON) → 다시 읽어도 같은 모양 — CouplePrefs 에 그대로 들어간다.
        assertEquals(s, DdayStyle.parse(s.toJson()))
        // 화면 버튼이 현재 값 위에 선택되도록 위치도 되돌려 읽는다.
        assertEquals(1, WidgetStyleControls.transparencyStep(s))
        assertEquals(3, WidgetStyleControls.countFontStep(s))
        assertEquals(0, WidgetStyleControls.titleFontStep(s))
        assertEquals(2, WidgetStyleControls.themeStep(s))
        assertEquals(1, WidgetStyleControls.textColorStep(s))
        assertEquals(1, WidgetStyleControls.pastelStep(s))

        // 기본값 복원 — 파스텔 · 100% 불투명 · 숫자 보통 · 제목 보통 · 시스템 · 자동 · D-day 자동.
        assertEquals(DdayStyle.DEFAULT, WidgetStyleControls.reset())
        assertEquals(WidgetFontStep.NORMAL, WidgetStyleControls.reset().countFont)
        assertEquals(WidgetFontStep.NORMAL, WidgetStyleControls.reset().titleFont)
    }

    @Test
    fun `투명도 슬라이더는 0 50 100 세 단계이고 범위를 벗어나지 않는다`() {
        val style = DdayStyle.DEFAULT
        assertEquals(WidgetTransparency.CLEAR, WidgetStyleControls.withTransparency(style, 0).transparency)
        assertEquals(WidgetTransparency.HALF, WidgetStyleControls.withTransparency(style, 1).transparency)
        assertEquals(WidgetTransparency.SOLID, WidgetStyleControls.withTransparency(style, 2).transparency)
        // 슬라이더 끝을 넘겨도 가장자리 값으로 안전하게.
        assertEquals(WidgetTransparency.CLEAR, WidgetStyleControls.withTransparency(style, -3).transparency)
        assertEquals(WidgetTransparency.SOLID, WidgetStyleControls.withTransparency(style, 99).transparency)
        assertEquals(0, WidgetStyleControls.transparencyStep(style.copy(transparency = WidgetTransparency.CLEAR)))
        assertEquals(2, WidgetStyleControls.transparencyStep(style.copy(transparency = WidgetTransparency.SOLID)))
    }

    @Test
    fun `표시할 D-day 버튼은 고른 D-day 와 자동 폴백을 보여 준다`() {
        val auto = "자동 (핀 고정 → 가까운 날)"
        assertEquals(auto, WidgetStyleControls.pickButtonLabel(DdayStyle.DEFAULT, choices, auto))
        assertEquals(
            "✈️ 겨울 여행 · D-5",
            WidgetStyleControls.pickButtonLabel(DdayStyle.DEFAULT.copy(pick = "dd-2"), choices, auto),
        )
        // 고른 D-day 가 서버에서 사라졌으면 가까운 D-day 로 돌아간다고 알린다.
        assertEquals(
            "선택한 D-day 없음 → 자동",
            WidgetStyleControls.pickButtonLabel(DdayStyle.DEFAULT.copy(pick = "없는-id"), choices, auto),
        )
        assertTrue(WidgetStyleControls.summary(DdayStyle.DEFAULT.copy(pick = "없는-id"), choices).contains("선택한 D-day 없음 → 자동"))
    }

    @Test
    fun `꾸미기 화면은 바꾸는 즉시 저장하고 미리보기와 두 위젯을 갱신한다`() {
        val act = text("java/com/couplediary/ddaywidget/WidgetStyleActivity.kt")
        // 즉시 저장
        assertTrue("prefs.saveDdayStyle", act.contains("prefs.saveDdayStyle(style)"))
        // 두 위젯을 모두 곧바로 다시 그린다
        assertTrue("DdayWidgetProvider.updateAll", act.contains("DdayWidgetProvider.updateAll(app)"))
        assertTrue("DdayTinyWidgetProvider.updateAll", act.contains("DdayTinyWidgetProvider.updateAll(app)"))
        // 실시간 미니 미리보기 카드 — 위젯과 같은 DdayColors 로 색·배경·투명도·글자 크기를 칠한다
        assertTrue("renderPreview", act.contains("renderPreview()"))
        assertTrue("DdayColors.resolve", act.contains("DdayColors.resolve(style"))
        assertTrue("heroTone", act.contains("palette.heroTone"))
        assertTrue("pillTone", act.contains("palette.pillTone"))
        assertTrue("imageAlpha", act.contains("previewHeroBg.imageAlpha = alphaOf(palette.heroAlpha)"))
        assertTrue("backgroundRes", act.contains("backgroundRes(palette.background(style))"))
        // v1.0.2 — 미리보기 숫자는 countFont, 제목·보조는 titleFont 배율로 따로 칠한다.
        assertTrue("countFont.scale", act.contains("style.countFont.scale"))
        assertTrue("titleFont.scale", act.contains("style.titleFont.scale"))
        assertTrue("previewCount countScale", act.contains("28f * countScale"))
        assertTrue("previewTitle titleScale", act.contains("15f * titleScale"))
        // 기본값 복원
        assertTrue("reset", act.contains("WidgetStyleControls.reset()"))
        // DdayStyle 필드를 모두 조작한다 (v1.0.2 — 숫자·제목 크기 두 줄로 분리)
        for (call in listOf(
            "WidgetStyleControls.withPastel",
            "WidgetStyleControls.withTransparency",
            "WidgetStyleControls.withCountFont",
            "WidgetStyleControls.withTitleFont",
            "WidgetStyleControls.withTheme",
            "WidgetStyleControls.withTextColor",
            "style.copy(pick = picked)",
        )) {
            assertTrue("$call 이 꾸미기 화면에 있어야 한다", act.contains(call))
        }
        // 화면 레이아웃에 모든 컨트롤이 있다
        val layout = text("res/layout/activity_widget_style.xml")
        for (id in listOf(
            "style_preview_root", "style_preview_hero_bg", "style_preview_pill_bg", "style_preview_count",
            "style_pastel_group", "style_pastel_on", "style_pastel_off",
            "style_transparency_seek", "style_transparency_value",
            "style_count_font_group", "style_count_font_small", "style_count_font_normal", "style_count_font_large", "style_count_font_xlarge",
            "style_title_font_group", "style_title_font_small", "style_title_font_normal", "style_title_font_large", "style_title_font_xlarge",
            "style_theme_group", "style_theme_system", "style_theme_light", "style_theme_dark",
            "style_text_group", "style_text_auto", "style_text_white", "style_text_black",
            "style_pick_button", "style_reset_button", "style_status",
        )) {
            assertTrue("activity_widget_style.xml 에 @+id/$id", layout.contains("@+id/$id"))
        }
        // v1.0.2 — 예전 단일 글자 크기 컨트롤은 없다.
        assertFalse("단일 글자 크기 그룹이 남아 있으면 안 된다", layout.contains("@+id/style_font_group"))
        assertTrue("숫자 크기 줄이 제목 크기 줄보다 위", layout.indexOf("style_section_count_font") < layout.indexOf("style_section_title_font"))
        assertTrue("투명도 슬라이더", layout.contains("android:max=\"2\""))
    }

    @Test
    fun `로그인 화면 맨 위에서 꾸미기 설정을 바로 연다`() {
        val login = text("java/com/couplediary/ddaywidget/LoginActivity.kt")
        assertTrue("버튼 → WidgetStyleActivity", login.contains("Intent(this, WidgetStyleActivity::class.java)"))
        assertTrue("현재 모양 요약", login.contains("WidgetStyleControls.summary(prefs.ddayStyle(), choices)"))
        val layout = text("res/layout/activity_login.xml")
        assertTrue("style_button", layout.contains("@+id/style_button"))
        assertTrue("style_summary", layout.contains("@+id/style_summary"))
        // 버튼이 로그인 입력칸보다 위에 있다 — 앱을 열면 먼저 보인다.
        assertTrue("버튼이 이메일 칸보다 위", layout.indexOf("style_button") < layout.indexOf("login_email"))
        val manifest = text("AndroidManifest.xml")
        assertTrue("WidgetStyleActivity 등록", manifest.contains("android:name=\".WidgetStyleActivity\""))
        assertTrue("외부에 열지 않음", manifest.contains("android:name=\".WidgetStyleActivity\"\n            android:exported=\"false\""))
        val strings = text("res/values/strings.xml")
        assertTrue(strings.contains("name=\"style_button\""))
        assertTrue(strings.contains("name=\"style_title\""))
    }

    @Test
    fun `두 위젯과 가로 wide 레이아웃까지 같은 스타일을 적용한다`() {
        val dday = text("java/com/couplediary/ddaywidget/widget/DdayWidgetProvider.kt")
        val wideStart = dday.indexOf("private fun buildWideViews")
        assertTrue("buildWideViews 를 찾지 못했어요", wideStart >= 0)
        val wideEnd = dday.indexOf("fun buildViews(", wideStart)
        assertTrue("buildViews 를 찾지 못했어요", wideEnd > wideStart)
        val wideBlock = dday.substring(wideStart, wideEnd)

        // wide(3×1 · 4×1) — 배경(파스텔/투명도/테마) · 숫자/제목 글자 크기 · 글자색 · D-day 색이 모두 적용된다.
        assertTrue("wide_root 배경", wideBlock.contains("R.id.wide_root") && wideBlock.contains("backgroundRes(palette.background(style))"))
        assertTrue("wide 숫자 글자 크기", wideBlock.contains("style.countFont.scale"))
        assertTrue("wide 제목 글자 크기", wideBlock.contains("style.titleFont.scale"))
        assertTrue("wide 제목 색", wideBlock.contains("R.id.wide_title, palette.base.title"))
        assertTrue("wide 날짜·안내 색", wideBlock.contains("palette.base.sub"))
        assertTrue("wide 숫자 색", wideBlock.contains("DdayColors.countColor(hero.tone, palette)"))

        // 세로 카드형 — 배경 · 카드/알약 톤 · 투명도 alpha · 숫자/제목 글자 크기 · 글자색
        assertTrue("카드 배경", dday.contains("R.id.dday_root, \"setBackgroundResource\", backgroundRes(palette.background(style))"))
        assertTrue("카드 heroTone", dday.contains("R.id.dday_hero_bg, \"setColorFilter\", palette.heroTone"))
        assertTrue("카드 heroAlpha", dday.contains("alphaOf(palette.heroAlpha)"))
        assertTrue("카드 pillTone", dday.contains("R.id.dday_hero_pill, \"setColorFilter\", palette.pillTone"))
        assertTrue("카드 숫자 폰트", dday.contains("countScale = style.countFont.scale"))
        assertTrue("카드 제목 폰트", dday.contains("titleScale = style.titleFont.scale"))
        assertTrue("카드 제목 색", dday.contains("R.id.dday_hero_title, palette.base.title"))
        assertTrue("카드 개수 색", dday.contains("DdayColors.countColor(hero.tone, palette)"))

        // 1×1 위젯 — 배경 · 숫자/제목 글자 크기 · 글자색
        val tiny = text("java/com/couplediary/ddaywidget/widget/DdayTinyWidgetProvider.kt")
        assertTrue("tiny 배경", tiny.contains("R.id.tiny_root, \"setBackgroundResource\", backgroundRes(palette.background(style))"))
        assertTrue("tiny 숫자 글자 크기", tiny.contains("countScale = style.countFont.scale"))
        assertTrue("tiny 제목 글자 크기", tiny.contains("titleScale = style.titleFont.scale"))
        assertTrue("tiny 제목 색", tiny.contains("R.id.tiny_title, palette.base.sub"))
        assertTrue("tiny 숫자 색", tiny.contains("DdayColors.countColor(item.tone, palette)"))

        // 가로 레이아웃 XML — 코드가 색·배경을 채우는 루트와 뷰 id 가 있다(하드코딩 색 없음).
        val wideXml = text("res/layout/widget_dday_wide.xml")
        for (id in listOf("wide_root", "wide_emoji", "wide_title", "wide_date", "wide_count")) {
            assertTrue("widget_dday_wide.xml @+id/$id", wideXml.contains("@+id/$id"))
        }
        assertFalse("wide 레이아웃에 하드코딩 textColor 가 없어야 코드가 칠한다", wideXml.contains("android:textColor=\"#"))
    }

    @Test
    fun `꾸미기 선택이 실제 배경·팔레트 계산을 바꾼다`() {
        val base = DdayStyle.DEFAULT
        // 배경 — 파스텔/심플 × 투명도 × 다크
        assertEquals(DdayBackgroundKind.PASTEL_LIGHT_SOLID, DdayColors.backgroundOf(base, dark = false))
        assertEquals(DdayBackgroundKind.PASTEL_DARK_SOLID, DdayColors.backgroundOf(base, dark = true))
        assertEquals(
            DdayBackgroundKind.PASTEL_LIGHT_HALF,
            DdayColors.backgroundOf(WidgetStyleControls.withTransparency(base, 1), dark = false),
        )
        assertEquals(
            DdayBackgroundKind.CLEAR,
            DdayColors.backgroundOf(WidgetStyleControls.withTransparency(base, 0), dark = true),
        )
        assertEquals(
            DdayBackgroundKind.LIGHT_SOLID,
            DdayColors.backgroundOf(WidgetStyleControls.withPastel(base, 1), dark = false),
        )
        assertEquals(
            DdayBackgroundKind.DARK_HALF,
            DdayColors.backgroundOf(
                WidgetStyleControls.withTransparency(WidgetStyleControls.withPastel(base, 1), 1),
                dark = true,
            ),
        )
        // 테마 — 시스템은 기기 설정을 따르고, 라이트/다크는 고정이다.
        assertTrue(DdayColors.resolve(WidgetStyleControls.withTheme(base, 2), systemDark = false).dark)
        assertFalse(DdayColors.resolve(WidgetStyleControls.withTheme(base, 1), systemDark = true).dark)
        // 글자색 — 흰색/검정은 팔레트 글자색을 바꾼다.
        val auto = DdayColors.resolve(base.copy(theme = WidgetTheme.LIGHT), systemDark = false)
        val white = DdayColors.resolve(WidgetStyleControls.withTextColor(base.copy(theme = WidgetTheme.LIGHT), 1), systemDark = false)
        val black = DdayColors.resolve(WidgetStyleControls.withTextColor(base.copy(theme = WidgetTheme.DARK), 2), systemDark = true)
        assertEquals(0xFFFFFFFF.toInt(), white.base.title)
        assertEquals(0xFF2A2226.toInt(), black.base.title)
        assertNotEquals(auto.base.title, white.base.title)
        // 투명도 0%는 카드·알약을 그리지 않는다.
        val clear = DdayColors.resolve(WidgetStyleControls.withTransparency(base, 0), systemDark = false)
        assertFalse(clear.drawsHero)
        assertFalse(clear.drawsPill)
    }

    @Test
    fun `버전이 1_0_2 와 versionCode 3 으로 올라갔다`() {
        // app/build.gradle.kts — src/main 의 두 단계 위(app/).
        val gradle = File(main().parentFile?.parentFile, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 3"))
        assertTrue(gradle.contains("versionName = \"1.0.2\""))
    }
}
