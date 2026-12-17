import java.util.Properties

// réglages locaux (jamais publiés) : clé de signature, jeton TMDB
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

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
        versionCode = 14
        versionName = "1.5.4"
        // dépôt GitHub (public) dont les releases servent aux mises à jour automatiques
        buildConfigField("String", "UPDATE_REPO", "\"eqy6/Arasaka-Stream\"")
        // jeton TMDB (affiches, images, distribution) : dans local.properties, vide si absent
        buildConfigField("String", "TMDB_TOKEN", "\"${localProps.getProperty("tmdb.token", "")}\"")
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

    // Clé de signature stable, rangée hors du dépôt (chemin dans local.properties : arasaka.keystore=...).
    // C'est la clé qui signait déjà les versions précédentes : les mises à jour s'installent par-dessus.
    // Sans ce réglage (autre PC), repli sur la clé debug de la machine.
    val keystorePath = localProps.getProperty("arasaka.keystore")?.takeIf { file(it).exists() }
    signingConfigs {
        if (keystorePath != null) create("arasaka") {
            storeFile = file(keystorePath)
            storePassword = localProps.getProperty("arasaka.storePassword", "android")
            keyAlias = localProps.getProperty("arasaka.keyAlias", "androiddebugkey")
            keyPassword = localProps.getProperty("arasaka.keyPassword", "android")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("arasaka") ?: signingConfigs.getByName("debug")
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
