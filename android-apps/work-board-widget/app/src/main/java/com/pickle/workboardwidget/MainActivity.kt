package com.pickle.workboardwidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.pickle.workboardwidget.data.FontScale
import com.pickle.workboardwidget.data.SubLineMode
import com.pickle.workboardwidget.data.WidgetSettings
import com.pickle.workboardwidget.data.WidgetTab
import com.pickle.workboardwidget.data.WidgetVisuals
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkBoardRepository
import com.pickle.workboardwidget.data.WorkBoardSettingsStore
import com.pickle.workboardwidget.data.WorkBoardState
import com.pickle.workboardwidget.data.WorkBoardStore
import com.pickle.workboardwidget.data.WorkCounts
import com.pickle.workboardwidget.data.WorkTask
import com.pickle.workboardwidget.widget.WorkBoardWidgetProvider

/**
 * 앱 실행 화면 겸 **위젯 설정 화면** (v1.2.0).
 *
 *  - 실시간 미리보기: 실제 위젯과 같은 규칙(탭별 고유 색·테두리 ON/OFF·글자 크기·배경 투명도·보조 줄 모드·토글)으로
 *    즉시 다시 그린다. 미리보기의 탭·숫자 카드(진행·로그·루틴·완료)를 누르면 그 탭으로 미리 볼 수 있다.
 *  - 설정: 글자 크기(보통·크게·아주 크게·특대), 배경 진하기 슬라이더(0% 완전 투명 ~ 100% 완전 불투명, 기본 90%),
 *    보조 줄(숨김·담당만·세부 내용), 테두리 표시(표시·숨김), 상단 탭·숫자 카드·하단 루틴 한 줄 표시/숨김.
 *    목록은 위젯에서 전체 스크롤(기본)이라 옛 `표시 항목 수` 버튼 대신 한 줄 안내만 둔다.
 *  - 설정은 누르는 즉시 SharedPreferences("workboard-widget-v1") 에 저장되고 홈 화면의 모든 위젯에 적용된다.
 *    (배경 슬라이더는 끄는 동안 미리보기만 부드럽게 바뀌고, 손을 떼면 저장·위젯 반영.)
 *  - 위젯이 `android:configure` 로 이 화면을 열면(EXTRA_APPWIDGET_ID 있음) 확인 시 RESULT_OK 로 돌려준다.
 *  - 앱을 열면 곧바로 한 번 새로 받아 위젯과 미리보기를 맞춘다(읽기 전용).
 *  - 목록 행 클릭 템플릿(`ACTION_OPEN_WEB`)으로 들어오면 업무현황판 웹만 열고 바로 닫는다.
 */
class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var previewCaption: TextView
    private lateinit var previewContainer: LinearLayout
    private lateinit var controlsContainer: LinearLayout
    private lateinit var applyStatusText: TextView
    private lateinit var applyButton: Button
    private lateinit var openButton: Button
    private lateinit var store: WorkBoardStore
    private lateinit var settingsStore: WorkBoardSettingsStore

    private var settings: WidgetSettings = WidgetSettings.DEFAULT
    private var selectedTab: WidgetTab = WidgetTab.DEFAULT
    private var configureWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var confirmedConfig = false
    private var refreshing = false

    private val isConfiguring: Boolean
        get() = configureWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == ACTION_OPEN_WEB) {
            openWebAndFinish()
            return
        }
        setContentView(R.layout.activity_main)

        store = WorkBoardStore(this)
        settingsStore = WorkBoardSettingsStore(this)
        configureWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (isConfiguring) setResult(RESULT_CANCELED)

        settings = settingsStore.load()
        selectedTab = settingsStore.loadTab()

        statusText = findViewById(R.id.statusText)
        previewCaption = findViewById(R.id.previewCaption)
        previewContainer = findViewById(R.id.previewContainer)
        controlsContainer = findViewById(R.id.controlsContainer)
        applyStatusText = findViewById(R.id.applyStatusText)
        applyButton = findViewById(R.id.applyButton)
        openButton = findViewById(R.id.openWebButton)

        openButton.setOnClickListener {
            confirmConfigureIfNeeded()
            runCatching { AppLinks.openWorkBoard(this) }
                .onFailure { toast(getString(R.string.error_no_browser)) }
            if (isConfiguring) finish()
        }
        applyButton.setOnClickListener {
            // 설정은 이미 저장돼 있지만 한 번 더 확정 저장하고 위젯을 새로 그린 뒤 서버에서 새로 받는다.
            settingsStore.save(settings)
            settingsStore.saveTab(selectedTab)
            pushToWidgets()
            announceApplied("설정 저장")
            startRefresh(userPressed = true)
            if (isConfiguring) {
                confirmConfigureIfNeeded()
                finish()
            }
        }

        renderControls()
        renderPreview()
        // 앱 실행 시 즉시 갱신 — 위젯도 함께 다시 그려진다.
        startRefresh(userPressed = false)
    }

    override fun onResume() {
        super.onResume()
        if (!refreshing) renderPreview()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_OPEN_WEB) openWebAndFinish()
    }

    /** 목록 행 클릭 템플릿(ACTION_OPEN_WEB)으로 들어오면 업무현황판 웹만 열고 바로 닫는다. */
    private fun openWebAndFinish() {
        runCatching { AppLinks.openWorkBoard(this) }
            .onFailure { toast(getString(R.string.error_no_browser)) }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 위젯 배치 중(configure) 뒤로 가도 이미 골라 둔 설정 그대로 위젯을 추가한다.
        if (isConfiguring) confirmConfigureIfNeeded()
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun confirmConfigureIfNeeded() {
        if (!isConfiguring || confirmedConfig) return
        confirmedConfig = true
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, configureWidgetId))
    }

    private fun startRefresh(userPressed: Boolean) {
        if (refreshing) return
        refreshing = true
        applyButton.isEnabled = false
        applyButton.text = getString(R.string.main_apply_refreshing)
        Thread {
            val outcome = runCatching { WorkBoardRepository.refresh(applicationContext, showToast = false) }
                .getOrElse { WorkBoardRepository.Outcome(false, getString(R.string.main_footer)) }
            runOnUiThread {
                refreshing = false
                applyButton.isEnabled = true
                applyButton.text = getString(R.string.main_apply_refresh)
                if (!isFinishing) renderPreview()
                if (userPressed || !outcome.ok) toast(outcome.message)
            }
        }.apply { name = "workboard-activity-refresh"; isDaemon = true }.start()
    }

    /** 설정을 저장하고 모든 위젯(배치 중인 새 위젯 포함)에 즉시 적용한다. */
    private fun pushToWidgets() {
        runCatching { WorkBoardWidgetProvider.updateAll(this) }
        if (isConfiguring) {
            runCatching {
                AppWidgetManager.getInstance(this).updateAppWidget(
                    configureWidgetId,
                    WorkBoardWidgetProvider.buildViews(this, configureWidgetId),
                )
            }
        }
    }

    private fun applySettings(newSettings: WidgetSettings, message: String) {
        settings = newSettings
        settingsStore.save(newSettings)
        pushToWidgets()
        renderControls()
        renderPreview()
        announceApplied(message)
    }

    private fun selectTab(tab: WidgetTab) {
        if (tab == selectedTab) return
        selectedTab = tab
        settingsStore.saveTab(tab)
        pushToWidgets()
        renderPreview()
        announceApplied("탭 → ${tab.label}")
    }

    private fun announceApplied(message: String) {
        applyStatusText.text = getString(R.string.main_applied, message)
        toast(message)
    }

    // ── 설정 컨트롤 ────────────────────────────────────────────────

    private fun renderControls() {
        controlsContainer.removeAllViews()

        addSectionLabel(getString(R.string.settings_font))
        addChipRow(
            options = FontScale.entries.map { it.label to (it == settings.fontScale) },
        ) { index ->
            val picked = FontScale.entries[index]
            if (picked != settings.fontScale) {
                applySettings(
                    settings.copy(fontScale = picked),
                    "글자 크기 → ${picked.label} (${picked.scaleText})",
                )
            }
        }

        addSectionLabel(getString(R.string.settings_rows))
        addNote(getString(R.string.settings_rows_note))

        addSectionLabel(getString(R.string.settings_bg))
        addBackgroundSlider(settings.bgOpacityPct)

        addSectionLabel(getString(R.string.settings_sub))
        addChipRow(
            options = SubLineMode.ALL.map { it.label to (it == settings.subLineMode) },
        ) { index ->
            val picked = SubLineMode.ALL[index]
            if (picked != settings.subLineMode) {
                applySettings(
                    settings.copy(subLineMode = picked),
                    "보조 줄 → ${picked.label}",
                )
            }
        }

        addSectionLabel(getString(R.string.settings_border))
        addToggleRow(
            labels = listOf(getString(R.string.settings_shown), getString(R.string.settings_hidden)),
            selectedIndex = if (settings.showBorder) 0 else 1,
        ) { index ->
            val show = index == 0
            if (show != settings.showBorder) {
                applySettings(
                    settings.copy(showBorder = show),
                    "테두리 표시 → ${if (show) "표시" else "숨김"}",
                )
            }
        }

        addSectionLabel(getString(R.string.settings_kpi))
        addToggleRow(
            labels = listOf(getString(R.string.settings_shown), getString(R.string.settings_hidden)),
            selectedIndex = if (settings.showKpi) 0 else 1,
        ) { index ->
            val show = index == 0
            if (show != settings.showKpi) {
                applySettings(
                    settings.copy(showKpi = show),
                    "상단 탭·숫자 카드 → ${if (show) "표시" else "숨김"}",
                )
            }
        }

        addSectionLabel(getString(R.string.settings_routine))
        addToggleRow(
            labels = listOf(getString(R.string.settings_shown), getString(R.string.settings_hidden)),
            selectedIndex = if (settings.showRoutine) 0 else 1,
        ) { index ->
            val show = index == 0
            if (show != settings.showRoutine) {
                applySettings(
                    settings.copy(showRoutine = show),
                    "하단 루틴 한 줄 → ${if (show) "표시" else "숨김"}",
                )
            }
        }
    }

    /**
     * 배경 진하기 슬라이더(0% 완전 투명 ~ 100% 완전 불투명, 기본 90%).
     * 끄는 동안에는 미리보기만 부드럽게 바뀌고(값 표시도 실시간), 손을 뗀 순간 저장 + 위젯 반영.
     */
    private fun addBackgroundSlider(initialPct: Int) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(0, dp(2), 0, dp(2))
        }
        val valueText = TextView(this).apply {
            text = getString(R.string.settings_bg_value, initialPct)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            includeFontPadding = false
            maxLines = 1
            fontFeatureSettings = "tnum"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.wb_text))
            layoutParams = LinearLayout.LayoutParams(dp(48), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val seek = SeekBar(this).apply {
            contentDescription = getString(R.string.settings_bg_slider_desc)
            max = WidgetSettings.MAX_BG_OPACITY_PCT
            progress = WidgetSettings.clampBgOpacity(initialPct)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        seek.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    valueText.text = getString(R.string.settings_bg_value, progress)
                    // 손 떼기 전까지는 임시 값으로 미리보기만 즉시 갱신(저장은 onStopTrackingTouch).
                    settings = settings.copy(
                        bgOpacityPct = WidgetSettings.clampBgOpacity(progress),
                    )
                    renderPreview()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val pct = WidgetSettings.clampBgOpacity(seekBar?.progress ?: settings.bgOpacityPct)
                    applySettings(settings.copy(bgOpacityPct = pct), "배경 진하기 → $pct%")
                }
            },
        )
        row.addView(seek)
        row.addView(valueText)
        controlsContainer.addView(row)
    }

    private fun addNote(text: String) {
        controlsContainer.addView(
            TextView(this).apply {
                this.text = text
                setTextColor(getColor(R.color.wb_sub))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(2), 0, dp(2))
            },
        )
    }

    private fun addSectionLabel(text: String) {
        controlsContainer.addView(
            TextView(this).apply {
                this.text = text
                setTextColor(getColor(R.color.wb_text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(16), 0, dp(6))
            },
        )
    }

    private fun addChipRow(
        options: List<Pair<String, Boolean>>,
        compact: Boolean = false,
        onClick: (Int) -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
        }
        val textSp = if (compact || options.size >= 5) 11.5f else 12f
        options.forEachIndexed { index, (label, selected) ->
            row.addView(
                optionView(
                    label = label,
                    selected = selected,
                    textSp = textSp,
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                        if (index > 0) marginStart = dp(4)
                    }
                    setOnClickListener { onClick(index) }
                },
            )
        }
        controlsContainer.addView(row)
    }

    private fun addToggleRow(
        labels: List<String>,
        selectedIndex: Int,
        onClick: (Int) -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
        }
        labels.forEachIndexed { index, label ->
            val weight = if (index == 1 && label.length > 7) 1.5f else 1f
            row.addView(
                optionView(
                    label = label,
                    selected = index == selectedIndex,
                    textSp = 12f,
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(42), weight).apply {
                        if (index > 0) marginStart = dp(4)
                    }
                    setOnClickListener { onClick(index) }
                },
            )
        }
        controlsContainer.addView(row)
    }

    private fun optionView(label: String, selected: Boolean, textSp: Float): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            setTextColor(if (selected) getColor(R.color.wb_in_progress) else 0xFFC9D2DE.toInt())
            setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setBackgroundResource(if (selected) R.drawable.chip_bg_selected else R.drawable.chip_bg)
            setPadding(dp(4), 0, dp(4), 0)
            isClickable = true
            isFocusable = true
        }

    // ── 실시간 미리보기 ────────────────────────────────────────────

    private fun renderPreview() {
        val state = store.state()
        val updated = WorkBoardLogic.timeLabel(state.fetchedAtMs)

        val status = buildString {
            append(getString(R.string.main_last_refresh, updated))
            if (state.offline) append(" · ").append(getString(R.string.widget_offline))
        }
        statusText.text = status
        statusText.setTextColor(getColor(if (state.offline) R.color.wb_offline else R.color.wb_sub))

        val fonts = settings.fontScale
        val tasks = previewTasks(state)
        val counts = WorkBoardLogic.counts(tasks)
        val titleLines = WidgetVisuals.titleMaxLines(settings)
        val showBorder = settings.showBorder

        previewCaption.text = getString(
            R.string.main_preview_caption,
            selectedTab.label,
            counts.forTab(selectedTab),
            fonts.label,
            fonts.scaleText,
            "${settings.bgOpacityPct}%",
            settings.subLineMode.label,
        )

        previewContainer.background = previewBackground(settings.bgOpacityPct, showBorder)
        previewContainer.removeAllViews()

        // 헤더 — `총 N건 · 갱신 HH:mm` (+ 오프라인)
        previewContainer.addView(buildPreviewHeader(counts.total, updated, state.offline, fonts))

        // 한 줄 4칸 탭·숫자 카드 (미리보기에서도 눌러서 탭 전환)
        if (settings.showKpi) {
            previewContainer.addView(buildPreviewTabStrip(counts, fonts, showBorder))
        }

        // 선택한 탭의 항목 — 위젯처럼 제한 없이 전체를 보여 준다(위젯은 이 목록을 스크롤한다).
        val rows = WorkBoardLogic.allRowsForTab(tasks, selectedTab)
        val subMode = settings.subLineMode
        val rowsWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) }
        }
        if (rows.isEmpty()) {
            val emptyTitle = when (selectedTab) {
                WidgetTab.PROGRESS -> getString(R.string.widget_empty_progress)
                WidgetTab.LOG -> getString(R.string.widget_empty_log)
                WidgetTab.ROUTINE -> getString(R.string.widget_empty_routine)
                WidgetTab.DONE -> getString(R.string.widget_empty_done)
            }
            rowsWrap.addView(
                buildPreviewRow(
                    chip = selectedTab.label,
                    chipColor = WorkBoardLogic.chipColor(selectedTab.label),
                    title = emptyTitle,
                    subLine = getString(R.string.widget_empty_tab_hint),
                    fonts = fonts,
                    titleLines = titleLines,
                    subMode = subMode,
                    showBorder = showBorder,
                ),
            )
        } else {
            rows.forEach { row ->
                rowsWrap.addView(
                    buildPreviewRow(
                        chip = row.chip,
                        chipColor = row.chipColor,
                        title = row.title,
                        subLine = WorkBoardLogic.subLineFor(subMode, row.ownerLine, row.subLine),
                        fonts = fonts,
                        titleLines = titleLines,
                        subMode = subMode,
                        showBorder = showBorder,
                    ),
                )
            }
        }
        previewContainer.addView(rowsWrap)

        // 하단 루틴 한 줄
        if (settings.showRoutine) {
            previewContainer.addView(
                TextView(this).apply {
                    text = WorkBoardLogic.routineSummary(tasks)
                    setTextColor(getColor(R.color.wb_routine_text))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.routineSp)
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setBackgroundResource(WidgetVisuals.routineBackgroundRes(showBorder))
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(4) }
                },
            )
        }
    }

    /** 미리보기 카드 배경 — 위젯과 같은 딥 다크 #0F141A(+ 테두리 ON 이면 1dp hairline #24FFFFFF), 알파만 0~100% 로. */
    private fun previewBackground(pct: Int, showBorder: Boolean): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(20).toFloat()
        setColor(Color.argb(WidgetSettings.bgAlphaByte(pct), 0x0F, 0x14, 0x1A))
        if (showBorder) setStroke(maxOf(1, dp(1)), 0x24FFFFFF)
    }

    private fun buildPreviewHeader(
        total: Int,
        updated: String,
        offline: Boolean,
        fonts: FontScale,
    ): LinearLayout {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(
            TextView(this).apply {
                text = getString(R.string.widget_header_title)
                setTextColor(getColor(R.color.wb_text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.headerSp)
                setTypeface(typeface, Typeface.BOLD)
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        meta.addView(
            TextView(this).apply {
                text = getString(R.string.widget_header_summary, total, updated)
                setTextColor(getColor(R.color.wb_updated))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.updatedSp)
                includeFontPadding = false
                maxLines = 1
            },
        )
        if (offline) {
            meta.addView(
                TextView(this).apply {
                    text = getString(R.string.widget_offline)
                    setTextColor(getColor(R.color.wb_offline))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.offlineSp)
                    setTypeface(typeface, Typeface.BOLD)
                    includeFontPadding = false
                    maxLines = 1
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = dp(4) }
                },
            )
        }
        col.addView(meta)
        header.addView(col)

        listOf("⚙", "↻").forEach { glyph ->
            header.addView(
                TextView(this).apply {
                    text = glyph
                    gravity = Gravity.CENTER
                    setTextColor(getColor(R.color.wb_sub))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.headerSp)
                    layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
                },
            )
        }
        return header
    }

    /** 위젯과 똑같은 한 줄 4칸 탭·숫자 카드 — 누르면 [selectTab] 으로 미리보기 탭도 바뀐다. */
    private fun buildPreviewTabStrip(counts: WorkCounts, fonts: FontScale, showBorder: Boolean): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) }
        }
        WidgetTab.ALL.forEachIndexed { index, tab ->
            val selected = tab == selectedTab
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(WidgetVisuals.tabCardBackgroundRes(tab, selected, showBorder))
                setPadding(0, dp(4), 0, dp(4))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(4)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { selectTab(tab) }
            }
            card.addView(
                TextView(this).apply {
                    text = tab.label
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 1
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.kpiLabelSp)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (selected) tab.accentColor else tab.inactiveColor)
                },
            )
            card.addView(
                TextView(this).apply {
                    text = getString(R.string.num_int, counts.forTab(tab))
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 1
                    fontFeatureSettings = "tnum"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.kpiValueSp)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (selected) tab.accentColor else tab.inactiveColor)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(1) }
                },
            )
            row.addView(card)
        }
        return row
    }

    private fun buildPreviewRow(
        chip: String,
        chipColor: Int,
        title: String,
        subLine: String,
        fonts: FontScale,
        titleLines: Int,
        subMode: SubLineMode,
        showBorder: Boolean,
    ): LinearLayout {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(0, dp(3), 0, dp(3))
        }
        line.addView(
            TextView(this).apply {
                text = chip
                setTextColor(chipColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.chipSp)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                minWidth = dp(48)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                setBackgroundResource(WidgetVisuals.tagBackgroundRes(showBorder))
            },
        )
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
        }
        col.addView(
            TextView(this).apply {
                text = title
                setTextColor(getColor(R.color.wb_text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.titleSp)
                setTypeface(typeface, Typeface.BOLD)
                includeFontPadding = false
                maxLines = titleLines
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        if (subMode != SubLineMode.NONE) {
            col.addView(
                TextView(this).apply {
                    text = subLine
                    setTextColor(getColor(R.color.wb_sub))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.subSp)
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(1) }
                },
            )
        }
        line.addView(col)
        return line
    }

    /** 미리보기용 업무 목록 — 실제 캐시가 있으면 그것을, 없으면 탭별 미리보기용 예시를 쓴다. */
    private fun previewTasks(state: WorkBoardState): List<WorkTask> =
        state.tasks.ifEmpty { SAMPLE_TASKS }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(message: String) {
        runCatching { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        /** 목록 행 클릭 템플릿(Provider 의 setPendingIntentTemplate)으로 들어올 때의 액션 — 웹만 열고 종료. */
        const val ACTION_OPEN_WEB = "com.pickle.workboardwidget.action.OPEN_WEB"

        /** 실제 데이터가 없을 때(첫 설치 직후) 미리보기에서만 쓰는 예시 항목. */
        private val SAMPLE_TASKS = listOf(
            WorkTask(9001L, "잇다 M3 — 스크롤 튜닝 반영 · 확인 대기", "in_progress", "2번피클", "잇다", "[개선] 12/28 alpha.9 반영.", 100, "2026-12-28T08:29:00+00:00"),
            WorkTask(9002L, "[변경] 업무현황판 v7 배포 완료", "done", "4번피클", "시스템", "12/28 배포·검증 완료.", 95, "2026-12-28T08:30:00+00:00"),
            WorkTask(9003L, "아침 브리핑 (매일 06:50)", "routine", "메인피클", "시스템", "날씨 포함.", 95, "2026-12-28T08:11:00+00:00"),
            WorkTask(9004L, "[변경] 모노웍스 크몽 2종 승인 완료", "in_progress", "4번피클", "모노웍스", "승인 완료 알림톡 확인.", 90, "2026-12-28T08:27:00+00:00"),
            WorkTask(9005L, "실전모의투자 v2.0.0 배포 완료", "done", "4번피클", "개인앱", "20일 일봉 차트 추가.", 90, "2026-12-28T08:12:00+00:00"),
            WorkTask(9006L, "[문제] 단톡방 롱폴링 지연 확인", "done", "4번피클", "시스템", "1분 롱폴링 정상 복구.", 80, "2026-12-28T08:05:00+00:00"),
        )
    }
}
