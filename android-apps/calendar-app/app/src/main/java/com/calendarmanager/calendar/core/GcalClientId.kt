package com.calendarmanager.calendar.core

/**
 * 구글 OAuth 클라이언트 ID — v1.2.6.
 *
 * 지인분들이 클라이언트 ID 를 따로 입력·저장하지 않고 **`구글 캘린더 연결` 버튼만 눌러** 바로 연동될 수 있도록
 * 기본 클라이언트 ID 를 앱에 내장한다(김진현 님 확정). 설정에서 직접 입력해 덮어쓸 수 있고,
 * 입력값을 지우면 다시 기본값으로 돌아간다.
 *
 * 저장 위치는 그대로 `settings.google.clientId`(기기 저장 JSON)이며, 이 객체는 **값을 고르는 규칙**만 담는다.
 * 화면·네트워크에 기대지 않는 순수 함수라 단위 테스트로 그대로 검증한다.
 */
object GcalClientId {

    /** 앱에 내장한 기본 클라이언트 ID — 비어 있으면 이 값으로 연결한다. */
    const val DEFAULT = "1035873579295-r59plmgjokvp48kdruqh8a7lnkckb58h.apps.googleusercontent.com"

    /** 구글 OAuth 클라이언트 ID 모양 — 구글 콘솔이 주는 형식만 받는다. */
    private val VALID = Regex("^[A-Za-z0-9._-]{8,200}\\.apps\\.googleusercontent\\.com$")

    /** 클라이언트 ID 로 쓸 수 있는 모양인가. */
    fun isValid(id: String?): Boolean = VALID.matches(id?.trim().orEmpty())

    /**
     * 실제로 쓸 클라이언트 ID — 저장값이 비어 있으면 [DEFAULT].
     *
     * 저장값이 모양에 맞지 않아도(오타·잘린 입력) 연결이 막히지 않도록 기본값으로 돌아간다.
     * 사용자가 직접 넣은 정상 값은 그대로 쓴다.
     */
    fun effective(stored: String?): String {
        val clean = stored?.trim().orEmpty()
        return if (isValid(clean)) clean else DEFAULT
    }

    /** 사용자가 기본값이 아닌 다른 ID 를 넣어 두었는가 — 설정 화면에서 “직접 지정” 표시에 쓴다. */
    fun isCustom(stored: String?): Boolean {
        val clean = stored?.trim().orEmpty()
        return isValid(clean) && clean != DEFAULT
    }
}
