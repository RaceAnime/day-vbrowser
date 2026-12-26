import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.dayvbrowser.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dayvbrowser.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 3100
        versionName = "3.1.0"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val keystorePath = System.getenv("KEYSTORE_FILE")
    val hasReleaseSigning = !keystorePath.isNullOrBlank() && File(keystorePath).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = File(keystorePath!!)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Required so OpenVPN 2.x can exec libovpnexec.so directly from nativeLibraryDir on Android 10-16
            useLegacyPackaging = true
            pickFirsts += "**/libc++_shared.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Mozilla GeckoView (MPL-2.0): genuine Firefox WebExtensions (.xpi), DoH, ContentBlocking
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:136.0.20250317200840")

    // NewPipeExtractor (GPL-3.0, pure Java, ~2 MB): extracts ALL YouTube HD qualities (4K/1440p/1080p/720p/Audio)
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")

    // WireGuard official Android VPN tunnel engine (Apache-2.0): native built-in VpnService
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    // Embedded native OpenVPN engine (ics-openvpn 2.x + OpenVPN 3, Apache-2.0 AAR): ZERO external app required!
    implementation("com.fleetvpn:openvpn:1.0.15")

    // FFmpeg Media Studio (16KB-ready arm64-v8a build, LGPL-3.0)
    implementation("com.mrljdx:ffmpeg-kit-full:6.1.4")

    // Built-in Media3 / ExoPlayer video & audio player (+ HLS .m3u8 live streaming)
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    // Biometric unlock for Private Vault
    implementation("androidx.biometric:biometric:1.1.0")

    // Archive extraction (ZIP / TAR / GZ)
    implementation("org.apache.commons:commons-compress:1.27.1")

    // QR code generation for LAN Wi-Fi File Share
    implementation("com.google.zxing:core:3.5.3")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
