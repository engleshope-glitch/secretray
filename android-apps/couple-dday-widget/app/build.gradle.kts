import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/*
 * 우리 둘 D-day 위젯 전용 앱 (초경량).
 *   - 기존 우리 둘 앱(com.couplediary.ourtwo)과 **다른 applicationId** 라서 공존 설치된다.
 *   - WebView·FCM·Google Drive·웹 에셋을 모두 뺀다. 위젯(D-day 기본 + 1×1) + 이메일 로그인 화면 1장뿐.
 *   - 릴리스 서명 정보가 있으면 서명하고, 없으면 서명 없는 릴리스 APK(app-release-unsigned.apk)를 만든다.
 *     (디버그 APK 는 AGP 가 만드는 디버그 키로 서명되어 곧바로 설치할 수 있다.)
 */
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
fun signingValue(property: String, env: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() }

val storeFilePath = signingValue("storeFile", "DDay_WIDGET_STORE_FILE")
val storePasswordValue = signingValue("storePassword", "KEYSTORE_PASSWORD_COUPLE_DIARY")
val keyAliasValue = signingValue("keyAlias", "DDay_WIDGET_KEY_ALIAS")
val keyPasswordValue = signingValue("keyPassword", "KEYSTORE_PASSWORD_COUPLE_DIARY")
val hasReleaseSigning = !storeFilePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank()

android {
    namespace = "com.couplediary.ddaywidget"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.couplediary.ddaywidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"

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
            // 기존 앱과 패키지가 달라 suffix 없이도 공존한다.
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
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
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
    }
}

dependencies {
    // 위젯은 Android 프레임워크(RemoteViews·AppWidgetManager)와 HttpURLConnection 만 씁니다.
    // 외부 라이브러리를 넣지 않아 APK 가 아주 작습니다.
    testImplementation("junit:junit:4.13.2")
}
