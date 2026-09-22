plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.axel.aiwriter"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.axel.aiwriter"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
}
