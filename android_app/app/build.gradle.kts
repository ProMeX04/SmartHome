import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use(::load)
    }
}

android {
    namespace = "com.lyratmini.jarvis"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lyratmini.jarvis"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField(
            "String",
            "GEMINI_API_KEY",
            "\"${localProperties.getProperty("GEMINI_API_KEY", "")}\""
        )
        buildConfigField(
            "String",
            "FIREBASE_API_KEY",
            "\"${localProperties.getProperty("FIREBASE_API_KEY", localProperties.getProperty("GEMINI_API_KEY", ""))}\""
        )
        buildConfigField(
            "String",
            "FIREBASE_PROJECT_ID",
            "\"${localProperties.getProperty("FIREBASE_PROJECT_ID", "")}\""
        )
        buildConfigField(
            "String",
            "FIREBASE_APP_ID",
            "\"${localProperties.getProperty("FIREBASE_APP_ID", "")}\""
        )
        buildConfigField("String", "GEMINI_MODEL", "\"gemini-3.1-flash-live-preview\"")
        buildConfigField(
            "String",
            "MQTT_HOST",
            "\"${localProperties.getProperty("MQTT_HOST", "")}\""
        )
        buildConfigField(
            "int",
            "MQTT_PORT",
            localProperties.getProperty("MQTT_PORT", "8883")
        )
        buildConfigField(
            "String",
            "MQTT_USERNAME",
            "\"${localProperties.getProperty("MQTT_USERNAME", "")}\""
        )
        buildConfigField(
            "String",
            "MQTT_PASSWORD",
            "\"${localProperties.getProperty("MQTT_PASSWORD", "")}\""
        )
    }

    buildFeatures {
        buildConfig = true
        compose = true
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
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.json:json:20240303")
    implementation(platform("com.google.firebase:firebase-bom:34.13.0"))
    implementation("com.google.firebase:firebase-ai")

    // HiveMQ MQTT Client for device control
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
