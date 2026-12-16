package com.daedong.dispatchsms.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryOpsTest {

    private fun entry(id: String, createdAt: Long, message: String, extra: HistoryEntry.() -> HistoryEntry = { this }) =
        HistoryEntry(
            id = id,
            createdAt = createdAt,
            templateId = Defaults.TEMPLATE_ID,
            templateName = Defaults.TEMPLATE_NAME,
            message = message,
        ).extra()

    @Test
    fun `새 내역이 맨 앞에 붙는다`() {
        var history = emptyList<HistoryEntry>()
        history = HistoryOps.add(history, entry("a", 1, "첫번째"))
        history = HistoryOps.add(history, entry("b", 2, "두번째"))
        assertEquals(listOf("b", "a"), history.map { it.id })
    }

    @Test
    fun `같은 문자를 다시 보내면 옛 건을 지우고 맨 위에 하나만 남긴다`() {
        var history = emptyList<HistoryEntry>()
        history = HistoryOps.add(history, entry("a", 1, "같은 문자"))
        history = HistoryOps.add(history, entry("b", 2, "다른 문자"))
        history = HistoryOps.add(history, entry("c", 3, "같은 문자"))
        assertEquals(listOf("c", "b"), history.map { it.id })
    }

    @Test
    fun `내역은 최대 300건까지만 남는다`() {
        var history = emptyList<HistoryEntry>()
        for (index in 1..320) {
            history = HistoryOps.add(history, entry("h$index", index.toLong(), "문자 $index"))
        }
        assertEquals(HistoryOps.MAX_ENTRIES, history.size)
        assertEquals("h320", history.first().id)
    }

    @Test
    fun `주소 차량 담당자 전화번호 본문으로 검색한다`() {
        val history = listOf(
            entry("a", 3, "안녕하십니까\n배차부탁드립니다.", {
                copy(
                    address = "경기도 안산시 상록구 사동 1342",
                    vehicle = "5톤 2대",
                    contactName = "주상대",
                    contactPhone = "01012345678",
                )
            }),
            entry("b", 2, "짧은 문자", {
                copy(address = "서울시 송파구", vehicle = "1톤 1대", contactName = "김기사")
            }),
        )
        assertEquals(listOf("a"), HistoryOps.search(history, "안산").map { it.id })
        assertEquals(listOf("a"), HistoryOps.search(history, "5톤").map { it.id })
        assertEquals(listOf("a"), HistoryOps.search(history, "주상대").map { it.id })
        assertEquals(listOf("a"), HistoryOps.search(history, "1234").map { it.id })
        assertEquals(listOf("a"), HistoryOps.search(history, "배차부탁").map { it.id })
        assertEquals(2, HistoryOps.search(history, "").size)
        assertEquals(0, HistoryOps.search(history, "없는말").size)
    }

    @Test
    fun `검색은 대소문자를 가리지 않는다`() {
        val history = listOf(entry("a", 1, "Test Message"))
        assertEquals(1, HistoryOps.search(history, "test").size)
    }

    @Test
    fun `내역 한 건을 작성 칸으로 되돌린다`() {
        val origin = entry("a", 1, "본문", {
            copy(
                vehicle = "5톤 2대",
                cargo = "5.3m 파렛 2개",
                address = "경기도 안산시 상록구 사동 1342",
                arrivalDate = "2026-12-08",
                arrivalHour = 7,
                arrivalMinute = 30,
                contactName = "주상대",
                contactPhone = "01012345678",
                loading = Defaults.LOADING_DONE,
                payment = Defaults.PAYMENT_COLLECT,
            )
        })
        val form = HistoryOps.formOf(origin)
        assertEquals("5톤 2대", form.vehicle)
        assertEquals("5.3m 파렛 2개", form.cargo)
        assertEquals("경기도 안산시 상록구 사동 1342", form.address)
        assertEquals("2026-12-08", form.arrivalDate)
        assertEquals(7, form.arrivalHour)
        assertEquals(30, form.arrivalMinute)
        assertEquals("주상대", form.contactName)
        assertEquals("01012345678", form.contactPhone)
        assertEquals(Defaults.LOADING_DONE, form.loading)
        assertEquals(Defaults.PAYMENT_COLLECT, form.payment)
        assertEquals(Defaults.TEMPLATE_ID, form.templateId)
    }

    @Test
    fun `여러 줄 물건과 당착 도착시간이 작성 칸으로 그대로 돌아온다`() {
        val origin = entry("a", 1, "본문", {
            copy(
                vehicle = "5톤 2대",
                cargo = "5.3m 파렛 2개\n4.5m 파렛 2개",
                address = "경기도 안산시 상록구 사동 1342",
                arrivalDate = "2026-12-08",
                arrivalHour = 7,
                arrivalMinute = 30,
                arrivalText = "당착",
            )
        })
        val form = HistoryOps.formOf(origin)
        assertEquals("5.3m 파렛 2개\n4.5m 파렛 2개", form.cargo)
        assertEquals("당착", form.arrivalText)
        val message = TemplateRenderer.render(Defaults.template(), form)
        assertTrue(message.contains("5.3m 파렛 2개\n4.5m 파렛 2개"))
        assertTrue(message.contains("도착시간 : 당착"))
    }

    @Test
    fun `되돌린 칸으로 같은 문자를 다시 만든다`() {
        val form = DispatchForm(
            vehicle = "5톤 2대",
            cargo = "5.3m 파렛 2개",
            address = "경기도 안산시 상록구 사동 1342",
            arrivalDate = "2026-12-08",
            arrivalHour = 7,
            arrivalMinute = 30,
            contactName = "주상대",
            contactPhone = "01012345678",
        )
        val message = TemplateRenderer.render(Defaults.template(), form)
        val saved = entry("a", 1, message, {
            copy(
                vehicle = form.vehicle,
                cargo = form.cargo,
                address = form.address,
                arrivalDate = form.arrivalDate,
                arrivalHour = form.arrivalHour,
                arrivalMinute = form.arrivalMinute,
                contactName = form.contactName,
                contactPhone = form.contactPhone,
                loading = form.loading,
                payment = form.payment,
            )
        })
        val again = TemplateRenderer.render(Defaults.template(), HistoryOps.formOf(saved))
        assertEquals(message, again)
        assertTrue(again.contains("12/08(화) 오전 7시 30분"))
    }

    @Test
    fun `최근 도착지는 중복 없이 앞에서부터 모은다`() {
        val history = listOf(
            entry("a", 4, "본문", { copy(address = "경기도 안산시 상록구 사동 1342") }),
            entry("b", 3, "본문", { copy(address = "서울시 송파구") }),
            entry("c", 2, "본문", { copy(address = "경기도 안산시 상록구 사동 1342") }),
            entry("d", 1, "본문", { copy(address = "") }),
        )
        assertEquals(
            listOf("경기도 안산시 상록구 사동 1342", "서울시 송파구"),
            HistoryOps.recentAddresses(history),
        )
    }

    @Test
    fun `전화번호는 보여 줄 때만 하이픈을 넣는다`() {
        assertEquals("010-1234-5678", PhoneFormat.pretty("01012345678"))
        assertEquals("010-123-4567", PhoneFormat.pretty("0101234567"))
        assertEquals("010-1234-5678", PhoneFormat.pretty("010-1234-5678"))
        assertEquals("01012345678", PhoneFormat.dialable("010-1234-5678"))
    }

    @Test
    fun `칩 묶음을 바꿔도 다른 데이터는 그대로다`() {
        val data = Defaults.seed()
        val changed = ChipKind.VEHICLE.with(data, data.vehicles + Chip("veh-9", "15톤 1대"))
        assertEquals(data.vehicles.size + 1, ChipKind.VEHICLE.of(changed).size)
        assertEquals(data.cargos, changed.cargos)
        assertEquals(data.templates, changed.templates)
    }

    @Test
    fun `저장한 주소는 주소 칩 묶음으로만 들어간다`() {
        val data = Defaults.seed()
        val changed = ChipKind.ADDRESS.with(data, listOf(Chip("adr-1", "경기도 안산시 상록구 사동 1342")))
        assertEquals(listOf("경기도 안산시 상록구 사동 1342"), ChipKind.ADDRESS.of(changed).map { it.label })
        assertTrue(ChipKind.ADDRESS.of(data).isEmpty())
        assertEquals(data.vehicles, changed.vehicles)
        assertEquals(data.contacts, changed.contacts)
    }

    @Test
    fun `주소록에서 받은 번호는 숫자만 남긴다`() {
        assertEquals("01012345678", PhoneFormat.normalize("010-1234-5678"))
        assertEquals("01012345678", PhoneFormat.normalize(" 010 1234 5678 "))
        assertEquals("01012345678", PhoneFormat.normalize("010)1234-5678"))
        assertEquals("+821012345678", PhoneFormat.normalize("+82 10-1234-5678"))
        assertEquals("", PhoneFormat.normalize(""))
        assertEquals("", PhoneFormat.normalize("없음"))
    }
}
