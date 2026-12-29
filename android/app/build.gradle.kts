plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.sagar.superconverter"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.sagar.superconverter"
        // ML Kit Document Scanner requires API 23 or newer; Play Store release targets Android 16 (API 36).
        minSdk = 23
        targetSdk = 36
        versionCode = 13
        versionName = "1.1.2"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
}
