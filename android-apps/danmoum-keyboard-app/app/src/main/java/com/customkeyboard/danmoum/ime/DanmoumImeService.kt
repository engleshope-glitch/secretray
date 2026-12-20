package com.customkeyboard.danmoum.ime

import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.widget.TextView
import com.customkeyboard.danmoum.MainActivity
import com.customkeyboard.danmoum.core.DoubleConsonantMode
import com.customkeyboard.danmoum.core.Edit
import com.customkeyboard.danmoum.core.HandMode
import com.customkeyboard.danmoum.core.Hangul
import com.customkeyboard.danmoum.core.HangulAutomaton
import com.customkeyboard.danmoum.core.KeyRow
import com.customkeyboard.danmoum.core.KeyLayouts
import com.customkeyboard.danmoum.core.KeyboardSettings
import com.customkeyboard.danmoum.core.ThemePreset
import com.customkeyboard.danmoum.core.WordDelete
import com.customkeyboard.danmoum.data.ClipboardRepository
import com.customkeyboard.danmoum.data.Prefs

/**
 * 단모음 오타방지·클립보드 특화 커스텀 키보드의 입력기 서비스.
 *
 * - 한글 입력은 순수 Kotlin 오토마타([HangulAutomaton])가 조합·백스페이스·도깨비불을 계산하고,
 *   여기서는 InputConnection 에 commit/composing 편집만 적용한다.
 * - 클립보드 기록은 ClipboardManager.OnPrimaryClipChangedListener 로 받아
 *   SharedPreferences 에 최대 50건 영구 저장한다.
 */
class DanmoumImeService : InputMethodService(),
    KeyboardView.Events,
    KeyboardRootView.Events {

    private lateinit var prefs: Prefs
    private var settings: KeyboardSettings = KeyboardSettings.DEFAULT
    private var palette: Palette = KeyboardTheme.palette(ThemePreset.LIGHT)
    private lateinit var clipboardRepo: ClipboardRepository
    private var root: KeyboardRootView? = null

    private val automaton = HangulAutomaton()
    private var composingShown = ""
    private var lastOwnEditAt = Long.MIN_VALUE

    private var korean = true
    private var symbolsLayer = false
    private var symbolPage = 0
    private var shiftActive = false
    private var emojiPanelOpen = false
    private var clipboardPanelOpen = false
    private var numberRowToggled = false
    private var initFailed = false

    private var clipboardManager: ClipboardManager? = null
    private var vibrator: Vibrator? = null
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }

    /**
     * v1.0.7: 설정 화면에서 상하 여백 등을 바꾸면 키보드가 떠 있는 동안에도
     * 다음 입력을 기다리지 않고 바로 새 값으로 다시 그린다.
     */
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (initFailed) return@OnSharedPreferenceChangeListener
        reloadSettingsAndRefresh()
    }

    override fun onCreate() {
        super.onCreate()
        try {
            prefs = Prefs(this)
            settings = prefs.loadSettings()
            palette = resolvePalette()
            clipboardRepo = ClipboardRepository(prefs)
            applyAutomatonSettings()
            prefs.registerChangeListener(prefsListener)
        } catch (t: Throwable) {
            initFailed = true
            Log.e(TAG, "입력기 초기화 실패", t)
        }
        try {
            clipboardManager = getSystemService(ClipboardManager::class.java)
            clipboardManager?.addPrimaryClipChangedListener(clipboardListener)
        } catch (t: Throwable) {
            Log.w(TAG, "클립보드 감시 등록 실패", t)
        }
        try {
            vibrator = obtainVibrator()
        } catch (t: Throwable) {
            Log.w(TAG, "진동기 준비 실패", t)
        }
    }

    override fun onDestroy() {
        try {
            clipboardManager?.removePrimaryClipChangedListener(clipboardListener)
        } catch (_: Throwable) {
        }
        try {
            if (::prefs.isInitialized) prefs.unregisterChangeListener(prefsListener)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun reloadSettingsAndRefresh() {
        try {
            if (!::prefs.isInitialized) return
            settings = prefs.loadSettings()
            palette = resolvePalette()
            if (::clipboardRepo.isInitialized) clipboardRepo.reload()
            applyAutomatonSettings()
            refreshUi()
        } catch (t: Throwable) {
            Log.w(TAG, "설정 변경 반영 실패", t)
        }
    }

    /** v1.0.9: 폰이 지금 다크 모드인지 확인한다. */
    private fun isSystemDark(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** v1.0.9: 설정과 시스템 라이트/다크 모드로 지금 적용할 팔레트를 정한다. */
    private fun resolvePalette(systemDark: Boolean = isSystemDark()): Palette =
        KeyboardTheme.palette(KeyboardTheme.resolve(settings, systemDark))

    /**
     * v1.0.9: 폰의 라이트/다크 모드가 바뀌면 키보드가 떠 있는 동안에도
     * '시스템 설정 따르기' 중인 스킨을 새 모드에 맞게 바로 전환한다.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        try {
            if (initFailed) return
            val newDark = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val next = resolvePalette(newDark)
            if (next != palette) {
                palette = next
                refreshUi()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "시스템 테마 변경 반영 실패", t)
        }
    }

    override fun onCreateInputView(): View? {
        return try {
            val view = KeyboardRootView(this)
            view.keyEvents = this
            view.events = this
            view.onHaptic = { performKeyHaptic() }
            root = view
            refreshUi()
            view
        } catch (t: Throwable) {
            Log.e(TAG, "입력 뷰 생성 실패", t)
            root = null
            buildFallbackInputView()
        }
    }

    /** 입력 뷰를 만들지 못한 기기에서도 앱이 죽지 않도록 간단한 안내 뷰를 돌려준다. */
    private fun buildFallbackInputView(): View? = try {
        val density = resources.displayMetrics.density
        TextView(this).apply {
            text = "단모음 키보드를 표시하지 못했습니다.\n눌러서 설정을 열 수 있습니다."
            setTextColor(Color.parseColor("#333C4E"))
            setBackgroundColor(Color.parseColor("#F2F4F8"))
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(
                (16 * density).toInt(),
                (24 * density).toInt(),
                (16 * density).toInt(),
                (24 * density).toInt(),
            )
            setOnClickListener { openSettings() }
        }
    } catch (t: Throwable) {
        Log.e(TAG, "대체 입력 뷰 생성도 실패", t)
        null
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        try {
            super.onStartInputView(info, restarting)
            if (!initFailed && ::prefs.isInitialized) {
                settings = prefs.loadSettings()
                palette = resolvePalette()
                clipboardRepo.reload()
            }
            applyAutomatonSettings()
            automaton.reset()
            composingShown = ""
            korean = shouldStartKorean(info)
            symbolsLayer = false
            symbolPage = 0
            shiftActive = false
            emojiPanelOpen = false
            clipboardPanelOpen = false
            numberRowToggled = false
            refreshUi()
        } catch (t: Throwable) {
            Log.e(TAG, "입력 시작 준비 실패", t)
        }
    }

    override fun onFinishInput() {
        if (automaton.hasComposing) {
            try {
                applyEdit(automaton.commitComposing())
            } catch (e: Exception) {
                // 입력 연결이 이미 닫혔으면 상태만 비운다.
            }
        }
        automaton.reset()
        composingShown = ""
        super.onFinishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // 앱이 합성 영역을 지우거나 커서를 옮겼으면(우리 편집 직후가 아니면) 상태를 맞춘다.
        if (automaton.hasComposing && candidatesStart < 0 &&
            SystemClock.uptimeMillis() - lastOwnEditAt > 150L
        ) {
            automaton.reset()
            composingShown = ""
        }
    }

    private fun applyAutomatonSettings() {
        automaton.mode = settings.doubleConsonantMode
        automaton.doubleTapWindowMs = settings.doubleTapWindowMs.toLong()
    }

    private fun shouldStartKorean(info: EditorInfo?): Boolean {
        val type = info?.inputType ?: return true
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) return false
        if (cls == InputType.TYPE_CLASS_TEXT) {
            if (variation == InputType.TYPE_TEXT_VARIATION_URI ||
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            ) {
                return false
            }
        }
        return true
    }

    private fun refreshUi() {
        try {
            val showNumberRow = settings.numberRow xor numberRowToggled
            val rows: List<KeyRow> = when {
                symbolsLayer -> KeyLayouts.symbols(
                    lettersLabel = if (korean) "한글" else "ABC",
                    page = symbolPage,
                )
                korean -> KeyLayouts.korean(settings, shiftActive, showNumberRow)
                else -> KeyLayouts.english(shiftActive, showNumberRow)
            }
            root?.configure(
                rows = rows,
                settings = settings,
                palette = palette,
                shiftActive = shiftActive,
                clipboardOpen = clipboardPanelOpen,
                emojiOpen = emojiPanelOpen,
                numberRowVisible = showNumberRow,
                clipboardHistory = clipboardRepo.history(),
                clipboardPinned = clipboardRepo.pinned(),
            )
        } catch (t: Throwable) {
            Log.e(TAG, "입력 화면 갱신 실패", t)
        }
    }

    // ---- 키보드 본체 이벤트 ----

    override fun onCharacter(label: String, now: Long) {
        if (currentInputConnection == null) return

        if (symbolsLayer) {
            applyEdit(automaton.inputText(label))
            return
        }
        if (!korean) {
            applyEdit(automaton.inputText(label))
            if (shiftActive) {
                shiftActive = false
                refreshUi()
            }
            return
        }
        // 한국어 단모음 자판
        // 기본 자모는 연타 판정을 거치고, 쌍자음·겹모음 같은 완성 자모 라벨(예: 시프트로
        // 바뀐 ㅆ)은 inputJamo 로 직접 조합한다. 완성 자모를 inputText 로 보내면 앞 글자가
        // 확정된 채 '게ㅆ'처럼 따로 붙어 버리므로 반드시 한글 조합 경로로 보낸다.
        if (label.length == 1 && (Hangul.isConsonant(label[0]) || Hangul.isVowel(label[0]))) {
            val c = label[0]
            val isBase = Hangul.isBaseConsonant(c) || Hangul.isBaseVowel(c)
            val edit = when {
                isBase && settings.doubleConsonantMode == DoubleConsonantMode.SHIFT && shiftActive -> {
                    val shifted = Hangul.doubleConsonantOf(c) ?: Hangul.doubleVowelOf(c) ?: c
                    automaton.inputJamo(shifted)
                }
                isBase && Hangul.isBaseConsonant(c) -> automaton.tapConsonant(c, now)
                isBase -> automaton.tapVowel(c, now)
                else -> automaton.inputJamo(c)
            }
            applyEdit(edit)
            if (shiftActive) {
                shiftActive = false
                refreshUi()
            }
            return
        }
        applyEdit(automaton.inputText(label))
    }

    override fun onAlternate(alternate: String) {
        if (alternate.length == 1 && (Hangul.isConsonant(alternate[0]) || Hangul.isVowel(alternate[0]))) {
            applyEdit(automaton.inputJamo(alternate[0]))
        } else {
            applyEdit(automaton.inputText(alternate))
        }
        if (korean && shiftActive) {
            shiftActive = false
            refreshUi()
        }
    }

    override fun onShiftToggle() {
        shiftActive = !shiftActive
        refreshUi()
    }

    override fun onBackspace() {
        applyEdit(automaton.backspace())
    }

    override fun onDeleteWord() {
        deleteWord()
    }

    override fun onEnter() {
        if (automaton.hasComposing) applyEdit(automaton.commitComposing())
        val ic = currentInputConnection ?: return
        try {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        } catch (t: Throwable) {
            Log.w(TAG, "엔터 전송 실패", t)
        }
    }

    override fun onSpace() {
        applyEdit(automaton.inputText(" "))
    }

    override fun onLanguageToggle() {
        if (automaton.hasComposing) applyEdit(automaton.commitComposing())
        korean = !korean
        symbolsLayer = false
        symbolPage = 0
        shiftActive = false
        refreshUi()
    }

    override fun onSymbolsToggle() {
        if (symbolsLayer) {
            symbolsLayer = false
        } else {
            if (automaton.hasComposing) applyEdit(automaton.commitComposing())
            symbolsLayer = true
        }
        symbolPage = 0
        shiftActive = false
        refreshUi()
    }

    override fun onSymbolsPageToggle() {
        if (!symbolsLayer) return
        symbolPage = if (symbolPage == 0) 1 else 0
        refreshUi()
    }

    /**
     * 스페이스 좌우 드래그로 커서를 한 글자 옮긴다(v1.0.4).
     *
     * 기존에는 InputConnection.sendKeyEvent(KEYCODE_DPAD_LEFT/RIGHT) 를 보냈는데,
     * WebView(단톡방 앱 등)나 포커스를 옮기는 앱에서는 방향키가 다음 포커스 가능한 요소로
     * 포커스를 넘겨 입력창 포커스가 풀리고 키보드가 내려갔다.
     * 그래서 이제는 getExtractedText 로 현재 커서 위치를 읽고 setSelection(위치, 위치)으로
     * 텍스트 안에서만 커서를 옮긴다. 글자 맨 앞/끝에서는 아무것도 보내지 않는다.
     */
    override fun onCursorMove(direction: Int) {
        if (!settings.spaceCursorSwipe) return
        if (direction == 0) return
        val ic = currentInputConnection ?: return
        try {
            if (automaton.hasComposing) applyEdit(automaton.commitComposing())
            val step = if (direction < 0) -1 else 1
            when (moveCursorWithSelection(ic, step)) {
                CursorMoveResult.MOVED, CursorMoveResult.AT_EDGE -> return
                CursorMoveResult.UNSUPPORTED -> {
                    // 선택 영역 API 를 지원하지 않는 입력 연결만 마지막 수단으로 방향키를 보낸다.
                    val keyCode = if (step < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "커서 이동 실패", t)
        }
    }

    /** 한손 모드 버튼(반대쪽 손 / 전체)을 누르면 설정을 바꿔 저장하고 바로 다시 그린다(v1.0.6). */
    override fun onHandModeChange(mode: HandMode) {
        if (settings.handMode == mode) return
        settings = settings.copy(handMode = mode).normalized()
        try {
            if (::prefs.isInitialized) prefs.saveSettings(settings)
        } catch (t: Throwable) {
            Log.w(TAG, "한손 모드 저장 실패", t)
        }
        refreshUi()
    }

    private enum class CursorMoveResult { MOVED, AT_EDGE, UNSUPPORTED }

    private fun moveCursorWithSelection(ic: InputConnection, step: Int): CursorMoveResult {
        val request = ExtractedTextRequest().apply {
            token = 0
            flags = 0
            hintMaxChars = 5000
            hintMaxLines = 100
        }
        val extracted = try {
            ic.getExtractedText(request, 0)
        } catch (t: Throwable) {
            null
        }
        if (extracted == null) return CursorMoveResult.UNSUPPORTED
        val text = extracted.text ?: return CursorMoveResult.UNSUPPORTED
        val base = extracted.startOffset
        val len = text.length
        val relStart = extracted.selectionStart - base
        val relEnd = extracted.selectionEnd - base
        if (relStart !in 0..len || relEnd !in 0..len) return CursorMoveResult.UNSUPPORTED
        val target: Int = if (relStart != relEnd) {
            // 드래그 방향 쪽으로 선택 영역을 접는다.
            if (step < 0) relStart else relEnd
        } else {
            val next = relStart + step
            if (next < 0 || next > len) return CursorMoveResult.AT_EDGE
            next
        }
        val abs = base + target
        if (abs < 0) return CursorMoveResult.AT_EDGE
        lastOwnEditAt = SystemClock.uptimeMillis()
        val ok = try {
            ic.setSelection(abs, abs)
        } catch (t: Throwable) {
            false
        }
        return if (ok) CursorMoveResult.MOVED else CursorMoveResult.UNSUPPORTED
    }

    // ---- 상단 툴바·패널 이벤트 ----

    override fun onClipboardButton() {
        emojiPanelOpen = false
        clipboardPanelOpen = !clipboardPanelOpen
        if (clipboardPanelOpen) {
            clipboardRepo.reload()
            captureClipboard()
        }
        refreshUi()
    }

    override fun onEmojiButton() {
        clipboardPanelOpen = false
        emojiPanelOpen = !emojiPanelOpen
        refreshUi()
    }

    override fun onNumberRowButton() {
        numberRowToggled = !numberRowToggled
        refreshUi()
    }

    override fun onHideButton() {
        requestHideSelf(0)
    }

    override fun onSettingsButton() {
        openSettings()
    }

    override fun onEmojiChosen(emoji: String) {
        applyEdit(automaton.inputText(emoji))
    }

    override fun onPaste(text: String) {
        applyEdit(automaton.inputText(text))
        clipboardPanelOpen = false
        refreshUi()
    }

    override fun onPin(text: String) {
        clipboardRepo.pin(text)
        refreshUi()
    }

    override fun onUnpin(text: String) {
        clipboardRepo.unpin(text)
        refreshUi()
    }

    override fun onDeleteHistory(index: Int) {
        clipboardRepo.removeHistoryAt(index)
        refreshUi()
    }

    override fun onClearHistory() {
        clipboardRepo.clearHistory()
        refreshUi()
    }

    override fun onOpenSettingsFromPanel() {
        openSettings()
    }

    private fun openSettings() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        } catch (e: Exception) {
            // 설정 화면을 열 수 없는 환경이면 무시한다.
        }
    }

    // ---- InputConnection 편집 ----

    private fun applyEdit(edit: Edit) {
        val ic = currentInputConnection ?: return
        try {
            lastOwnEditAt = SystemClock.uptimeMillis()
            if (edit.deleteBeforeCursor > 0) {
                val ok = ic.deleteSurroundingText(edit.deleteBeforeCursor, 0)
                if (!ok) {
                    repeat(edit.deleteBeforeCursor) {
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                    }
                }
                return
            }
            if (edit.commit.isNotEmpty()) {
                ic.commitText(edit.commit, 1)
            }
            if (edit.composing.isNotEmpty()) {
                ic.setComposingText(edit.composing, 1)
            } else if (edit.commit.isEmpty() && composingShown.isNotEmpty()) {
                // 백스페이스로 합성 중이던 마지막 자소를 지우는 경우.
                // AOSP BaseInputConnection.deleteSurroundingText 는 활성 합성 영역을 건드리지 않고
                // 그 앞의 확정 글자부터 지워 버린다('게ㅆ'에서 백스페이스 -> '게'가 지워지고 'ㅆ'만 남음).
                // 그래서 먼저 setComposingText("") 로 합성 영역을 지우고,
                // 앱이 이미 합성 글자를 일반 글자로 확정해 둔 경우에만 커서 앞 글자를 지운다.
                ic.setComposingText("", 1)
                val remaining = try {
                    ic.getTextBeforeCursor(composingShown.length, 0)?.toString()
                } catch (t: Throwable) {
                    null
                }
                if (remaining == composingShown) {
                    val ok = ic.deleteSurroundingText(composingShown.length, 0)
                    if (!ok) {
                        repeat(composingShown.length) {
                            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                        }
                    }
                }
            }
            composingShown = edit.composing
        } catch (t: Throwable) {
            Log.w(TAG, "입력 적용 실패", t)
        }
    }

    private fun deleteWord() {
        if (automaton.hasComposing) applyEdit(automaton.commitComposing())
        val ic = currentInputConnection ?: return
        try {
            val before = ic.getTextBeforeCursor(200, 0)?.toString() ?: ""
            val count = WordDelete.countToDelete(before)
            if (count > 0) {
                val ok = ic.deleteSurroundingText(count, 0)
                if (!ok) {
                    repeat(count) {
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                    }
                }
            } else {
                applyEdit(automaton.backspace())
            }
        } catch (t: Throwable) {
            Log.w(TAG, "단어 삭제 실패", t)
        }
    }

    // ---- 클립보드 ----

    private fun captureClipboard() {
        if (!settings.clipboardAutoCapture) return
        val cm = clipboardManager ?: return
        try {
            val clip = cm.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val item = clip.getItemAt(0) ?: return
            val text = item.coerceToText(this)?.toString() ?: return
            if (text.isBlank()) return
            val changed = clipboardRepo.addHistory(text, System.currentTimeMillis())
            if (changed && clipboardPanelOpen) refreshUi()
        } catch (e: SecurityException) {
            // 백그라운드 등 클립보드 접근이 막힌 상태에서는 다음 복사 때 다시 시도한다.
        } catch (e: Exception) {
            // 잘못된 클립 항목은 무시한다.
        }
    }

    // ---- 햅틱 ----

    private fun obtainVibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }

    private fun performKeyHaptic() {
        if (!settings.hapticEnabled) return
        val v = vibrator ?: return
        try {
            val strength = settings.hapticStrength
            val effect = VibrationEffect.createOneShot(
                strength.durationMs,
                strength.amplitude.coerceIn(1, 255),
            )
            v.vibrate(effect)
        } catch (e: Exception) {
            // 진동을 못 쓰는 기기면 조용히 넘어간다.
        }
    }

    private companion object {
        const val TAG = "DanmoumIme"
    }
}
