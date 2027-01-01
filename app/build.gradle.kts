plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val coreDir = rootProject.file("../shirox-core")
val rustJniLibs = layout.buildDirectory.dir("rust/jniLibs")
val rustKotlin = layout.buildDirectory.dir("rust/kotlin")

// The shared Rust core: compiled for each ABI and wrapped in generated Kotlin on every build.
val buildRustCore by tasks.registering(Exec::class) {
    inputs.dir(coreDir.resolve("src"))
    inputs.files(coreDir.resolve("Cargo.toml"), coreDir.resolve("Cargo.lock"), coreDir.resolve("uniffi.toml"))
    outputs.dirs(rustJniLibs, rustKotlin)
    commandLine(
        "sh", rootProject.file("scripts/build-core.sh").path, coreDir.path,
        rustJniLibs.get().asFile.path, rustKotlin.get().asFile.path,
    )
}

android {
    namespace = "dev.shirox.android"
    compileSdk = 35
    ndkVersion = "27.1.12297006"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        applicationId = "dev.shirox.android"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // The ABIs the Rust core is built for; JNA alone also ships x86, MIPS and armeabi.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // Shirox's own key when it's there (~/.gradle/gradle.properties, or the workflow's secrets), for debug
    // builds too so either installs over the other. Anyone else's builds keep Android's debug key.
    signingConfigs.getByName("debug") {
        val keystore = providers.gradleProperty("shiroxKeystore").orNull
        if (!keystore.isNullOrEmpty()) {
            storeFile = file(keystore)
            storePassword = providers.gradleProperty("shiroxKeystorePassword").get()
            keyAlias = "shirox"
            keyPassword = storePassword
        }
    }

    buildTypes {
        release {
            // Optimised code is most of what makes a weak TV's pages smooth. The rules keep what is found by name.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    sourceSets.getByName("main") {
        jniLibs.srcDir(rustJniLibs)
        java.srcDir(rustKotlin)
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions.unitTests.all { it.systemProperty("jna.library.path", coreDir.resolve("target/debug").path) }
}

tasks.named("preBuild") { dependsOn(buildRustCore) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("androidx.media3:media3-exoplayer:1.8.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.1")
    implementation("androidx.media3:media3-ui:1.8.1")
    // Styled subtitles (.ass, .ssa) drawn by libass: beside the video or inside an MKV, with the fonts that come along. Built against this Media3.
    implementation("io.github.peerless2012:ass-media:0.5.1")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    // Scripts in every frame of a hidden page, and muting it, for modules' networkFetch.
    implementation("androidx.webkit:webkit:1.12.1")
    // QR codes for the TV's link drop.
    implementation("com.google.zxing:core:3.5.3")
    // The generated UniFFI bindings call into libshirox_core.so through JNA.
    implementation("net.java.dev.jna:jna:5.15.0@aar")
    // The desktop JNA jar carries the Mac dispatch library the unit tests load the core with.
    testImplementation("net.java.dev.jna:jna:5.15.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
