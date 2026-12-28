package com.pickle.workboardwidget

import android.content.Context
import android.content.Intent
import android.net.Uri

/** 이 앱이 여는 바깥 주소 — 업무현황판 웹(PWA). */
object AppLinks {
    const val WORK_BOARD_URL = "https://engleshope-glitch.github.io/secretray/work-board/"

    fun openWorkBoard(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(WORK_BOARD_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
    }
}
