/*
 * 피클 업무현황판 위젯 (초경량).
 *   - 패키지: com.pickle.workboardwidget (다른 피클 앱과 공존 설치).
 *   - WebView·FCM·Google Drive·서드파티 라이브러리를 넣지 않습니다.
 *     위젯(4×4~4×5 대형 다크) + 앱 실행 화면 1장 + Supabase REST 읽기 전용(공개 publishable key)뿐.
 *     v1.2.0: ListView+RemoteViewsService 무제한 스크롤 · 탭별 고유 색 · 테두리 ON/OFF.
 *   - 디버그 APK 는 AGP 디버그 키로 서명되어 바로 설치할 수 있습니다.
 */
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.pickle.workboardwidget"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pickle.workboardwidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.2.0"

        vectorDrawables { useSupportLibrary = true }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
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
    testImplementation("junit:junit:4.13.2")
}
