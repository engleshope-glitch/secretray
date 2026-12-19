import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Firebase 설정(google-services.json)은 공개 저장소에 올리지 않습니다.
// 파일이 있는 빌드(기기에서 만드는 서명 빌드)에서만 google-services 플러그인을 붙입니다.
// 파일이 없으면(CI 의 소스 검증 빌드) FCM 설정 없이 빌드되고, 앱은 푸시 없이 그대로 동작합니다.
if (project.file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// 릴리스 서명 정보는 keystore.properties 에 둡니다(저장소에는 올리지 않음).
// 파일이 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}

/** keystore.properties 값을 먼저 보고, 없으면 환경변수(금고 비밀값)에서 읽는다. 비밀번호를 파일에 쓰지 않게. */
fun signingValue(prop: String, env: String): String? =
    keystoreProperties.getProperty(prop)?.takeIf { it.isNotBlank() }
        ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "PICKLE_CHAT_KEYSTORE_FILE")
val hasReleaseSigning = releaseStoreFile != null

android {
    namespace = "com.picklechat.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.picklechat.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.3.6"

        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = signingValue("storePassword", "KEYSTORE_PASSWORD_PICKLE_CHAT")
                keyAlias = signingValue("keyAlias", "PICKLE_CHAT_KEYSTORE_ALIAS")
                keyPassword = signingValue("keyPassword", "KEYSTORE_PASSWORD_PICKLE_CHAT")
                // v2/v3 를 함께 넣는다(설치 기기 어디서나 같은 키로 덮어쓰기 업데이트).
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // Firebase(google-services.json)는 패키지 이름으로 앱을 찾는다.
            // 디버그 빌드도 같은 패키지를 써서 같은 설정·같은 FCM 토큰으로 시험할 수 있게 한다
            // (버전 이름에만 -debug 를 붙인다).
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            // 개인 배포용이라 축소(R8)는 켜지 않습니다. 빌드 재현성과 메모리 사용이 단순해집니다.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.jvmArgs("-Xmx512m", "-Xss512k", "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
            it.testLogging {
                events("passed", "skipped", "failed")
            }
        }
    }

    lint {
        // 오류는 0건이어야 릴리스가 만들어집니다.
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // FCM — 앱을 닫아 두어도 새 글을 몇 초 안에 받는다(firebase-messaging-ktx 는 기본 모듈에 합쳐졌음).
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
    // firebase-messaging 이 끌고 오는 아주 예전 androidx.fragment(1.0.0)를 최신으로 올린다.
    // (이 앱은 프래그먼트를 쓰지 않지만, 예전 버전이 남으면 ActivityResult 계열 lint 검사가 오류로 멈춘다)
    implementation("androidx.fragment:fragment:1.8.5")

    testImplementation("junit:junit:4.13.2")
    // 단위 테스트에서 진짜 JSONObject 를 쓰기 위한 구현체(android.jar 의 것은 비어 있음).
    testImplementation("org.json:json:20240303")
}
