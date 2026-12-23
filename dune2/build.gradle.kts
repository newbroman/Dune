import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    testOptions { unitTests.all { it.maxHeapSize = "2g" } }
    packaging {
        jniLibs {
            // native libraries compressed in the APK (a smaller download to sideload)
            useLegacyPackaging = true
            // OpenCV only for 64-bit phones: 32-bit ones fall back to sensor-only panoramas
            excludes += "lib/armeabi-v7a/libopencv_java4.so"
        }
    }
    namespace = "uk.newbroman.dune"
    compileSdk = 35

    defaultConfig {
        applicationId = "uk.newbroman.dune2"
        minSdk = 26
        targetSdk = 35
        versionCode = 111
        versionName = "3.07"
        // phones only: keeps the wake-word engine's native code from tripling the APK
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // Release key is NOT in git. Locally it comes from keystore.properties (next to this
    // project's root); on GitHub the workflow recreates both from repository secrets.
    val keyProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val hasKey = keyProps.getProperty("storeFile")?.let { rootProject.file(it).exists() } == true
    signingConfigs {
        if (hasKey) create("release") {
            storeFile = rootProject.file(keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasKey) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // The Termux scripts (l14/termux/ in the repo: the L14 connect script and its setup) ride along as assets/termux/.
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/termux-assets"))
}

val termuxScripts = tasks.register<Copy>("termuxScripts") {
    from(rootProject.file("l14/termux"))
    into(layout.buildDirectory.dir("generated/termux-assets/termux"))
}
tasks.named("preBuild") { dependsOn(termuxScripts) }

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.webkit:webkit:1.12.1")
    // Record hub: the built-in camera
    val camerax = "1.4.1"
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    // offline wake word ("OK Computer")
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    // English ⇄ Polish translation on the phone (model downloaded once, then offline)
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    // panoramas: matching points between frames (SIFT), so frames line up even where the phone's compass is off
    implementation("org.opencv:opencv:4.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
