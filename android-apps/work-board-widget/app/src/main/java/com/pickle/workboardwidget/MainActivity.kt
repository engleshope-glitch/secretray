package com.pickle.workboardwidget

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pickle.workboardwidget.data.HighlightRow
import com.pickle.workboardwidget.data.WorkBoardLogic
import com.pickle.workboardwidget.data.WorkBoardRepository
import com.pickle.workboardwidget.data.WorkBoardStore

/**
 * 앱 실행 화면 — 위젯 추가 안내 + 현재 Supabase 데이터 미리보기 + 업무현황판 웹 열기 / 지금 위젯 새로고침.
 * 앱을 열면 곧바로 한 번 새로 받아 위젯과 미리보기를 맞춘다(읽기 전용).
 */
class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var previewContainer: LinearLayout
    private lateinit var refreshButton: Button
    private lateinit var openButton: Button
    private lateinit var store: WorkBoardStore
    private var refreshing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = WorkBoardStore(this)
        statusText = findViewById(R.id.statusText)
        previewContainer = findViewById(R.id.previewContainer)
        refreshButton = findViewById(R.id.refreshButton)
        openButton = findViewById(R.id.openWebButton)

        openButton.setOnClickListener {
            runCatching { AppLinks.openWorkBoard(this) }
                .onFailure { toast(getString(R.string.error_no_browser)) }
        }
        refreshButton.setOnClickListener { startRefresh(userPressed = true) }

        renderPreview()
        // 앱 실행 시 즉시 갱신 — 위젯도 함께 다시 그려진다.
        startRefresh(userPressed = false)
    }

    override fun onResume() {
        super.onResume()
        // 새로고침 중이 아니면 돌아올 때마다 최신 캐시로 미리보기를 맞춘다.
        if (!refreshing) renderPreview()
    }

    private fun startRefresh(userPressed: Boolean) {
        if (refreshing) return
        refreshing = true
        refreshButton.isEnabled = false
        refreshButton.text = getString(R.string.main_refreshing)
        Thread {
            val outcome = runCatching { WorkBoardRepository.refresh(applicationContext, showToast = false) }
                .getOrElse { WorkBoardRepository.Outcome(false, getString(R.string.main_footer)) }
            runOnUiThread {
                refreshing = false
                refreshButton.isEnabled = true
                refreshButton.text = getString(R.string.main_refresh)
                renderPreview()
                if (userPressed || !outcome.ok) toast(outcome.message)
            }
        }.apply { name = "workboard-activity-refresh"; isDaemon = true }.start()
    }

    private fun renderPreview() {
        val state = store.state()
        val counts = WorkBoardLogic.counts(state.tasks)
        val updated = WorkBoardLogic.timeLabel(state.fetchedAtMs)

        val status = buildString {
            append(getString(R.string.main_last_refresh, updated))
            if (state.offline) append(" · ").append(getString(R.string.widget_offline))
        }
        statusText.text = status
        statusText.setTextColor(getColor(if (state.offline) R.color.wb_offline else R.color.wb_sub))

        previewContainer.removeAllViews()

        // KPI 한 줄
        val kpi = TextView(this).apply {
            text = "전체 ${counts.total}   ·   진행 중 ${counts.inProgress}   ·   루틴 ${counts.routine}   ·   완료 ${counts.done}"
            setTextColor(getColor(R.color.wb_text))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        }
        previewContainer.addView(kpi)

        // 상단 큰 카드와 같은 규칙의 항목(최대 6개)
        val rows = WorkBoardLogic.highlight(state.tasks, 6)
        addSectionTitle(getString(R.string.main_section_highlight, rows.size))
        if (rows.isEmpty()) {
            val msg = when {
                !state.hasCache && !state.offline -> getString(R.string.widget_empty_loading)
                !state.hasCache -> getString(R.string.widget_empty_failed)
                else -> getString(R.string.widget_empty_none)
            }
            addBodyLine(msg, R.color.wb_sub)
        } else {
            rows.forEach { addHighlightRow(it) }
        }

        // 정기 루틴 한 줄 요약
        addSectionTitle(getString(R.string.main_section_routine))
        addBodyLine(WorkBoardLogic.routineSummary(state.tasks), R.color.wb_routine_text)
    }

    private fun addSectionTitle(text: String) {
        val view = TextView(this).apply {
            this.text = text
            setTextColor(getColor(R.color.wb_text))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(14), 0, dp(4))
        }
        previewContainer.addView(view)
    }

    private fun addBodyLine(text: String, colorRes: Int) {
        val view = TextView(this).apply {
            this.text = text
            setTextColor(getColor(colorRes))
            textSize = 12.5f
            setPadding(0, dp(2), 0, dp(2))
        }
        previewContainer.addView(view)
    }

    private fun addHighlightRow(row: HighlightRow) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            gravity = Gravity.TOP
        }
        val chip = TextView(this).apply {
            text = row.chip
            setTextColor(WorkBoardLogic.chipColor(row.chip))
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            width = dp(46)
        }
        line.addView(chip)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
        }
        col.addView(
            TextView(this).apply {
                text = row.title
                setTextColor(getColor(R.color.wb_text))
                textSize = 13.5f
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        col.addView(
            TextView(this).apply {
                text = row.subLine
                setTextColor(getColor(R.color.wb_sub))
                textSize = 11.5f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(1), 0, 0)
            },
        )
        line.addView(col)
        previewContainer.addView(line)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(message: String) {
        runCatching { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }
}
