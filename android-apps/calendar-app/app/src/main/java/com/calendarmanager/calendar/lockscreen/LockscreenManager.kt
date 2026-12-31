package com.calendarmanager.calendar.lockscreen

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.calendarmanager.calendar.core.Categories
import com.calendarmanager.calendar.core.Dates
import com.calendarmanager.calendar.core.Events
import com.calendarmanager.calendar.core.LockscreenInput
import com.calendarmanager.calendar.core.LockscreenTodos
import com.calendarmanager.calendar.core.Series
import com.calendarmanager.calendar.data.CalendarPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 잠금화면 배경 적용기(v1.2.20) — 지금 문서(일정·분류·할 일)와 설정으로 배경 한 장을 그려
 * `WallpaperManager.FLAG_LOCK`(잠금화면만)에 적용한다. 홈 화면 배경은 건드리지 않는다.
 *
 * - 앱을 프로세스 밖(WorkManager)에서도 써야 해서 저장소 대신 [CalendarPrefs] 의 문서를 직접 읽는다.
 * - 일정·할 일이 바뀌면 [refreshAsync] 가 0.9초 모았다가 한 번만 다시 그린다(자동 업데이트가 켜졌을 때만).
 * - 이미지 한 장을 그려 넘기는 것뿐이라 배터리·네트워크를 쓰지 않는다.
 */
object LockscreenManager {

    /** 너무 큰 화면(태블릿)에서 메모리를 아끼려 화면 폭을 이 값 이하로 줄여 그린다. */
    const val MAX_WIDTH = 2160
    private const val DEBOUNCE_MS = 900L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Job? = null

    sealed interface ApplyResult {
        data object Applied : ApplyResult
        data object Unsupported : ApplyResult
        data object NotAllowed : ApplyResult
        data class Failed(val message: String) : ApplyResult
    }

    /** 화면 전체 크기(px) — 잠금화면 배경 비율에 맞춘다. */
    fun screenSize(context: Context): Pair<Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) return bounds.width() to bounds.height()
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(dm)
        val w = if (dm.widthPixels > 0) dm.widthPixels else 1080
        val h = if (dm.heightPixels > 0) dm.heightPixels else 2400
        return w to h
    }

    /** 화면 크기를 [MAX_WIDTH] 안으로 줄인 실제 그리기 크기. */
    fun renderSize(context: Context): Pair<Int, Int> {
        val (w, h) = screenSize(context)
        if (w <= MAX_WIDTH) return w to h
        val scale = MAX_WIDTH.toFloat() / w
        return MAX_WIDTH to (h * scale).toInt().coerceAtLeast(1)
    }

    /** 지금 문서·설정으로 만들 장면의 입력. */
    fun snapshot(context: Context): LockscreenInput {
        val prefs = CalendarPrefs(context)
        val doc = prefs.loadDoc()
        val todayKey = Dates.todayKey()
        val events = Events.sort(Events.display(Series.topUp(Events.fromDocument(doc))))
        val (w, h) = renderSize(context)
        return LockscreenInput(
            todayKey = todayKey,
            events = events,
            categories = Categories.forDocument(doc),
            todos = LockscreenTodos.fromDocument(doc),
            settings = prefs.lockscreenSettings,
            width = w,
            height = h,
        )
    }

    /** 장면을 그려 잠금화면 배경으로 바로 적용한다(잠금화면만 — 홈 화면 배경은 그대로). */
    fun applyNow(context: Context, input: LockscreenInput = snapshot(context)): ApplyResult {
        val wm = try {
            WallpaperManager.getInstance(context)
        } catch (e: Exception) {
            return ApplyResult.Failed(e.message ?: "배경 관리자를 열지 못했어요")
        }
        if (!wm.isWallpaperSupported) return ApplyResult.Unsupported
        if (!wm.isSetWallpaperAllowed) return ApplyResult.NotAllowed
        return try {
            val bitmap = LockscreenRenderer.render(context, input)
            wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
            ApplyResult.Applied
        } catch (e: SecurityException) {
            ApplyResult.NotAllowed
        } catch (e: Exception) {
            ApplyResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 적용 결과를 화면에 보여 줄 한 줄로. */
    fun message(result: ApplyResult): String = when (result) {
        ApplyResult.Applied -> "잠금화면 배경을 적용했어요"
        ApplyResult.Unsupported -> "이 기기는 잠금화면 배경 바꾸기를 지원하지 않아요"
        ApplyResult.NotAllowed -> "이 기기에서 배경 변경이 허용되지 않았어요. 기기 설정의 배경화면 권한을 확인해 주세요"
        is ApplyResult.Failed -> "배경을 적용하지 못했어요: ${result.message}"
    }

    /** 자동 업데이트가 켜져 있을 때만 — 일정·할 일이 바뀌면 잠깐 모았다가 한 번 다시 그린다. */
    fun refreshAsync(context: Context) {
        val app = context.applicationContext
        if (!CalendarPrefs(app).lockscreenSettings.autoUpdate) return
        synchronized(this) {
            pending?.cancel()
            pending = scope.launch {
                delay(DEBOUNCE_MS)
                runCatching { applyNow(app) }
            }
        }
    }
}
