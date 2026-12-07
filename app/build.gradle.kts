import java.net.HttpURLConnection
import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 自动下载官方 Sherpa-ONNX Android AAR（避免向 Git 仓库提交大型二进制文件）
val sherpaAarFile = file("libs/sherpa-onnx-2.0.3.aar")
if (!sherpaAarFile.exists() || sherpaAarFile.length() < 1024L * 1024L) {
    sherpaAarFile.parentFile.mkdirs()
    val aarUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-2.0.3.aar"
    println("Downloading Sherpa-ONNX AAR from $aarUrl ...")
    var currentUrl = aarUrl
    var redirects = 0
    while (redirects < 10) {
        val conn = URL(currentUrl).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 30000
        conn.readTimeout = 120000
        val code = conn.responseCode
        if (code in listOf(301, 302, 303, 307, 308)) {
            currentUrl = conn.getHeaderField("Location")
            conn.disconnect()
            redirects++
        } else {
            conn.inputStream.use { input ->
                sherpaAarFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            conn.disconnect()
            break
        }
    }
    println("Downloaded Sherpa-ONNX AAR: ${sherpaAarFile.length()} bytes")
}

android {
    namespace = "com.livesub"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.livesub"
        minSdk = 29
        targetSdk = 34
        versionCode = 10
        versionName = "5.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 仅保留主流 64 位真机架构（Android 10+ 设备 99.9% 为 arm64-v8a），砍半冗余底层库
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // 开启原生库高倍率压缩，将安装包从 ~102MB 大幅缩减至 ~28MB
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    signingConfigs {
        create("fixed") {
            storeFile = file("keystore/livesub.p12")
            storePassword = "livesub2026"
            keyAlias = "livesub"
            keyPassword = "livesub2026"
            storeType = "PKCS12"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("fixed")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("fixed")
            isMinifyEnabled = false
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
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    // Network & Concurrency
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.0")

    // On-device Offline ASR (Sherpa-ONNX) & Offline Translation (Google ML Kit)
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
}
