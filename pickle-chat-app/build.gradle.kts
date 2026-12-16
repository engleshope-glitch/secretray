// Top-level build file. Plugin versions are declared here and applied in :app.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    // FCM 설정(google-services.json)을 빌드에 반영하는 플러그인.
    // :app 에서 google-services.json 이 있을 때만 실제로 적용한다(공개 저장소에는 올리지 않는다).
    id("com.google.gms.google-services") version "4.4.2" apply false
}
