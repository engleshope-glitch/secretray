import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 릴리스 서명 정보는 두 가지 길로 받습니다(저장소에는 절대 올리지 않음).
//  1) keystore.properties (storeFile·storePassword·keyAlias·keyPassword) — 예전과 같은 방식
//  2) 환경 변수 CALENDAR_KEYSTORE_FILE · CALENDAR_KEYSTORE_PASSWORD · CALENDAR_KEYSTORE_ALIAS
//     — 비밀번호를 파일에 쓰지 않고 금고(vault)에서 빌드 프로세스로 바로 넣을 때 (v1.2.13)
// 둘 다 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val envStoreFile = System.getenv("CALENDAR_KEYSTORE_FILE")
val envStorePassword = System.getenv("CALENDAR_KEYSTORE_PASSWORD")
val envKeyAlias = System.getenv("CALENDAR_KEYSTORE_ALIAS")
val useEnvSigning = !envStoreFile.isNullOrBlank() && !envStorePassword.isNullOrBlank()
val hasReleaseSigning = useEnvSigning ||
    (keystorePropertiesFile.exists() && keystoreProperties.getProperty("storeFile") != null)

val signingStoreFile = if (useEnvSigning) envStoreFile!! else keystoreProperties.getProperty("storeFile")
val signingStorePassword = if (useEnvSigning) envStorePassword!! else keystoreProperties.getProperty("storePassword")
val signingKeyAlias = if (useEnvSigning) (envKeyAlias ?: "calendarmanager") else keystoreProperties.getProperty("keyAlias")
val signingKeyPassword = if (useEnvSigning) envStorePassword!! else keystoreProperties.getProperty("keyPassword")

android {
    namespace = "com.calendarmanager.calendar"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.calendarmanager.calendar"
        minSdk = 26
        targetSdk = 35
        versionCode = 28
        versionName = "1.2.16"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = if (useEnvSigning) file(signingStoreFile) else rootProject.file(signingStoreFile)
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
        unitTests.all {
            it.maxParallelForks = 1
            it.forkEvery = 0
            it.jvmArgs(
                "-Xmx512m",
                // 아주 작은 컨테이너에서도 테스트 JVM 이 뜨도록 스레드·스택을 최소로 둡니다.
                "-Xss512k",
                "-XX:ActiveProcessorCount=1",
                "-XX:+UseSerialGC",
                "-Dfile.encoding=UTF-8",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
            )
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
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
