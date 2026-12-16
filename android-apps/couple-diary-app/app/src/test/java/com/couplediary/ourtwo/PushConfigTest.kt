package com.couplediary.ourtwo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.1.11 · 상대방 업데이트 **실시간 푸시(FCM)** 구성이 소스에 제대로 들어갔는지 확인한다.
 *
 *  - 앱: FCM 서비스·알림 권한·기본 채널, Firebase Gradle 설정(google-services.json 이 있을 때만)
 *  - 서버: `fcm_tokens` SQL 과 Edge Function `send-fcm-push`(발신 기기 제외)
 *  - 웹: 저장 뒤 함수 호출(실패해도 저장은 유지)
 */
class PushConfigTest {

    private fun root(): File {
        val candidates = listOf(
            File("src/main"),
            File("app/src/main"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("app/src/main 을 찾지 못했어요: " + File(".").absolutePath)
    }

    private fun deliverable(name: String): File? {
        val candidates = listOf(
            File("../../couple-diary/$name"),
            File("../couple-diary/$name"),
            File("/workspace/deliverables/couple-diary/$name"),
        )
        return candidates.firstOrNull { it.isFile }
    }

    /** 테스트는 `app/` 에서 돌기도 하고 `app/src/main` 에서 돌기도 한다 — 둘 다 찾는다. */
    private fun appGradle(): String {
        val candidates = listOf(
            File("build.gradle.kts"),
            File("../build.gradle.kts"),
            File("app/build.gradle.kts"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: throw AssertionError("build.gradle.kts 를 찾지 못했어요: " + File(".").absolutePath)
        return file.readText()
    }

    @Test
    fun `매니페스트에 FCM 서비스와 알림 권한이 있다`() {
        val m = File(root(), "AndroidManifest.xml").readText()
        assertTrue("알림 권한", m.contains("android.permission.POST_NOTIFICATIONS"))
        assertTrue("FCM 서비스", m.contains(".notify.UpdateMessagingService"))
        assertTrue("메시지 이벤트", m.contains("com.google.firebase.MESSAGING_EVENT"))
        assertTrue("기본 채널", m.contains("com.google.firebase.messaging.default_notification_channel_id"))
        assertTrue("기본 아이콘", m.contains("com.google.firebase.messaging.default_notification_icon"))
    }

    @Test
    fun `Gradle 은 google-services_json 이 있을 때만 Firebase 플러그인을 켠다`() {
        val text = appGradle()
        assertTrue("firebase-messaging", text.contains("firebase-messaging"))
        assertTrue("firebase BOM", text.contains("firebase-bom"))
        assertTrue("google-services.json 존재할 때만 플러그인", text.contains("google-services.json"))
        assertTrue("조건부 apply", text.contains("apply(plugin = \"com.google.gms.google-services\")"))
    }

    @Test
    fun `푸시 서비스는 내 기기 변경을 걸러 낸다`() {
        val service = File(root(), "java/com/couplediary/ourtwo/notify/UpdateMessagingService.kt").readText()
        assertTrue("FCM 서비스 상속", service.contains("FirebaseMessagingService()"))
        assertTrue("새 토큰 저장", service.contains("onNewToken"))
        assertTrue("내 기기 제외 판단", service.contains("PushLogic.shouldShow"))
        assertTrue("알림 그림", service.contains("UpdatePush.show"))
        val push = File(root(), "java/com/couplediary/ourtwo/notify/UpdatePush.kt").readText()
        assertTrue("알림 권한 검사", push.contains("POST_NOTIFICATIONS"))
        assertTrue("앱 열기", push.contains("MainActivity::class.java"))
    }

    @Test
    fun `WorkManager 주기 폴링은 쓰지 않는다`() {
        val files = listOf(
            File(root(), "java/com/couplediary/ourtwo"),
        )
        var found = false
        files.forEach { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
                if (f.readText().contains("androidx.work") || f.readText().contains("PeriodicWorkRequest")) found = true
            }
        }
        assertFalse("15분 주기 폴링 코드 없음", found)
        val text = appGradle()
        assertFalse("work-runtime 의존성 없음", text.contains("androidx.work"))
    }

    @Test
    fun `fcm_tokens SQL 에 RLS 와 GRANT 가 있다`() {
        val sql = deliverable("fcm-tokens.sql")?.readText() ?: return
        assertTrue("표", sql.contains("create table if not exists public.fcm_tokens"))
        assertTrue("device_id", sql.contains("device_id"))
        assertTrue("app_id", sql.contains("app_id"))
        assertTrue("enabled", sql.contains("enabled"))
        assertTrue("RLS", sql.contains("enable row level security"))
        assertTrue("정책", sql.contains("create policy fcm_tokens_select"))
        assertTrue("GRANT authenticated", sql.contains("grant select, insert, update, delete on public.fcm_tokens to authenticated"))
        assertTrue("기기별 한 줄", sql.contains("unique (app_id, device_id)"))
    }

    @Test
    fun `Edge Function 은 발신 기기를 빼고 FCM 으로 보낸다`() {
        val fn = deliverable("supabase/functions/send-fcm-push/index.ts")?.readText() ?: return
        assertTrue("FCM v1", fn.contains("fcm.googleapis.com/v1/projects/"))
        assertTrue("서비스 계정 Secret", fn.contains("FCM_SERVICE_ACCOUNT"))
        assertTrue("발신 기기 제외", fn.contains(".neq(\"device_id\", senderDevice"))
        assertTrue("enabled 만", fn.contains(".eq(\"enabled\", true)"))
        assertTrue("죽은 토큰 정리", fn.contains("UNREGISTERED"))
        assertTrue("웹 CORS", fn.contains("Access-Control-Allow-Origin"))
    }

    @Test
    fun `웹앱은 저장 뒤 조용히 함수를 부른다`() {
        val assets = File(root(), "assets/www/index.html").readText()
        assertTrue("함수 경로", assets.contains("/functions/v1/send-fcm-push"))
        assertTrue("발신 device_id", assets.contains("device_id:"))
        assertTrue("기기 ID 저장 키", assets.contains("jinhyun.couple.device.v1"))
        assertTrue("변경 요약", assets.contains("changeSummary"))
        // 저장이 실패하지 않게 try/catch 안에서 보낸다.
        assertTrue("조용한 호출", assets.contains("authedFetch(NOTIFY_PATH"))
    }
}
