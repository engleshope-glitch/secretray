import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 릴리스 서명 정보는 keystore.properties 에 둡니다(저장소에는 올리지 않음).
// 파일이 없으면 환경 변수(MEMO_KEYSTORE_FILE · MEMO_KEYSTORE_PASSWORD · MEMO_KEY_ALIAS ·
// MEMO_KEY_PASSWORD)에서도 받습니다 — 비밀번호를 파일로 남기지 않고 빌드하기 위해서입니다.
// 둘 다 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val signingStoreFile = keystoreProperties.getProperty("storeFile") ?: System.getenv("MEMO_KEYSTORE_FILE")
val signingStorePassword = keystoreProperties.getProperty("storePassword") ?: System.getenv("MEMO_KEYSTORE_PASSWORD")
val signingKeyAlias = keystoreProperties.getProperty("keyAlias") ?: System.getenv("MEMO_KEY_ALIAS")
val signingKeyPassword = keystoreProperties.getProperty("keyPassword") ?: System.getenv("MEMO_KEY_PASSWORD")
val hasReleaseSigning = signingStoreFile != null &&
    signingStorePassword != null &&
    signingKeyAlias != null &&
    signingKeyPassword != null

android {
    namespace = "com.memomanager.memo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.memomanager.memo"
        minSdk = 26
        targetSdk = 35
        versionCode = 18
        versionName = "1.1.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(signingStoreFile!!)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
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
        // 작은 컨테이너(프로세스·스레드 한도)에서도 테스트 JVM 이 뜨도록 스레드·스택을 줄인다.
        // 다른 앱을 동시에 빌드할 때 `pthread_create failed (EAGAIN)` 로 테스트가 시작되지 않던 문제 대응.
        unitTests.all {
            it.jvmArgs("-Xss512k", "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
            it.maxHeapSize = "512m"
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

    // 홈 화면 위젯의 주기적 서버 동기화(15분 간격, 네트워크 연결 시).
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
