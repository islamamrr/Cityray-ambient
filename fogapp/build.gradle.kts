plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Fog of War on its own. The map itself lives in :fog, which the Ambient app also uses.
android {
    namespace = "dev.carapps.fogapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.carapps.fog"
        minSdk = 26
        targetSdk = 30
        versionCode = 4
        versionName = "0.4"
    }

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
}

dependencies {
    implementation(project(":fog"))
}
