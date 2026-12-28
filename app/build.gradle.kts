plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ru.mazda3bl.diagnostic"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.mazda3bl.diagnostic"
        minSdk = 26
        targetSdk = 35
        versionCode = 73
        versionName = "0.26.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        val ciDebugKeystore = System.getenv("MAZDA_DEBUG_KEYSTORE_PATH")
        if (!ciDebugKeystore.isNullOrBlank()) {
            create("debugCi") {
                storeFile = rootProject.file(ciDebugKeystore)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        create("release") {
            storeFile = file(System.getenv("MAZDA_KEYSTORE_PATH") ?: "signing/mazda3bl-release.jks")
            storePassword = System.getenv("MAZDA_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("MAZDA_KEY_ALIAS")
            keyPassword = System.getenv("MAZDA_KEY_PASSWORD")
        }
    }

    buildTypes {
        if (!System.getenv("MAZDA_DEBUG_KEYSTORE_PATH").isNullOrBlank()) {
            getByName("debug") {
                signingConfig = signingConfigs.getByName("debugCi")
            }
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
