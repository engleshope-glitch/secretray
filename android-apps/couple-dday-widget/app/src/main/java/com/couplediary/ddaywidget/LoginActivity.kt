package com.couplediary.ddaywidget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.couplediary.ddaywidget.widget.CouplePrefs
import com.couplediary.ddaywidget.widget.DdayItem
import com.couplediary.ddaywidget.widget.DdayTinyWidgetProvider
import com.couplediary.ddaywidget.widget.DdayWidgetProvider
import com.couplediary.ddaywidget.widget.WidgetDates
import com.couplediary.ddaywidget.widget.WidgetDdayPlan
import com.couplediary.ddaywidget.widget.WidgetRefresh
import com.couplediary.ddaywidget.widget.WidgetStyleControls
import com.couplediary.ddaywidget.widget.WidgetSync

/**
 * 이 초경량 앱의 **유일한 화면** — 이메일 로그인 한 장 + 홈 화면 위젯별 D-day 고르기.
 *
 *  - 이메일·비밀번호를 넣고 `로그인` → Supabase Auth(`/auth/v1/token?grant_type=password`)로
 *    세션을 받아 [CouplePrefs.saveSession] 에 저장하고, 곧바로 서버(`couple_state`)에서
 *    최신 사본을 받아 위젯을 다시 그린다.
 *  - `↻ 지금 동기화` → 위젯의 `↻` 와 같은 일([WidgetRefresh.run]).
 *  - `웹앱 열기` → 기본 브라우저로 우리 둘 웹앱([AppLinks.WEB_APP_URL])을 연다.
 *  - `로그아웃` → 이 기기의 세션 사본을 지운다(위젯의 마지막 사본은 그대로 남는다).
 *  - **위젯 꾸미기 설정** (v1.0.1) — 화면 맨 위의 `🎨 위젯 꾸미기 설정` 버튼으로 [WidgetStyleActivity] 를 연다.
 *    배경(파스텔/심플) · 투명도 · 글자 크기 · 테마 · 글자색 · 표시할 D-day 를 바꾸면 즉시 저장되고
 *    홈 화면 위젯(기본 · 1×1)에 곧바로 반영된다. 버튼 아래에 지금 모양을 한 줄로 보여 준다.
 *  - **홈 화면 위젯별 D-day** — 지금 홈 화면에 놓인 D-day 위젯 인스턴스(`appWidgetId`)마다
 *    어떤 D-day 를 띄울지 고른다. 고른 값은 위젯 id 별로 저장되어(2026-12-25 요구),
 *    여러 위젯이 서로 다른 D-day 를 동시에 띄울 수 있다. 위젯을 길게 눌러 `설정` 에서도 같은 선택을 한다.
 *
 * WebView·FCM·Google Drive 는 없다. 기록을 고치는 일은 모두 웹앱에서 한다(읽기 전용 위젯).
 */
class LoginActivity : Activity() {

    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var statusText: TextView
    private lateinit var loginButton: Button
    private lateinit var syncButton: Button
    private lateinit var webButton: Button
    private lateinit var logoutButton: Button
    private lateinit var styleSummary: TextView
    private lateinit var widgetList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        emailInput = findViewById(R.id.login_email)
        passwordInput = findViewById(R.id.login_password)
        statusText = findViewById(R.id.login_status)
        loginButton = findViewById(R.id.login_button)
        syncButton = findViewById(R.id.sync_button)
        webButton = findViewById(R.id.web_button)
        logoutButton = findViewById(R.id.logout_button)
        styleSummary = findViewById(R.id.style_summary)
        widgetList = findViewById(R.id.widget_list)

        // 앱을 열면 맨 위에서 위젯 꾸미기 설정을 바로 찾을 수 있게 — 별도 화면(WidgetStyleActivity)으로 연다.
        findViewById<Button>(R.id.style_button).setOnClickListener {
            startActivity(Intent(this, WidgetStyleActivity::class.java))
        }

        val prefs = CouplePrefs(this)
        if (prefs.lastEmail().isNotBlank()) emailInput.setText(prefs.lastEmail())

        loginButton.setOnClickListener { signIn() }
        syncButton.setOnClickListener { syncNow() }
        webButton.setOnClickListener {
            runCatching { AppLinks.openWebApp(this) }
                .onFailure { setStatus(getString(R.string.login_no_browser)) }
        }
        logoutButton.setOnClickListener { logout() }
        passwordInput.setOnEditorActionListener { _, _, _ ->
            signIn()
            true
        }
        refreshState()
    }

    override fun onResume() {
        super.onResume()
        refreshState(keepStatus = true)
    }

    /* ------------------------------------------------------------ 동작 */

    private fun signIn() {
        val email = emailInput.text.toString().trim()
        val password = passwordInput.text.toString()
        if (email.isEmpty() || password.isEmpty()) {
            setStatus(getString(R.string.login_need_both))
            return
        }
        setBusy(true)
        setStatus(getString(R.string.login_signing_in))
        val app = applicationContext
        runBg {
            val result = WidgetSync.signIn(app, email, password)
            val pulled = if (result.status == WidgetSync.Status.OK) WidgetRefresh.run(app) else null
            post {
                setBusy(false)
                if (result.status == WidgetSync.Status.OK) {
                    passwordInput.setText("")
                    refreshState(keepStatus = true)
                    setStatus(result.message + (pulled?.let { " · " + it.message } ?: ""))
                } else {
                    setStatus(result.message)
                }
            }
        }
    }

    private fun syncNow() {
        setBusy(true)
        setStatus(getString(R.string.login_syncing))
        val app = applicationContext
        runBg {
            val result = WidgetRefresh.run(app)
            post {
                setBusy(false)
                refreshState(keepStatus = true)
                setStatus(result.message)
            }
        }
    }

    private fun logout() {
        setBusy(true)
        val app = applicationContext
        runBg {
            WidgetSync.logout(app)
            post {
                setBusy(false)
                refreshState(keepStatus = true)
                setStatus(getString(R.string.login_logged_out))
            }
        }
    }

    /* ------------------------------------------------------------ 화면 */

    /** 지금 세션·사본 상태와 위젯별 D-day 목록을 새로 그린다. [keepStatus] 면 방금 띄운 안내는 그대로 둔다. */
    private fun refreshState(keepStatus: Boolean = false) {
        val prefs = CouplePrefs(this)
        val session = prefs.session()
        val snapshot = prefs.snapshot()
        val lines = ArrayList<String>()
        if (session != null) {
            lines += getString(R.string.login_state_logged_in, session.email.ifEmpty { "—" })
            if (emailInput.text.isNullOrBlank()) emailInput.setText(session.email)
        } else {
            lines += getString(R.string.login_state_logged_out)
        }
        if (snapshot == null) {
            lines += getString(R.string.login_state_no_snapshot)
        } else {
            val updated = snapshot.updatedAt.ifEmpty { "—" }
            lines += getString(R.string.login_state_snapshot, snapshot.ddays.size, updated)
        }
        syncButton.isEnabled = session != null
        logoutButton.isEnabled = session != null
        lastStateLine = lines.joinToString("\n")
        if (!keepStatus) statusText.text = lastStateLine
        val choices = WidgetDdayPlan.pickPlan(snapshot, WidgetDates.today()).choices
        styleSummary.text = getString(
            R.string.style_summary_prefix,
            WidgetStyleControls.summary(prefs.ddayStyle(), choices),
        )
        refreshWidgetPickers()
    }

    private var lastStateLine: String = ""

    private fun setStatus(text: String) {
        if (lastStateLine.isNotEmpty()) statusText.text = text + "\n\n" + lastStateLine
        else statusText.text = text
    }

    private fun setBusy(busy: Boolean) {
        loginButton.isEnabled = !busy
        syncButton.isEnabled = !busy && CouplePrefs(this).session() != null
        logoutButton.isEnabled = !busy && CouplePrefs(this).session() != null
    }

    /* -------------------------------------------------- 위젯별 D-day 고르기 */

    /**
     * 홈 화면에 놓인 D-day 위젯 인스턴스마다 한 줄씩 — 지금 어떤 D-day 를 띄우는지 보여 주고,
     * 누르면 서버에서 받아 둔 D-day 목록(`plan.choices`)에서 그 위젯이 띄울 D-day 를 고르게 한다.
     */
    private fun refreshWidgetPickers() {
        widgetList.removeAllViews()
        val manager = runCatching { AppWidgetManager.getInstance(this) }.getOrNull()
        if (manager == null) {
            widgetList.addView(smallLabel(getString(R.string.login_widgets_none)))
            return
        }
        val prefs = CouplePrefs(this)
        val snapshot = prefs.snapshot()
        val today = WidgetDates.today()
        val plan = WidgetDdayPlan.pickPlan(snapshot, today)

        val entries = ArrayList<Pair<Int, String>>()
        val ids = runCatching {
            manager.getAppWidgetIds(ComponentName(this, DdayWidgetProvider::class.java))
        }.getOrNull() ?: intArrayOf()
        for (id in ids) entries += id to getString(R.string.widget_kind_dday)
        val tinyIds = runCatching {
            manager.getAppWidgetIds(ComponentName(this, DdayTinyWidgetProvider::class.java))
        }.getOrNull() ?: intArrayOf()
        for (id in tinyIds) entries += id to getString(R.string.widget_kind_tiny)

        if (entries.isEmpty()) {
            widgetList.addView(smallLabel(getString(R.string.login_widgets_none)))
            return
        }
        for ((id, kind) in entries) {
            // 그 위젯만의 고른 값 → 없으면 앱 설정의 기본 pick → 없으면 자동(핀 고정 → 가까운 날).
            val pick = prefs.ddayPick(id) ?: prefs.ddayStyle().pick
            // 지금 실제로 이 위젯에 그려지는 D-day — 고른 D-day 가 사라졌으면 가까운 D-day 로 폴백된다.
            val shown = WidgetDdayPlan.items(snapshot, today, pick, 1).items.firstOrNull()
            val size = widgetSizeText(manager, id)
            val current = when {
                shown == null -> getString(R.string.login_widget_current_none)
                pick.isBlank() -> getString(R.string.login_widget_current_auto, shown.emoji, shown.label, shown.count)
                plan.choices.none { it.id == pick } ->
                    getString(R.string.login_widget_current_missing, shown.emoji, shown.label, shown.count)
                else -> getString(R.string.login_widget_current_pick, shown.emoji, shown.label, shown.count)
            }
            val title = "$kind" + (if (size.isNotEmpty()) " ($size)" else "") + " · " + current
            val button = Button(this).apply {
                isAllCaps = false
                text = title
                textSize = 13.5f
                minHeight = dp(48)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setOnClickListener { showWidgetPicker(id, kind, plan.choices) }
            }
            widgetList.addView(button)
        }
    }

    /** 그 위젯 인스턴스에 띄울 D-day 를 고르는 목록 — 첫 줄은 `자동`, 그다음이 D-day 들. */
    private fun showWidgetPicker(appWidgetId: Int, kind: String, choices: List<DdayItem>) {
        val prefs = CouplePrefs(this)
        val current = prefs.ddayPick(appWidgetId).orEmpty()
        val labels = ArrayList<String>()
        val auto = WidgetDdayPlan.sorted(choices).firstOrNull()
        labels += getString(R.string.login_widget_pick_auto) +
            (if (auto != null) " · " + WidgetDdayPlan.pickerLine(auto) else "")
        for (choice in choices) labels += WidgetDdayPlan.pickerLine(choice, choice.id == current)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.login_widget_pick_title, kind))
            .setItems(labels.toTypedArray()) { _, which ->
                val picked = if (which == 0) "" else choices.getOrNull(which - 1)?.id.orEmpty()
                // 위젯 id 별로 저장 → 여러 위젯이 서로 다른 D-day 를 동시에 띄운다.
                prefs.setDdayPick(appWidgetId, picked)
                WidgetRefresh.updateAll(applicationContext)
                refreshState(keepStatus = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 런처가 알려 준 위젯 크기(최소 가로×세로 dp) — 크기 조절해 둔 값이 그대로 보인다. */
    private fun widgetSizeText(manager: AppWidgetManager, id: Int): String {
        val o = runCatching { manager.getAppWidgetOptions(id) }.getOrNull() ?: return ""
        val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 }
            ?: o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0).takeIf { it > 0 }
            ?: o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return if (w > 0 || h > 0) "${w}×${h}dp" else ""
    }

    private fun smallLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(getColor(android.R.color.darker_gray))
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun post(block: () -> Unit) {
        runOnUiThread { if (!isFinishing && !isDestroyed) block() }
    }

    private fun runBg(block: () -> Unit) {
        Thread(block, "couple-dday-login").apply { isDaemon = true }.start()
    }
}
