pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("com.android.application") version "9.1.1" apply false
    // AGP 9.0 起内置 Kotlin 支持，不声明 org.jetbrains.kotlin.android；
    // 这里声明 Compose 插件 2.4.0 会把 KGP 自动对齐到 2.4.0。
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
}

include(":app")
