package com.carlog.app.core

/**
 * 페이지가 앱에 넘겨 두는 **소모품 교체 시점 요약**.
 *
 * 알림은 앱이 닫혀 있어도 울려야 하는데(WorkManager), WebView 의 localStorage 는 앱 밖에서
 * 읽을 수 없다. 그래서 페이지가 화면을 그릴 때마다 이 요약을 앱 다리로 넘기고, 앱이 그것을
 * 기기 저장소에 남겨 두었다가 매일 점검할 때 다시 계산한다.
 *
 * 넘기는 형식은 JSON 이 아니라 **탭으로 나눈 줄**이다. 앱 안에서만 쓰는 값이라
 * 이름·숫자에 탭/줄바꿈이 들어가지 않게 페이지가 걸러 주고, 앱은 순수 Kotlin 으로 읽는다
 * (안드로이드 프레임워크 없이 단위 테스트가 가능하다).
 *
 * ```
 * ts<TAB>2026-12-14T16:05:00.000Z
 * i<TAB>차량ID<TAB>차량이름<TAB>소모품ID<TAB>소모품이름<TAB>아이콘<TAB>다음km<TAB>다음날짜<TAB>현재km
 * ```
 */
data class SnapshotItem(
    val vehicleId: String,
    val vehicleName: String,
    val itemId: String,
    val name: String,
    val icon: String,
    /** 다음 교체 주행거리(km). 주기(km)가 없으면 null. */
    val nextKm: Int?,
    /** 다음 교체 날짜(yyyy-MM-dd). 주기(개월)가 없으면 null. */
    val nextDate: String?,
    /** 차량의 마지막으로 알려진 주행거리. */
    val odometer: Int,
)

data class AlertSnapshot(
    val updatedAt: String,
    val items: List<SnapshotItem>,
) {
    companion object {
        val EMPTY = AlertSnapshot("", emptyList())
    }
}

object AlertSnapshotCodec {

    private const val TAB = '\t'
    private const val LINE = '\n'
    private const val PREFIX_ITEM = "i"
    private const val PREFIX_STAMP = "ts"

    /** 한 번에 받아 두는 소모품 줄 수 상한 — 이상한 입력이 저장소를 채우지 않게. */
    const val MAX_ITEMS = 500

    fun encode(snapshot: AlertSnapshot): String {
        val sb = StringBuilder()
        sb.append(PREFIX_STAMP).append(TAB).append(sanitize(snapshot.updatedAt))
        snapshot.items.take(MAX_ITEMS).forEach { it ->
            sb.append(LINE)
            sb.append(
                listOf(
                    PREFIX_ITEM,
                    sanitize(it.vehicleId),
                    sanitize(it.vehicleName),
                    sanitize(it.itemId),
                    sanitize(it.name),
                    sanitize(it.icon),
                    it.nextKm?.toString() ?: "",
                    sanitize(it.nextDate ?: ""),
                    it.odometer.toString(),
                ).joinToString(TAB.toString()),
            )
        }
        return sb.toString()
    }

    /** 저장된 문자열 → 요약. 비었거나 형식이 깨진 줄은 조용히 건너뛴다. */
    fun decode(text: String?): AlertSnapshot {
        if (text.isNullOrBlank()) return AlertSnapshot.EMPTY
        var stamp = ""
        val items = ArrayList<SnapshotItem>()
        text.split(LINE).forEach { rawLine ->
            if (items.size >= MAX_ITEMS) return@forEach
            val cells = rawLine.split(TAB)
            if (cells.size >= 2 && cells[0] == PREFIX_STAMP) {
                stamp = cells[1].trim()
                return@forEach
            }
            if (cells.size < 9 || cells[0] != PREFIX_ITEM) return@forEach
            val item = SnapshotItem(
                vehicleId = cells[1],
                vehicleName = cells[2],
                itemId = cells[3],
                name = cells[4],
                icon = cells[5].ifBlank { "🔧" },
                nextKm = cells[6].trim().toIntOrNull(),
                nextDate = cells[7].trim().ifBlank { null },
                odometer = cells[8].trim().toIntOrNull() ?: 0,
            )
            // 이름이 비었거나 다음 시점이 아예 없으면 알릴 것이 없다.
            if (item.name.isBlank()) return@forEach
            if (item.nextKm == null && item.nextDate == null) return@forEach
            items += item
        }
        return AlertSnapshot(stamp, items)
    }

    private fun sanitize(value: String): String =
        value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
}
