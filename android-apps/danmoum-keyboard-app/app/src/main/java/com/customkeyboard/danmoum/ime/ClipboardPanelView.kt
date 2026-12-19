package com.customkeyboard.danmoum.ime

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.customkeyboard.danmoum.core.ClipEntry
import com.customkeyboard.danmoum.core.ThemePreset

/**
 * 키보드 상단 툴바의 '클립보드' 버튼으로 여는 패널.
 *  - 최근: 최근 복사한 항목(최대 50건). 한 번 누르면 바로 입력, ☆ 고정, ✕ 삭제.
 *  - 고정: 자주 쓰는 문구. 한 번 누르면 바로 입력, ✕ 삭제. 추가·수정은 설정 화면에서.
 */
class ClipboardPanelView(context: Context) : LinearLayout(context) {
    enum class Tab { HISTORY, PINNED }

    var onPaste: ((String) -> Unit)? = null
    var onPin: ((String) -> Unit)? = null
    var onUnpin: ((String) -> Unit)? = null
    var onDeleteHistory: ((Int) -> Unit)? = null
    var onClearHistory: (() -> Unit)? = null
    var onOpenSettings: (() -> Unit)? = null

    private var tab: Tab = Tab.HISTORY
    private var historyItems: List<ClipEntry> = emptyList()
    private var pinnedItems: List<String> = emptyList()
    private var palette: Palette = KeyboardTheme.palette(ThemePreset.LIGHT)

    init {
        orientation = VERTICAL
    }

    fun bind(history: List<ClipEntry>, pinned: List<String>, palette: Palette) {
        this.historyItems = history
        this.pinnedItems = pinned
        this.palette = palette
        rebuild()
    }

    fun showTab(newTab: Tab) {
        tab = newTab
        rebuild()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rebuild() {
        removeAllViews()
        setBackgroundColor(palette.panelBackground)

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(4))
        }
        val historyTab = chip(
            label = "최근 ${historyItems.size}",
            selected = tab == Tab.HISTORY,
            onClick = { tab = Tab.HISTORY; rebuild() },
        )
        historyTab.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(6)
        }
        header.addView(historyTab)
        header.addView(
            chip(
                label = "고정 ★ ${pinnedItems.size}",
                selected = tab == Tab.PINNED,
                onClick = { tab = Tab.PINNED; rebuild() },
            ),
        )
        header.addView(View(context), LayoutParams(0, 1, 1f))
        if (tab == Tab.HISTORY) {
            val chipView = chip(
                label = "전체 삭제",
                selected = false,
                onClick = { onClearHistory?.invoke() },
            )
            if (historyItems.isEmpty()) {
                chipView.isEnabled = false
                chipView.alpha = 0.4f
            }
            header.addView(chipView)
        } else {
            header.addView(
                chip(
                    label = "＋ 문구 관리",
                    selected = false,
                    onClick = { onOpenSettings?.invoke() },
                ),
            )
        }
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(context).apply { isFillViewport = true }
        val list = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(4), 0, dp(4), dp(8))
        }

        if (tab == Tab.HISTORY) {
            if (historyItems.isEmpty()) {
                list.addView(emptyView("최근 복사한 항목이 없습니다.\n무언가를 복사하면 여기에 자동으로 쌓이고,\n한 번 누르면 바로 붙여넣습니다."))
            } else {
                historyItems.forEachIndexed { index, entry ->
                    list.addView(buildRow(index, entry.text, pinnedRow = false))
                    if (index < historyItems.size - 1) list.addView(divider())
                }
            }
        } else {
            if (pinnedItems.isEmpty()) {
                list.addView(emptyView("고정한 문구가 없습니다.\n최근 항목의 ☆를 누르거나,\n오른쪽 위 '문구 관리'에서 추가하세요."))
            } else {
                pinnedItems.forEachIndexed { index, text ->
                    list.addView(buildRow(index, text, pinnedRow = true))
                    if (index < pinnedItems.size - 1) list.addView(divider())
                }
            }
        }
        scroll.addView(
            list,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun emptyView(message: String): View = TextView(context).apply {
        text = message
        setTextColor(palette.panelSubText)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        gravity = Gravity.CENTER
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(dp(16), dp(28), dp(16), dp(28))
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(palette.panelDivider)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(1)).apply {
            marginStart = dp(12)
            marginEnd = dp(12)
        }
    }

    private fun buildRow(index: Int, text: String, pinnedRow: Boolean): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val preview = TextView(context).apply {
            this.text = text.replace('\n', ' ')
            setTextColor(palette.panelText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            background = selectableBackground()
            setOnClickListener { onPaste?.invoke(text) }
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(preview)
        if (pinnedRow) {
            row.addView(actionButton("✕", palette.panelSubText) { onUnpin?.invoke(text) })
        } else {
            val isPinned = pinnedItems.contains(text)
            row.addView(
                actionButton(
                    label = if (isPinned) "★" else "☆",
                    color = if (isPinned) palette.accent else palette.panelSubText,
                ) { onPin?.invoke(text) },
            )
            row.addView(actionButton("✕", palette.panelSubText) { onDeleteHistory?.invoke(index) })
        }
        return row
    }

    private fun chip(label: String, selected: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTextColor(if (selected) palette.accentText else palette.panelText)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = roundedBg(if (selected) palette.accent else palette.toolbarButton, dp(10).toFloat())
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun actionButton(label: String, color: Int, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTextColor(color)
        gravity = Gravity.CENTER
        minWidth = dp(40)
        minHeight = dp(44)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        isClickable = true
        background = selectableBackground()
        setOnClickListener { onClick() }
    }

    private fun selectableBackground(): android.graphics.drawable.Drawable? = try {
        val out = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
            context.getDrawable(out.resourceId)
        } else {
            null
        }
    } catch (t: Throwable) {
        null
    }

    private fun roundedBg(color: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius
        setColor(color)
    }
}
