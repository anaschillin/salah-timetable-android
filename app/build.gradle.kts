plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "io.github.anaschillin.salah"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.anaschillin.salah.offline"
        manifestPlaceholders["appDisplayName"] = "Salah Timetable"
        minSdk = 26
        targetSdk = 35
        versionCode = 78
        versionName = "0.2.74-poc"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    signingConfigs {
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
            // Distinct package ID keeps the previously installed PoC and its data intact.
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            manifestPlaceholders["appDisplayName"] = "Salah Timetable Preview"
            signingConfig = signingConfigs.getByName("previewDebug")
        }
        release {
            isMinifyEnabled = false
            isDebuggable = false
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric must inflate Material theme and view resources to catch
        // startup regressions that ordinary Kotlin unit tests cannot detect.
        unitTests.isIncludeAndroidResources = true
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
