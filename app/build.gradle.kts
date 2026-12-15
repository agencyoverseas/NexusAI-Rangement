plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "fr.nexusai.rangement"
    compileSdk = 34

    defaultConfig {
        applicationId = "fr.nexusai.rangement"
        minSdk = 30
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
    }

    signingConfigs {
        // Cle fixe incluse dans le projet : chaque nouvelle version s'installe par-dessus l'ancienne.
        create("nexusai") {
            storeFile = file("nexusai-rangement.keystore")
            storePassword = "nexusai2026"
            keyAlias = "nexusai"
            keyPassword = "nexusai2026"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("nexusai")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("nexusai")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
