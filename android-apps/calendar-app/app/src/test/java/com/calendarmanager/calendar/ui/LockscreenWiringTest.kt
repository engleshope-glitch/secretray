package com.calendarmanager.calendar.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.2.20 잠금화면 배경 **배선** 검증 — 화면·ViewModel·저장소·적용기·매니페스트 소스를 직접 읽어 확인한다.
 * 판단 로직은 [com.calendarmanager.calendar.core.LockscreenTest]·[com.calendarmanager.calendar.core.LockscreenSceneTest] 가
 * 검증하고, 여기서는 화면이 그 로직을 실제로 부르는지 소스로 고정한다.
 */
class LockscreenWiringTest {

    private fun source(relative: String): String {
        val candidates = listOf(
            File(relative),
            File(System.getProperty("user.dir") ?: ".", relative),
            File(System.getProperty("user.dir") ?: ".", "app/$relative"),
            File(System.getProperty("user.dir") ?: ".", "../$relative"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("소스 파일을 찾지 못했어요: $relative (user.dir=${System.getProperty("user.dir")})")
        return file.readText()
    }

    private val settings by lazy { source("src/main/java/com/calendarmanager/calendar/ui/SettingsScreen.kt") }
    private val screen by lazy { source("src/main/java/com/calendarmanager/calendar/ui/LockscreenSettingsScreen.kt") }
    private val viewModel by lazy { source("src/main/java/com/calendarmanager/calendar/ui/CalendarViewModel.kt") }
    private val repo by lazy { source("src/main/java/com/calendarmanager/calendar/data/CalendarRepository.kt") }
    private val prefs by lazy { source("src/main/java/com/calendarmanager/calendar/data/CalendarPrefs.kt") }
    private val manager by lazy { source("src/main/java/com/calendarmanager/calendar/lockscreen/LockscreenManager.kt") }
    private val renderer by lazy { source("src/main/java/com/calendarmanager/calendar/lockscreen/LockscreenRenderer.kt") }
    private val worker by lazy { source("src/main/java/com/calendarmanager/calendar/work/LockscreenWorker.kt") }
    private val app by lazy { source("src/main/java/com/calendarmanager/calendar/CalendarApplication.kt") }
    private val manifest by lazy { source("src/main/AndroidManifest.xml") }
    private val gradle by lazy { source("build.gradle.kts") }

    @Test
    fun `설정 화면에 잠금화면 배경 입구가 있고 누르면 잠금화면 배경 화면을 연다`() {
        assertTrue(settings.contains("잠금화면 배경"))
        assertTrue(settings.contains("showLockscreen = true"))
        assertTrue(settings.contains("LockscreenSettingsScreen("))
        assertTrue(settings.contains("BackHandler { showLockscreen = false }"))
    }

    @Test
    fun `잠금화면 배경 화면은 미리보기와 지금 적용하기를 제공한다`() {
        assertTrue(screen.contains("미리보기"))
        assertTrue(screen.contains("지금 잠금화면에 적용하기"))
        assertTrue(screen.contains("viewModel.applyLockscreenNow()"))
        assertTrue(screen.contains("LockscreenRenderer.render(context, input)"))
        assertTrue(screen.contains("LockscreenScene")) // 같은 장면을 미리보기에도 쓴다
        assertTrue(screen.contains("produceState<ImageBitmap?>"))
    }

    @Test
    fun `화면에는 자동 업데이트와 카드 2 모드와 카드 4종 토글과 배경과 여백 슬라이더가 있다`() {
        assertTrue(screen.contains("자동 업데이트"))
        assertTrue(screen.contains("copy(autoUpdate = it)"))
        assertTrue(screen.contains("LockscreenMode.entries"))
        assertTrue(screen.contains("copy(mode = option)"))
        assertTrue(screen.contains("copy(showDday = it)"))
        assertTrue(screen.contains("copy(showProgress = it)"))
        assertTrue(screen.contains("copy(showWeek = it)"))
        assertTrue(screen.contains("copy(showTodos = it)"))
        assertTrue(screen.contains("LockscreenBackground.entries"))
        assertTrue(screen.contains("ActivityResultContracts.OpenDocument()"))
        assertTrue(screen.contains("takePersistableUriPermission"))
        assertTrue(screen.contains("copy(topMarginPct = it.roundToInt())"))
        assertTrue(screen.contains("copy(cardOpacityPct = it.roundToInt())"))
        assertTrue(screen.contains("Slider("))
        assertTrue(screen.contains("중요 = 📌 상단 고정한 할 일"))
    }

    @Test
    fun `적용기는 잠금화면 배경만 WallpaperManager FLAG_LOCK 으로 바꾼다`() {
        assertTrue(manifest.contains("android.permission.SET_WALLPAPER"))
        assertTrue(manager.contains("WallpaperManager.getInstance(context)"))
        assertTrue(manager.contains("isWallpaperSupported"))
        assertTrue(manager.contains("isSetWallpaperAllowed"))
        assertTrue(manager.contains("WallpaperManager.FLAG_LOCK"))
        assertTrue(manager.contains("setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)"))
        assertTrue(manager.contains("LockscreenRenderer.render(context, input)"))
        assertFalse(manager.contains("FLAG_SYSTEM"))
        assertTrue(renderer.contains("LockscreenScene.build(input)"))
        assertTrue(renderer.contains("LBackground.Photo"))
    }

    @Test
    fun `자동 업데이트는 일정 변경과 매일 0시 1분에 다시 그린다`() {
        // 일정을 고친 직후·다른 기기 변경을 받은 직후
        assertTrue(repo.contains("LockscreenManager.refreshAsync(appContext)"))
        assertTrue(repo.countOf("LockscreenManager.refreshAsync(appContext)") >= 2)
        // 설정에서 켜면 예약, 끄면 해제
        assertTrue(repo.contains("LockscreenWorker.schedule(appContext)"))
        assertTrue(repo.contains("LockscreenWorker.cancel(appContext)"))
        assertTrue(app.contains("LockscreenWorker.schedule(this)"))
        assertTrue(worker.contains("CalendarPrefs(context).lockscreenSettings.autoUpdate"))
        assertTrue(worker.contains("LockscreenManager.applyNow(context)"))
        assertTrue(worker.contains("PeriodicWorkRequestBuilder<LockscreenWorker>(1, TimeUnit.DAYS)"))
        assertTrue(worker.contains("LockscreenSchedule.initialDelayMillis"))
        // 자동 업데이트가 꺼져 있으면 refreshAsync 는 아무 일도 하지 않는다
        assertTrue(manager.contains("if (!CalendarPrefs(app).lockscreenSettings.autoUpdate) return"))
    }

    @Test
    fun `설정은 기기 저장소에만 저장하고 문서는 건드리지 않는다`() {
        assertTrue(prefs.contains("KEY_LOCKSCREEN = \"lockscreen.v1\""))
        assertTrue(prefs.contains("LockscreenSettings.decode("))
        assertTrue(viewModel.contains("fun setLockscreenSettings(settings: LockscreenSettings)"))
        assertTrue(viewModel.contains("suspend fun applyLockscreenNow()"))
        assertTrue(repo.contains("suspend fun applyLockscreenNow()"))
        // 할 일은 문서에서 읽기만 한다
        assertTrue(repo.contains("LockscreenTodos.fromDocument(docState)"))
        assertTrue(manager.contains("LockscreenTodos.fromDocument(doc)"))
    }

    @Test
    fun `버전은 1_2_20 versionCode 32 다`() {
        assertTrue(gradle.contains("versionCode = 32"))
        assertTrue(gradle.contains("versionName = \"1.2.20\""))
    }

    private fun String.countOf(needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = indexOf(needle, from)
            if (at < 0) return count
            count++
            from = at + needle.length
        }
    }
}
