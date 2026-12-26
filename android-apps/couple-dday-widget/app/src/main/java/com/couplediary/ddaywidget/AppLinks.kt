package com.couplediary.ddaywidget

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 이 앱이 여는 바깥 주소.
 *
 * 위젯을 누르면 앱 안(WebView 없음)이 아니라 **우리 둘 웹앱**을 기본 브라우저에서 연다.
 * 로그인 화면의 `웹앱 열기` 버튼도 같은 주소를 쓴다.
 */
object AppLinks {

    const val WEB_APP_URL = "https://engleshope-glitch.github.io/couple-diary/"

    /** 웹앱을 기본 브라우저(또는 링크를 받는 앱)로 연다. */
    fun openWebApp(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(WEB_APP_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
    }
}
