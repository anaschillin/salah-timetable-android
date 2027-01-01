import java.security.KeyStore
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// Release credentials are provided only for an explicit signing run on a trusted machine.
val signRelease = providers.gradleProperty("signRelease").orNull?.toBooleanStrict() ?: false
fun releaseSetting(name: String) = providers.environmentVariable("SALAH_RELEASE_$name")
    .orNull?.takeIf { it.isNotBlank() } ?: error("Missing SALAH_RELEASE_$name for signed release")

android {
    namespace = "io.github.anaschillin.salah"
    compileSdk = 36
    defaultConfig {
        applicationId = "salah.timetable.com"
        manifestPlaceholders["appDisplayName"] = "Salah Timetable"
        minSdk = 26
        targetSdk = 36
        versionCode = 84
        versionName = "0.2.80-poc"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    signingConfigs {
        if (signRelease) {
            create("production") {
                val keystore = file(releaseSetting("STORE_FILE"))
                require(keystore.isFile) { "Release keystore file is unavailable" }
                storeFile = keystore
                storePassword = releaseSetting("STORE_PASSWORD")
                keyAlias = releaseSetting("KEY_ALIAS")
                keyPassword = releaseSetting("KEY_PASSWORD")
                val store = KeyStore.getInstance(keystore, storePassword!!.toCharArray())
                val certificate = requireNotNull(store.getCertificate(keyAlias)) { "Release certificate unavailable" }
                val fingerprint = MessageDigest.getInstance("SHA-256")
                    .digest(certificate.encoded).joinToString("") { "%02x".format(it) }
                require(fingerprint != "84de5179bd9e6fc41b274d0c40908e833e1e82b1284c95a32f66cb30dbc19890") {
                    "The public Preview certificate cannot sign a production release"
                }
            }
        }
        // A deliberately non-secret, NON-PRODUCTION key; use only for Preview APKs.
        // Never use this signing config for an actual release.
        create("previewDebug") {
            storeFile = file("signing/preview-debug.jks")
            storePassword = "salah-preview-only"
            keyAlias = "salah-preview"
            keyPassword = "salah-preview-only"
        }
    }
    buildTypes {
        getByName("debug") {
            versionNameSuffix = "-preview"
            manifestPlaceholders["appDisplayName"] = "Salah Timetable Preview"
            signingConfig = signingConfigs.getByName("previewDebug")
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signRelease) signingConfig = signingConfigs.getByName("production")
        }
        // A disposable emulator app with release sources and optimization. The public
        // test signer is restricted to a separate package marked testOnly.
        create("releaseSmoke") {
            initWith(getByName("release"))
            applicationIdSuffix = ".smoketest"
            signingConfig = signingConfigs.getByName("previewDebug")
            matchingFallbacks += "release"
        }
    }
    sourceSets.getByName("releaseSmoke").java.srcDir("src/release/java")
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric must inflate Material theme and view resources to catch
        // startup regressions that ordinary Kotlin unit tests cannot detect.
        unitTests.isIncludeAndroidResources = true
    }
}
androidComponents {
    // The Preview package and its private timetable data predate the production ID.
    onVariants(selector().withBuildType("debug")) {
        it.applicationId.set("io.github.anaschillin.salah.offline.preview")
    }
    onVariants(selector().all()) {
        if (it.buildType in setOf("release", "releaseSmoke")) {
            it.packaging.resources.excludes.add("org/bouncycastle/pqc/**")
        }
    }
}

dependencies {
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("com.google.android.material:material:1.14.0")
    testImplementation("junit:junit:4.13.2")
    // Test-only JVM Android runtime: validates SQLite reopen/retention without a device.
    testImplementation("org.robolectric:robolectric:4.16.1")
}


// Full test failures in CI, so emulator/Robolectric issues can be diagnosed.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    // Use the same canonical Maven Central endpoint as Gradle; Robolectric
    // otherwise fetches large test-only SDK jars from repo1 (CI HTTP 429).
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    systemProperty("widgetPreviewDir", layout.buildDirectory.dir("widget-previews").get().asFile.absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
