package com.daedong.dispatchsms.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreJsonTest {

    private fun sampleData(): AppData = Defaults.seed().copy(
        history = listOf(
            HistoryEntry(
                id = "hist-2",
                createdAt = 2000L,
                templateId = Defaults.TEMPLATE_ID,
                templateName = Defaults.TEMPLATE_NAME,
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
                message = "안녕하십니까\n(주)대동건축입니다.",
            ),
            HistoryEntry(
                id = "hist-1",
                createdAt = 1000L,
                templateId = Defaults.TEMPLATE_ID,
                templateName = Defaults.TEMPLATE_NAME,
                vehicle = "1톤 1대",
                address = "서울시 송파구",
                arrivalDate = "2026-12-07",
                arrivalHour = 9,
                arrivalMinute = 0,
                message = "짧은 배차 문자",
            ),
        ),
        recipients = listOf(Recipient("rec-1", "김기사", "01012345678")),
        settings = Settings(recipientId = "rec-1", recipientPhone = "01012345678"),
    )

    @Test
    fun `저장했다 읽으면 값이 그대로 돌아온다`() {
        val data = sampleData()
        val result = StoreJson.decode(StoreJson.encode(data))
        assertTrue(result is ImportResult.Success)
        val restored = (result as ImportResult.Success).data
        assertEquals(data.vehicles, restored.vehicles)
        assertEquals(data.cargos, restored.cargos)
        assertEquals(data.payments, restored.payments)
        assertEquals(data.contacts, restored.contacts)
        assertEquals(data.recipients, restored.recipients)
        assertEquals(data.templates, restored.templates)
        assertEquals(data.settings, restored.settings)
        assertEquals(data.history.size, restored.history.size)
        assertEquals(data.history.first().message, restored.history.first().message)
        assertEquals(2000L, restored.history.first().createdAt)
    }

    @Test
    fun `내역은 최신 순으로 정렬되어 돌아온다`() {
        val result = StoreJson.decode(StoreJson.encode(sampleData()))
        val restored = (result as ImportResult.Success).data
        assertEquals(listOf("hist-2", "hist-1"), restored.history.map { it.id })
    }

    @Test
    fun `내보내기 파일에는 앱 표시와 시각이 들어간다`() {
        val text = StoreJson.encode(sampleData(), exportedAt = 123456789L)
        assertTrue(text.contains("\"app\":\"dispatch-sms\""))
        assertTrue(text.contains("\"formatVersion\":1"))
        assertTrue(text.contains("\"exportedAt\":123456789"))
    }

    @Test
    fun `다른 앱 백업은 거절한다`() {
        val text = """{"app":"memo-manager","data":{}}"""
        val result = StoreJson.decode(text)
        assertTrue(result is ImportResult.Failure)
    }

    @Test
    fun `깨진 JSON 은 거절한다`() {
        assertTrue(StoreJson.decode("{not json") is ImportResult.Failure)
        assertTrue(StoreJson.decode("[]") is ImportResult.Failure)
        assertTrue(StoreJson.decode("") is ImportResult.Failure)
        assertTrue(StoreJson.decode(null) is ImportResult.Failure)
    }

    @Test
    fun `앱 표시가 없는 예전 파일도 읽는다`() {
        val text = """{"vehicles":[{"id":"v1","label":"5톤 2대"}],"templates":[]}"""
        val result = StoreJson.decode(text)
        assertTrue(result is ImportResult.Success)
        val data = (result as ImportResult.Success).data
        assertEquals(listOf("5톤 2대"), data.vehicles.map { it.label })
        // 양식이 하나도 없으면 기본 양식을 넣어 준다.
        assertEquals(1, data.templates.size)
        assertEquals(Defaults.TEMPLATE_ID, data.settings.templateId)
    }

    @Test
    fun `없는 항목은 기본값으로 채운다`() {
        val result = StoreJson.decode("""{"data":{"vehicles":[{"label":"1톤 1대"}]}}""")
        val data = (result as ImportResult.Success).data
        assertTrue(data.contacts.isEmpty())
        assertTrue(data.history.isEmpty())
        assertEquals(Defaults.LOADING_DONE, Defaults.LOADING_DONE)
        assertNotNull(data.settings)
        assertFalse(data.templates.isEmpty())
    }

    @Test
    fun `잘못된 항목은 건너뛰고 나머지를 읽는다`() {
        val text = """
            {"data":{"vehicles":[{"label":"1톤 1대"},{"id":"x"},{"label":""},3],
            "history":[{"message":""},{"id":"h","message":"본문","createdAt":5}]}}
        """.trimIndent()
        val data = (StoreJson.decode(text) as ImportResult.Success).data
        assertEquals(1, data.vehicles.size)
        assertEquals(1, data.history.size)
        assertEquals("본문", data.history.first().message)
    }

    @Test
    fun `양식 id 가 어긋나면 첫 양식으로 맞춘다`() {
        val data = Defaults.seed().copy(settings = Settings(templateId = "없는-양식"))
        val restored = (StoreJson.decode(StoreJson.encode(data)) as ImportResult.Success).data
        assertEquals(restored.templates.first().id, restored.settings.templateId)
    }

    @Test
    fun `내역 id 가 겹치면 하나만 남긴다`() {
        val text = """{"data":{"history":[
            {"id":"same","message":"먼저","createdAt":1},
            {"id":"same","message":"나중","createdAt":2}]}}"""
        val data = (StoreJson.decode(text) as ImportResult.Success).data
        assertEquals(1, data.history.size)
        assertEquals("나중", data.history.first().message)
    }

    @Test
    fun `백업 파일 이름에 날짜가 들어간다`() {
        assertEquals(
            "dispatch-sms-backup-2026-12-07.json",
            StoreJson.backupFileName(java.time.LocalDate.of(2026, 12, 7)),
        )
    }

    @Test
    fun `내보낸 시각을 함께 돌려준다`() {
        val result = StoreJson.decode(StoreJson.encode(sampleData(), exportedAt = 987654321L))
        assertEquals(987654321L, (result as ImportResult.Success).exportedAt)
    }

    @Test
    fun `내보낸 시각이 없는 파일은 0 이다`() {
        val result = StoreJson.decode("""{"app":"dispatch-sms","data":{}}""")
        assertEquals(0L, (result as ImportResult.Success).exportedAt)
    }

    @Test
    fun `형식이 깨지면 어느 줄이 문제인지 알려 준다`() {
        val text = "{\n  \"data\": {\n    \"vehicles\": [1, x]\n  }\n}"
        val failure = StoreJson.decode(text) as ImportResult.Failure
        assertTrue(failure.reason.contains("3번째 줄"))
        assertTrue(failure.reason.contains("JSON 형식이 아닙니다"))
    }

    @Test
    fun `위치를 모르면 일반 안내를 한다`() {
        val failure = StoreJson.decode("{\"a\":") as ImportResult.Failure
        assertTrue(failure.reason.contains("JSON 형식이 아닙니다"))
    }

    @Test
    fun `다른 앱 백업은 이유를 알려 준다`() {
        val failure = StoreJson.decode("""{"app":"memo-manager","data":{}}""") as ImportResult.Failure
        assertTrue(failure.reason.contains("배차문자 백업 파일이 아닙니다"))
    }

    @Test
    fun `줄바꿈과 따옴표가 있는 본문도 그대로 보존된다`() {
        val message = "안녕하십니까\n\"따옴표\" · 역슬래시 \\ · 탭\t끝"
        val data = sampleData().copy(
            history = listOf(
                HistoryEntry(
                    id = "h",
                    createdAt = 1L,
                    templateId = Defaults.TEMPLATE_ID,
                    templateName = Defaults.TEMPLATE_NAME,
                    message = message,
                ),
            ),
        )
        val restored = (StoreJson.decode(StoreJson.encode(data)) as ImportResult.Success).data
        assertEquals(message, restored.history.first().message)
    }

    @Test
    fun `저장한 도착지 주소 템플릿도 저장하고 되돌린다`() {
        val data = sampleData().copy(
            addresses = listOf(Chip("adr-1", "경기도 안산시 상록구 사동 1342"), Chip("adr-2", "서울시 송파구 문정동")),
        )
        val restored = (StoreJson.decode(StoreJson.encode(data)) as ImportResult.Success).data
        assertEquals(data.addresses, restored.addresses)
    }

    @Test
    fun `주소 항목이 없는 v1_0_0 백업도 그대로 열린다`() {
        // v1.0.0 백업에는 addresses 키가 없습니다. 읽을 때 빈 목록으로 채웁니다.
        val text = """{"app":"dispatch-sms","formatVersion":1,"data":{
            "vehicles":[{"id":"v1","label":"5톤 2대"}],
            "payments":[{"id":"p1","label":"착불입니다."}],
            "contacts":[{"id":"c1","name":"주상대","phone":"01012345678"}]}}"""
        val data = (StoreJson.decode(text) as ImportResult.Success).data
        assertTrue(data.addresses.isEmpty())
        assertEquals(listOf("5톤 2대"), data.vehicles.map { it.label })
        assertEquals("주상대", data.contacts.first().name)
    }

    @Test
    fun `여러 줄 물건과 당착 도착시간이 저장하고 되돌린다`() {
        val data = sampleData().copy(
            history = listOf(
                HistoryEntry(
                    id = "h-new",
                    createdAt = 5000L,
                    templateId = Defaults.TEMPLATE_ID,
                    templateName = Defaults.TEMPLATE_NAME,
                    vehicle = "5톤 2대",
                    cargo = "5.3m 파렛 2개\n4.5m 파렛 2개",
                    address = "경기도 안산시 상록구 사동 1342",
                    arrivalDate = "2026-12-08",
                    arrivalHour = 7,
                    arrivalMinute = 30,
                    arrivalText = "당착",
                    message = "배차차량 : 5톤 2대\n5.3m 파렛 2개\n4.5m 파렛 2개\n\n도착시간 : 당착",
                ),
            ),
        )
        val restored = (StoreJson.decode(StoreJson.encode(data)) as ImportResult.Success).data
        val entry = restored.history.first()
        assertEquals("당착", entry.arrivalText)
        assertEquals("5.3m 파렛 2개\n4.5m 파렛 2개", entry.cargo)
        assertEquals(data.history.first().message, entry.message)
        assertEquals(data.history.first(), entry)
    }

    @Test
    fun `도착시간 직접 입력 칸이 없던 v1_0_2 백업도 그대로 열린다`() {
        // v1.0.2 까지의 내역에는 arrivalText 키가 없습니다. 읽을 때는 빈 값(고른 날짜·시간 사용)입니다.
        val text = """{"app":"dispatch-sms","formatVersion":1,"data":{"history":[
            {"id":"h-old","createdAt":7,"message":"도착시간 : 12/08(화) 오전 7시 30분",
             "vehicle":"5톤 2대","arrivalDate":"2026-12-08","arrivalHour":7,"arrivalMinute":30}]}}"""
        val data = (StoreJson.decode(text) as ImportResult.Success).data
        val entry = data.history.first()
        assertEquals("", entry.arrivalText)
        assertEquals("2026-12-08", entry.arrivalDate)
        val form = HistoryOps.formOf(entry)
        assertEquals(
            "12/08(화) 오전 7시 30분",
            ArrivalFormat.display(form.arrivalText, form.arrivalDate, form.arrivalHour, form.arrivalMinute),
        )
    }
}
