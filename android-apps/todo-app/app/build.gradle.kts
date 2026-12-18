import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 릴리스 서명 정보는 keystore.properties 에 둡니다(저장소에는 올리지 않음).
// 파일이 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
// v1.0.15 — 비밀번호를 **평문 파일로 남기지 않으려고** 환경 변수로도 받습니다(빌드 로그에도 찍지 않음).
//   TODO_KEYSTORE_FILE · TODO_KEYSTORE_PASSWORD · TODO_KEYSTORE_ALIAS(선택)
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val hasReleaseSigning = keystorePropertiesFile.exists() &&
    keystoreProperties.getProperty("storeFile") != null

val envStoreFile = System.getenv("TODO_KEYSTORE_FILE").orEmpty()
val envStorePassword = System.getenv("TODO_KEYSTORE_PASSWORD").orEmpty()
val envKeyAlias = System.getenv("TODO_KEYSTORE_ALIAS").orEmpty()
val hasEnvSigning = !hasReleaseSigning && envStoreFile.isNotEmpty() && envStorePassword.isNotEmpty()

android {
    namespace = "com.todomanager.todo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.todomanager.todo"
        minSdk = 26
        targetSdk = 35
        versionCode = 21
        versionName = "1.0.20"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        } else if (hasEnvSigning) {
            create("release") {
                storeFile = file(envStoreFile)
                storePassword = envStorePassword
                keyAlias = envKeyAlias.ifEmpty { "todomanager" }
                // 지금까지 12개 앱 모두 store·key 비밀번호가 같다(그래서 KEYSTORE_KEY_PASSWORD 를 따로 두지 않았다).
                keyPassword = System.getenv("TODO_KEYSTORE_KEY_PASSWORD").orEmpty().ifEmpty { envStorePassword }
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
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
            if (hasReleaseSigning || hasEnvSigning) {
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
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // 단위 테스트 JVM 도 작게 — 작은 빌드 환경에서 스레드·메모리를 아긴다.
        unitTests.all {
            it.jvmArgs("-Xmx512m", "-Xss512k", "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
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
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // v1.0.18: Supabase Realtime(WebSocket) — 다른 기기·웹에서 고친 할 일을 즉시 당긴다.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 앱이 닫혀 있어도 30분마다 서버와 맞추는 백그라운드 주기 동기화.
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
