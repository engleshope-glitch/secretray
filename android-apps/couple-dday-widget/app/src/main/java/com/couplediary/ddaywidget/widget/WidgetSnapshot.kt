package com.couplediary.ddaywidget.widget

import com.couplediary.ddaywidget.core.json.Json
import com.couplediary.ddaywidget.core.json.JsonValue

/** 분류 한 가지 — 웹앱 `state.cats` 의 `key/label/emoji/color`. */
data class WidgetCat(
    val key: String,
    val label: String,
    val emoji: String,
    val color: String,
)

/** 일정 한 가지 — 위젯에 필요한 값만 남긴다(`memo`·`who` 는 쓰지 않는다). */
data class WidgetEvent(
    val id: String,
    val date: String,
    val end: String,
    val time: String,
    val title: String,
    val cat: String,
) {
    /** 여러 날에 걸친 일정인가 — 웹앱은 `end > date` 일 때만 연속 막대로 그린다. */
    val isSpan: Boolean get() = end.isNotEmpty() && end > date
}

/** D-day 한 가지. [mode] 는 `until`/`since`, [repeat] 은 `none`/`yearly`, [pinned] 은 📌 고정. */
data class WidgetDday(
    val id: String,
    val date: String,
    val mode: String,
    val repeat: String,
    val label: String,
    val emoji: String,
    val pinned: Boolean = false,
) {
    fun matches(day: String): Boolean {
        if (date == day) return true
        if (repeat != "yearly") return false
        // 매년 반복 — 월·일이 같으면 그해의 그날도 D-day 다(웹앱과 같은 규칙).
        return date.length == 10 && day.length == 10 &&
            date.substring(5) == day.substring(5)
    }
}

/** 날짜별 하트 수. 웹앱 저장값은 0~99 로 자른다. */
data class WidgetHeart(val pink: Int, val red: Int) {
    val total: Int get() = pink + red
}

/**
 * 위젯이 그릴 자료 한 벌 — 웹앱 `couple_state`(localStorage `jinhyun.couple.v1`)에서
 * 일정·분류·D-day·하트만 뽑아 둔 **작은 사본**이다.
 *
 * 위젯은 WebView 의 localStorage 를 직접 읽을 수 없어서, 브리지가 이 모양으로 앱 저장소에
 * 밀어 준다. 서버(`couple_state`)에서 새로 받아 올 때도 같은 [parse] 를 쓴다.
 * 모르는 키·깨진 값은 버리고 읽을 수 있는 것만 남긴다(웹앱의 `normalizeData` 와 같은 태도).
 */
data class WidgetSnapshot(
    val cats: List<WidgetCat>,
    val events: List<WidgetEvent>,
    val ddays: List<WidgetDday>,
    val hearts: Map<String, WidgetHeart>,
    val updatedAt: String,
    val savedAt: String,
) {

    val isEmpty: Boolean
        get() = events.isEmpty() && ddays.isEmpty() && hearts.isEmpty()

    /** 분류를 찾고, 없으면 기본 `기타` 색을 쓴다. */
    fun cat(key: String): WidgetCat? = cats.firstOrNull { it.key == key }

    fun toJson(): String = Json.encode(
        JsonValue.Obj.of(
            "v" to JsonValue.of(FORMAT_VERSION),
            "savedAt" to JsonValue.of(savedAt),
            "updatedAt" to JsonValue.of(updatedAt),
            "cats" to JsonValue.Arr().also { arr ->
                for (c in cats) {
                    arr.add(
                        JsonValue.Obj.of(
                            "key" to JsonValue.of(c.key),
                            "label" to JsonValue.of(c.label),
                            "emoji" to JsonValue.of(c.emoji),
                            "color" to JsonValue.of(c.color),
                        ),
                    )
                }
            },
            "events" to JsonValue.Arr().also { arr ->
                for (e in events) {
                    arr.add(
                        JsonValue.Obj.of(
                            "id" to JsonValue.of(e.id),
                            "date" to JsonValue.of(e.date),
                            "end" to JsonValue.of(e.end),
                            "time" to JsonValue.of(e.time),
                            "title" to JsonValue.of(e.title),
                            "cat" to JsonValue.of(e.cat),
                        ),
                    )
                }
            },
            "ddays" to JsonValue.Arr().also { arr ->
                for (d in ddays) {
                    arr.add(
                        JsonValue.Obj.of(
                            "id" to JsonValue.of(d.id),
                            "date" to JsonValue.of(d.date),
                            "mode" to JsonValue.of(d.mode),
                            "repeat" to JsonValue.of(d.repeat),
                            "label" to JsonValue.of(d.label),
                            "emoji" to JsonValue.of(d.emoji),
                            "pinned" to JsonValue.of(d.pinned),
                        ),
                    )
                }
            },
            "hearts" to JsonValue.Obj().also { obj ->
                for ((day, h) in hearts) {
                    obj.put(
                        day,
                        JsonValue.Obj.of(
                            "pink" to JsonValue.of(h.pink),
                            "red" to JsonValue.of(h.red),
                        ),
                    )
                }
            },
        ),
    )

    companion object {

        const val FORMAT_VERSION = 1

        /** 웹앱 기본 분류 — 저장값에 분류가 없을 때만 쓴다. */
        val DEFAULT_CATS = listOf(
            WidgetCat("date", "데이트", "💑", "#f4a3b6"),
            WidgetCat("kids", "아이들", "👶", "#f3c877"),
            WidgetCat("trip", "여행", "✈️", "#8fd2bd"),
            WidgetCat("anniv", "기념일", "🎂", "#b9a5e8"),
            WidgetCat("etc", "기타", "📌", "#efad8f"),
        )

        private const val MAX_TEXT = 120
        private const val MAX_EVENTS = 600
        private const val MAX_HEARTS = 99

        /** 문자열이면 앞뒤 공백을 지우고 자른다. 그 밖의 값은 [fallback]. */
        private fun str(value: JsonValue?, fallback: String = "", max: Int = MAX_TEXT): String {
            val s = (value as? JsonValue.Str)?.value ?: return fallback
            return s.trim().take(max)
        }

        private fun int(value: JsonValue?, fallback: Int = 0): Int {
            val num = value as? JsonValue.Num ?: return fallback
            return num.double.toInt()
        }

        private fun obj(value: JsonValue?): JsonValue.Obj? = value as? JsonValue.Obj

        private fun bool(value: JsonValue?): Boolean = when (value) {
            is JsonValue.Bool -> value.value
            is JsonValue.Num -> value.double != 0.0
            is JsonValue.Str -> listOf("1", "true", "yes", "on").contains(value.value.trim().lowercase())
            else -> false
        }

        private fun arr(value: JsonValue?): List<JsonValue> = (value as? JsonValue.Arr)?.items.orEmpty()

        /**
         * 분류 색 저장값 — **24색 ID**(`blue`~`gray`) 또는 예전 hex(`#f4a3b6`).
         *
         * v1.1.10: 웹앱 v1.1.7 부터 저장값이 ID 로 바뀌었다. 예전에는 hex 만 받아서
         * ID 가 전부 기본 장미색으로 떨어졌다(월간 위젯의 모든 분류가 같은 분홍).
         * 둘 다 아니면 예전처럼 기본 장미색.
         */
        private fun color(value: JsonValue?): String {
            val s = str(value, "", 9).trim()
            if (CategoryPalette.isId(s)) return s.lowercase()
            return if (WidgetColors.isHex(s)) s.lowercase() else "#f4a3b6"
        }

        private fun normalizeTime(value: JsonValue?): String {
            val s = str(value, "", 5)
            val m = Regex("^(\\d{1,2}):(\\d{2})$").find(s) ?: return ""
            val h = m.groupValues[1].toIntOrNull() ?: return ""
            val mi = m.groupValues[2].toIntOrNull() ?: return ""
            if (h > 23 || mi > 59) return ""
            return "%02d:%02d".format(h, mi)
        }

        fun parseCats(root: JsonValue.Obj?): List<WidgetCat> {
            val out = ArrayList<WidgetCat>()
            val seen = HashSet<String>()
            for (item in arr(root?.get("cats"))) {
                val o = obj(item) ?: continue
                val key = str(o["key"], "", 24)
                if (key.isEmpty() || !seen.add(key)) continue
                out.add(
                    WidgetCat(
                        key = key,
                        label = str(o["label"], "", 20).ifEmpty { key },
                        emoji = str(o["emoji"], "", 8),
                        color = color(o["color"]),
                    ),
                )
                if (out.size >= 20) break
            }
            return if (out.isEmpty()) DEFAULT_CATS else out
        }

        fun parseEvents(root: JsonValue.Obj?): List<WidgetEvent> {
            val cats = parseCats(root)
            val catKeys = cats.map { it.key }.toSet()
            val out = ArrayList<WidgetEvent>()
            val seen = HashSet<String>()
            for (item in arr(root?.get("events"))) {
                val o = obj(item) ?: continue
                val date = WidgetDates.parseDateOrNull(str(o["date"], "", 10)) ?: continue
                val title = str(o["title"], "", 80)
                if (title.isEmpty()) continue
                val id = str(o["id"], "", 40).ifEmpty { "ev-$date-${out.size}" }
                if (!seen.add(id)) continue
                // 종료일이 시작일과 같거나 이르면 여러 날 일정이 아니다(웹앱과 같은 규칙).
                val endRaw = WidgetDates.parseDateOrNull(str(o["end"], "", 10)) ?: ""
                val end = if (endRaw.isNotEmpty() && endRaw > date) endRaw else ""
                val cat = str(o["cat"], "", 20).let { if (catKeys.contains(it)) it else "etc" }
                out.add(
                    WidgetEvent(
                        id = id,
                        date = date,
                        end = end,
                        time = normalizeTime(o["time"]),
                        title = title,
                        cat = cat,
                    ),
                )
                if (out.size >= MAX_EVENTS) break
            }
            return out
        }

        fun parseDdays(root: JsonValue.Obj?): List<WidgetDday> {
            val out = ArrayList<WidgetDday>()
            for (item in arr(root?.get("ddays"))) {
                val o = obj(item) ?: continue
                val date = WidgetDates.parseDateOrNull(str(o["date"], "", 10)) ?: continue
                out.add(
                    WidgetDday(
                        id = str(o["id"], "", 40).ifEmpty { "dd-$date-${out.size}" },
                        date = date,
                        mode = if (str(o["mode"], "", 8) == "since") "since" else "until",
                        repeat = if (str(o["repeat"], "", 8) == "yearly") "yearly" else "none",
                        label = str(o["label"], "", 24),
                        emoji = str(o["emoji"], "", 8),
                        pinned = bool(o["pinned"]),
                    ),
                )
                if (out.size >= 60) break
            }
            return out
        }

        /** `hearts`(또는 옛 이름 `dayHearts`) — 날짜마다 `pink`/`red` 0~99. */
        fun parseHearts(root: JsonValue.Obj?): Map<String, WidgetHeart> {
            val src = obj(root?.get("hearts")) ?: obj(root?.get("dayHearts")) ?: return emptyMap()
            val out = LinkedHashMap<String, WidgetHeart>()
            for ((day, value) in src.entries) {
                if (WidgetDates.parseDate(day) == null) continue
                val o = obj(value) ?: continue
                val pink = int(o["pink"]).coerceIn(0, MAX_HEARTS)
                val red = int(o["red"]).coerceIn(0, MAX_HEARTS)
                if (pink == 0 && red == 0) continue
                out[day] = WidgetHeart(pink, red)
            }
            return out
        }

        /**
         * 저장해 둔 JSON(브리지가 보낸 사본 또는 서버에서 받은 `couple_state.data`)을 읽는다.
         * 읽을 수 없으면 null — 위젯은 "앱을 열면 일정이 보여요" 안내만 그린다.
         */
        fun parse(text: String?): WidgetSnapshot? {
            val root = Json.parseObjectOrNull(text) ?: return null
            val meta = obj(root["meta"])
            val savedAt = str(root["savedAt"], "", 40)
            val updatedAt = str(root["updatedAt"], "", 40)
                .ifEmpty { str(meta?.get("updatedAt"), "", 40) }
            return WidgetSnapshot(
                cats = parseCats(root),
                events = parseEvents(root),
                ddays = parseDdays(root),
                hearts = parseHearts(root),
                updatedAt = updatedAt,
                savedAt = savedAt,
            )
        }
    }
}
