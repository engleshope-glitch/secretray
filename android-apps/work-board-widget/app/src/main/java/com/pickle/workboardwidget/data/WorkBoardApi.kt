package com.pickle.workboardwidget.data

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL

/**
 * 업무현황판 Supabase REST **읽기 전용** 클라이언트.
 *
 * `work-board/index.html` 과 같은 공개 publishable key 로 `pickle_tasks` 를 한 번 읽어 온다.
 * 쓰기(insert/update/delete)는 하지 않는다 — 기록 수정은 웹앱에서 한다.
 */
object WorkBoardApi {

    const val SUPABASE_URL = "https://zzrgjdzybrjemkorrlmj.supabase.co"
    const val API_KEY = "sb_publishable_1O-0pNy8_vOFMr51HHgxxg_qkt8d4wm"
    const val TASKS_PATH =
        "/rest/v1/pickle_tasks?select=id,title,status,owner,category,summary,priority,updated_at" +
            "&order=priority.desc,updated_at.desc"

    private const val TAG = "WorkBoardApi"

    data class Response(val code: Int, val body: String)

    /** 전체 조회 주소 — 테스트에서도 같은 문자열을 검증한다. */
    fun tasksUrl(base: String = SUPABASE_URL): String = base.trimEnd('/') + TASKS_PATH

    fun fetchTasks(): Response {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(tasksUrl()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("apikey", API_KEY)
                setRequestProperty("Authorization", "Bearer $API_KEY")
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Response(code, text)
        } catch (e: Exception) {
            Log.w(TAG, "업무현황판을 불러오지 못했어요", e)
            Response(0, "")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }
}
