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
import com.customkeyboard.danmoum.core.ClipEntry
import com.customkeyboard.danmoum.core.KeyRow
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset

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
    }

    var keyEvents: KeyboardView.Events? = null
    var events: Events? = null
    var onHaptic: (() -> Unit)? = null

    private val keyboardView = KeyboardView(context)
    private val toolbar = LinearLayout(context)
    private val divider = View(context)
    private val content = FrameLayout(context)
    private val clipboardPanel = ClipboardPanelView(context)
    private val emojiPanel = EmojiPanelView(context)

    private val clipboardButton = TextView(context)
    private val emojiButton = TextView(context)
    private val numberButton = TextView(context)
    private val hideButton = TextView(context)
    private val settingsButton = TextView(context)

    private var palette: Palette = KeyboardTheme.palette(ThemePreset.LIGHT)

    init {
        orientation = VERTICAL
        setBackgroundColor(palette.toolbarBackground)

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

            override fun onCursorMove(direction: Int) {
                keyEvents?.onCursorMove(direction)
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

        toolbar.setBackgroundColor(palette.toolbarBackground)
        divider.setBackgroundColor(palette.panelDivider)

        styleButton(clipboardButton, "📋 클립보드", clipboardOpen)
        styleButton(emojiButton, "😊 이모지", emojiOpen)
        styleButton(numberButton, "123", numberRowVisible)
        styleButton(hideButton, "⌨", false)
        styleButton(settingsButton, "⚙ 설정", false)

        keyboardView.configure(rows, settings, palette, shiftActive)
        keyboardView.visibility = if (clipboardOpen || emojiOpen) GONE else VISIBLE
        clipboardPanel.visibility = if (clipboardOpen) VISIBLE else GONE
        emojiPanel.visibility = if (emojiOpen) VISIBLE else GONE
        if (clipboardOpen) clipboardPanel.bind(clipboardHistory, clipboardPinned, palette)
        emojiPanel.setPalette(palette)

        val rowCount = rows.size.coerceAtLeast(1)
        val baseRowDp = 52f
        val gapDp = settings.keyGapDp.toFloat()
        val rawDp = rowCount * baseRowDp + maxOf(0, rowCount - 1) * gapDp + 12f
        val heightDp = rawDp * settings.keyboardHeightPercent / 100f
        val targetPx = (heightDp * resources.displayMetrics.density).toInt()
        val lp = content.layoutParams
        if (lp.height != targetPx) {
            lp.height = targetPx
            content.layoutParams = lp
        }
    }

    private fun styleButton(button: TextView, label: String, active: Boolean) {
        button.text = label
        button.setTextColor(if (active) palette.accentText else palette.toolbarText)
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(if (active) palette.accent else palette.toolbarButton)
        }
    }
}
