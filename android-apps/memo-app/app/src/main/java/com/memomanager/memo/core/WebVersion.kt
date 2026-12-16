package com.memomanager.memo.core

/**
 * `⚙ 설정 → 웹 버전`(v1.0.9)에서 여는 웹앱 주소와 안내 문구.
 *
 * 이 주소는 폰 앱과 같은 클라우드 저장 줄(`secretary_state`)을 쓰는 웹 `일정수첩` 이다.
 * 같은 계정으로 로그인하면 폰에서 적은 메모(`memos` 영역)를 브라우저에서도 그대로 볼 수 있다.
 */
object WebVersion {

    /** 기기 기본 브라우저(`Intent.ACTION_VIEW`)로 열 주소. 복사할 때도 끝의 `/` 까지 그대로 둔다. */
    const val URL = "https://engleshope-glitch.github.io/secretray/"

    /** 주소를 클립보드에 넣은 뒤 띄우는 토스트 문구. */
    const val COPIED_MESSAGE = "웹 버전 주소를 복사했어요"

    /** 브라우저가 없어 열지 못했을 때의 안내 문구(‘주소 복사’로 붙여넣게 한다). */
    const val NO_BROWSER_MESSAGE = "브라우저를 찾을 수 없어요. ‘주소 복사’로 주소를 복사해 붙여넣어 주세요."
}
