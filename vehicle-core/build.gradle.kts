/*
 * :vehicle-core - climate and car audio, shared by both front-ends:
 *   :automotive   Smart AAOS, Car App Library templates (the main app)
 *   :vehicle-hmi  Vehicle, a Compose OEM-style HMI
 *
 * Holds the VHAL / CarAudioService controllers, their state models, and the
 * presenters that turn controller state into screen state. Nothing here knows
 * about Compose, Car App Library templates, or Hilt, so each app wires it in
 * its own way and the logic is unit-tested once, on the JVM.
 *
 * The controllers need signature|privileged permissions. They only work in an
 * app that is platform-signed (see either app's build file) or installed as a
 * privileged app with an allowlist.
 */
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.swapnil.smart.aaos.core"
    compileSdk = 36

    defaultConfig {
        // 35 = Android 15: the current CarPropertyManager API
        // (subscribePropertyEvents, getPropertyStatus, AreaIdConfig).
        minSdk = 35
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // android.car is a platform library, present on every AAOS device; compile
    // against it, never bundle it. Each app also declares useLibrary.
    useLibrary("android.car")

    testOptions {
        // Presenter tests reach android.util.Log through nothing but the
        // controllers; return defaults instead of throwing "not mocked".
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
