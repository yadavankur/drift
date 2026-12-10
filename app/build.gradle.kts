plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "app.drift"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.drift"
        minSdk = 26
        targetSdk = 34
        versionCode = 64
        versionName = "0.54.0"
    }

    // A fixed key so every build installs as an update over the last one.
    signingConfigs {
        create("drift") {
            storeFile = rootProject.file("keystore/drift.jks")
            storePassword = "driftdrift"
            keyAlias = "drift"
            keyPassword = "driftdrift"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("drift")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("drift")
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
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.core:core-ktx:1.13.1")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-cast:1.4.1")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.guava:guava:33.3.0-android")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Reading and writing song tags (#22), and carrying tags across a trim (#17).
    implementation("net.jthink:jaudiotagger:3.0.1")
    // Music servers (#56): HTTPS with certificate pinning, and a cache for offline play.
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("androidx.media3:media3-database:1.4.1")
    // QR code of the sharing address (#60).
    implementation("com.google.zxing:core:3.5.3")
    // Help pages (#65): bundled HTML served to a locked-down WebView.
    implementation("androidx.webkit:webkit:1.11.0")
    // Home-screen widgets (#68).
    implementation("androidx.glance:glance-appwidget:1.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // real JSON for unit tests (Android's is a stub)
}
