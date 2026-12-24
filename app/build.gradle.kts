plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.trackin.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.trackin.app"
        minSdk = 24
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.$versionCode"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a"); if (project.hasProperty("smoke")) abiFilters += "x86_64" }
    }
    // Throwaway key kept in the repo on purpose: every build has the same signature, so new APKs install over old ones.
    signingConfigs { create("play") { storeFile = file("play.keystore"); storePassword = "android"; keyAlias = "play"; keyPassword = "android" } }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("play") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += "task" }
    lint { checkReleaseBuilds = false }
}

dependencies {
    // Pinned: hand tracking on GPU is reported broken on some phones from 1.2.3 on. Re-test before bumping.
    implementation("com.google.mediapipe:tasks-vision:0.10.35")
    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    testImplementation("junit:junit:4.13.2")
}
