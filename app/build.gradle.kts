import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.markfoundry.keyboard"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.markfoundry.keyboard"
        // 30 = Android 11: first release with the inline-autofill IME API.
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            // Local release builds use the debug key so they install. No keystore is committed.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The keyboard has no network code, so keep the APK free of extras too.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

// Deliberately no runtime dependencies beyond the Kotlin stdlib: size and startup time are the product.
dependencies {
    testImplementation("junit:junit:4.13.2")
}
