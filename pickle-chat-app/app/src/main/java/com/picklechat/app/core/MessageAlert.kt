package com.picklechat.app.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 알림에 필요한 만큼만 담은 메시지 한 줄. */
data class ChatMessage(val id: Long, val sender: String, val content: String)

/**
 * 새 메시지 알림의 제목·본문을 만드는 규칙.
 *
 * 알림은 잠금 화면에도 뜨므로 본문은 한 줄로 눌러 담고 길면 자른다.
 * 순수 함수라 단위 테스트로 문구를 고정해 둔다.
 */
object MessageAlert {

    /** 알림 제목 앞머리 — 방 이름. */
    const val ROOM = "🥒 피클 단톡방"

    /** 본문에 넣는 본문 최대 글자 수. */
    const val MAX_TEXT = 140

    /** 알림 제목: 1개면 '새 메시지', 여러 개면 '새 메시지 N개'. */
    fun title(count: Int): String =
        if (count <= 1) "$ROOM · 새 메시지" else "$ROOM · 새 메시지 ${count}개"

    /**
     * 알림 본문: 가장 최근 글 한 줄 + 남은 개수.
     * 예) `방울: 확인했습니다 · 외 2개`
     */
    fun body(messages: List<ChatMessage>): String {
        if (messages.isEmpty()) return ""
        val last = messages.maxByOrNull { it.id } ?: return ""
        val who = last.sender.trim().ifEmpty { "새 글" }
        val text = clean(last.content).ifEmpty { "새 메시지가 도착했어요" }
        val more = messages.size - 1
        return if (more > 0) "$who: $text · 외 ${more}개" else "$who: $text"
    }

    /** 줄바꿈·연속 공백을 한 칸으로 눌러 한 줄로 만들고, 길면 자른다. */
    fun clean(text: String): String {
        val flat = text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
        val one = flat.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
        if (one.length <= MAX_TEXT) return one
        return one.take(MAX_TEXT - 1).trimEnd() + "…"
    }

    /**
     * Supabase 가 준 JSON 배열(`[{"id":19,"sender_name":"방울","content":"…"}]`)을 읽는다.
     * 형식이 깨졌거나 id 가 없는 줄은 건너뛴다(알림 하나 때문에 점검 전체가 실패하지 않게).
     */
    fun parseRows(json: String?): List<ChatMessage> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = try {
            JSONArray(json)
        } catch (e: JSONException) {
            return emptyList()
        }
        val out = ArrayList<ChatMessage>(arr.length())
        for (i in 0 until arr.length()) {
            val row: JSONObject = arr.optJSONObject(i) ?: continue
            val id = row.optLong("id", 0L)
            if (id <= 0L) continue
            out += ChatMessage(
                id = id,
                sender = row.optString("sender_name", ""),
                content = row.optString("content", ""),
            )
        }
        out.sortBy { it.id }
        return out
    }
}
