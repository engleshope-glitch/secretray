import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 릴리스 서명 정보는 두 곳에서 읽습니다.
//  ① 환경변수 — KEYSTORE_PASSWORD_DANMOUM_KEYBOARD, DANMOUM_KEYSTORE_FILE (비밀번호를 파일에 남기지 않는다)
//  ② keystore.properties — 저장소에는 올리지 않는 로컬 파일
// 둘 다 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
fun signingValue(property: String, env: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() }

val storeFilePath = signingValue("storeFile", "DANMOUM_KEYSTORE_FILE")
val storePasswordValue = signingValue("storePassword", "KEYSTORE_PASSWORD_DANMOUM_KEYBOARD")
val keyAliasValue = signingValue("keyAlias", "DANMOUM_KEY_ALIAS")
val keyPasswordValue = signingValue("keyPassword", "KEYSTORE_PASSWORD_DANMOUM_KEYBOARD")
val hasReleaseSigning = !storeFilePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank()

android {
    namespace = "com.customkeyboard.danmoum"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.customkeyboard.danmoum"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "1.0.10"

        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(storeFilePath!!)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue ?: "danmoum"
                keyPassword = keyPasswordValue ?: storePasswordValue
                // v2/v3 를 함께 넣는다(설치 기기 어디서나 같은 키로 덮어쓰기 업데이트).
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
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric 이 android-all jar 와 잠금 파일을 둘 로컬 홈. test 작업 JVM 의 user.home 이
            // 환경에 따라 "?" 로 잡혀 다운로드가 실패하는 것을 막기 위해 build/ 아래로 고정한다.
            val robolectricHome = rootProject.layout.buildDirectory.dir("robolectric-home").get().asFile
            robolectricHome.mkdirs()
            val robolectricTmp = rootProject.layout.buildDirectory.dir("robolectric-tmp").get().asFile
            robolectricTmp.mkdirs()
            it.systemProperty("user.home", robolectricHome.absolutePath)
            it.systemProperty("java.io.tmpdir", robolectricTmp.absolutePath)
            it.jvmArgs("-Xmx1024m", "-Xss1m", "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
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

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
