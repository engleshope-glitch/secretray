package com.picklechat.app.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** `pickle_usage` 한 줄 — 피클 한 명의 일일 사용량(%). */
data class UsageRow(
    val memberId: String,
    val memberName: String,
    val pct: Int,
    val updatedBy: String,
    val updatedAt: String,
)

/** 보드의 한 칸에 실제로 보여 줄 값(최근 갱신을 고른 뒤). */
data class UsageCell(val pct: Int, val updatedAt: String, val updatedBy: String)

/**
 * 📊 사용량 보드의 규칙(순수 함수).
 *
 * 네 피클의 순서·이름은 여기서 고정한다. 값은 Supabase `pickle_usage` 표에서 읽고,
 * 표가 아직 없거나 연결이 안 되면 화면에는 `—` 를 보여 준다(위젯은 저장해 둔 마지막 값을 쓴다).
 *
 * member_id 는 단톡방 멤버 표(`pickle_chat_members.id`)와 같은 값을 쓴다.
 * 예전 이름(`main_pickle`·`mallangi`)으로 올라온 줄도 같은 칸으로 본다 — 두 줄이 있으면
 * 더 최근에 갱신된 쪽을 쓴다.
 */
object UsageBoard {

    /** 보드에 세우는 칸 하나. */
    data class Slot(val id: String, val alias: String, val name: String, val emoji: String)

    /** 화면에 보이는 순서 그대로. */
    val SLOTS: List<Slot> = listOf(
        Slot("kim_pickle", "main_pickle", "메인피클", "🤖"),
        Slot("bangul", "", "방울", "🔔"),
        Slot("sub_pickle", "", "서브피클", "🥒"),
        Slot("malang", "mallangi", "말랑이", "🍡"),
    )

    /** Supabase 표 이름. */
    const val TABLE = "pickle_usage"

    /** 읽어 올 열(용량을 줄이려고 필요한 것만). */
    const val SELECT = "member_id,member_name,usage_pct,updated_by,updated_at"

    /** 경고 기준 — 70% 부터 주황, 90% 부터 빨강. */
    const val WARN_PCT = 70
    const val DANGER_PCT = 90

    /** 값이 없을 때 화면에 쓰는 글자. */
    const val NO_VALUE = "—"

    /** Supabase 가 준 JSON 배열을 읽는다. 깨진 값·빈 값이면 빈 목록. */
    fun parseRows(raw: String?): List<UsageRow> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = try {
            JSONArray(raw)
        } catch (e: JSONException) {
            return emptyList()
        }
        val rows = ArrayList<UsageRow>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val row = rowOf(obj) ?: continue
            rows += row
        }
        return rows
    }

    /** JSON 객체 하나 → 줄. 아이디가 비었으면 건너뛴다(빈 값은 쓰지 않는다). */
    private fun rowOf(obj: JSONObject): UsageRow? {
        val id = obj.optString("member_id", "").trim()
        if (id.isEmpty()) return null
        return UsageRow(
            memberId = id,
            memberName = obj.optString("member_name", id).trim().ifEmpty { id },
            pct = clampPct(obj.optInt("usage_pct", 0)),
            updatedBy = obj.optString("updated_by", "").trim(),
            updatedAt = obj.optString("updated_at", "").trim(),
        )
    }

    /** 0~100 밖의 값은 잘라 낸다(표에 check 제약이 있지만 화면은 한 번 더 막는다). */
    fun clampPct(pct: Int): Int = pct.coerceIn(0, 100)

    /**
     * 칸 순서대로 % 목록을 만든다. 값이 없는 칸은 null.
     *
     * 같은 칸에 정식 아이디·예전 아이디 두 줄이 있으면 `updated_at` 이 더 늦은 쪽을 쓴다.
     */
    fun merge(rows: List<UsageRow>, slots: List<Slot> = SLOTS): List<Int?> =
        cells(rows, slots).map { it?.pct }

    /** [merge] 와 같지만, 화면에 "언제 적었는지"까지 보여 주도록 갱신 시각도 같이 준다. */
    fun cells(rows: List<UsageRow>, slots: List<Slot> = SLOTS): List<UsageCell?> {
        return slots.map { slot ->
            val byId = best(rows.filter { it.memberId == slot.id })
            val byAlias = if (slot.alias.isEmpty()) null else best(rows.filter { it.memberId == slot.alias })
            val pick = when {
                byId == null -> byAlias
                byAlias == null -> byId
                else -> if (newer(byAlias, byId)) byAlias else byId
            }
            pick?.let { UsageCell(clampPct(it.pct), it.updatedAt, it.updatedBy) }
        }
    }

    private fun best(rows: List<UsageRow>): UsageRow? = rows.maxByOrNull { isoMillis(it.updatedAt) }

    private fun newer(a: UsageRow, b: UsageRow): Boolean = isoMillis(a.updatedAt) > isoMillis(b.updatedAt)

    /** ISO 시각을 밀리초로. 못 읽으면 0(아주 오래된 값으로 본다). */
    private fun isoMillis(iso: String): Long =
        parseIso(iso)?.toInstant()?.toEpochMilli() ?: 0L

    private fun parseIso(iso: String?): OffsetDateTime? {
        if (iso.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(iso)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /** `65%` · 값이 없으면 `—`. */
    fun pctLabel(pct: Int?): String = if (pct == null) NO_VALUE else "${clampPct(pct)}%"

    /** 동그란 링에서 12시 방향부터 시계 방향으로 칠할 각도(0~360). 값이 없으면 0. */
    fun sweepDegrees(pct: Int?): Float = 360f * (clampPct(pct ?: 0) / 100f)

    /** 0 = 보통, 1 = 70% 이상(주황), 2 = 90% 이상(빨강). 값이 없으면 0. */
    fun level(pct: Int?): Int = when {
        pct == null -> 0
        pct >= DANGER_PCT -> 2
        pct >= WARN_PCT -> 1
        else -> 0
    }

    /**
     * 마지막 갱신을 짧게: `방금` · `12분 전` · `3시간 전` · `2일 전`.
     * 7일이 넘으면 날짜(`12/16`)로 적는다. 읽을 수 없는 값이면 빈 글자.
     */
    fun agoLabel(iso: String?, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = parseIso(iso) ?: return ""
        val millis = at.toInstant().toEpochMilli()
        val minutes = (nowMillis - millis).coerceAtLeast(0L) / 60_000L
        if (minutes < 60L * 24L * 7L) return agoLabelMillis(millis, nowMillis)
        val d = at.atZoneSameInstant(zone)
        return "${d.monthValue}/${d.dayOfMonth}"
    }

    /** 같은 규칙을 밀리초로 — 위젯은 읽은 시각을 밀리초로 들고 있다. */
    fun agoLabelMillis(millis: Long, nowMillis: Long): String {
        val minutes = (nowMillis - millis).coerceAtLeast(0L) / 60_000L
        return when {
            millis <= 0L -> ""
            minutes < 1L -> "방금"
            minutes < 60L -> "${minutes}분 전"
            minutes < 60L * 24L -> "${minutes / 60L}시간 전"
            else -> "${minutes / (60L * 24L)}일 전"
        }
    }

    /** 마지막 갱신 시각 그대로: `18:31 갱신`. 읽을 수 없으면 빈 글자. */
    fun updatedLabel(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = parseIso(iso) ?: return ""
        val t = at.atZoneSameInstant(zone)
        return "%02d:%02d 갱신".format(t.hour, t.minute)
    }
}
