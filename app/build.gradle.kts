plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val stableKeystoreFile = file("stable-upload.jks")
val stableStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
val stableKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
val stableKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
val hasStableSigning = stableKeystoreFile.exists() &&
    !stableStorePassword.isNullOrBlank() &&
    !stableKeyAlias.isNullOrBlank() &&
    !stableKeyPassword.isNullOrBlank()

android {
    namespace = "com.example.aigamebuddy"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.aigamebuddy"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.1.3"
    }
    signingConfigs {
        if (hasStableSigning) {
            create("stable") {
                storeFile = stableKeystoreFile
                storePassword = stableStorePassword
                keyAlias = stableKeyAlias
                keyPassword = stableKeyPassword
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (hasStableSigning) signingConfig = signingConfigs.getByName("stable")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    val visionEndpoint = providers.gradleProperty("VISION_API_ENDPOINT").orElse(providers.environmentVariable("VISION_API_ENDPOINT")).getOrElse("")
    val visionModel = providers.gradleProperty("VISION_MODEL_NAME").orElse(providers.environmentVariable("VISION_MODEL_NAME")).getOrElse("gemini-2.5-flash")
    defaultConfig {
        buildConfigField("String", "VISION_API_ENDPOINT", "\"$visionEndpoint\"")
        buildConfigField("String", "VISION_MODEL_NAME", "\"$visionModel\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation(platform("androidx.compose:compose-bom:2025.01.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
