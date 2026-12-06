import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing. Two paths, chosen by whether keystore.properties exists in the repo root (gitignored, see RELEASING.md):
//  - present: the release build, APK and bundle, is signed with that upload key. This is the only path for Google Play.
//  - absent: the release APK is signed with the debug key, so it installs over the debug-signed copy on the author's phone.
//    That is for local builds only, and the build prints a warning when it happens. The Play bundle is never made that
//    way: its tasks stop the build instead (see the guard below). Both also apply when keystore.properties points at
//    a copy of the debug key, which has the alias androiddebugkey.
// A file that exists but is empty or incomplete stops the build, it never falls back silently.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) keystorePropsFile.inputStream().use { load(it) }
}
val hasReleaseKey = keystorePropsFile.isFile
// The debug key can also arrive through keystore.properties (a copy of the debug keystore); its alias gives it away.
val signedWithDebugKey = !hasReleaseKey || keystoreProps.getProperty("keyAlias") == "androiddebugkey"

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
            // No keystore is committed. keystore.properties picks the upload key; without it the debug key signs the
            // build (see the top of this file), so it installs over the existing app.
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

// A release build signed with the debug key (no keystore.properties, or one that names the debug key).
val debugKeyWhy = if (hasReleaseKey) "keystore.properties names the debug key" else "no keystore.properties"

// The APK may be signed that way, for local use. Say so, loudly, at the end of the build (the last thing on screen).
// Other builds stay quiet.
if (signedWithDebugKey) {
    val warning = """
        |
        |*** WARNING: $debugKeyWhy, so this release build is signed with the DEBUG key. ***
        |*** Local use only. Google Play rejects it. For Play, use the upload key in keystore.properties (see docs/play/RELEASING.md). ***
        |""".trimMargin()
    tasks.matching { it.name == "assembleRelease" }.configureEach {
        doLast { logger.warn(warning) }
    }
}

// The Play bundle is the public build. Every task that makes or signs it (bundleRelease, signReleaseBundle,
// packageReleaseBundle, and "bundle", which runs them) is refused before anything runs, also under -q, when:
//  - it would be signed with the debug key: a warning can scroll past or be silenced, and Play rejects the upload;
//  - -PlauncherIcon=false is set: that is for the author's own APK (assembleRelease), and the public build always
//    shows the app-list icon.
fun isReleaseBundleTask(name: String) = name == "bundleRelease" || name.endsWith("ReleaseBundle")
// Android Studio's "Generate Signed App Bundle" hands its own key to the build, in place of the one configured here.
val keyInjectedByStudio = providers.gradleProperty("android.injected.signing.store.file").isPresent
gradle.taskGraph.whenReady {
    val bundle = allTasks.firstOrNull { it.project == project && isReleaseBundleTask(it.name) } ?: return@whenReady
    if (signedWithDebugKey && !keyInjectedByStudio) {
        throw GradleException(
            "${bundle.name} makes the Google Play bundle, and $debugKeyWhy, so it would be signed with the DEBUG key. " +
                "Put the upload key in keystore.properties (see docs/play/RELEASING.md). For a local build use assembleRelease."
        )
    }
    if (launcherIcon != "true") {
        throw GradleException("${bundle.name} makes the Google Play bundle, which must show the app-list icon: drop -PlauncherIcon=false.")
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
