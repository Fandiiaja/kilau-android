plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

import java.util.Base64

// Kunci DEBUG bersama (base64 di repo) supaya tanda tangan APK sama di
// setiap build CI. Tanpa ini, runner GitHub membuat kunci debug acak
// tiap build dan Android menolak update menimpa versi sebelumnya
// ("package conflicts"), sehingga OTA tidak bisa memasang.
// Ini bukan kunci rilis Play Store.
val debugKeystore = file("debug.keystore")
val debugKeystoreB64 = file("debug.keystore.b64")
if (!debugKeystore.exists() && debugKeystoreB64.exists()) {
    debugKeystore.writeBytes(
        Base64.getMimeDecoder().decode(debugKeystoreB64.readText())
    )
}

val buildNo = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 0
val ytKey = (project.findProperty("youtubeKey") as String?) ?: ""

android {
    namespace = "id.kilau.app"
    compileSdk = 35

    signingConfigs {
        getByName("debug") {
            val ks = file("debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    defaultConfig {
        applicationId = "id.kilau.app"
        minSdk = 28
        targetSdk = 35
        versionCode = maxOf(buildNo, 1) + 20
        versionName = "0.2.$buildNo"
        buildConfigField("int", "BUILD_NUMBER", buildNo.toString())
        buildConfigField("String", "YT_KEY", "\"$ytKey\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")

    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    implementation("androidx.camera:camera-core:1.4.0")
    implementation("androidx.camera:camera-camera2:1.4.0")
    implementation("androidx.camera:camera-lifecycle:1.4.0")
    implementation("androidx.camera:camera-view:1.4.0")
    implementation("com.google.guava:guava:33.4.0-android")
}
