import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 릴리스 서명 정보는 두 가지 길로 받습니다(저장소에는 절대 올리지 않음).
//  1) keystore.properties (storeFile·storePassword·keyAlias·keyPassword) — 예전과 같은 방식
//  2) 환경 변수 LEDGER_KEYSTORE_FILE · LEDGER_KEYSTORE_PASSWORD · LEDGER_KEYSTORE_ALIAS
//     — 비밀번호를 파일에 쓰지 않고 금고(vault)에서 빌드 프로세스로 바로 넣을 때 (v1.0.15)
// 둘 다 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val envStoreFile = System.getenv("LEDGER_KEYSTORE_FILE")
val envStorePassword = System.getenv("LEDGER_KEYSTORE_PASSWORD")
val envKeyAlias = System.getenv("LEDGER_KEYSTORE_ALIAS")
val useEnvSigning = !envStoreFile.isNullOrBlank() && !envStorePassword.isNullOrBlank()
val hasReleaseSigning = useEnvSigning ||
    (keystorePropertiesFile.exists() && keystoreProperties.getProperty("storeFile") != null)

/** 서명 설정 한 벌 — 환경 변수가 있으면 그쪽을 먼저 쓴다. */
val signingStoreFile = if (useEnvSigning) envStoreFile!! else keystoreProperties.getProperty("storeFile")
val signingStorePassword = if (useEnvSigning) envStorePassword!! else keystoreProperties.getProperty("storePassword")
val signingKeyAlias = if (useEnvSigning) (envKeyAlias ?: "ledgermanager") else keystoreProperties.getProperty("keyAlias")
val signingKeyPassword = if (useEnvSigning) envStorePassword!! else keystoreProperties.getProperty("keyPassword")

android {
    namespace = "com.ledgermanager.ledger"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ledgermanager.ledger"
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "1.0.22"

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
        // 단위 테스트 JVM 도 작게 — 작은 빌드 환경에서 스레드·메모리를 아긴다.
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
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // 오프라인 카드 알림 큐 재전송(네트워크가 돌아오면 한 번씩 시도).
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
