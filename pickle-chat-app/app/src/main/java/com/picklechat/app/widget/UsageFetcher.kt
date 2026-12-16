package com.picklechat.app.widget

import com.picklechat.app.core.AlertApi
import com.picklechat.app.core.HttpGet
import com.picklechat.app.core.UsageBoard
import com.picklechat.app.core.UsageRow

/** 사용량을 읽어 온 결과의 종류. */
enum class UsageStatus {
    /** 읽었다 — rows 가 채워져 있다. */
    OK,

    /** Supabase 에 `pickle_usage` 표가 아직 없다(404). SQL 을 실행하면 된다. */
    MISSING,

    /** 표는 있지만 권한(RLS·GRANT)이 막혀 있다(401·403). */
    AUTH,

    /** 인터넷이 없거나 서버에 닿지 않았다(code 0). */
    OFFLINE,

    /** 그 밖의 오류(5xx 등). */
    FAILED,
}

/** 사용량 읽기 한 번의 결과. */
data class UsageFetch(
    val status: UsageStatus,
    val rows: List<UsageRow> = emptyList(),
    val fetchedAt: Long = 0L,
)

/**
 * 홈 화면 위젯이 Supabase `pickle_usage` 를 한 번 읽는다.
 *
 * - 주소·공개 키는 웹앱이 알려 준 값([AlertApi], `AlertPrefs.api()`)을 그대로 쓴다
 *   (앱에 적어 둔 기본값은 웹앱을 아직 한 번도 열지 않았을 때만 쓴다).
 * - HTTP 는 [HttpGet] 으로 주입받는다 — 단위 테스트에서 진짜 서버 없이 상태 분기를 고정한다.
 * - 표가 없는 404 는 "SQL 실행 대기 중"으로 구분해 화면에 그대로 알린다.
 */
class UsageFetcher(private val http: HttpGet) {

    fun fetch(api: AlertApi?, now: Long = System.currentTimeMillis()): UsageFetch {
        if (api == null || api.url.isBlank() || api.key.isBlank()) {
            return UsageFetch(UsageStatus.OFFLINE, fetchedAt = now)
        }
        val base = api.url.trim().trimEnd('/')
        val url = "$base/rest/v1/${UsageBoard.TABLE}?select=${UsageBoard.SELECT}"
        val res = http.get(url, api.key)
        return when (res.code) {
            200 -> {
                val rows = UsageBoard.parseRows(res.body)
                UsageFetch(UsageStatus.OK, rows, now)
            }
            401, 403 -> UsageFetch(UsageStatus.AUTH, fetchedAt = now)
            404 -> UsageFetch(UsageStatus.MISSING, fetchedAt = now)
            0 -> UsageFetch(UsageStatus.OFFLINE, fetchedAt = now)
            else -> UsageFetch(UsageStatus.FAILED, fetchedAt = now)
        }
    }
}
