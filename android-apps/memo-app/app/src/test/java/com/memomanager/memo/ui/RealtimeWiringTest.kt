package com.memomanager.memo.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.1.1 실시간(WebSocket) **배선** 검증 — 화면·저장소 소스를 직접 읽어 고정한다.
 *
 * 단위 테스트는 Compose 화면을 띄울 수 없으므로, 프로토콜·소켓은
 * [com.memomanager.memo.data.RealtimeProtocolTest] ·
 * [com.memomanager.memo.data.RealtimeClientTest] 가 검증하고,
 * **앱이 그것을 실제로 켜고 끄는지**는 여기서 확인한다.
 *
 * 되돌아가면 안 되는 것
 *  - 화면이 보이는 동안(STARTED) 구독을 열고, 벗어나면 닫는다(배터리).
 *  - 15초 폴링은 **그대로** 남는다(실시간이 끊겨도 동기화가 멈추지 않게).
 *  - 30분 위젯 동기화(WidgetSyncWorker)도 그대로 백업으로 남는다.
 *  - 올리기 지연은 300ms — 실시간으로 당기는 만큼 올리는 쪽도 빨라야 한다.
 *  - 설정에 실시간 연결 상태가 보인다.
 */
class RealtimeWiringTest {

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

    private val memoApp by lazy { source("src/main/java/com/memomanager/memo/ui/MemoApp.kt") }
    private val settings by lazy { source("src/main/java/com/memomanager/memo/ui/SettingsScreen.kt") }
    private val repository by lazy { source("src/main/java/com/memomanager/memo/data/MemoRepository.kt") }
    private val viewModel by lazy { source("src/main/java/com/memomanager/memo/ui/MemoViewModel.kt") }

    @Test
    fun `화면이_보이는_동안_실시간을_켜고_벗어나면_끈다`() {
        val started = memoApp.indexOf("repeatOnLifecycle(Lifecycle.State.STARTED)")
        assertTrue("STARTED 구간이 있어야 한다", started >= 0)
        val start = memoApp.indexOf("viewModel.startRealtime()", started)
        val stop = memoApp.indexOf("viewModel.stopRealtime()", started)
        assertTrue("STARTED 안에서 startRealtime 을 불러야 한다", start > started)
        assertTrue("벗어날 때 stopRealtime 으로 닫아야 한다", stop > start)
        assertTrue("stopRealtime 은 finally 안에 있어야 한다", memoApp.substring(start, stop).contains("finally"))
    }

    @Test
    fun `15초_폴링과_30분_위젯_동기화는_백업으로_그대로_남는다`() {
        assertTrue(memoApp.contains("viewModel.autoSync()"))
        assertTrue(memoApp.contains("delay(15_000)"))
        // 30분 위젯 주기 작업은 위젯 동기화 스케줄러가 그대로 맡는다.
        assertTrue(repository.contains("widgetSync"))
    }

    @Test
    fun `올리기_지연은_300ms`() {
        assertTrue(
            "PUSH_DELAY_MS 는 300ms 여야 한다",
            repository.contains("const val PUSH_DELAY_MS = 300L"),
        )
    }

    @Test
    fun `저장소는_클라우드와_같은_표를_구독한다`() {
        assertTrue(repository.contains("api.tableName"))
        assertTrue(repository.contains("api.realtimeSocketUrl(token)"))
        assertTrue(repository.contains("RealtimeProtocol.Message.Change"))
    }

    @Test
    fun `실시간_알림은_한번만_당기고_내가_올린_메아리는_거른다`() {
        assertTrue(repository.contains("REALTIME_COALESCE_MS"))
        assertTrue(repository.contains("RealtimeProtocol.shouldPull("))
    }

    @Test
    fun `로그인하면_실시간을_다시_켜고_로그아웃하면_닫는다`() {
        // 로그인(adoptSession) 끝에서 켜고, 로그아웃(signOutInternal) 끝에서 닫는다.
        assertTrue(
            repository.contains("widgetSync.onSignedIn()\n        // 화면이 보이는 중이면 실시간 구독도 다시 연다(로그아웃 때 닫았던 것).\n        ensureRealtimeJob()"),
        )
        assertTrue(
            repository.contains("cancelRealtimeJob()\n        _realtime.value = RealtimeState()"),
        )
    }

    @Test
    fun `설정에_실시간_연결_상태가_보인다`() {
        assertTrue(settings.contains("InfoRow(\"실시간 연결\", realtime.label)"))
    }

    @Test
    fun `뷰모델이_실시간_상태와_켜기_끄기를_넘긴다`() {
        assertTrue(viewModel.contains("val realtime: StateFlow<RealtimeState> = repo.realtime"))
        assertTrue(viewModel.contains("fun startRealtime() = repo.startRealtime()"))
        assertTrue(viewModel.contains("fun stopRealtime() = repo.stopRealtime()"))
    }
}
