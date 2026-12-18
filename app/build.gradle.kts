plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

import java.util.Properties

val externalSigningProps = Properties().apply {
    val propFile = rootProject.file("signing.properties")
    if (propFile.exists()) {
        propFile.inputStream().use { load(it) }
    }
}

val hasExternalReleaseSigning = listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { key ->
    !externalSigningProps.getProperty(key).isNullOrBlank() || !System.getenv("LAN_AUDIT_${key.uppercase()}").isNullOrBlank()
}

android {
    namespace = "com.lanaudit.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lanaudit.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 26
        versionName = "4.9.20"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    flavorDimensions += "edition"
    productFlavors {
        create("personal") {
            dimension = "edition"
            applicationId = "com.lanaudit.app"
            versionNameSuffix = "-personal"
            buildConfigField("Boolean", "IS_PUBLIC_EDITION", "false")
            manifestPlaceholders["appLabel"] = "LAN Audit"
        }
        create("publicCandidate") {
            dimension = "edition"
            applicationId = "com.lanaudit.publicapp"
            versionNameSuffix = "-beta1"
            buildConfigField("Boolean", "IS_PUBLIC_EDITION", "true")
            manifestPlaceholders["appLabel"] = "LAN Audit"
        }
    }

    signingConfigs {
        if (hasExternalReleaseSigning) {
            create("externalRelease") {
                val sf = externalSigningProps.getProperty("storeFile") ?: System.getenv("LAN_AUDIT_STOREFILE")
                storeFile = file(sf)
                storePassword = externalSigningProps.getProperty("storePassword") ?: System.getenv("LAN_AUDIT_STOREPASSWORD")
                keyAlias = externalSigningProps.getProperty("keyAlias") ?: System.getenv("LAN_AUDIT_KEYALIAS")
                keyPassword = externalSigningProps.getProperty("keyPassword") ?: System.getenv("LAN_AUDIT_KEYPASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = false
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasExternalReleaseSigning) {
                signingConfig = signingConfigs.getByName("externalRelease")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.biometric:biometric:1.1.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Pure Java ISO/IEC 18004 QR code encoder & decoder (Apache 2.0, zero network/telemetry)
    implementation("com.google.zxing:core:3.5.3")

    val shizukuVersion = "13.1.5"
    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
