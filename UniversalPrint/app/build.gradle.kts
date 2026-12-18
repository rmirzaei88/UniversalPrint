plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.universalprint.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.universalprint.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "0.11.0"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild { cmake { cppFlags += "" } }
    }
    externalNativeBuild {
        cmake { path = file("../native/foo2zjs/CMakeLists.txt") }
    }
}
