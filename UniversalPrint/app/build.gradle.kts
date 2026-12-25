plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

dependencies {
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.print:print:1.1.0")
    testImplementation("junit:junit:4.13.2")
}

android {
    namespace = "com.universalprint.app"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.universalprint.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 36
        versionName = "0.18.3"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    externalNativeBuild {
        cmake { path = file("../native/foo2zjs/CMakeLists.txt") }
    }
}
