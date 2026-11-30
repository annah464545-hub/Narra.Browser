plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.narra.browser"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.narra.browser"
        minSdk = 29
        targetSdk = 35
        versionCode = 108
        versionName = "v1.0.8"
    }

    signingConfigs {
        create("release") {
            storeFile = file("iptv.keystore")
            storePassword = "iptvpass"
            keyAlias = "iptv"
            keyPassword = "iptvpass"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    lint {
        checkReleaseBuilds = false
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
