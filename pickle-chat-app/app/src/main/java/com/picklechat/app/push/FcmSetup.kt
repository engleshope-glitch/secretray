package com.picklechat.app.push

import android.content.Context
import com.google.firebase.FirebaseApp

/**
 * 이 빌드에 Firebase 설정(`google-services.json`)이 들어 있는지 확인한다.
 *
 * 공개 저장소에는 그 파일을 올리지 않으므로, 파일 없이 빌드한 APK 는 Firebase 가 초기화되지 않는다.
 * 그런 빌드에서도 앱이 죽지 않고 15분 주기 확인만으로 동작하게 하려고 먼저 확인한다.
 */
object FcmSetup {

    fun isReady(context: Context): Boolean = try {
        FirebaseApp.getApps(context.applicationContext).isNotEmpty()
    } catch (e: Exception) {
        false
    }
}
