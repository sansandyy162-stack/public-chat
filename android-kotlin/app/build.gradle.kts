import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// FCM push: google-services.json dibuat Mas Dien dari proyek Firebase-nya
// (package com.masdien.privatechat) dan diletakkan di folder app/ ini.
// Selama file belum ada, plugin google-services TIDAK diterapkan dan
// BuildConfig.FCM_ENABLED=false, sehingga build tetap aman dan aplikasi
// tidak menyentuh Firebase sama sekali. Begitu file ditaruh + push,
// plugin aktif, FCM_ENABLED=true, dan workflow menerbitkan APK ke Release.
val googleServicesFile = file("google-services.json")
val fcmEnabled = googleServicesFile.exists()
if (fcmEnabled) {
    apply(plugin = "com.google.gms.google-services")
}

// Signing rilis memakai keystore proyek yang sama dengan APK Capacitor
// (disuplai CI lewat secrets -> keystore.properties, tidak pernah di-commit).
// Tanpa file itu, build rilis jatuh ke debug signing supaya tetap bisa diuji.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
if (keystorePropsFile.exists()) {
    keystoreProps.load(FileInputStream(keystorePropsFile))
}
val hasReleaseKeystore = keystorePropsFile.exists() &&
    keystoreProps.getProperty("storeFile") != null

android {
    namespace = "com.masdien.privatechat"
    compileSdk = 36

    defaultConfig {
        buildConfigField("boolean", "FCM_ENABLED", fcmEnabled.toString())
        // Package sama dengan APK Capacitor supaya bisa upgrade di HP
        // yang sudah memasang versi lama (signing key sama).
        applicationId = "com.masdien.privatechat"
        minSdk = 24
        targetSdk = 36
        versionCode = 7
        versionName = "2.5"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Firebase Cloud Messaging (push notifikasi). BoM 35.3.0 memetakan
    // firebase-messaging 26.0.3; modul -ktx sudah dihapus dari BoM sejak
    // v34, jadi pakai modul utama (API Kotlin-nya sudah di dalamnya).
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-messaging")
}
