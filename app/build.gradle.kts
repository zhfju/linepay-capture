import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun signingProp(key: String, default: String = ""): String =
    (localProps.getProperty(key) ?: System.getenv(key) ?: default).trim()

val releaseStorePath = signingProp("SIGNING_STORE_FILE")
val releaseStoreFile = if (releaseStorePath.isNotEmpty()) file(releaseStorePath) else null
val releaseStorePass = signingProp("SIGNING_STORE_PASSWORD")
val releaseKeyAlias = signingProp("SIGNING_KEY_ALIAS")
val releaseKeyPass = signingProp("SIGNING_KEY_PASSWORD", releaseStorePass)
val hasReleaseSigning = releaseStoreFile != null &&
    releaseStoreFile.exists() &&
    releaseStorePass.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty()

android {
    // TODO: 請將 com.example.paymentcapture 替換為你自己的反向網域套件名稱
    namespace = "com.example.paymentcapture"
    compileSdk = 35

    defaultConfig {
        // TODO: 請替換為你自己的 applicationId（一旦上架或安裝後更換會視為不同 App）
        applicationId = "com.example.paymentcapture"
        minSdk = 24
        targetSdk = 34
        // TODO: 依你的發行計畫調整 versionCode 與 versionName
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePass
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
