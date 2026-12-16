package com.couplediary.ourtwo.data

import android.content.Context
import android.util.Log
import com.couplediary.ourtwo.notify.PushLogic
import com.couplediary.ourtwo.widget.CouplePrefs
import com.couplediary.ourtwo.widget.SyncSession
import com.couplediary.ourtwo.widget.WidgetSync
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.couplediary.ourtwo.core.json.Json
import com.couplediary.ourtwo.core.json.JsonValue
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * 이 기기의 FCM 토큰을 Supabase `fcm_tokens` 표에 올린다(v1.1.11).
 *
 * - 앱을 열 때 · 웹앱이 공유한 로그인 세션이 갱신될 때 · 새 토큰이 발급될 때 · 알림을 켤 때 부른다.
 * - 서버(Edge Function)는 이 표에서 **발신 기기를 뺀** 토큰으로 푸시를 보낸다.
 * - 알림을 **끄면** 그 줄을 `enabled=false` 로 내려 푸시가 오지 않게 한다.
 * - `google-services.json` 이 없어 Firebase 가 초기화되지 않았으면 조용히 건너뛴다(앱은 정상 동작).
 */
object FcmRegistration {

    private const val TAG = "CoupleFcm"
    private const val BASE = "https://ltksbnrgvqwjfqdrcmjf.supabase.co"
    private const val API_KEY = "sb_publishable_CvFOMw5IfEZlugx9m92rAA__AdEF3WC"

    enum class Status { OK, NOT_LOGGED_IN, NO_FIREBASE, NO_TOKEN, DISABLED, UNAUTHORIZED, OFFLINE, ERROR }

    data class Result(val status: Status, val message: String)

    /** 화면(자바스크립트 스레드)을 막지 않게 작업 스레드에서 등록한다. */
    fun registerAsync(context: Context) {
        val app = context.applicationContext
        Thread { runCatching { register(app) }.onFailure { Log.w(TAG, "토큰 등록 실패", it) } }
            .apply { name = "couple-fcm-register"; isDaemon = true }
            .start()
    }

    /** 알림을 끄면 그 기기 줄을 enabled=false 로 내린다. */
    fun setEnabledAsync(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        Thread {
            runCatching {
                val prefs = CouplePrefs(app)
                prefs.setNotifyEnabled(enabled)
                val session = WidgetSync.session(app) ?: return@runCatching
                val payload = if (enabled) {
                    val token = firebaseToken(app) ?: return@runCatching
                    FcmTokens.upsertBody(
                        appId = PushLogic.APP_ID,
                        userId = session.userId,
                        deviceId = prefs.deviceId(),
                        deviceName = prefs.deviceName(),
                        token = token,
                        enabled = true,
                    ) to FcmTokens.upsertUrl(BASE)
                } else {
                    FcmTokens.enabledBody(false) to FcmTokens.deviceUrl(BASE, PushLogic.APP_ID, prefs.deviceId())
                }
                if (!enabled) {
                    request(url = payload.second, method = "PATCH", token = session.accessToken, body = payload.first)
                } else {
                    request(url = payload.second, method = "POST", token = session.accessToken, body = payload.first)
                }
            }.onFailure { Log.w(TAG, "알림 설정을 서버에 반영하지 못했어요", it) }
        }.apply { name = "couple-fcm-toggle"; isDaemon = true }.start()
    }

    /** 토큰을 받아 표에 올린다(같은 app_id·device_id 줄을 덮어쓴다). */
    fun register(context: Context): Result {
        val prefs = CouplePrefs(context)
        if (!prefs.notifyEnabled()) return Result(Status.DISABLED, "알림이 꺼져 있어요")
        val session = WidgetSync.session(context)
            ?: return Result(Status.NOT_LOGGED_IN, "로그인하면 알림을 받을 수 있어요")
        val token = firebaseToken(context)
            ?: return Result(Status.NO_TOKEN, "이 기기에서 푸시를 준비하지 못했어요")
        prefs.saveFcmToken(token)

        val body = FcmTokens.upsertBody(
            appId = PushLogic.APP_ID,
            userId = session.userId,
            deviceId = prefs.deviceId(),
            deviceName = prefs.deviceName(),
            token = token,
            enabled = true,
        )
        var response = request(FcmTokens.upsertUrl(BASE), "POST", session.accessToken, body)
        if (response.code == 401) {
            val refreshed = WidgetSync.session(context)
            if (refreshed != null && refreshed.accessToken != session.accessToken) {
                response = request(FcmTokens.upsertUrl(BASE), "POST", refreshed.accessToken, body)
            }
        }
        return when (response.code) {
            in 200..299 -> Result(Status.OK, "알림을 준비했어요")
            401, 403 -> Result(Status.UNAUTHORIZED, "로그인이 만료됐어요")
            0 -> Result(Status.OFFLINE, "인터넷 연결을 확인해 주세요")
            else -> Result(Status.ERROR, "토큰을 올리지 못했어요 (${response.code})")
        }
    }

    private fun firebaseToken(context: Context): String? {
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                Log.i(TAG, "google-services.json 이 없어 Firebase 가 초기화되지 않았어요")
                return null
            }
            val task = FirebaseMessaging.getInstance().token
            Tasks.await(task, 20, TimeUnit.SECONDS)?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            Log.w(TAG, "FCM 토큰을 받지 못했어요", t)
            null
        }
    }

    private data class Response(val code: Int, val body: String)

    private fun request(url: String, method: String, token: String, body: String): Response {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("apikey", API_KEY)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
                if (token.isNotEmpty()) setRequestProperty("Authorization", "Bearer $token")
                doOutput = true
            }
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Response(code, text)
        } catch (e: Exception) {
            Log.w(TAG, "서버에 닿지 못했어요", e)
            Response(0, "")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }
}

/** 네트워크 없이 검증하는 부분 — 주소·본문 모양. */
object FcmTokens {

    const val TABLE = "fcm_tokens"

    /** `.../rest/v1/fcm_tokens?on_conflict=app_id,device_id` */
    fun upsertUrl(base: String): String =
        base.trimEnd('/') + "/rest/v1/" + TABLE + "?on_conflict=app_id,device_id"

    /** `.../rest/v1/fcm_tokens?app_id=eq.<id>&device_id=eq.<id>` (끄기용) */
    fun deviceUrl(base: String, appId: String, deviceId: String): String =
        base.trimEnd('/') + "/rest/v1/" + TABLE +
            "?app_id=eq." + java.net.URLEncoder.encode(appId, "UTF-8") +
            "&device_id=eq." + java.net.URLEncoder.encode(deviceId, "UTF-8")

    fun upsertBody(
        appId: String,
        userId: String,
        deviceId: String,
        deviceName: String,
        token: String,
        enabled: Boolean,
    ): String = Json.encode(
        JsonValue.Obj.of(
            "app_id" to JsonValue.of(appId),
            "user_id" to JsonValue.of(userId),
            "device_id" to JsonValue.of(deviceId),
            "device_name" to JsonValue.of(deviceName),
            "platform" to JsonValue.of("android"),
            "fcm_token" to JsonValue.of(token),
            "enabled" to JsonValue.of(enabled),
        ),
    )

    fun enabledBody(enabled: Boolean): String =
        Json.encode(JsonValue.Obj.of("enabled" to JsonValue.of(enabled)))
}
