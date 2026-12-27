import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// OAuth2 client_id yalnızca local.properties üzerinden okunur (git'e girmez).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val oauthClientIdRaw = localProps.getProperty("labmate.oauth.clientId", "")
val oauthClientId = oauthClientIdRaw
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val oauthRedirectUri = when {
    oauthClientIdRaw.isBlank() -> "labmate://oauth"
    !oauthClientIdRaw.contains(".apps.googleusercontent.com") -> "labmate://oauth"
    oauthClientIdRaw.substringBefore(".apps.googleusercontent.com").isBlank() -> "labmate://oauth"
    else -> "com.googleusercontent.apps." +
        oauthClientIdRaw.substringBefore(".apps.googleusercontent.com") +
        ":/oauth2redirect"
}
val oauthRedirectScheme = oauthRedirectUri.substringBefore(":")

android {
    namespace = "com.labmate.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.labmate.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "2.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "OAUTH_CLIENT_ID", "\"$oauthClientId\"")
        buildConfigField("String", "OAUTH_REDIRECT_URI", "\"$oauthRedirectUri\"")
        buildConfigField("String", "OAUTH_REDIRECT_SCHEME", "\"$oauthRedirectScheme\"")
        manifestPlaceholders["oauthRedirectScheme"] = oauthRedirectScheme
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        viewBinding = true
        buildConfig = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/DEPENDENCIES"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.2")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    // Hilt is optional, omitting for now to avoid build failures due to missing root setup
    // Security
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.biometric:biometric:1.2.0-alpha05")
    
    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    
    // OAuth2 (Play Services'siz) + saf REST
    implementation("androidx.browser:browser:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    
    // Utilities
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("net.objecthunter:exp4j:0.4.8")
    implementation("io.github.java-diff-utils:java-diff-utils:4.12")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    
    // ML Kit Language ID
    implementation("com.google.mlkit:language-id:17.0.6")

    // Apache POI
    implementation("org.apache.poi:poi-ooxml:5.2.5")
    implementation("org.apache.poi:poi-scratchpad:5.2.5")
    
    // Vosk
    implementation("com.alphacephei:vosk-android:0.3.47")
    
    // Coroutines Play Services
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.7.3")
    
    // Accompanist
    implementation("com.google.accompanist:accompanist-flowlayout:0.34.0")

    // Room
    val room_version = "2.6.1"
    implementation("androidx.room:room-runtime:$room_version")
    implementation("androidx.room:room-ktx:$room_version")
    ksp("androidx.room:room-compiler:$room_version")

    // CameraX (Eller Serbest El Hareketi Kontrolü)
    val camerax_version = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax_version")
    implementation("androidx.camera:camera-camera2:$camerax_version")
    implementation("androidx.camera:camera-lifecycle:$camerax_version")

    implementation("com.google.code.gson:gson:2.11.0")
    
    // ML Kit
    implementation("com.google.mlkit:text-recognition:16.0.0")

    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // Unit testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.13.12")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("kxml2:kxml2:2.3.0")
}
