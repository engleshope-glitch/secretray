package com.todomanager.todo.core

/**
 * 웹 버전(일정수첩 웹앱) 주소 — 설정 화면의 **`🌐 웹 버전으로 열기`** · **`주소 복사`** 가 함께 쓰는 한 곳.
 *
 * 앱과 웹은 같은 계정으로 로그인하면 같은 할 일(`todos`)을 보므로, 폰에서 적은 일을
 * PC 브라우저에서 이어 보거나 그 반대로 할 수 있다. 주소가 바뀌면 이 파일만 고치면 된다.
 */
object WebVersion {

    /** 브라우저로 여는 웹 버전 주소. */
    const val URL = "https://engleshope-glitch.github.io/secretray/"

    /** 「주소 복사」 뒤에 띄우는 안내. */
    const val COPIED_MESSAGE = "웹 주소를 복사했어요"

    /** 브라우저 앱이 없어 열지 못했을 때의 안내. */
    const val NO_BROWSER_MESSAGE = "웹 브라우저를 찾을 수 없어요"

    /**
     * 브라우저로 열 수 있는 http(s) 주소인지.
     * `Intent.ACTION_VIEW` 는 스킴이 없으면 열리지 않으므로, 설정 화면이 그 전에 확인한다.
     */
    fun isOpenableAddress(address: String = URL): Boolean {
        val trimmed = address.trim()
        val scheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> "https://"
            trimmed.startsWith("http://", ignoreCase = true) -> "http://"
            else -> return false
        }
        return trimmed.substring(scheme.length).isNotBlank()
    }
}
