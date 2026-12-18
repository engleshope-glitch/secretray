import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 릴리스 서명 정보는 keystore.properties 에 둡니다(저장소에는 올리지 않음).
// 파일이 없으면 릴리스 APK 는 서명 없이 빌드됩니다(app-release-unsigned.apk).
// v1.0.1 — 비밀번호를 파일에 남기지 않으려고 환경 변수로도 받는다(빌드 로그에 찍지 않음).
//   GAME_LAUNCHER_KEYSTORE_FILE · GAME_LAUNCHER_KEYSTORE_PASSWORD · GAME_LAUNCHER_KEYSTORE_ALIAS(선택)
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val envStoreFile = System.getenv("GAME_LAUNCHER_KEYSTORE_FILE")
val envStorePassword = System.getenv("GAME_LAUNCHER_KEYSTORE_PASSWORD")
val envKeyAlias = System.getenv("GAME_LAUNCHER_KEYSTORE_ALIAS")
val useEnvSigning = !envStoreFile.isNullOrBlank() && !envStorePassword.isNullOrBlank()
val hasReleaseSigning = useEnvSigning ||
    (keystorePropertiesFile.exists() && keystoreProperties.getProperty("storeFile") != null)

val signingStoreFile = if (useEnvSigning) envStoreFile!! else keystoreProperties.getProperty("storeFile")
val signingStorePassword = if (useEnvSigning) envStorePassword!! else keystoreProperties.getProperty("storePassword")
val signingKeyAlias = if (useEnvSigning) (envKeyAlias ?: "gamelauncher") else keystoreProperties.getProperty("keyAlias")
val signingKeyPassword = if (useEnvSigning) envStorePassword!! else keystoreProperties.getProperty("keyPassword")

android {
    namespace = "com.gamelauncher.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gamelauncher.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"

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
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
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
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
