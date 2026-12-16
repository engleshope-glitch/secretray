package com.picklechat.app.widget

import android.content.Context
import com.picklechat.app.alarm.AlertPrefs
import com.picklechat.app.core.AlertApi
import com.picklechat.app.core.UsageBoard
import org.json.JSONArray
import org.json.JSONObject

/**
 * 위젯이 마지막으로 읽은 사용량을 기기에 저장한다.
 *
 * 위젯은 홈 화면에 떠 있는 동안 여러 번 다시 그려진다(홈 화면 재시작·크기 변경·주기 갱신).
 * 그때마다 서버를 부르지 않도록 **마지막 결과**를 저장해 두고 먼저 그린 뒤, 백그라운드에서
 * 새 값을 읽어 다시 그린다. 그래서 인터넷이 끊겨도 지난 값이 그대로 보인다.
 */
class UsageCache(context: Context) {

    private val appContext = context.applicationContext

    private val prefs = appContext.getSharedPreferences("pickle_usage_widget", Context.MODE_PRIVATE)

    /** 서버에서 읽은 결과를 저장한다. */
    fun save(fetch: UsageFetch) {
        prefs.edit()
            .putString(KEY_STATUS, fetch.status.name)
            .putString(KEY_ROWS, toJson(fetch.rows))
            .putLong(KEY_AT, fetch.fetchedAt)
            .apply()
    }

    /** 저장한 값을 읽는다. 아직 한 번도 못 읽었으면 null. */
    fun load(): UsageFetch? {
        val name = prefs.getString(KEY_STATUS, null) ?: return null
        val status = runCatching { UsageStatus.valueOf(name) }.getOrNull() ?: return null
        val rows = if (status == UsageStatus.OK) {
            UsageBoard.parseRows(prefs.getString(KEY_ROWS, null))
        } else {
            emptyList()
        }
        return UsageFetch(status, rows, prefs.getLong(KEY_AT, 0L))
    }

    /** 위젯이 쓰는 접속 정보 — 웹앱이 알려 준 값, 없으면 앱에 적어 둔 기본값. */
    fun api(): AlertApi = AlertPrefs(appContext).api() ?: DEFAULT_API

    /** 줄 목록을 JSON 으로(저장용). 표에서 받은 모양 그대로 다시 적는다. */
    private fun toJson(rows: List<com.picklechat.app.core.UsageRow>): String {
        val arr = JSONArray()
        rows.forEach { row ->
            arr.put(
                JSONObject()
                    .put("member_id", row.memberId)
                    .put("member_name", row.memberName)
                    .put("usage_pct", row.pct)
                    .put("updated_by", row.updatedBy)
                    .put("updated_at", row.updatedAt),
            )
        }
        return arr.toString()
    }

    companion object {
        /** 웹앱을 아직 열지 않았을 때 쓰는 값(웹앱·저장소에 이미 공개된 공개 키). */
        val DEFAULT_API = AlertApi(
            "https://zzrgjdzybrjemkorrlmj.supabase.co",
            "sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm",
        )

        private const val KEY_STATUS = "status"
        private const val KEY_ROWS = "rows"
        private const val KEY_AT = "fetched_at"
    }
}
