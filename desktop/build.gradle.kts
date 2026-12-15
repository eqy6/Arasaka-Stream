import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// réglages locaux (jamais publiés) : jeton TMDB
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val tmdbToken: String = localProps.getProperty("tmdb.token", "")

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

// Code partagé avec l'app Android (lecture des sites, TMDB) : mêmes fichiers, pas de copie
sourceSets.main {
    kotlin.srcDir("../app/src/main/java")
    kotlin.include(
        "com/tvstream/app/data/SiteParser.kt",
        "com/tvstream/app/data/Models.kt",
        "com/tvstream/app/data/SearchSort.kt",
        "com/tvstream/app/data/Tmdb.kt",
        "com/tvstream/app/data/Profiles.kt",
        "com/tvstream/desktop/**",
        "com/tvstream/app/adblock/AdBlockerPc.kt",   // version PC du bloqueur (desktop/src/main/kotlin)
    )
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.json)
    implementation(libs.coil3.compose)
    implementation(libs.coil3.network.okhttp)
    implementation("net.java.dev.jna:jna-platform:5.15.0")   // fenêtre du lecteur intégrée dans l'app (Windows)
}

compose.desktop {
    application {
        mainClass = "com.tvstream.desktop.MainKt"
        jvmArgs += "-Dtmdb.token=$tmdbToken"
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "Arasaka"
            packageVersion = "1.0.0"
            description = "Arasaka - films, séries et animés"
            vendor = "Arasaka"
            windows {
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
            }
        }
    }
}
