plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.corridafilter"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.corridafilter"
        minSdk = 24          // dispatchGesture exige API 24+
        targetSdk = 34
        versionCode = 16
        versionName = "1.16"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

// ML Kit bundled mantém o OCR local e disponível sem baixar modelo em tempo de execução.
dependencies {
    // Modelo Latin bundled: OCR funciona sem download de modelo no primeiro uso.
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
