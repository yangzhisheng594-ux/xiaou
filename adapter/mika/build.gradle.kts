import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// 防腐层：唯一允许依赖 Mika 引擎（:mika-app）的模块。
// 对 app 只暴露 :core:agent 的端口与宿主 Application 基类，Mika 的类不会进入 app 的编译类路径。
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.openschedule.adapter.mika"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":core:agent"))
    implementation(project(":mika-app"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(project(":core:data"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.ktx)
    implementation("dev.rikka.shizuku:api:13.1.5")
    testImplementation(libs.junit)
}