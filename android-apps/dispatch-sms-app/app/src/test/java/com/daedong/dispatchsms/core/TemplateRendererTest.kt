package com.daedong.dispatchsms.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateRendererTest {

    private fun exampleForm() = DispatchForm(
        vehicle = "5톤 2대",
        cargo = "5.3m 파렛 2개",
        address = "경기도 안산시 상록구 사동 1342",
        arrivalDate = "2026-12-08",
        arrivalHour = 7,
        arrivalMinute = 30,
        contactName = "주상대",
        contactPhone = "01012345678",
        loading = "작업완료되어있습니다.",
        payment = "착불입니다.",
    )

    private val expected = """
        안녕하십니까
        (주)대동건축입니다.
        배차부탁드립니다.

        배차차량 : 5톤 2대
        5.3m 파렛 2개

        도착지: 경기도 안산시 상록구 사동 1342

        도착시간 : 12/08(화) 오전 7시 30분

        도착지 연락처
        주상대
        01012345678

        상차시간: 작업완료되어있습니다.

        착불입니다.
    """.trimIndent()

    @Test
    fun `기본 배차요청 양식이 의뢰한 문구와 똑같이 나온다`() {
        assertEquals(expected, TemplateRenderer.render(Defaults.template(), exampleForm()))
    }

    @Test
    fun `기본 양식 자체도 같은 문구를 담고 있다`() {
        assertEquals(expected, Defaults.TEMPLATE_BODY
            .replace("{차량}", "5톤 2대")
            .replace("{물건}", "5.3m 파렛 2개")
            .replace("{도착지}", "경기도 안산시 상록구 사동 1342")
            .replace("{도착시간}", "12/08(화) 오전 7시 30분")
            .replace("{담당자}", "주상대")
            .replace("{연락처}", "01012345678")
            .replace("{상차시간}", "작업완료되어있습니다.")
            .replace("{운임}", "착불입니다."),
        )
    }

    @Test
    fun `모르는 자리표시자는 그대로 둔다`() {
        val template = Template(id = "t", name = "테스트", body = "차량 {차량}\n금액 {금액}")
        val text = TemplateRenderer.render(template, exampleForm())
        assertEquals("차량 5톤 2대\n금액 {금액}", text)
    }

    @Test
    fun `물건이 비면 빈 줄이 겹치지 않는다`() {
        val text = TemplateRenderer.render(Defaults.template(), exampleForm().copy(cargo = ""))
        assertTrue(text.contains("배차차량 : 5톤 2대\n\n도착지: 경기도 안산시 상록구 사동 1342"))
        assertTrue(!text.contains("\n\n\n"))
    }

    @Test
    fun `연락처 이름이 비어도 본문이 무너지지 않는다`() {
        val text = TemplateRenderer.render(
            Defaults.template(),
            exampleForm().copy(contactName = "", contactPhone = ""),
        )
        assertTrue(text.contains("도착지 연락처\n\n상차시간: 작업완료되어있습니다."))
        assertTrue(!text.contains("\n\n\n"))
    }

    @Test
    fun `날짜 보조 자리표시자를 채운다`() {
        val template = Template(
            id = "t",
            name = "보조",
            body = "{도착일} / {날짜} / {요일} / {오전오후} / {시} / {분}",
        )
        val text = TemplateRenderer.render(template, exampleForm())
        assertEquals("12/08(화) / 12/08 / 화 / 오전 / 7 / 30", text)
    }

    @Test
    fun `커스텀 양식도 같은 자리표시자를 쓴다`() {
        val template = Template(
            id = "t",
            name = "짧은 배차",
            body = "{도착지} {도착시간}\n{차량} {물건}\n{담당자} {연락처}\n{운임}",
        )
        val text = TemplateRenderer.render(template, exampleForm())
        assertEquals(
            "경기도 안산시 상록구 사동 1342 12/08(화) 오전 7시 30분\n" +
                "5톤 2대 5.3m 파렛 2개\n" +
                "주상대 01012345678\n" +
                "착불입니다.",
            text,
        )
    }

    @Test
    fun `앞뒤 빈 줄과 줄 끝 공백을 정리한다`() {
        assertEquals("가\n\n나", TemplateRenderer.tidy("\n\n가   \n\n\n\n나\n\n"))
    }

    @Test
    fun `양식이 없으면 빈 문자열`() {
        assertEquals("", TemplateRenderer.render(null, exampleForm()))
    }

    @Test
    fun `물건을 여러 줄로 적으면 본문에도 줄바꿈이 유지된다`() {
        val text = TemplateRenderer.render(
            Defaults.template(),
            exampleForm().copy(cargo = "5.3m 파렛 2개\n4.5m 파렛 2개"),
        )
        assertTrue(text.contains("배차차량 : 5톤 2대\n5.3m 파렛 2개\n4.5m 파렛 2개\n\n도착지:"))
    }

    @Test
    fun `도착시간에 당착을 적으면 그대로 들어간다`() {
        val text = TemplateRenderer.render(Defaults.template(), exampleForm().copy(arrivalText = "당착"))
        assertTrue(text.contains("도착시간 : 당착"))
        assertTrue(!text.contains("12/08(화)"))
    }

    @Test
    fun `도착시간 직접 입력이 비면 고른 날짜 시간으로 돌아온다`() {
        val text = TemplateRenderer.render(Defaults.template(), exampleForm().copy(arrivalText = ""))
        assertTrue(text.contains("도착시간 : 12/08(화) 오전 7시 30분"))
    }

    @Test
    fun `여러 줄 물건과 당착을 함께 써도 빈 줄이 생기지 않는다`() {
        val text = TemplateRenderer.render(
            Defaults.template(),
            exampleForm().copy(cargo = "5.3m 파렛 2개\n4.5m 파렛 2개", arrivalText = "당착"),
        )
        assertTrue(text.contains("도착시간 : 당착\n\n도착지 연락처"))
        assertTrue(!text.contains("\n\n\n"))
    }
}
