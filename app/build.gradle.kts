plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "safeguard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "safeguard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = runNumber
        versionName = "1.3.$runNumber"
    }

    signingConfigs {
        // Chave fixa de teste, guardada no repositório para que cada APK novo
        // instale por cima do anterior. Não serve para publicar na Play Store.
        create("safeguard") {
            storeFile = file("safeguard-debug.keystore")
            storePassword = "safeguard"
            keyAlias = "safeguard"
            keyPassword = "safeguard"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("safeguard")
        }
        debug {
            signingConfig = signingConfigs.getByName("safeguard")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core"))
}
