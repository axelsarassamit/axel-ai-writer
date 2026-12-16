plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")

fun escapeBuildConfigString(raw: String?): String =
    (raw ?: "").replace(Regex("[\\s\"']+"), "").replace("\\", "\\\\")

val googleDesktopClientId = escapeBuildConfigString(System.getenv("GOOGLE_DESKTOP_CLIENT_ID"))
val googleDesktopClientSecret = escapeBuildConfigString(System.getenv("GOOGLE_DESKTOP_CLIENT_SECRET"))

android {
    namespace = "com.axel.aiwriter"
    compileSdk = 35

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.axel.aiwriter"
        minSdk = 26
        targetSdk = 35
        versionCode = 46
        versionName = "2.2.3"

        buildConfigField("String", "GOOGLE_DESKTOP_CLIENT_ID", "\"$googleDesktopClientId\"")
        buildConfigField("String", "GOOGLE_DESKTOP_CLIENT_SECRET", "\"$googleDesktopClientSecret\"")
    }

    signingConfigs {
        create("release") {
            if (!releaseKeystorePath.isNullOrBlank()) {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (!releaseKeystorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
