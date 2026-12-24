import java.io.File
import java.util.Properties

plugins {
    // AGP 9.0 起内置 Kotlin 支持，不再 apply org.jetbrains.kotlin.android。
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// release 签名材料一律从仓库外的 android/key.properties 引用，仓库内不存密钥副本。
// 该文件只记路径不记口令：口令在构建期从 keystore 目录下的共用口令文件读取。
val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("android/key.properties")
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

// 先认字面量键（兼容 CI secrets 注入），再退回「路径键 + 读文件」。
fun keystoreSecret(literalKey: String, pathKey: String): String? {
    keystoreProperties.getProperty(literalKey)?.let { return it }
    val path = keystoreProperties.getProperty(pathKey) ?: return null
    val file = File(path)
    if (!file.exists()) return null
    return file.readText().trim()
}

// 纯 Kotlin 首个正式版：versionName 1.3.0，baseVersionCode = 2007。
// v1.2.0 分 ABI 三包的 versionCode 为 6 / 1006 / 2006，故 2007 严格大于线上最大值。
val baseVersionCode = 2007
val baseVersionName = "1.3.0"
val devBuild = System.getenv("DEV_BUILD") == "true"
val releaseStorePath = keystoreProperties.getProperty("storeFile")
val hasReleaseKeystore = releaseStorePath != null && File(releaseStorePath).exists()

android {
    namespace = "com.starksky16.mistake_print"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.starksky16.mistake_print"
        // 热敏打印与离屏渲染管线要求的最低版本，固定不漂移。
        minSdk = 24
        targetSdk = 36
        versionCode = baseVersionCode
        versionName = baseVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 复刻 Flutter --split-per-abi 的偏移：arm64-v8a=0、armeabi-v7a=1、x86_64=2。
    // 一旦分 ABI 发布就不能回退单 APK，否则 versionCode 更低会导致已装用户无法覆盖安装。
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = File(releaseStorePath!!)
                storePassword = keystoreSecret("storePassword", "storePasswordFile")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreSecret("keyPassword", "keyPasswordFile")
            }
        }
    }

    buildTypes {
        release {
            if (devBuild) {
                applicationIdSuffix = ".dev"
                versionNameSuffix = "-dev"
            }
            // 拿不到 keystore 时回落 debug 签名；正式发版必须让 hasReleaseKeystore 为真。
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    buildFeatures {
        compose = true
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters
                .find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                ?.identifier
            val abiIndex = mapOf("arm64-v8a" to 0, "armeabi-v7a" to 1, "x86_64" to 2)[abi] ?: 0
            output.versionCode.set(baseVersionCode + 1000 * abiIndex)
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    // MIT，minSdk 21，AAR 含 KaTeX 字体且 16 KB 页对齐已核实。
    implementation("io.github.erweixin:ratex-android:0.1.16")
    // Compose/Activity 的协程作用域；GalleryStore 本身只用标准库 suspendCoroutine。
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    // JVM 单测环境没有 Android framework 的 org.json，补一份纯 Java 实现。
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
