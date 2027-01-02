import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileInputStream
import java.util.Properties

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
if (keystorePropertiesFile.isFile) {
    FileInputStream(keystorePropertiesFile).use(keystoreProperties::load)
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

abstract class CollectLicenses : Sync() {
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
    init { into(outputDirectory) }
}

androidComponents.onVariants { variant ->
    val collect = tasks.register<CollectLicenses>("collect${variant.name.replaceFirstChar(Char::uppercaseChar)}Licenses") {
        from(rootProject.projectDir) {
            include("LICENSE", "NOTICE", "core/plugin-api/LICENSE", "third_party/mika/*", "third_party/shizuku/LICENSE", "third_party/dzhz/*")
            into("licenses")
        }
    }
    variant.sources.assets?.addGeneratedSourceDirectory(collect, CollectLicenses::outputDirectory)
}

android {
    namespace = "com.openschedule"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.youyou.xiaou"
        minSdk = 29
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 158
        versionName = "0.1.0-alpha121"
        // 小游戏云服务地址（排行榜/投稿/联机），由 gradle.properties 的 xiaou.gameApiBase 注入；留空则相关入口隐藏
        buildConfigField("String", "GAME_API_BASE", "\"${(project.findProperty("xiaou.gameApiBase") as String?)?.trim().orEmpty()}\"")
        // 瘦身：只打真机在用的 arm64，去掉 x86/x86_64/armeabi-v7a 三套 .so（约 -158MB）
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.isFile) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystorePropertiesFile.isFile) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // 两版助手弹窗形态并行试用：sheet=岱宗盒子式底部弹层（沿用原包名，升级保留数据）；pocket=ZZ Pocket 式悬浮对话窗，独立包名可同装对比。
    flavorDimensions += "assistantForm"
    productFlavors {
        create("sheet") {
            dimension = "assistantForm"
            versionNameSuffix = "-sheet"
            buildConfigField("String", "ASSISTANT_FORM", "\"sheet\"")
        }
        create("pocket") {
            dimension = "assistantForm"
            applicationIdSuffix = ".pocket"
            versionNameSuffix = "-pocket"
            buildConfigField("String", "ASSISTANT_FORM", "\"pocket\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].assets.srcDir(rootProject.file("plugins"))

    // 瘦身：砍掉小U用不到的两套能力，功能不受影响
    // 1) Tesseract + uig 模型：仅维吾尔语界面 OCR 用，小U 中文校园场景用不到（约 9.4MB）
    // 2) libjingle：仅 Skydive 网页实时操控用，小U 未接入 Skydive（约 11.8MB）
    packaging {
        // 瘦身：dex 压缩存储（默认不压缩，classes.dex+classes2.dex 约 22MB），安装体积直降
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
            excludes += listOf(
                "lib/arm64-v8a/libjingle_peerconnection_so.so",
                "lib/arm64-v8a/libtesseract.so",
                "lib/arm64-v8a/libleptonica.so",
                "lib/arm64-v8a/libpngx.so",
                "lib/arm64-v8a/libjpeg.so",
            )
        }
    }
    androidResources {
        ignoreAssetsPatterns += "!uig.traineddata"
        // 瘦身：小U 只面向中文用户，丢掉 ar/fa/ja/ko/ru/tr/ug/vi/es/pt 等多语言资源
        localeFilters += listOf("zh", "en")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // 助手引擎（Mika）只经 :core:agent 端口访问，由 :adapter:mika 在内部实现；app 源码不引用任何 Mika 类。
    // compileOnly 仅为 kotlinc 解析宿主基类继承链（MikaHostApplication : MikaApp），运行期由 :adapter:mika 携带。
    implementation(project(":core:agent"))
    implementation(project(":adapter:mika"))
    compileOnly(project(":mika-app"))
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:ui"))
    implementation(project(":core:plugin-api"))
    implementation(project(":feature:timetable"))
    implementation(project(":feature:home"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:plugins"))
    implementation(project(":adapter:zhengfang"))
    implementation(project(":plugin:hotwater"))
    implementation(project(":plugin:scores"))
    implementation(project(":plugin:yuketang"))

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.haze)
    implementation(libs.okhttp)
    // 跨年分享卡里的二维码（和选课插件同一套 zxing core，纯 Java，无原生库）
    implementation(libs.zxing.core)
    // 小U AI 助手读取雨课堂课件/资料：本机 OCR（内置中英文模型）
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}

