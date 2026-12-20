/*
 * :vehicle-hmi - an OEM-style HVAC app, built the way OEM app teams build:
 * Gradle + Compose, then dropped into the system image as a platform-signed
 * privileged app (see Android.bp in this module for the image-side half).
 *
 * Why it must be a system app
 *   HVAC properties are guarded by android.car.permission.CONTROL_CAR_CLIMATE,
 *   protectionLevel signature|privileged. No third-party APK can hold it.
 *
 * Platform signing
 *   Every build (debug included) is signed with the platform key when the
 *   keystore exists, so the normal Run button produces an APK the emulator
 *   trusts. Create the keystore once with tools/make-platform-keystore.sh.
 *   The key is the PUBLIC AOSP test key, matching the emulator's test-keys
 *   build; on a real car it would be the OEM's secret and live on a signing
 *   server, never in a Gradle file.
 */
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val platformKeystore: File = file(
    (findProperty("smartaaos.platformKeystore") as String?)
        ?: "${System.getProperty("user.home")}/.android/smartaaos-platform.jks"
)

android {
    namespace = "com.swapnil.smart.aaos.hvac"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.swapnil.smart.aaos.hvac"
        // 35 = Android 15. Lets the code use the current CarPropertyManager API
        // (subscribePropertyEvents, getPropertyStatus, AreaIdConfig) instead of
        // the deprecated registerCallback/getStatus/getMinValue(areaId).
        minSdk = 35
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("platform") {
            storeFile = platformKeystore
            storePassword = "android"
            keyAlias = "platform"
            keyPassword = "android"
        }
    }

    buildTypes {
        val platform = signingConfigs.getByName("platform")
        val signWithPlatform = platformKeystore.exists()
        if (!signWithPlatform) {
            logger.warn(
                "vehicle-hmi: $platformKeystore not found - falling back to the debug key. " +
                    "Run tools/make-platform-keystore.sh, or CONTROL_CAR_CLIMATE will be denied."
            )
        }
        debug {
            if (signWithPlatform) signingConfig = platform
        }
        release {
            isMinifyEnabled = false
            if (signWithPlatform) signingConfig = platform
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
    }
    // android.car is a platform library, present on every AAOS device; compile
    // against it, never bundle it.
    useLibrary("android.car")

    testOptions {
        // ViewModel tests touch android.util.Log via the controller fake's
        // callers; return defaults instead of throwing "not mocked".
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":vehicle-core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
