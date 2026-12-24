plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.mapcreator.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.mapcreator.ps1ps2"
        minSdk = 24
        targetSdk = 34
        // GitHub Actions numera cada compilación para que Android acepte instalarla sobre la anterior.
        val n = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = n
        versionName = "1.0.$n"
    }
    // Clave fija de uso personal: permite actualizar sin desinstalar (y sin perder los proyectos).
    // No sirve para publicar en Google Play; para eso hay que crear una clave privada propia.
    signingConfigs {
        create("personal") {
            storeFile = file("clave-personal.p12")
            storeType = "pkcs12"
            storePassword = "mapcreator"
            keyAlias = "mapcreator"
            keyPassword = "mapcreator"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("personal") }
        getByName("release") { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("personal") }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false; abortOnError = false }
}

dependencies {
    implementation(project(":ui"))
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
}
