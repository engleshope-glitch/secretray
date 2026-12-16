package com.picklechat.app.core

/** 테스트에서 갈아 끼울 수 있는 POST 한 번(토큰 등록용). */
interface HttpPost {
    fun post(url: String, apiKey: String, body: String): HttpResponse
}
