import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 릴리스 서명 정보는 저장소 밖에서만 읽습니다(keystore.properties 또는 환경변수).
// 파일이 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
// 비밀번호는 환경변수로 넘길 수 있습니다 — 저장소·명령줄에 값이 남지 않습니다.
//   CARLOG_STORE_FILE=/절대/경로/carlog-release.keystore KEYSTORE_PASSWORD_CAR_LOG=… ./build.sh :app:assembleRelease
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
fun signingValue(key: String, env: String): String? =
    keystoreProperties.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val storeFileValue = signingValue("storeFile", "CARLOG_STORE_FILE")
val storePasswordValue = signingValue("storePassword", "KEYSTORE_PASSWORD_CAR_LOG")
val keyAliasValue = signingValue("keyAlias", "CARLOG_KEY_ALIAS") ?: "carlog"
val keyPasswordValue = signingValue("keyPassword", "CARLOG_KEY_PASSWORD") ?: storePasswordValue
val hasReleaseSigning = storeFileValue != null && storePasswordValue != null

android {
    namespace = "com.carlog.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.carlog.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.1.0"

        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(storeFileValue!!)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
                // v2/v3 둘 다 넣는다(설치 기기·스토어 어디서나 같은 키로 덮어쓰기 업데이트).
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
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
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
}
