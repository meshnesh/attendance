import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.hilt)
    id("kotlin-parcelize")
}

// Firebase's plugin hard-fails when google-services.json is missing. Applying it only when
// the file exists keeps `./gradlew assembleDebug` working on a fresh clone.
val hasFirebaseConfig = file("google-services.json").exists()
if (hasFirebaseConfig) {
    apply(plugin = "com.google.gms.google-services")
    // Crashlytics rides on the same config and fails the same way without it. A volunteer-run
    // desk that crashes at 09:55 on a Sunday otherwise leaves nothing behind to look at: nobody
    // is going to reproduce it, and the phone will have been handed back by Monday.
    apply(plugin = "com.google.firebase.crashlytics")
}

// Release signing credentials: local.properties first (a developer machine), then environment
// variables (CI). Both are outside version control — the keystore itself lives outside the repo
// entirely, so it cannot be committed by accident.
//
// Missing credentials are not an error. A fresh clone must still be able to build and run the
// debug app; it just cannot produce a release build anyone can install.
val signingProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun signingValue(key: String): String? =
    signingProps.getProperty(key) ?: System.getenv(key)

val releaseStoreFile = signingValue("RELEASE_STORE_FILE")?.let(::File)?.takeIf { it.exists() }
val canSignRelease = releaseStoreFile != null &&
    listOf("RELEASE_STORE_PASSWORD", "RELEASE_KEY_ALIAS", "RELEASE_KEY_PASSWORD")
        .all { !signingValue(it).isNullOrBlank() }

android {
    namespace = "com.mw.churchattendance"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mw.churchattendance"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = signingValue("RELEASE_STORE_PASSWORD")
                keyAlias = signingValue("RELEASE_KEY_ALIAS")
                keyPassword = signingValue("RELEASE_KEY_PASSWORD")

                // Signature scheme is left to AGP, which picks from minSdk: at minSdk 28 it
                // emits v3 only, and the legacy v1/v2 schemes are dead weight. Pinning them
                // here would only misdescribe what actually ends up in the APK.
            }
        }
    }

    buildTypes {
        release {
            // Left off deliberately. The Firestore models are mapped by reflection on their
            // field names, so R8 would rename them and every document would silently stop
            // deserialising. proguard-rules.pro carries the keep rules needed before this can
            // be turned on, and turning it on needs a real device test, not just a green build.
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )

            // Unsigned when credentials are absent: the build still succeeds, but the APK it
            // produces cannot be installed, which is a clearer failure than a mystery keystore
            // error on a machine that was never meant to cut releases.
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        viewBinding = true
        dataBinding = true
        buildConfig = true
    }

    defaultConfig {
        // Lets the app tell the user to finish Firebase setup instead of crashing.
        buildConfigField("boolean", "HAS_FIREBASE", hasFirebaseConfig.toString())
    }
}

dependencies {

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.material)


    implementation(libs.hilt.android)
//    implementation(libs.timber)

    implementation(libs.lottie)
    implementation(libs.viewpager2)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.auth)
    // The library links without google-services.json — only the Gradle *plugin* hard-fails on a
    // missing config, which is why the plugin is conditional and this is not. Keeping the
    // dependency unconditional means the app code can reference Crashlytics without a
    // second compile-time variant to reason about; BuildConfig.HAS_FIREBASE gates use at runtime.
    implementation(libs.firebase.crashlytics)
    implementation(libs.coroutines.play.services)

    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.coroutines.test)
    androidTestImplementation(platform(libs.firebase.bom))
    androidTestImplementation(libs.firebase.firestore)
    androidTestImplementation(libs.firebase.auth)

    constraints {
        implementation("com.squareup:javapoet:1.13.0") {
            because("Fix Hilt crash due to missing method canonicalName()")
        }
    }
}