package com.customkeyboard.danmoum.ime

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.customkeyboard.danmoum.core.ClipEntry
import com.customkeyboard.danmoum.core.HandMode
import com.customkeyboard.danmoum.core.KeyRow
import com.customkeyboard.danmoum.core.KeyboardGeometry
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import kotlin.math.roundToInt

/**
 * 키보드 전체 화면: 상단 툴바(클립보드·이모지·숫자열·숨기기·설정) + 본체(키보드/클립보드 패널/이모지 패널).
 */
class KeyboardRootView(context: Context) : LinearLayout(context) {
    interface Events {
        fun onClipboardButton()
        fun onEmojiButton()
        fun onNumberRowButton()
        fun onHideButton()
        fun onSettingsButton()
        fun onEmojiChosen(emoji: String)
        fun onPaste(text: String)
        fun onPin(text: String)
        fun onUnpin(text: String)
        fun onDeleteHistory(index: Int)
        fun onClearHistory()
        fun onOpenSettingsFromPanel()
        fun onHandModeChange(mode: HandMode) {}
    }

    var keyEvents: KeyboardView.Events? = null
    var events: Events? = null
    var onHaptic: (() -> Unit)? = null

    private val keyboardView = KeyboardView(context)
    private val toolbar = LinearLayout(context)
    private val divider = View(context)

    /** v1.0.8: 툴바(divider)와 첫 키 줄(본체) 사이의 위 여백. 배경색으로 채운다. */
    private val topSpacer = View(context)
    private val content = FrameLayout(context)
    private val clipboardPanel = ClipboardPanelView(context)
    private val emojiPanel = EmojiPanelView(context)

    private val clipboardButton = TextView(context)
    private val emojiButton = TextView(context)
    private val numberButton = TextView(context)
    private val hideButton = TextView(context)
    private val settingsButton = TextView(context)

    private var palette: Palette = KeyboardTheme.palette(ThemePreset.LIGHT)
    private var bottomInsetPx = 0
    private var topMarginPx = 0
    private var bottomMarginPx = 0

    init {
        orientation = VERTICAL
        setBackgroundColor(palette.background)

        // v1.0.4: 제스처 내비게이션(하단 홈 바) 영역과 키보드 맨 아래 줄이 겹치지 않게
        // 시스템이 알려 주는 하단 인셋만큼 여백을 둔다. 그래야 스페이스 드래그가
        // 시스템 제스처로 먹히거나 키보드가 내려가지 않는다.
        // v1.0.8: 위 여백은 루트 패딩이 아니라 divider 와 본체(content) 사이의 spacer 높이로 적용해
        // 툴바가 키보드 맨 위에 붙고, 툴바와 첫 키 줄 사이가 벌어지게 한다.
        // 하단 여백은 내비게이션 바 인셋 바깥(위)에 더해져 시스템 바에 가려지지 않는다.
        try {
            ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                val gestures = insets.getInsets(WindowInsetsCompat.Type.systemGestures()).bottom
                bottomInsetPx = maxOf(bars, gestures)
                applyVerticalPadding()
                insets
            }
        } catch (_: Throwable) {
        }

        toolbar.orientation = HORIZONTAL
        toolbar.gravity = Gravity.CENTER_VERTICAL
        toolbar.setPadding(dp(4), dp(4), dp(4), dp(4))
        addToolbarButton(clipboardButton, 1.5f) { events?.onClipboardButton() }
        addToolbarButton(emojiButton, 1.35f) { events?.onEmojiButton() }
        addToolbarButton(numberButton, 0.9f) { events?.onNumberRowButton() }
        addToolbarButton(hideButton, 0.75f) { events?.onHideButton() }
        addToolbarButton(settingsButton, 1.1f) { events?.onSettingsButton() }
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        divider.setBackgroundColor(palette.panelDivider)
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, dp(1)))

        // v1.0.8: divider 바로 아래·본체 위의 위 여백 spacer(0dp면 높이 0, 보이지 않음).
        topSpacer.setBackgroundColor(palette.background)
        topSpacer.visibility = GONE
        addView(topSpacer, LayoutParams(LayoutParams.MATCH_PARENT, 0))

        content.addView(
            keyboardView,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        clipboardPanel.visibility = GONE
        content.addView(
            clipboardPanel,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        emojiPanel.visibility = GONE
        content.addView(
            emojiPanel,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, dp(250)))

        keyboardView.events = object : KeyboardView.Events {
            override fun onCharacter(label: String, now: Long) {
                keyEvents?.onCharacter(label, now)
            }

            override fun onAlternate(alternate: String) {
                keyEvents?.onAlternate(alternate)
            }

            override fun onShiftToggle() {
                keyEvents?.onShiftToggle()
            }

            override fun onBackspace() {
                keyEvents?.onBackspace()
            }

            override fun onDeleteWord() {
                keyEvents?.onDeleteWord()
            }

            override fun onEnter() {
                keyEvents?.onEnter()
            }

            override fun onSpace() {
                keyEvents?.onSpace()
            }

            override fun onLanguageToggle() {
                keyEvents?.onLanguageToggle()
            }

            override fun onSymbolsToggle() {
                keyEvents?.onSymbolsToggle()
            }

            override fun onSymbolsPageToggle() {
                keyEvents?.onSymbolsPageToggle()
            }

            override fun onCursorMove(direction: Int) {
                keyEvents?.onCursorMove(direction)
            }

            override fun onHandModeChange(mode: HandMode) {
                keyEvents?.onHandModeChange(mode)
            }
        }
        keyboardView.onHaptic = { onHaptic?.invoke() }

        clipboardPanel.onPaste = { events?.onPaste(it) }
        clipboardPanel.onPin = { events?.onPin(it) }
        clipboardPanel.onUnpin = { events?.onUnpin(it) }
        clipboardPanel.onDeleteHistory = { events?.onDeleteHistory(it) }
        clipboardPanel.onClearHistory = { events?.onClearHistory() }
        clipboardPanel.onOpenSettings = { events?.onOpenSettingsFromPanel() }

        emojiPanel.onEmoji = { events?.onEmojiChosen(it) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /**
     * v1.0.8: 위 여백은 divider 와 본체 사이 spacer 높이로, 하단 여백 + 시스템 내비게이션 바
     * 인셋은 루트 아래 패딩으로 적용한다. 루트 위 패딩은 항상 0이라 툴바가 맨 위에 붙는다.
     * 배경색(palette.background)이 여백 영역을 채운다.
     */
    private fun applyVerticalPadding() {
        val top = topMarginPx.coerceAtLeast(0)
        val spacerLp = topSpacer.layoutParams
        if (spacerLp.height != top) {
            spacerLp.height = top
            topSpacer.layoutParams = spacerLp
        }
        val spacerVisibility = if (top > 0) VISIBLE else GONE
        if (topSpacer.visibility != spacerVisibility) {
            topSpacer.visibility = spacerVisibility
        }
        val bottom = bottomInsetPx + bottomMarginPx
        if (paddingTop != 0 || paddingBottom != bottom) {
            setPadding(0, 0, 0, bottom)
        }
    }

    /** 테스트에서 divider 와 본체 사이 위 여백 spacer 의 높이(px)를 확인한다. */
    internal fun topSpacerHeightPxForTest(): Int = topSpacer.layoutParams.height

    /** 테스트에서 spacer 가 보이는지 확인한다. */
    internal fun topSpacerVisibleForTest(): Boolean = topSpacer.visibility == VISIBLE

    private fun addToolbarButton(button: TextView, weight: Float, onClick: () -> Unit) {
        button.gravity = Gravity.CENTER
        button.setSingleLine(true)
        button.ellipsize = TextUtils.TruncateAt.END
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        button.setPadding(dp(4), dp(7), dp(4), dp(7))
        button.isClickable = true
        button.setOnClickListener { onClick() }
        val lp = LayoutParams(0, LayoutParams.WRAP_CONTENT, weight)
        lp.marginStart = dp(2)
        lp.marginEnd = dp(2)
        toolbar.addView(button, lp)
    }

    fun configure(
        rows: List<KeyRow>,
        settings: KeyboardSettings,
        palette: Palette,
        shiftActive: Boolean,
        clipboardOpen: Boolean,
        emojiOpen: Boolean,
        numberRowVisible: Boolean,
        clipboardHistory: List<ClipEntry>,
        clipboardPinned: List<String>,
    ) {
        this.palette = palette
        setBackgroundColor(palette.background)

        // v1.0.8: 상하 여백은 설정 변경 즉시 반영한다(위는 divider 아래 spacer, 아래는 루트 패딩).
        // 높이 비율과 무관하게 고른 dp 그대로다.
        val density = resources.displayMetrics.density
        val newTopMargin = (KeyboardGeometry.topMarginDp(settings) * density).roundToInt().coerceAtLeast(0)
        val newBottomMargin = (KeyboardGeometry.bottomMarginDp(settings) * density).roundToInt().coerceAtLeast(0)
        if (newTopMargin != topMarginPx || newBottomMargin != bottomMarginPx) {
            topMarginPx = newTopMargin
            bottomMarginPx = newBottomMargin
        }
        applyVerticalPadding()

        // v1.0.4: 키보드 높이를 낮추면 상단 툴바의 여백이 줄어 전체 세로 높이가 비례해서 낮아진다.
        // v1.0.5: 툴바 글자 크기는 높이 설정과 무관하게 기본 크기(13sp)를 그대로 유지한다.
        val toolbarRatio = KeyboardGeometry.toolbarRatio(settings)
        val toolbarPadH = dp((4f * toolbarRatio).roundToInt())
        val toolbarPadV = dp((3f * toolbarRatio).roundToInt())
        val buttonPadV = dp((7f * toolbarRatio).roundToInt())
        toolbar.setPadding(toolbarPadH, toolbarPadV, toolbarPadH, toolbarPadV)
        val toolbarTextSp = 13f

        toolbar.setBackgroundColor(palette.toolbarBackground)
        divider.setBackgroundColor(palette.panelDivider)
        topSpacer.setBackgroundColor(palette.background)

        styleButton(clipboardButton, "📋 클립보드", clipboardOpen, buttonPadV, toolbarTextSp)
        styleButton(emojiButton, "😊 이모지", emojiOpen, buttonPadV, toolbarTextSp)
        styleButton(numberButton, "123", numberRowVisible, buttonPadV, toolbarTextSp)
        styleButton(hideButton, "⌨", false, buttonPadV, toolbarTextSp)
        styleButton(settingsButton, "⚙ 설정", false, buttonPadV, toolbarTextSp)

        keyboardView.configure(rows, settings, palette, shiftActive)
        keyboardView.visibility = if (clipboardOpen || emojiOpen) GONE else VISIBLE
        clipboardPanel.visibility = if (clipboardOpen) VISIBLE else GONE
        emojiPanel.visibility = if (emojiOpen) VISIBLE else GONE
        if (clipboardOpen) clipboardPanel.bind(clipboardHistory, clipboardPinned, palette)
        emojiPanel.setPalette(palette)

        val rowCount = rows.size.coerceAtLeast(1)
        val heightDp = KeyboardGeometry.contentHeightDp(rowCount, settings)
        val targetPx = (heightDp * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        val lp = content.layoutParams
        if (lp.height != targetPx) {
            lp.height = targetPx
            content.layoutParams = lp
        }
    }

    private fun styleButton(button: TextView, label: String, active: Boolean, padV: Int, textSp: Float) {
        button.text = label
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
        button.setPadding(dp(4), padV, dp(4), padV)
        button.setTextColor(if (active) palette.accentText else palette.toolbarText)
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(if (active) palette.accent else palette.toolbarButton)
        }
    }
}
