import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.moviznow.app"
    compileSdk = 36

    val fastTest = providers.gradleProperty("fastTest")
        .map { it.equals("true", ignoreCase = true) }
        .getOrElse(false)

    val isPlayBuild = providers.gradleProperty("isPlayBuild")
        .map { it.equals("true", ignoreCase = true) }
        .getOrElse(false)

    defaultConfig {
        applicationId = "com.moviznow.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 15
        versionName = "1.0.14"

        buildConfigField("boolean", "IS_TEST_BUILD", fastTest.toString())
        buildConfigField("boolean", "IS_PLAY_BUILD", isPlayBuild.toString())
        buildConfigField("String", "MOVIZNOW_HOST", if (fastTest) "\"test.moviznow.com\"" else "\"moviznow.com\"")
        buildConfigField("String", "MOVIZNOW_DISPLAY_HOST", if (fastTest) "\"test.moviznow.com\"" else "\"MovizNow.com\"")
        manifestPlaceholders["appLinkHost"] = if (fastTest) "test.moviznow.com" else "moviznow.com"

        val productionBuildTimePkt: String = providers.gradleProperty("productionBuildTimePkt")
            .getOrElse(
                ZonedDateTime.now(ZoneId.of("Asia/Karachi"))
                    .format(DateTimeFormatter.ofPattern("MMM dd, yyyy • hh:mm a", Locale.US))
            )
        buildConfigField(
            "String",
            "PRODUCTION_BUILD_TIME_PKT",
            "\"${productionBuildTimePkt.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "IS_TEST_BUILD", "true")
            buildConfigField("String", "MOVIZNOW_HOST", "\"test.moviznow.com\"")
            buildConfigField("String", "MOVIZNOW_DISPLAY_HOST", "\"test.moviznow.com\"")
            manifestPlaceholders["appLinkHost"] = "test.moviznow.com"
            if (fastTest) {
                applicationIdSuffix = "test"
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(
                    getDefaultProguardFile("proguard-android-optimize.txt"),
                    "proguard-rules.pro"
                )
            }
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            val versionNameStr = defaultConfig.versionName ?: ""
            val isTestVersionName = versionNameStr.contains("test", ignoreCase = true) ||
                versionNameStr.contains("debug", ignoreCase = true) ||
                versionNameStr.contains("dev", ignoreCase = true)
            val isTestRelease = fastTest || isTestVersionName
            buildConfigField("boolean", "IS_TEST_BUILD", isTestRelease.toString())
            buildConfigField("String", "MOVIZNOW_HOST", if (isTestRelease) "\"test.moviznow.com\"" else "\"moviznow.com\"")
            buildConfigField("String", "MOVIZNOW_DISPLAY_HOST", if (isTestRelease) "\"test.moviznow.com\"" else "\"MovizNow.com\"")
            manifestPlaceholders["appLinkHost"] = if (isTestRelease) "test.moviznow.com" else "moviznow.com"
            if (fastTest) {
                applicationIdSuffix = "test"
            }
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = !fastTest
            val sdkRoot = System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME") ?: ""
            val hasNdkInstalled = ! System.getenv("ANDROID_NDK_HOME").isNullOrBlank() ||
                (sdkRoot.isNotBlank() && file("$sdkRoot/ndk").listFiles()?.isNotEmpty() == true) ||
                (sdkRoot.isNotBlank() && file("$sdkRoot/ndk-bundle").exists())
            if (!fastTest && hasNdkInstalled) {
                ndk {
                    debugSymbolLevel = "FULL"
                }
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debugConfig")
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    // implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.3.1")
    implementation("androidx.compose.material:material-icons-extended:1.7.6")
    // implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("io.coil-kt:coil-compose:2.7.0")

    // Media3 ExoPlayer, Session, Compose UI & Google Cast
    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-ui-compose:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-cast:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")

    // Networking & Extraction
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Firebase Firestore, Auth, Cloud Messaging (FCM) & Analytics (GA4)
    val firebaseBom = platform("com.google.firebase:firebase-bom:33.7.0")
    implementation(firebaseBom)
    implementation("com.google.firebase:firebase-firestore-ktx")
    implementation("com.google.firebase:firebase-auth-ktx")
    implementation("com.google.firebase:firebase-messaging-ktx")
    implementation("com.google.firebase:firebase-analytics-ktx")

    // Google Sign-In with Credential Manager & People API Authorization
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("com.google.android.gms:play-services-auth:21.3.0")

    // Google Play Billing Library for Subscriptions (8.0.0+ required by Play Console)
    implementation("com.android.billingclient:billing-ktx:8.0.0")
}
