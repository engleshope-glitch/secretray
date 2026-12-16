// 우리 둘(couple-diary) Android 앱 — 최상위 빌드 파일.
// 플러그인 버전은 여기서 한 번만 정하고 :app 에서 적용합니다.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // Firebase(FCM) — google-services.json 이 있을 때만 :app 에서 적용한다(v1.1.11).
    id("com.google.gms.google-services") version "4.4.2" apply false
}
