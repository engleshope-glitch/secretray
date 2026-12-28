package com.pickle.workboardwidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pickle.workboardwidget.data.BackgroundDepth
import com.pickle.workboardwidget.data.FontScale
import com.pickle.workboardwidget.data.RowMode
import com.pickle.workboardwidget.data.WidgetSettings
import com.pickle.workboardwidget.data.WidgetTab
import com.pickle.workboardwidget.data.WidgetVisuals
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkBoardRepository
import com.pickle.workboardwidget.data.WorkBoardSettingsStore
import com.pickle.workboardwidget.data.WorkBoardState
import com.pickle.workboardwidget.data.WorkBoardStore
import com.pickle.workboardwidget.data.WorkTask
import com.pickle.workboardwidget.widget.WorkBoardWidgetProvider

/**
 * 앱 실행 화면 겸 **위젯 설정 화면** (v1.1.0).
 *
 *  - 실시간 미리보기: 실제 위젯과 같은 규칙(글자 크기·줄 수·배경 알파·토글·탭)으로 즉시 다시 그린다.
 *    미리보기의 탭(진행·로그·루틴·완료)을 누르면 그 탭으로 미리 볼 수 있다.
 *  - 설정: 글자 크기(보통·크게·아주 크게·특대), 표시 항목 수(자동·3~6줄), 배경 진하기(95·90·72·45%),
 *    보조 줄·상단 KPI·하단 루틴 한 줄 표시/숨김.
 *  - 설정은 누르는 즉시 SharedPreferences("workboard-widget-v1") 에 저장되고 홈 화면의 모든 위젯에 적용된다.
 *  - 위젯이 `android:configure` 로 이 화면을 열면(EXTRA_APPWIDGET_ID 있음) 확인 시 RESULT_OK 로 돌려준다.
 *  - 앱을 열면 곧바로 한 번 새로 받아 위젯과 미리보기를 맞춘다(읽기 전용).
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
        addChipRow(
            options = RowMode.entries.map { it.label to (it == settings.rowMode) },
            compact = true,
        ) { index ->
            val picked = RowMode.entries[index]
            if (picked != settings.rowMode) {
                applySettings(settings.copy(rowMode = picked), "표시 항목 수 → ${picked.label}")
            }
        }

        addSectionLabel(getString(R.string.settings_bg))
        addChipRow(
            options = BackgroundDepth.entries.map { it.label to (it == settings.background) },
        ) { index ->
            val picked = BackgroundDepth.entries[index]
            if (picked != settings.background) {
                applySettings(settings.copy(background = picked), "배경 진하기 → ${picked.label}")
            }
        }

        addSectionLabel(getString(R.string.settings_sub))
        addToggleRow(
            labels = listOf(
                getString(R.string.settings_shown),
                getString(R.string.settings_hidden_title_only),
            ),
            selectedIndex = if (settings.showSubLine) 0 else 1,
        ) { index ->
            val show = index == 0
            if (show != settings.showSubLine) {
                applySettings(
                    settings.copy(showSubLine = show),
                    "보조 줄 → ${if (show) "표시" else "숨김 (제목만 크게)"}",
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
                    "상단 KPI → ${if (show) "표시" else "숨김"}",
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
            setTextColor(if (selected) Color.WHITE else 0xFFC7D0DC.toInt())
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
        val maxRows = WidgetVisuals.effectiveRows(settings, WidgetVisuals.REFERENCE_HEIGHT_DP)
        val titleLines = WidgetVisuals.titleMaxLines(settings)

        previewCaption.text = getString(
            R.string.main_preview_caption,
            selectedTab.label,
            maxRows,
            fonts.label,
            fonts.scaleText,
            settings.background.label,
        )

        previewContainer.setBackgroundResource(WidgetVisuals.backgroundDrawableRes(settings.background))
        previewContainer.removeAllViews()

        // 헤더
        previewContainer.addView(buildPreviewHeader(updated, state.offline, fonts))

        // KPI
        if (settings.showKpi) {
            previewContainer.addView(buildPreviewKpi(counts.total, counts.inProgress, counts.routine, counts.done, fonts))
        }

        // 탭 바 (미리보기에서도 눌러서 탭 전환)
        previewContainer.addView(buildPreviewTabs(fonts))

        // 선택한 탭의 항목
        val rows = WorkBoardLogic.rowsForTab(tasks, selectedTab, maxRows)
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
                    showSub = settings.showSubLine,
                ),
            )
        } else {
            rows.forEach { row ->
                rowsWrap.addView(
                    buildPreviewRow(
                        chip = row.chip,
                        chipColor = row.chipColor,
                        title = row.title,
                        subLine = row.subLine,
                        fonts = fonts,
                        titleLines = titleLines,
                        showSub = settings.showSubLine,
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
                    setBackgroundResource(R.drawable.widget_wb_routine_bg)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(4) }
                },
            )
        }
    }

    private fun buildPreviewHeader(updated: String, offline: Boolean, fonts: FontScale): LinearLayout {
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
                text = getString(R.string.widget_updated, updated)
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

    private fun buildPreviewKpi(
        total: Int,
        inProgress: Int,
        routine: Int,
        done: Int,
        fonts: FontScale,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(7) }
        }
        val cells = listOf(
            Triple(total, getString(R.string.widget_kpi_total), R.color.wb_text),
            Triple(inProgress, getString(R.string.widget_kpi_in_progress), R.color.wb_in_progress),
            Triple(routine, getString(R.string.widget_kpi_routine), R.color.wb_routine),
            Triple(done, getString(R.string.widget_kpi_done), R.color.wb_done),
        )
        cells.forEachIndexed { index, (num, label, colorRes) ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.widget_wb_kpi_bg)
                setPadding(0, dp(5), 0, dp(5))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = dp(3)
                }
            }
            cell.addView(
                TextView(this).apply {
                    text = num.toString()
                    setTextColor(getColor(colorRes))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.kpiValueSp)
                    setTypeface(typeface, Typeface.BOLD)
                    includeFontPadding = false
                    maxLines = 1
                    gravity = Gravity.CENTER
                },
            )
            cell.addView(
                TextView(this).apply {
                    text = label
                    setTextColor(getColor(R.color.wb_sub))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.kpiLabelSp)
                    includeFontPadding = false
                    maxLines = 1
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(1) }
                },
            )
            row.addView(cell)
        }
        return row
    }

    private fun buildPreviewTabs(fonts: FontScale): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(5) }
        }
        WidgetTab.ALL.forEachIndexed { index, tab ->
            val selected = tab == selectedTab
            row.addView(
                TextView(this).apply {
                    text = tab.label
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 1
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fonts.tabSp)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (selected) tab.accentColor else getColor(R.color.wb_sub))
                    setBackgroundResource(WidgetVisuals.tabBackgroundRes(selected))
                    layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                        if (index > 0) marginStart = dp(3)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { selectTab(tab) }
                },
            )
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
        showSub: Boolean,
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
                setBackgroundResource(R.drawable.widget_wb_tag_bg)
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
        if (showSub) {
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
