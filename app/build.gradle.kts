import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseSigningProperties = Properties().apply {
    val propertiesFile = rootProject.file("release-signing.properties")
    if (propertiesFile.isFile) {
        propertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.example.corridafilter"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.corridafilter"
        minSdk = 24          // dispatchGesture exige API 24+
        targetSdk = 34
        versionCode = 20
        versionName = "1.20"
        buildConfigField("boolean", "SHOW_DIAGNOSTICS", "true")
    }

    signingConfigs {
        create("release") {
            val keyPath = releaseSigningProperties.getProperty("storeFile")
            if (!keyPath.isNullOrBlank()) storeFile = rootProject.file(keyPath)
            storePassword = releaseSigningProperties.getProperty("storePassword")
            keyAlias = releaseSigningProperties.getProperty("keyAlias")
            keyPassword = releaseSigningProperties.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            buildConfigField("boolean", "SHOW_DIAGNOSTICS", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures { buildConfig = true }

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
