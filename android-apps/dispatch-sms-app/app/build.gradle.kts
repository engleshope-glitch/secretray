import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 릴리스 서명 정보는 keystore.properties 에 둡니다(배포 폴더에만 보관).
// 비밀번호는 환경변수로 넘길 수도 있습니다(빌드 로그·파일·커밋에 남기지 않기 위해).
//   DISPATCH_SMS_KEYSTORE   키스토어 파일 경로
//   DISPATCH_SMS_KEY_ALIAS  키 alias(기본 dispatchsms)
//   KEYSTORE_PASSWORD_DISPATCH_SMS  store/key 비밀번호
// 파일이 없고 환경변수도 없으면 서명 없이 빌드되어 app-release-unsigned.apk 가 만들어집니다.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}

fun secret(envName: String, propertyName: String): String? =
    System.getenv(envName) ?: keystoreProperties.getProperty(propertyName)

val keystorePath: String? = System.getenv("DISPATCH_SMS_KEYSTORE")
    ?: keystoreProperties.getProperty("storeFile")
val hasReleaseSigning = keystorePath != null

android {
    namespace = "com.daedong.dispatchsms"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.daedong.dispatchsms"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystorePath!!)
                storePassword = secret("KEYSTORE_PASSWORD_DISPATCH_SMS", "storePassword")
                keyAlias = System.getenv("DISPATCH_SMS_KEY_ALIAS")
                    ?: keystoreProperties.getProperty("keyAlias")
                    ?: "dispatchsms"
                keyPassword = secret("KEYSTORE_PASSWORD_DISPATCH_SMS", "keyPassword")
                enableV1Signing = true
                enableV2Signing = true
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
            // 개인 배포용이라 축소(R8)는 켜지 않습니다.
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
        // 작은 컨테이너에서도 테스트 JVM 이 뜨도록 스레드·스택을 줄입니다.
        unitTests.all {
            it.jvmArgs("-Xss512k", "-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
            it.maxHeapSize = "512m"
        }
    }

    lint {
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

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
