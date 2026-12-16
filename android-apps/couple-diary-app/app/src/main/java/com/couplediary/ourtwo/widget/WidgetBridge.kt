package com.couplediary.ourtwo.widget

import android.content.Context
import android.util.Log
import com.couplediary.ourtwo.core.json.Json
import com.couplediary.ourtwo.core.json.JsonValue
import com.couplediary.ourtwo.data.FcmRegistration

/**
 * 웹앱(브리지)이 부르는 위젯 쪽 일 — 페이지의 `couple_state` 사본을 앱 저장소에 두고 위젯을 다시 그린다.
 *
 * 무거운 일(비트맵 다시 그리기)은 웹뷰의 자바스크립트 스레드를 막지 않도록 작업 스레드에서 한다.
 */
class WidgetBridge(context: Context) {

    private val app = context.applicationContext
    private val prefs = CouplePrefs(app)

    /** 앱의 일정·분류·D-day·하트 사본 — 바뀐 경우에만 위젯(월간·D-day 모두)을 다시 그린다. */
    fun pushState(json: String?): Boolean {
        val changed = try {
            prefs.saveSnapshot(json)
        } catch (t: Throwable) {
            Log.w(TAG, "위젯 자료를 저장하지 못했어요", t)
            false
        }
        if (changed) refresh()
        return changed
    }

    /** 로그인 세션 사본 — 비우면 `↻` 는 "로그인하면 맞춰져요" 안내만 한다. */
    fun pushAuth(json: String?) {
        val text = json.orEmpty().trim()
        if (text.isEmpty() || text == "{}") {
            prefs.saveSession(null)
            return
        }
        val root = Json.parseObjectOrNull(text) ?: return
        fun str(key: String) = (root[key] as? JsonValue.Str)?.value.orEmpty()
        val token = str("access_token")
        val userId = str("user_id")
        if (token.isEmpty() || userId.isEmpty()) {
            prefs.saveSession(null)
            return
        }
        val expires = (root["expires_at"] as? JsonValue.Num)?.double?.toLong() ?: 0L
        prefs.saveSession(
            SyncSession(
                accessToken = token,
                refreshToken = str("refresh_token"),
                userId = userId,
                expiresAt = expires,
                email = str("email"),
            ),
        )
        /* v1.1.11 · 로그인했으니 이 기기의 FCM 토큰을 서버 표(fcm_tokens)에 다시 올린다. */
        if (prefs.notifyEnabled()) FcmRegistration.registerAsync(app)
    }

    fun styleJson(): String = prefs.style().toJson()

    /** 설정 카드에서 고른 모양 — 저장하고 위젯을 바로 다시 그린 뒤, 적용된 값을 돌려준다. */
    fun setStyle(json: String?): String {
        val style = WidgetStyle.parse(json)
        prefs.saveStyle(style)
        refresh()
        return style.toJson()
    }

    /** D-day 위젯 카드가 보여 줄 현재 모양(투명도·글자 크기·테마·글자색·파스텔톤·표시할 D-day). */
    fun ddayStyleJson(): String = prefs.ddayStyle().toJson()

    /** D-day 위젯 모양을 저장하고 바로 다시 그린다. */
    fun setDdayStyle(json: String?): String {
        val style = DdayStyle.parse(json)
        prefs.saveDdayStyle(style)
        refresh()
        return style.toJson()
    }

    /**
     * 설정 카드 진단 — 지금 배경화면을 어떻게 판정했는지(어두움·근거·평균 밝기).
     * 카드를 열 때마다 새로 잰다(force) — 배경화면을 바꾼 뒤 바로 확인할 수 있게.
     */
    fun wallpaperEnvJson(): String {
        val systemDark = WidgetEnv.systemDark(app)
        val probe = WidgetEnv.wallpaperProbe(app, force = true)
        return Json.encode(
            JsonValue.Obj.of(
                "known" to JsonValue.of(probe != null),
                "dark" to JsonValue.of(probe?.dark ?: systemDark),
                "source" to JsonValue.of(probe?.source ?: "none"),
                "brightness" to JsonValue.of((probe?.brightness ?: -1f).toDouble()),
                "systemDark" to JsonValue.of(systemDark),
            ),
        )
    }

    private fun refresh() {
        Thread {
            runCatching { WidgetRefresh.updateAll(app) }
                .onFailure { Log.w(TAG, "위젯을 다시 그리지 못했어요", it) }
        }.apply { name = "couple-widget-update"; isDaemon = true }.start()
    }

    companion object {
        private const val TAG = "CoupleWidgetBridge"
    }
}
