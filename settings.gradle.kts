rootProject.name = "TVBoxAutoSource"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application").version("7.4.2")
        id("org.jetbrains.kotlin.android").version("1.9.22")
        id("org.jetbrains.kotlin.jvm").version("1.9.22")
        id("org.jetbrains.kotlin.plugin.serialization").version("1.9.22")
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

include(":app-mobile")
include(":core")
