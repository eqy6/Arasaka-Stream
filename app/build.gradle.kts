plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.tvstream.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.tvstream.app"
        minSdk = 28          // Android 9 : box opérateurs + Google TV
        targetSdk = 34
        versionCode = 4
        versionName = "1.2.0"
        // dépôt GitHub (public) dont les releases servent aux mises à jour automatiques
        buildConfigField("String", "UPDATE_REPO", "\"eqy6/arasaka\"")
    }

    // Deux APK : TV (télécommande, menu à gauche) et téléphone (tactile, barre en bas)
    flavorDimensions += "device"
    productFlavors {
        create("tv") {
            dimension = "device"
            buildConfigField("boolean", "IS_TV", "true")
            resValue("string", "app_name", "Arasaka")
        }
        create("mobile") {
            dimension = "device"
            applicationIdSuffix = ".mobile"     // installable à côté de la version TV
            buildConfigField("boolean", "IS_TV", "false")
            resValue("string", "app_name", "Arasaka")
        }
    }

    buildTypes {
        release {
            // APK sideload : signé avec la clé debug pour être installable directement.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.coil.compose)
    testImplementation("junit:junit:4.13.2")
}
