/*
 * :automotive - Smart AAOS, the main app (Car App Library templates).
 *
 * Platform-signed, like :vehicle-hmi, so it holds the signature|privileged
 * permissions it declares: CONTROL_CAR_CLIMATE and the car audio permissions
 * (Climate and Audio screens, via :vehicle-core), CAR_ENGINE_DETAILED /
 * CAR_MILEAGE / CAR_IDENTIFICATION (RPM, odometer, VIN), CAR_VENDOR_EXTENSION
 * (vendor properties) and INTERACT_ACROSS_USERS (VehicleDataService as a
 * singleUser service). The key is the public AOSP test key, matching the
 * emulator's test-keys build - see tools/make-platform-keystore.sh.
 *
 * Switching an existing install from the debug key to the platform key is a
 * signature change: uninstall the old one first.
 */
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val platformKeystore: File = file(
    (findProperty("smartaaos.platformKeystore") as String?)
        ?: "${System.getProperty("user.home")}/.android/smartaaos-platform.jks"
)

android {
    namespace = "com.swapnil.smart.aaos"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.swapnil.smart.aaos"
        // 35 = Android 15, required by :vehicle-core's CarPropertyManager API.
        // A platform-signed app is built for one system image anyway.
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
                "automotive: $platformKeystore not found - falling back to the debug key. " +
                    "Run tools/make-platform-keystore.sh, or Climate, Audio and the " +
                    "privileged vehicle properties will be denied."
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
        aidl = true
    }
    useLibrary("android.car")
}

dependencies {
    implementation(project(":vehicle-core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.media)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)

    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.car.app:app-automotive:1.7.0")
    implementation("androidx.media:media:1.7.0")

    implementation("androidx.media3:media3-exoplayer:1.3.0")
    implementation("androidx.media3:media3-session:1.3.0")
    implementation("androidx.media3:media3-common:1.3.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")

    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.7.0")
}
