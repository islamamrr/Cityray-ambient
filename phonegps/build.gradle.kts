plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Runs on Islam's phone, not the head unit: sends the phone's GPS to Ambient and Fog of War over Bluetooth.
android {
    namespace = "dev.carapps.ambientgps"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.carapps.ambientgps"
        minSdk = 26
        // 30 keeps Bluetooth permissions granted at install and lets the service start from the
        // "car connected" broadcast; newer phones still install and run it.
        targetSdk = 30
        versionCode = 2
        versionName = "0.2"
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
