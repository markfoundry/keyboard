import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Optional release signing: keystore.properties in the repo root (gitignored, see README). Without it the release
// build is signed with the debug key, which is what the installed app uses, so it must stay the default.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
val hasReleaseKey = !keystoreProps.isEmpty

// -PlauncherIcon=false builds the app without an app-list icon (the manifest default of the LauncherAlias, which the
// "Show in Apps" switch then turns on). It is for the author's own phone and is never set in gradle.properties; every
// other build shows the icon. Only the two exact words are accepted, so a typo cannot silently change the default.
val launcherIcon = (providers.gradleProperty("launcherIcon").orNull ?: "true").also {
    if (it != "true" && it != "false") throw GradleException("launcherIcon must be true or false, not '$it'")
}

android {
    namespace = "com.markfoundry.keyboard"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.markfoundry.keyboard"
        // 30 = Android 11: the WindowInsets.Type API (navigation bar and gesture insets) that the view and the
        // settings screen rely on.
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
        manifestPlaceholders["launcherIcon"] = launcherIcon
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                fun prop(name: String) = keystoreProps.getProperty(name)?.takeIf { it.isNotBlank() }
                    ?: throw GradleException("keystore.properties is missing '$name'")
                // A relative storeFile is read from the repo root; "~/" is the home folder.
                val path = prop("storeFile").let { if (it.startsWith("~/")) System.getProperty("user.home") + it.drop(1) else it }
                storeFile = rootProject.file(path).also {
                    if (!it.isFile) throw GradleException("keystore.properties: storeFile $it does not exist")
                }
                storePassword = prop("storePassword")
                keyAlias = prop("keyAlias")
                keyPassword = prop("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // No keystore is committed. keystore.properties picks the release key; without it the debug key signs the
            // build, so it installs over the existing app.
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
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
        // Several tests read the shipped dictionary and font files straight from src/main/assets, so they must run
        // again when those change (Gradle would otherwise reuse a cached pass).
        unitTests.all { it.inputs.dir("src/main/assets").withPropertyName("shippedAssets") }
        // The release hygiene test reads the backup rules and the manifest.
        unitTests.all { it.inputs.dir("src/main/res/xml").withPropertyName("backupRules") }
        unitTests.all { it.inputs.file("src/main/AndroidManifest.xml").withPropertyName("manifest") }
        // ...and the root gradle.properties, to check the personal icon flag is never committed there.
        unitTests.all { it.inputs.file(rootProject.file("gradle.properties")).withPropertyName("gradleProperties") }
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
