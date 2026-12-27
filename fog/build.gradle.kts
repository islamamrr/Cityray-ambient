plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// The Fog of War map, as a library: used by :fogapp on its own and by the Ambient app.
android {
    namespace = "dev.carapps.fog"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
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
    implementation(project(":carlib"))
    // Map tiles, panning and zooming. Apache 2.0, no Google services needed.
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    testImplementation("junit:junit:4.13.2")
}
