package com.customkeyboard.danmoum

import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.customkeyboard.danmoum.core.BackspaceLongPress
import com.customkeyboard.danmoum.core.ClipboardStore
import com.customkeyboard.danmoum.core.DoubleConsonantMode
import com.customkeyboard.danmoum.core.HandMode
import com.customkeyboard.danmoum.core.HapticStrength
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import com.customkeyboard.danmoum.data.Prefs
import com.customkeyboard.danmoum.ime.KeyboardTheme
import com.customkeyboard.danmoum.ui.SliderView
import com.customkeyboard.danmoum.ui.ToggleSwitch

/**
 * 설정 화면.
 * 설치 직후 [1. 키보드 활성화] → [2. 기본 키보드로 선택] 안내 카드와
 * 키보드 크기·키 모양·테마·오타 방지·단모음 입력 방식·클립보드 설정을 제공한다.
 */
class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private var settings: KeyboardSettings = KeyboardSettings.DEFAULT

    private lateinit var content: LinearLayout
    private lateinit var pinnedCard: LinearLayout
    private lateinit var historyCountView: TextView
    private lateinit var clearHistoryButton: TextView

    private var step1Status: TextView? = null
    private var step1Button: TextView? = null
    private var step2Status: TextView? = null
    private var step2Button: TextView? = null
    private var inFallback = false
    private var themeCard: LinearLayout? = null
    private var themeSystemDarkBuilt: Boolean? = null

    private val accent = Color.parseColor("#4F6BFF")
    private val textColor = Color.parseColor("#1B1F27")
    private val subColor = Color.parseColor("#6B7382")
    private val bgColor = Color.parseColor("#F4F6FB")
    private val chipColor = Color.parseColor("#E9EDF5")
    private val okColor = Color.parseColor("#15803D")
    private val warnColor = Color.parseColor("#B45309")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            prefs = Prefs(this)
            settings = prefs.loadSettings()
            showSettingsScreen()
        } catch (t: Throwable) {
            Log.e(TAG, "설정 화면 초기화 실패", t)
            showFallbackScreen(t)
        }
    }

    override fun onResume() {
        super.onResume()
        if (inFallback) return
        try {
            refreshSetupStatus()
        } catch (t: Throwable) {
            Log.w(TAG, "설정 상태 갱신 실패", t)
        }
        try {
            // v1.0.9: 폰의 라이트/다크 모드가 바뀌고 돌아오면 '지금 시스템 모드' 표시를 갱신한다.
            if (themeCard != null && settings.themeFollowSystem && themeSystemDarkBuilt != isSystemDarkNow()) {
                rebuildThemeCard()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "테마 카드 갱신 실패", t)
        }
    }

    /** v1.0.9: 설정 화면이 열린 채로 폰의 라이트/다크 모드가 바뀌면 시스템 모드 표시를 갱신한다. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (inFallback) return
        try {
            if (themeCard != null && settings.themeFollowSystem) rebuildThemeCard()
        } catch (t: Throwable) {
            Log.w(TAG, "시스템 테마 변경 반영 실패", t)
        }
    }

    private fun showSettingsScreen() {
        inFallback = false
        val scroll = ScrollView(this).apply { setBackgroundColor(bgColor) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)
        try {
            ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
                try {
                    val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                    view.setPadding(0, bars.top, 0, bars.bottom)
                } catch (_: Throwable) {
                }
                insets
            }
        } catch (_: Throwable) {
        }

        buildContent()
        try {
            refreshSetupStatus()
        } catch (t: Throwable) {
            Log.w(TAG, "설정 상태 갱신 실패", t)
        }
        try {
            refreshHistoryCount()
        } catch (t: Throwable) {
            Log.w(TAG, "클립보드 개수 갱신 실패", t)
        }
    }

    /**
     * 설정 화면을 그리는 도중 예외가 나도 앱이 종료되지 않도록 최소 화면을 대신 보여 준다.
     * 기기 제조사·OS 버전에 따른 위젯/테마 문제를 막기 위한 안전망이다.
     */
    private fun showFallbackScreen(error: Throwable) {
        inFallback = true
        try {
            val scroll = ScrollView(this).apply { setBackgroundColor(bgColor) }
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(24), dp(20), dp(24))
            }
            box.addView(
                TextView(this).apply {
                    text = "단모음 키보드"
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                    setTypeface(null, Typeface.BOLD)
                },
            )
            box.addView(
                TextView(this).apply {
                    text = "설정 화면을 준비하는 중 문제가 생겨 간단 모드로 열었습니다.\n다시 시도해 보시고, 계속 같은 문제가 생기면 아래 오류 내용을 알려 주세요."
                    setTextColor(subColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setLineSpacing(dp(2).toFloat(), 1f)
                    setPadding(0, dp(10), 0, 0)
                },
            )
            val detail = "오류: ${error.javaClass.simpleName}" +
                (error.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
            box.addView(
                TextView(this).apply {
                    text = detail.take(300)
                    setTextColor(warnColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, dp(10), 0, 0)
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                },
            )
            box.addView(
                primaryButton("다시 시도") {
                    try {
                        prefs = Prefs(this)
                        settings = prefs.loadSettings()
                        showSettingsScreen()
                    } catch (t: Throwable) {
                        Log.e(TAG, "설정 화면 재시도 실패", t)
                        showFallbackScreen(t)
                    }
                }.also { btn ->
                    btn.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(18) }
                },
            )
            box.addView(
                smallButton("키보드 설정 열기") { openKeyboardSettings() }.also { btn ->
                    btn.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(10) }
                },
            )
            box.addView(
                TextView(this).apply {
                    text = "v${BuildConfig.VERSION_NAME} · com.customkeyboard.danmoum"
                    setTextColor(subColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(18), 0, 0)
                },
            )
            scroll.addView(box)
            setContentView(scroll)
        } catch (t: Throwable) {
            Log.e(TAG, "간단 모드 화면도 실패", t)
            try {
                setContentView(View(this))
            } catch (_: Throwable) {
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int, radius: Float, strokeColor: Int = 0, strokeWidth: Float = 0f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
            if (strokeWidth > 0f) setStroke(strokeWidth.toInt(), strokeColor)
        }

    private fun change(transform: (KeyboardSettings) -> KeyboardSettings) {
        settings = transform(settings).normalized()
        prefs.saveSettings(settings)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ---- 화면 조립 ----

    private fun buildContent() {
        content.removeAllViews()
        content.addView(buildHeader())
        content.addView(buildSetupCard())
        content.addView(buildHeightCard())
        content.addView(buildHandModeCard())
        content.addView(buildShapeCard())
        content.addView(buildInputCard())
        content.addView(buildDanmoumCard())
        content.addView(buildHapticCard())
        content.addView(buildThemeCard())
        content.addView(buildClipboardCard())
        pinnedCard = LinearLayout(this)
        content.addView(pinnedCard)
        rebuildPinnedCard()
        content.addView(buildFooter())
    }

    private fun buildHeader(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        box.addView(
            TextView(this).apply {
                text = "단모음 키보드"
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                setTypeface(null, Typeface.BOLD)
            },
        )
        box.addView(
            TextView(this).apply {
                text = "오타 방지 · 클립보드 특화 커스텀 키보드"
                setTextColor(subColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(0, dp(4), 0, 0)
            },
        )
        return box
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = roundedBg(Color.WHITE, dp(16).toFloat())
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(12) }
    }

    private fun sectionTitle(title: String): TextView = TextView(this).apply {
        text = title
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTypeface(null, Typeface.BOLD)
    }

    private fun bodyText(message: String): TextView = TextView(this).apply {
        text = message
        setTextColor(subColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(0, dp(6), 0, 0)
    }

    private fun primaryButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.WHITE)
        setPadding(dp(14), dp(11), dp(14), dp(11))
        background = roundedBg(accent, dp(12).toFloat())
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun smallButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(textColor)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = roundedBg(chipColor, dp(10).toFloat())
        isClickable = true
        setOnClickListener { onClick() }
    }

    // ---- 1. 설치 안내 카드 ----

    private fun buildSetupCard(): View {
        val card = card()
        card.addView(sectionTitle("키보드 설정 2단계"))
        card.addView(bodyText("아래 두 단계만 거치면 어디서든 단모음 키보드를 쓸 수 있습니다."))

        // 1단계
        val step1 = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val line1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line1.addView(
            TextView(this).apply {
                text = "1"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(null, Typeface.BOLD)
                background = roundedBg(accent, dp(13).toFloat())
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            },
        )
        line1.addView(
            TextView(this).apply {
                text = "키보드 활성화"
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        step1Status = TextView(this).apply {
            text = "○ 미설정"
            setTextColor(warnColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }
        line1.addView(step1Status)
        step1.addView(line1)
        step1.addView(
            TextView(this).apply {
                text = "설정 목록에서 '단모음 키보드'를 켭니다."
                setTextColor(subColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(dp(34), dp(4), 0, 0)
            },
        )
        step1Button = primaryButton("키보드 활성화") { openKeyboardSettings() }.also { btn ->
            btn.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        step1.addView(step1Button)
        card.addView(step1)

        // 2단계
        val step2 = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        val line2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line2.addView(
            TextView(this).apply {
                text = "2"
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(null, Typeface.BOLD)
                background = roundedBg(accent, dp(13).toFloat())
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            },
        )
        line2.addView(
            TextView(this).apply {
                text = "기본 키보드로 선택"
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        step2Status = TextView(this).apply {
            text = "○ 선택 필요"
            setTextColor(warnColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        }
        line2.addView(step2Status)
        step2.addView(line2)
        step2.addView(
            TextView(this).apply {
                text = "키보드 선택 창에서 '단모음 키보드'를 고르면 끝입니다."
                setTextColor(subColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(dp(34), dp(4), 0, 0)
            },
        )
        step2Button = primaryButton("키보드 선택") { showKeyboardPicker() }.also { btn ->
            btn.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        step2.addView(step2Button)
        card.addView(step2)

        return card
    }

    // ---- 2. 키보드 높이 ----

    private fun buildHeightCard(): View {
        val card = card()
        card.addView(sectionTitle("키보드 크기"))

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        head.addView(
            TextView(this).apply {
                text = "키보드 높이"
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        val valueView = TextView(this).apply {
            text = "${settings.keyboardHeightPercent}%"
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
        }
        head.addView(valueView)
        card.addView(head)

        // 빠른 선택 칩: 아주 작게/작게/보통/크게 (v1.0.4: 최소 50%까지 확장)
        val presets = listOf("아주작게" to 55, "작게" to 75, "보통" to 100, "크게" to 125)
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        val chips = ArrayList<Pair<Int, TextView>>()
        var seek: SliderView? = null
        fun applyChips(percent: Int) {
            chips.forEach { (p, view) ->
                val selected = p == percent
                view.setTextColor(if (selected) Color.WHITE else textColor)
                view.background = roundedBg(if (selected) accent else chipColor, dp(10).toFloat())
                view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        presets.forEachIndexed { i, (label, percent) ->
            val chip = TextView(this).apply {
                text = "$label $percent%"
                gravity = Gravity.CENTER
                setSingleLine(true)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(4), dp(9), dp(4), dp(9))
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    change { it.copy(keyboardHeightPercent = percent) }
                    valueView.text = "$percent%"
                    seek?.progress = (percent - KeyboardSettings.MIN_HEIGHT_PERCENT)
                        .coerceIn(0, KeyboardSettings.MAX_HEIGHT_PERCENT - KeyboardSettings.MIN_HEIGHT_PERCENT)
                    applyChips(percent)
                }
            }
            chips.add(percent to chip)
            chipRow.addView(chip)
        }
        applyChips(settings.keyboardHeightPercent)
        card.addView(chipRow)

        val range = KeyboardSettings.MAX_HEIGHT_PERCENT - KeyboardSettings.MIN_HEIGHT_PERCENT
        val slider = SliderView(this).apply {
            max = range
            progress = (settings.keyboardHeightPercent - KeyboardSettings.MIN_HEIGHT_PERCENT).coerceIn(0, range)
            contentDescription = "키보드 높이 조절"
        }
        seek = slider
        slider.onChangeListener = object : SliderView.OnChangeListener {
            override fun onProgressChanged(progress: Int, fromUser: Boolean) {
                val percent = KeyboardSettings.MIN_HEIGHT_PERCENT + progress
                valueView.text = "$percent%"
                if (fromUser) {
                    change { it.copy(keyboardHeightPercent = percent) }
                    applyChips(percent)
                }
            }
        }
        card.addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(bodyText("50% ~ 150% 사이에서 세밀하게 조절할 수 있습니다. 낮추면 키 줄 높이·행 간격·상하 여백·상단 툴바 여백만 줄고 글자 크기는 그대로 유지돼 키가 작아도 글자가 또렷합니다. 키가 클수록 오타가 줄어듭니다."))
        return card
    }

    // ---- 3. 한손 모드 (v1.0.6) ----

    private fun buildHandModeCard(): View {
        val card = card()
        card.addView(sectionTitle("한손 모드"))
        card.addView(bodyText("손이 작아도 엄지가 닿기 편하도록 키보드 폭을 84%로 줄여 왼손·오른손 쪽에 붙입니다. 반대쪽 빈 공간의 버튼으로 반대쪽 손이나 전체 모드로 바로 바꿀 수 있습니다."))
        addChipChoice(
            parent = card,
            title = "한손 모드 선택",
            desc = null,
            options = HandMode.entries.map { it.key to it.label },
            selectedKey = settings.handMode.key,
        ) { key -> change { it.copy(handMode = HandMode.fromKey(key)) } }
        return card
    }

    // ---- 4. 키 모양 ----

    private fun buildShapeCard(): View {
        val card = card()
        card.addView(sectionTitle("키 모양 · 여백"))
        addSlider(
            parent = card,
            title = "키 간격",
            min = KeyboardSettings.MIN_KEY_GAP_DP,
            max = KeyboardSettings.MAX_KEY_GAP_DP,
            value = settings.keyGapDp,
            unit = "dp",
        ) { v -> change { it.copy(keyGapDp = v) } }
        addSlider(
            parent = card,
            title = "모서리 둥글기",
            min = KeyboardSettings.MIN_CORNER_RADIUS_DP,
            max = KeyboardSettings.MAX_CORNER_RADIUS_DP,
            value = settings.cornerRadiusDp,
            unit = "dp",
        ) { v -> change { it.copy(cornerRadiusDp = v) } }
        addSlider(
            parent = card,
            title = "글자 크기",
            min = KeyboardSettings.MIN_FONT_SIZE_SP,
            max = KeyboardSettings.MAX_FONT_SIZE_SP,
            value = settings.fontSizeSp,
            unit = "sp",
        ) { v -> change { it.copy(fontSizeSp = v) } }
        addSlider(
            parent = card,
            title = "좌우 여백",
            min = KeyboardSettings.MIN_SCREEN_MARGIN_DP,
            max = KeyboardSettings.MAX_SCREEN_MARGIN_DP,
            value = settings.screenMarginDp,
            unit = "dp",
        ) { v -> change { it.copy(screenMarginDp = v) } }
        // v1.0.8: 상하 여백 조절 — 위 여백은 툴바와 첫 키 줄 사이(0~32dp),
        // 아래 여백은 키보드 아래~시스템 내비게이션 바 위(0~48dp)
        addMarginSlider(
            parent = card,
            title = "위 여백 (툴바와 키 사이)",
            min = KeyboardSettings.MIN_TOP_MARGIN_DP,
            max = KeyboardSettings.MAX_TOP_MARGIN_DP,
            value = settings.topMarginDp,
            presets = listOf(0, 8, 16, 24),
        ) { v -> change { it.copy(topMarginDp = v) } }
        addMarginSlider(
            parent = card,
            title = "아래 여백 (키보드 아래)",
            min = KeyboardSettings.MIN_BOTTOM_MARGIN_DP,
            max = KeyboardSettings.MAX_BOTTOM_MARGIN_DP,
            value = settings.bottomMarginDp,
            presets = listOf(0, 16, 32, 48),
        ) { v -> change { it.copy(bottomMarginDp = v) } }
        card.addView(
            bodyText("위 여백은 툴바와 첫 키 줄 사이의 간격, 아래 여백은 키보드 아래쪽 여백(시스템 내비게이션 바 위)입니다. 아래 여백은 시스템 내비게이션 바 높이에 더해져 제스처 바에 가려지지 않습니다. 키보드 높이 비율과 관계없이 고른 값 그대로 유지됩니다."),
        )
        return card
    }

    /** v1.0.7: 상하 여백 슬라이더 + 빠른 선택 프리셋 칩. */
    private fun addMarginSlider(
        parent: LinearLayout,
        title: String,
        min: Int,
        max: Int,
        value: Int,
        presets: List<Int>,
        onChanged: (Int) -> Unit,
    ) {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(2))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            TextView(this).apply {
                text = title
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        val valueView = TextView(this).apply {
            text = "${value}dp"
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(null, Typeface.BOLD)
        }
        head.addView(valueView)

        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(2))
        }
        val chips = ArrayList<Pair<Int, TextView>>()
        var slider: SliderView? = null
        fun applyChips(current: Int) {
            chips.forEach { (p, view) ->
                val selected = p == current
                view.setTextColor(if (selected) Color.WHITE else textColor)
                view.background = roundedBg(if (selected) accent else chipColor, dp(10).toFloat())
                view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        presets.forEachIndexed { i, preset ->
            val chip = TextView(this).apply {
                text = "${preset}dp"
                gravity = Gravity.CENTER
                setSingleLine(true)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(4), dp(9), dp(4), dp(9))
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    slider?.progress = (preset - min).coerceIn(0, max - min)
                    valueView.text = "${preset}dp"
                    applyChips(preset)
                    onChanged(preset.coerceIn(min, max))
                }
            }
            chips.add(preset to chip)
            chipRow.addView(chip)
        }
        applyChips(value)

        val range = max - min
        val s = SliderView(this).apply {
            this.max = range
            progress = (value - min).coerceIn(0, range)
            contentDescription = title
        }
        slider = s
        s.onChangeListener = object : SliderView.OnChangeListener {
            override fun onProgressChanged(progress: Int, fromUser: Boolean) {
                val v = min + progress
                valueView.text = "${v}dp"
                applyChips(v)
                if (fromUser) onChanged(v)
            }
        }
        block.addView(head)
        block.addView(chipRow)
        block.addView(s, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        parent.addView(block)
    }

    private fun addSlider(
        parent: LinearLayout,
        title: String,
        min: Int,
        max: Int,
        value: Int,
        unit: String,
        onChanged: (Int) -> Unit,
    ) {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(2))
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            TextView(this).apply {
                text = title
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        val valueView = TextView(this).apply {
            text = "$value$unit"
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(null, Typeface.BOLD)
        }
        head.addView(valueView)
        val slider = SliderView(this).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            contentDescription = title
        }
        slider.onChangeListener = object : SliderView.OnChangeListener {
            override fun onProgressChanged(progress: Int, fromUser: Boolean) {
                val v = min + progress
                valueView.text = "$v$unit"
                if (fromUser) onChanged(v)
            }
        }
        block.addView(head)
        block.addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        parent.addView(block)
    }

    // ---- 4. 오타 방지·입력 옵션 ----

    private fun buildInputCard(): View {
        val card = card()
        card.addView(sectionTitle("오타 방지 · 입력"))
        addSwitchRow(
            parent = card,
            title = "터치 근접 보정",
            desc = "키 사이 여백을 눌러도 가장 가까운 키로 인식합니다.",
            checked = settings.touchCorrection,
        ) { v -> change { it.copy(touchCorrection = v) } }
        addSwitchRow(
            parent = card,
            title = "키 팝업 미리보기",
            desc = "누른 키를 위쪽에 크게 보여 줍니다.",
            checked = settings.keyPopup,
        ) { v -> change { it.copy(keyPopup = v) } }
        addSwitchRow(
            parent = card,
            title = "스페이스 좌우 스와이프 커서 이동",
            desc = "스페이스바를 좌우로 밀면 커서가 한 글자씩 움직입니다.",
            checked = settings.spaceCursorSwipe,
        ) { v -> change { it.copy(spaceCursorSwipe = v) } }
        addSwitchRow(
            parent = card,
            title = "상단 숫자열 고정",
            desc = "키보드 맨 위에 1~0 숫자열을 항상 표시합니다. (툴바 '123' 버튼으로 잠깐 켜고 끌 수도 있음)",
            checked = settings.numberRow,
        ) { v -> change { it.copy(numberRow = v) } }
        return card
    }

    private fun addSwitchRow(
        parent: LinearLayout,
        title: String,
        desc: String,
        checked: Boolean,
        onChanged: (Boolean) -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(4))
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(
            TextView(this).apply {
                text = title
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            },
        )
        texts.addView(
            TextView(this).apply {
                text = desc
                setTextColor(subColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setPadding(0, dp(2), dp(8), 0)
            },
        )
        val sw = ToggleSwitch(this).apply {
            isChecked = checked
            contentDescription = title
            onCheckedChanged = { isChecked -> onChanged(isChecked) }
        }
        row.addView(texts)
        row.addView(sw)
        parent.addView(row)
    }

    // ---- 5. 단모음 입력 방식 ----

    private fun buildDanmoumCard(): View {
        val card = card()
        card.addView(sectionTitle("단모음 입력 방식"))
        card.addView(bodyText("쌍자음(ㄲㄸㅃㅆㅉ)과 겹모음(ㅑㅕㅛㅠㅒㅖ)을 넣는 방법을 고릅니다."))

        val descView = TextView(this).apply {
            setTextColor(subColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(8), 0, 0)
            text = modeDescription(settings.doubleConsonantMode)
        }
        addChipChoice(
            parent = card,
            title = "쌍자음 · 겹모음 입력",
            desc = null,
            options = DoubleConsonantMode.entries.map { it.key to it.label },
            selectedKey = settings.doubleConsonantMode.key,
        ) { key ->
            val mode = DoubleConsonantMode.fromKey(key)
            change { it.copy(doubleConsonantMode = mode) }
            descView.text = modeDescription(mode)
        }
        card.addView(descView)

        addSlider(
            parent = card,
            title = "연타 인식 간격 (두 번 탭 모드)",
            min = KeyboardSettings.MIN_DOUBLE_TAP_MS,
            max = KeyboardSettings.MAX_DOUBLE_TAP_MS,
            value = settings.doubleTapWindowMs,
            unit = "ms",
        ) { v -> change { it.copy(doubleTapWindowMs = v) } }
        card.addView(bodyText("· 기본 320ms(권장 280~350ms). '될까'처럼 겹받침 뒤 같은 글자를 빠르게 두 번 누를 때 잘 안 되면 간격을 조금 올리고, '학교→하꾜'·'읽고→일꼬' 오타가 잦으면 내리세요."))

        addChipChoice(
            parent = card,
            title = "백스페이스 길게 누르기",
            desc = null,
            options = BackspaceLongPress.entries.map { it.key to it.label },
            selectedKey = settings.backspaceLongPress.key,
        ) { key ->
            change { it.copy(backspaceLongPress = BackspaceLongPress.fromKey(key)) }
        }
        card.addView(bodyText("· 두 번 탭 (기본·삼성 단모음 방식): 같은 키를 연타 인식 간격 안에 두 번 탭하면 쌍자음·겹모음이 됩니다. 받침 자리의 ㅅ+ㅅ은 받침 ㅆ('겠'·'있'·'었')으로, ㄱ+ㄱ은 받침 ㄲ('밖'·'닦')으로 조합되고, 뒤에 모음이 오면 도깨비불로 넘어갑니다('게써'·'하꾜').\n· 겹받침 뒤에서 그 둘째 자음을 연타하면 겹받침을 나눠 다음 글자를 쌍자음으로 시작합니다('될'+ㄱㄱ+ㅏ='될까', '할'+ㅂㅂ+ㅜ='할뿐', '안'+ㅈㅈ+ㅏ='안짜'). 이 때문에 '학교→하꾜', '읽고→일꼬'처럼 받침 뒤 같은 자음을 빠르게 치면 쌍자음이 되는 오타가 남습니다.\n· 꾹 누르기(롱프레스) 기호: 두 번 탭·시프트 방식에서는 키를 꾹 누르면 키 오른쪽 위에 작게 표시된 기호(!, @, #, ?, ! 등)가 입력됩니다. 한글 자모 키와 영문 자판 1~3줄, `,`(→ !), `.`(→ ?)에 붙어 있습니다.\n· 길게 누르기: 키를 길게 눌러 쌍자음·겹모음을 넣습니다. 받침 뒤 같은 자음을 합치지 않아 '학교→하꾜'·'될까→됡가' 오타가 없습니다. 이 방식에서는 ㄱㄷㅂㅅㅈ·ㅏㅓㅗㅜㅐㅔ 12개 키의 길게 누르기가 쌍자음·겹모음에 쓰이고, 나머지 키는 길게 누르면 기호가 나옵니다(기호는 !#1 레이어에서도 모두 입력 가능).\n· 시프트 키: ⇧ 를 누른 뒤 자음·모음을 치면 쌍자음·겹모음이 되고, 받침과 다음 자음을 합치지 않아 '학교→하꾜'·'될까→됡가' 오타가 없습니다. 길게 누르기는 기호 전용입니다."))
        return card
    }

    private fun modeDescription(mode: DoubleConsonantMode): String = when (mode) {
        DoubleConsonantMode.SHIFT -> "지금은 '시프트 키' 방식입니다. ⇧ 키를 누른 다음 자음(ㄲ·ㄸ·ㅃ·ㅆ·ㅉ)이나 모음(ㅑ·ㅕ·ㅛ·ㅠ·ㅒ·ㅖ)을 누르세요. 키를 꾹 누르면 키 위에 표시된 기호가 입력됩니다. '학교'·'될까' 오타가 없습니다."
        DoubleConsonantMode.LONG_PRESS -> "지금은 '길게 누르기' 방식입니다. 키를 길게 누르면 쌍자음·겹모음이 입력됩니다. 단, 쌍자음·겹모음이 있는 키(ㄱㄷㅂㅅㅈ·ㅏㅓㅗㅜㅐㅔ)는 길게 누르기가 쌍자음·겹모음에 쓰이고, 나머지 키는 길게 누르면 기호가 입력됩니다. 받침 뒤 같은 자음이 합쳐지지 않아 '학교→하꾜'·'될까→됡가' 오타가 가장 적습니다."
        DoubleConsonantMode.DOUBLE_TAP -> "지금은 '두 번 탭' 방식(기본·삼성 단모음식)입니다. 같은 키를 연타 인식 간격 안에 두 번 누르면 쌍자음·겹모음이 됩니다. 키를 꾹 누르면(길게 누르기) 쌍자음이 아니라 키 오른쪽 위에 표시된 기호(!, @, #, ? 등)가 입력됩니다. 받침 ㅅ+ㅅ은 '겠'·'있'처럼 받침 ㅆ으로, ㄱ+ㄱ은 '밖'처럼 받침 ㄲ으로 조합되고 뒤에 모음이 오면 '게써'·'하꾜'처럼 넘어갑니다. 겹받침 뒤 둘째 자음을 연타하면 '될까'·'할뿐'·'안짜'처럼 다음 글자가 쌍자음으로 시작합니다."
    }

    private class ChipControl(val setSelected: (String) -> Unit)

    private fun addChipChoice(
        parent: LinearLayout,
        title: String,
        desc: String?,
        options: List<Pair<String, String>>,
        selectedKey: String,
        onSelect: (String) -> Unit,
    ): ChipControl {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(2))
        }
        block.addView(
            TextView(this).apply {
                text = title
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            },
        )
        if (desc != null) {
            block.addView(
                TextView(this).apply {
                    text = desc
                    setTextColor(subColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setPadding(0, dp(2), 0, 0)
                },
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        val chips = ArrayList<Pair<String, TextView>>()
        fun applySelection(key: String) {
            chips.forEach { (k, view) ->
                val selected = k == key
                view.setTextColor(if (selected) Color.WHITE else textColor)
                view.background = roundedBg(if (selected) accent else chipColor, dp(10).toFloat())
                view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        options.forEachIndexed { i, (key, label) ->
            val chip = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(6), dp(9), dp(6), dp(9))
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    applySelection(key)
                    onSelect(key)
                }
            }
            chips.add(key to chip)
            row.addView(chip)
        }
        applySelection(selectedKey)
        block.addView(row)
        parent.addView(block)
        return ChipControl { applySelection(it) }
    }

    // ---- 6. 진동(햅틱) ----

    private fun buildHapticCard(): View {
        val card = card()
        card.addView(sectionTitle("진동 · 햅틱"))
        addSwitchRow(
            parent = card,
            title = "키 터치 진동",
            desc = "키를 누를 때 짧게 진동합니다.",
            checked = settings.hapticEnabled,
        ) { v -> change { it.copy(hapticEnabled = v) } }
        addChipChoice(
            parent = card,
            title = "진동 세기",
            desc = null,
            options = HapticStrength.entries.map { it.level.toString() to it.label },
            selectedKey = settings.hapticStrength.level.toString(),
        ) { key ->
            val level = key.toIntOrNull() ?: HapticStrength.MEDIUM.level
            change { it.copy(hapticStrength = HapticStrength.fromLevel(level)) }
        }
        return card
    }

    // ---- 7. 테마 (v1.0.9: 시스템 라이트/다크 자동 전환) ----

    private fun buildThemeCard(): View {
        val card = card()
        themeCard = card
        populateThemeCard()
        return card
    }

    /** 테마 카드 내용만 다시 채운다. 화면 전체를 다시 조립하지 않아 스크롤 위치가 그대로 유지된다. */
    private fun rebuildThemeCard() {
        val card = themeCard ?: return
        card.removeAllViews()
        populateThemeCard()
    }

    private fun isSystemDarkNow(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun populateThemeCard() {
        val card = themeCard ?: return
        card.addView(sectionTitle("테마"))
        card.addView(
            bodyText(
                "키보드 색상 프리셋 6가지를 고를 수 있습니다. '시스템 설정 따르기'를 켜면 폰의 라이트/다크 모드 설정에 맞춰 라이트용·다크용 스킨을 각각 따로 골라 자동으로 바뀝니다.",
            ),
        )
        addSwitchRow(
            parent = card,
            title = "시스템 설정 따르기",
            desc = "폰의 라이트/다크 모드 설정에 맞춰 키보드 스킨이 자동으로 바뀝니다.",
            checked = settings.themeFollowSystem,
        ) { v ->
            change { it.withThemeFollowSystem(v) }
            rebuildThemeCard()
        }

        if (settings.themeFollowSystem) {
            val systemDark = isSystemDarkNow()
            themeSystemDarkBuilt = systemDark
            card.addView(
                TextView(this).apply {
                    text = if (systemDark) {
                        "지금 폰 설정: 🌙 다크 모드 — 아래 '다크 모드일 때' 스킨이 적용 중입니다."
                    } else {
                        "지금 폰 설정: ☀️ 라이트 모드 — 아래 '라이트 모드일 때' 스킨이 적용 중입니다."
                    }
                    setTextColor(accent)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setLineSpacing(dp(2).toFloat(), 1f)
                    setPadding(0, dp(8), 0, 0)
                },
            )
            addThemeGrid(
                parent = card,
                title = "☀️ 라이트 모드일 때",
                selected = settings.lightTheme,
                descPrefix = "라이트 모드 스킨",
            ) { preset -> change { it.copy(lightTheme = preset) } }
            addThemeGrid(
                parent = card,
                title = "🌙 다크 모드일 때",
                selected = settings.darkTheme,
                descPrefix = "다크 모드 스킨",
            ) { preset -> change { it.copy(darkTheme = preset) } }
        } else {
            themeSystemDarkBuilt = null
            addThemeGrid(
                parent = card,
                title = null,
                selected = settings.theme,
                descPrefix = "테마",
            ) { preset -> change { it.copy(theme = preset) } }
        }
    }

    /** 프리셋 6개 타일(3열 2줄) 그리드. [selected] 타일에 강조 테두리를 두른다. */
    private fun addThemeGrid(
        parent: LinearLayout,
        title: String?,
        selected: ThemePreset,
        descPrefix: String,
        onSelect: (ThemePreset) -> Unit,
    ) {
        if (title != null) {
            parent.addView(
                TextView(this).apply {
                    text = title
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(14), 0, 0)
                },
            )
        }
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val tiles = ArrayList<Pair<ThemePreset, LinearLayout>>()
        var row: LinearLayout? = null
        fun applySelection(sel: ThemePreset) {
            tiles.forEach { (preset, tile) ->
                val isSelected = preset == sel
                tile.background = roundedBg(
                    Color.WHITE,
                    dp(12).toFloat(),
                    strokeColor = if (isSelected) accent else Color.parseColor("#E2E6EE"),
                    strokeWidth = dp(if (isSelected) 2 else 1).toFloat(),
                )
            }
        }
        ThemePreset.entries.forEachIndexed { index, preset ->
            if (index % 3 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    if (index > 0) setPadding(0, dp(6), 0, 0)
                }
                grid.addView(row)
            }
            val pal = KeyboardTheme.palette(preset)
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(8), dp(6), dp(8))
                isClickable = true
                contentDescription = "$descPrefix: ${preset.label}"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index % 3 > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    onSelect(preset)
                    applySelection(preset)
                }
            }
            // 색 미리보기
            val preview = FrameLayout(this).apply {
                background = roundedBg(pal.background, dp(8).toFloat())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(34),
                )
            }
            val swatches = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            swatches.addView(
                View(this).apply {
                    background = roundedBg(pal.keyBackground, dp(4).toFloat())
                    layoutParams = LinearLayout.LayoutParams(0, dp(14), 1f)
                },
            )
            swatches.addView(
                View(this).apply {
                    background = roundedBg(pal.accent, dp(4).toFloat())
                    layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                        marginStart = dp(4)
                        marginEnd = dp(4)
                    }
                },
            )
            swatches.addView(
                View(this).apply {
                    background = roundedBg(pal.specialBackground, dp(4).toFloat())
                    layoutParams = LinearLayout.LayoutParams(0, dp(14), 1f)
                },
            )
            preview.addView(
                swatches,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            tile.addView(preview)
            tile.addView(
                TextView(this).apply {
                    text = preset.label
                    gravity = Gravity.CENTER_HORIZONTAL
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, dp(5), 0, 0)
                },
            )
            tiles.add(preset to tile)
            row?.addView(tile)
        }
        applySelection(selected)
        parent.addView(grid)
    }

    // ---- 8. 클립보드 ----

    private fun buildClipboardCard(): View {
        val card = card()
        card.addView(sectionTitle("클립보드"))
        addSwitchRow(
            parent = card,
            title = "복사할 때 자동으로 기록",
            desc = "복사한 텍스트를 최근 항목에 최대 50개까지 저장합니다.",
            checked = settings.clipboardAutoCapture,
        ) { v -> change { it.copy(clipboardAutoCapture = v) } }

        historyCountView = TextView(this).apply {
            setTextColor(subColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(8), 0, 0)
        }
        card.addView(historyCountView)

        clearHistoryButton = primaryButton("히스토리 전체 삭제") {
            val store = loadClipboardStore()
            store.clearHistory()
            saveClipboardStore(store)
            refreshHistoryCount()
            toast("클립보드 기록을 모두 지웠습니다.")
        }.also { btn ->
            btn.background = roundedBg(chipColor, dp(12).toFloat())
            btn.setTextColor(textColor)
            btn.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        card.addView(clearHistoryButton)
        card.addView(bodyText("키보드 상단의 '📋 클립보드' 버튼을 누르면 최근 항목과 고정 문구가 열리고, 한 번 누르면 바로 입력됩니다."))
        return card
    }

    private fun refreshHistoryCount() {
        if (!::historyCountView.isInitialized) return
        val count = loadClipboardStore().historyCount()
        historyCountView.text = "최근 복사 항목 ${count}개 (최대 ${ClipboardStore.DEFAULT_HISTORY_LIMIT}개)"
        clearHistoryButton.isEnabled = count > 0
        clearHistoryButton.alpha = if (count > 0) 1f else 0.45f
    }

    // ---- 9. 고정 문구 관리 ----

    private fun rebuildPinnedCard() {
        pinnedCard.removeAllViews()
        pinnedCard.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(12) }
        val card = card()
        card.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        card.addView(sectionTitle("고정 문구 (클립보드 핀)"))
        card.addView(bodyText("키보드 상단 '📋 클립보드' 패널의 '고정' 탭에 보이는 문구입니다. 눌러서 바로 입력하세요."))

        val store = loadClipboardStore()
        val pinned = store.pinned()
        if (pinned.isEmpty()) {
            card.addView(
                TextView(this).apply {
                    text = "아직 고정한 문구가 없습니다. 아래에서 추가하거나, 클립보드 패널에서 ☆를 눌러 고정하세요."
                    setTextColor(subColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setLineSpacing(dp(2).toFloat(), 1f)
                    setPadding(0, dp(10), 0, 0)
                },
            )
        }
        pinned.forEachIndexed { index, phrase ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, 0)
            }
            val label = TextView(this).apply {
                text = phrase
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val edit = smallButton("수정") {
                showPhraseDialog(title = "고정 문구 수정", initial = phrase) { updated ->
                    if (updated.isBlank()) {
                        toast("내용을 입력하세요.")
                    } else {
                        val s = loadClipboardStore()
                        if (s.updatePinnedAt(index, updated)) {
                            saveClipboardStore(s)
                            rebuildPinnedCard()
                            toast("고정 문구를 저장했습니다.")
                        }
                    }
                }
            }.also {
                it.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(6) }
            }
            val delete = smallButton("삭제") {
                val s = loadClipboardStore()
                if (s.unpinAt(index)) {
                    saveClipboardStore(s)
                    rebuildPinnedCard()
                    toast("고정 문구를 삭제했습니다.")
                }
            }.also {
                it.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(4) }
            }
            row.addView(label)
            row.addView(edit)
            row.addView(delete)
            card.addView(row)
        }

        // 새 문구 추가 — 입력창(EditText)은 버튼을 눌렀을 때만 만든다.
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        addRow.addView(
            TextView(this).apply {
                text = "자주 쓰는 문구를 추가해 두면 클립보드 패널의 '고정' 탭에서 한 번에 입력할 수 있습니다."
                setTextColor(subColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setLineSpacing(dp(2).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        val addButton = smallButton("추가") {
            showPhraseDialog(title = "새 고정 문구", initial = "") { text ->
                if (text.isBlank()) {
                    toast("내용을 입력하세요.")
                } else {
                    val s = loadClipboardStore()
                    if (s.pin(text)) {
                        saveClipboardStore(s)
                        rebuildPinnedCard()
                        toast("고정 문구를 추가했습니다.")
                    } else {
                        toast("이미 고정된 문구입니다.")
                    }
                }
            }
        }.also { btn ->
            btn.background = roundedBg(accent, dp(10).toFloat())
            btn.setTextColor(Color.WHITE)
            btn.setTypeface(null, Typeface.BOLD)
            btn.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(6) }
        }
        addRow.addView(addButton)
        card.addView(addRow)

        pinnedCard.addView(card)
    }

    /** 문구 입력 창. 플랫폼 EditText 는 사용자가 직접 누를 때만 만든다. */
    private fun showPhraseDialog(title: String, initial: String, onSave: (String) -> Unit) {
        try {
            val input = EditText(this).apply {
                setText(initial)
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                hint = "문구 입력 (예: 계좌번호, 자주 쓰는 인사)"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                maxLines = 3
                isSingleLine = false
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), 0)
            }
            container.addView(
                input,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            AlertDialog.Builder(this)
                .setTitle(title)
                .setView(container)
                .setPositiveButton("저장") { _, _ -> onSave(input.text.toString()) }
                .setNegativeButton("취소", null)
                .show()
        } catch (t: Throwable) {
            Log.e(TAG, "문구 입력 창 열기 실패", t)
            toast("문구 입력 창을 열 수 없습니다.")
        }
    }

    private fun loadClipboardStore(): ClipboardStore {
        val store = ClipboardStore()
        store.loadHistory(prefs.clipboardHistoryRaw)
        store.loadPinned(prefs.clipboardPinnedRaw)
        return store
    }

    private fun saveClipboardStore(store: ClipboardStore) {
        prefs.clipboardHistoryRaw = store.encodeHistory()
        prefs.clipboardPinnedRaw = store.encodePinned()
    }

    // ---- 10. 푸터 ----

    private fun buildFooter(): View = TextView(this).apply {
        text = "단모음 키보드 v${BuildConfig.VERSION_NAME} · com.customkeyboard.danmoum"
        setTextColor(subColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        gravity = Gravity.CENTER
        setPadding(0, dp(20), 0, 0)
    }

    // ---- 상태 확인 ----

    private fun refreshSetupStatus() {
        val enabled = isImeEnabled()
        val isDefault = isImeDefault()

        step1Status?.let {
            it.text = if (enabled) "✔ 활성화됨" else "○ 미설정"
            it.setTextColor(if (enabled) okColor else warnColor)
        }
        step1Button?.let {
            it.text = if (enabled) "키보드 설정 열기" else "키보드 활성화"
        }
        step2Status?.let {
            it.text = when {
                isDefault -> "✔ 기본 키보드"
                enabled -> "○ 선택 필요"
                else -> "○ 1단계 먼저"
            }
            it.setTextColor(if (isDefault) okColor else warnColor)
        }
        step2Button?.let {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.45f
        }
    }

    private fun isImeEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_INPUT_METHODS) ?: return false
        return enabled.split(':').any { it.startsWith("$packageName/") && it.contains("DanmoumImeService") }
    }

    private fun isImeDefault(): Boolean {
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: return false
        return current.startsWith("$packageName/") && current.contains("DanmoumImeService")
    }

    private fun openKeyboardSettings() {
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (e2: Exception) {
                toast("키보드 설정을 열 수 없습니다. 설정 > 일반 > 언어 및 입력 방식에서 켜 주세요.")
            }
        }
    }

    private fun showKeyboardPicker() {
        try {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showInputMethodPicker()
        } catch (e: Exception) {
            openKeyboardSettings()
        }
    }

    private companion object {
        const val TAG = "DanmoumKeyboard"
    }
}
