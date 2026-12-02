plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.example.blejsonsender"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.blejsonsender"
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"

    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {

    implementation(libs.play.services.wearable)
    implementation(libs.wear)
    // Wear OS UI toolkit
    implementation ("androidx.wear:wear:1.2.0")
// (opzionale) supporto per APK standalone
    compileOnly ("com.google.android.wearable:wearable:2.8.1")
    annotationProcessor ("com.google.android.wearable:wearable:2.8.1")
}