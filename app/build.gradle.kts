plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Numéro de version : donné par GitHub Actions (numéro du build), pour que l'appli sache s'il y a plus récent.
val numeroBuild = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toIntOrNull() ?: 0

android {
    namespace = "fr.nexusai.rangement"
    compileSdk = 34

    defaultConfig {
        applicationId = "fr.nexusai.rangement"
        minSdk = 30
        targetSdk = 34
        versionCode = 1000 + numeroBuild
        versionName = "3.0.$numeroBuild"
        // Dépôt public où l'appli cherche les mises à jour
        buildConfigField("String", "DEPOT_MAJ", "\"agencyoverseas/NexusAI-Rangement-releases\"")
        buildConfigField("String", "DEPOT_SECOURS", "\"agencyoverseas/NexusAI-Rangement\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // Deux applis depuis le même code : « standard » (projet de travail) et « pro » (tout débloqué),
    // installables côte à côte sur le même téléphone.
    flavorDimensions += "edition"
    productFlavors {
        create("standard") {
            dimension = "edition"
            resValue("string", "app_name", "NexusAI Rangement")
            buildConfigField("boolean", "PRO", "false")
            buildConfigField("String", "APK_NOM", "\"NexusAI-Rangement.apk\"")
        }
        create("pro") {
            dimension = "edition"
            applicationIdSuffix = ".pro"
            resValue("string", "app_name", "NexusAI Rangement Pro")
            buildConfigField("boolean", "PRO", "true")
            buildConfigField("String", "APK_NOM", "\"NexusAI-Rangement-Pro.apk\"")
        }
    }

    signingConfigs {
        // Clé fixe incluse dans le projet : chaque nouvelle version s'installe par-dessus l'ancienne.
        create("nexusai") {
            storeFile = file("nexusai-rangement.keystore")
            storePassword = "nexusai2026"
            keyAlias = "nexusai"
            keyPassword = "nexusai2026"
            // v1 + v2 + v3 : certains installateurs (Xiaomi/HyperOS) refusent un APK signé en v2 seul
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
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

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.media3:media3-transformer:1.4.1")
    implementation("androidx.media3:media3-effect:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")
}
