import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The version lives in release.json, which also tells the app what the newest release is.
val release = JsonSlurper().parse(file("release.json")) as Map<*, *>

android {
    namespace = "dev.carapps.ambient"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.carapps.ambient"
        minSdk = 26
        // The head unit runs Android 11, so target it directly.
        targetSdk = 30
        versionCode = (release["versionCode"] as Number).toInt()
        versionName = release["versionName"] as String
    }

    // A fixed key committed to the repo, so each new build installs over the last one.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.testLogging { showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        }
    }
}

dependencies {
    implementation(project(":carlib"))
    // The Fog of War map, its recorder, and the phone's positions, which the places use too.
    implementation(project(":fog"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
}
