import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// 整包移植自 Mika 0.1.72（Apache-2.0，LICENSE/NOTICE 在 :mika-core 与仓库根）：作为 Android 库模块并入 xiaou，
// 保留原 namespace com.wangzan101.mika，这样它内部的 R / BuildConfig / 服务清单都不用改。
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.wangzan101.mika"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GIT_HASH", "\"xiaou\"")
        buildConfigField("boolean", "BETA", "true")
        buildConfigField("boolean", "ADB_LOGS", "false")
        buildConfigField("String", "VERSION_NAME", "\"0.1.0-alpha02\"")
        buildConfigField("int", "VERSION_CODE", "37")
        buildConfigField("String", "APPLICATION_ID", "\"com.youyou.xiaou\"")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            excludes += listOf("armeabi-v7a", "x86", "x86_64").flatMap { abi ->
                listOf("lib/$abi/libsherpa-onnx*.so", "lib/$abi/libonnxruntime*.so")
            }
            excludes += listOf("armeabi-v7a", "x86", "x86_64").flatMap { abi ->
                listOf("libtesseract.so", "libleptonica.so", "libpngx.so", "libjpeg.so").map { "lib/$abi/$it" }
            }
            excludes += listOf("armeabi-v7a", "x86", "x86_64").map { abi -> "lib/$abi/libjingle_peerconnection_so.so" }
        }
    }

    androidResources {
        noCompress += "xz"
        noCompress += "traineddata"
        ignoreAssetsPatterns += listOf(
            "!.svn", "!.git", "!.ds_store", "!*.scc", ".*", "<dir>_*", "!CVS", "!thumbs.db", "!picasa.ini", "!*~", "!test.html",
        )
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":mika-core"))
    implementation(project(":core:ui"))
    implementation(libs.protobuf.lite)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.xz)
    implementation(libs.commonmark)
    implementation(libs.haze)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.gfm.strikethrough)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.zxing.core)
    implementation(libs.webrtc)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation(files("libs/sherpa-onnx-2.0.3-static.aar"))
    implementation(files("libs/tesseract4android-4.9.0.aar"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}