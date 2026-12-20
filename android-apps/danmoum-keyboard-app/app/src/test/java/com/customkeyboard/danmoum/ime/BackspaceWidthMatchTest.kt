package com.customkeyboard.danmoum.ime

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.customkeyboard.danmoum.core.KeyKind
import com.customkeyboard.danmoum.core.KeyLayouts
import com.customkeyboard.danmoum.core.KeyRow
import com.customkeyboard.danmoum.core.KeyboardGeometry
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v1.0.10 검증: 한글 자판과 기호 자판(1/2페이지)의 백스페이스 키 크기·위치 일치.
 *
 * 김진현님 제보: "한글자판일때와 기호자판일때 백스페이스 키의 크기가 달라서 의도하지 않게 글이 지워져"
 *  - 한글 3줄: [빈칸/⇧ 1.0] + 자모 6키 × 1.0 + [⌫ 1.2] → ⌫ 비율 1.2 / 8.2 ≈ 14.63%
 *  - 기호 4줄: [1/2 1.0] + 기호 7키 × 1.0 + [⌫ 9.6/7] → 합 65.6/7, ⌫ 비율 9.6/65.6 = 1.2/8.2
 *  - 실제 배치 폭은 (availW - gap*(n-1)) * weight/totalWeight 이므로, 9키인 기호 줄이 8키인 한글 줄보다
 *    키 사이 간격 하나만큼 좁다. 그 차이는 gap * 1.2/8.2 ≈ 0.44dp(기본 3dp 간격)로 1~2dp 이내다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackspaceWidthMatchTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val density = context.resources.displayMetrics.density

    private fun keyboardView(rows: List<KeyRow>, settings: KeyboardSettings, widthPx: Int): KeyboardView {
        val view = KeyboardView(context)
        view.configure(rows, settings, KeyboardTheme.palette(ThemePreset.LIGHT), false)
        val heightPx = (KeyboardGeometry.contentHeightDp(rows.size, settings) * density).roundToInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
        return view
    }

    private fun KeyboardView.backspaceRect(label: String): android.graphics.RectF =
        keyRectFor("⌫", KeyKind.BACKSPACE) ?: error("$label 자판에 ⌫ 키가 없습니다")

    // ---- 1. 레이아웃 weight 비율 ----

    @Test
    fun `기호 자판 1페이지와 2페이지 백스페이스 weight는 한글 자판과 같은 비율이다`() {
        val koreanRows = KeyLayouts.korean(KeyboardSettings.DEFAULT, shiftActive = false, numberRowVisible = false)
        val koreanBackspaceRow = koreanRows[2].keys
        val koreanBs = koreanBackspaceRow.last()
        assertEquals(KeyKind.BACKSPACE, koreanBs.kind)
        val koreanTotal = koreanBackspaceRow.sumOf { it.weight.toDouble() }.toFloat()
        val koreanShare = koreanBs.weight / koreanTotal
        assertEquals("한글 자판 ⌫ 비율", 1.2f / 8.2f, koreanShare, 0.0001f)

        for (page in 0..1) {
            val rows = KeyLayouts.symbols("한글", page = page)
            val bsRow = rows[3].keys
            assertEquals("기호 ${page + 1}페이지 ⌫ 줄은 9키", 9, bsRow.size)
            val bs = bsRow.last()
            assertEquals(KeyKind.BACKSPACE, bs.kind)
            assertEquals("기호 ${page + 1}페이지 ⌫ weight", KeyLayouts.SYMBOL_BACKSPACE_WEIGHT, bs.weight, 0.0001f)
            assertEquals("weight = 9.6/7", 9.6f / 7f, bs.weight, 0.0001f)
            val total = bsRow.sumOf { it.weight.toDouble() }.toFloat()
            val share = bs.weight / total
            assertEquals("기호 ${page + 1}페이지 ⌫ 비율 = 한글 자판 ⌫ 비율", koreanShare, share, 0.0001f)
            assertEquals("9.6 / 65.6 = 1.2 / 8.2", 1.2f / 8.2f, share, 0.0001f)
        }
    }

    // ---- 2. KeyboardView 실제 배치 폭·시작 X 위치 ----

    @Test
    fun `기호 자판 1페이지와 2페이지 백스페이스의 실제 폭과 왼쪽 위치가 한글 자판과 2dp 이내로 일치한다`() {
        val settings = KeyboardSettings.DEFAULT
        val tolerance = 2f * density
        for (widthPx in listOf(720, 1080, 1440)) {
            val koreanView = keyboardView(
                KeyLayouts.korean(settings, shiftActive = false, numberRowVisible = false),
                settings,
                widthPx,
            )
            val korean = koreanView.backspaceRect("한글")
            for (page in 0..1) {
                val pageView = keyboardView(KeyLayouts.symbols("한글", page = page), settings, widthPx)
                val symbol = pageView.backspaceRect("기호 ${page + 1}페이지")

                assertTrue(
                    "폭 $widthPx px, 기호 ${page + 1}페이지: ⌫ 폭 차이 " +
                        "${abs(korean.width() - symbol.width()) / density}dp (한글 ${korean.width() / density}dp, " +
                        "기호 ${symbol.width() / density}dp)",
                    abs(korean.width() - symbol.width()) <= tolerance,
                )
                assertTrue(
                    "폭 $widthPx px, 기호 ${page + 1}페이지: ⌫ 왼쪽 시작 X 차이 " +
                        "${abs(korean.left - symbol.left) / density}dp (한글 ${korean.left / density}dp, " +
                        "기호 ${symbol.left / density}dp)",
                    abs(korean.left - symbol.left) <= tolerance,
                )
                assertTrue(
                    "폭 $widthPx px, 기호 ${page + 1}페이지: ⌫ 오른쪽 끝 차이",
                    abs(korean.right - symbol.right) <= tolerance,
                )
            }
        }
    }

    @Test
    fun `키 간격을 최대로 넓혀도 기호 자판 백스페이스는 한글 자판과 2dp 이내로 일치한다`() {
        val settings = KeyboardSettings.DEFAULT.copy(keyGapDp = KeyboardSettings.MAX_KEY_GAP_DP)
        val tolerance = 2f * density
        val widthPx = 1080
        val korean = keyboardView(
            KeyLayouts.korean(settings, shiftActive = false, numberRowVisible = false),
            settings,
            widthPx,
        ).backspaceRect("한글")
        for (page in 0..1) {
            val symbol = keyboardView(KeyLayouts.symbols("ABC", page = page), settings, widthPx)
                .backspaceRect("기호 ${page + 1}페이지")
            assertTrue(
                "기호 ${page + 1}페이지 ⌫ 폭 차이(간격 ${settings.keyGapDp}dp): " +
                    "${abs(korean.width() - symbol.width()) / density}dp",
                abs(korean.width() - symbol.width()) <= tolerance,
            )
            assertTrue(
                "기호 ${page + 1}페이지 ⌫ 왼쪽 위치 차이(간격 ${settings.keyGapDp}dp): " +
                    "${abs(korean.left - symbol.left) / density}dp",
                abs(korean.left - symbol.left) <= tolerance,
            )
        }
    }

    @Test
    fun `기호 자판 백스페이스는 같은 줄의 기호 키보다 약 1_37배이고 1페이지와 2페이지가 같다`() {
        val settings = KeyboardSettings.DEFAULT
        val v1 = keyboardView(KeyLayouts.symbols("한글", page = 0), settings, 1080)
        val v2 = keyboardView(KeyLayouts.symbols("한글", page = 1), settings, 1080)
        val bs1 = v1.backspaceRect("기호 1페이지")
        val bs2 = v2.backspaceRect("기호 2페이지")
        assertEquals("1·2페이지 ⌫ 폭 동일", bs1.width(), bs2.width(), 0.01f)
        assertEquals("1·2페이지 ⌫ 왼쪽 위치 동일", bs1.left, bs2.left, 0.01f)

        val q = v1.keyRectFor("?", KeyKind.CHAR) ?: error("? 키가 없습니다")
        assertEquals("⌫ / ? 폭 비율 = 9.6/7", 9.6f / 7f, bs1.width() / q.width(), 0.02f)
        assertTrue("기존 2.0배(20%)보다 좁아야 합니다", bs1.width() / q.width() < 1.8f)
    }
}
