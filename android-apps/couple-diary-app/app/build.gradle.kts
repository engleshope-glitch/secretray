import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/*
 * v1.1.11 · Firebase(FCM).
 *   `app/google-services.json` 이 있으면 Firebase 플러그인을 켤다(프로젝트·발신자 ID·API 키가 APK 에 들어간다).
 *   파일이 없으면 플러그인을 켜지 않고 빌드만 한다 — 앱은 그대로 동작하지만 푸시는 받지 못한다.
 *   (김진현 님 쪽에서 파일을 받아 `app/google-services.json` 에 넣고 다시 빌드하면 완성)
 */
val googleServicesJson = file("google-services.json")
if (googleServicesJson.exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// 릴리스 서명 정보는 두 곳에서 읽습니다.
//  ① 환경변수 — KEYSTORE_PASSWORD_COUPLE_DIARY, COUPLE_DIARY_STORE_FILE, COUPLE_DIARY_KEY_ALIAS (비밀번호를 파일에 남기지 않는다)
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

val storeFilePath = signingValue("storeFile", "COUPLE_DIARY_STORE_FILE")
val storePasswordValue = signingValue("storePassword", "KEYSTORE_PASSWORD_COUPLE_DIARY")
val keyAliasValue = signingValue("keyAlias", "COUPLE_DIARY_KEY_ALIAS")
val keyPasswordValue = signingValue("keyPassword", "KEYSTORE_PASSWORD_COUPLE_DIARY")
val hasReleaseSigning = !storeFilePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank()

android {
    namespace = "com.couplediary.ourtwo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.couplediary.ourtwo"
        minSdk = 26
        targetSdk = 35
        versionCode = 24
        versionName = "1.1.23"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(storeFilePath!!)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue ?: "couplediary"
                keyPassword = keyPasswordValue ?: storePasswordValue
            }
        }
    }

    buildTypes {
        debug {
            /* v1.1.11 · Firebase 는 패키지 이름 하나로 앱을 구분한다(google-services.json).
               `applicationIdSuffix = ".debug"` 를 두면 `com.couplediary.ourtwo.debug` 클라이언트가
               없어 `processDebugGoogleServices` 가 실패한다. 디버그 빌드는 릴리스와 같은 패키지를 쓰고
               이름만 `-debug` 로 구분한다(릴리스 APK는 그대로 서명·설치된다). */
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
    implementation("androidx.activity:activity:1.9.3")
    /* v1.1.11 · Firebase(play-services)가 낡은 fragment(1.1.0)를 끌고 와
       ActivityResult API lint 오류가 난다 — 명시적으로 1.3.6 으로 올린다. */
    implementation("androidx.fragment:fragment:1.3.6")

    /* v1.1.11 · 상대방 업데이트 실시간 푸시(FCM) — 별도 폴링 없이 서버가 밀어 준다. */
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")

    testImplementation("junit:junit:4.13.2")
}
