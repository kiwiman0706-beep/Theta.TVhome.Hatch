plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.thetahatch.lab"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.thetahatch.lab"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1"
        ndk { abiFilters += "armeabi-v7a" }
    }
    sourceSets["main"].java.srcDir("../app/src/main/java/app/thetahatch/tvhome/video")
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation("dev.jdtech.mpv:libmpv:1.0.0") }
