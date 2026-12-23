import org.gradle.internal.os.OperatingSystem

val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.xacnio.radiocove"
    compileSdk = 36
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "dev.xacnio.radiocove"
        minSdk = 26
        targetSdk = 36
        versionCode = rootProject.extra["radiocoveVersionCode"] as Int
        versionName = rootProject.extra["radiocoveVersionName"] as String
    }

    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("boolean", "PLAY", "false")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "PLAY", "true")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = true
        }
    }

    // A release key from RADIOCOVE_ANDROID_KEYSTORE (a .jks path) and its passwords; without it the
    // release is debug-signed.
    signingConfigs {
        val keystore = System.getenv("RADIOCOVE_ANDROID_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { file(it) }
        if (keystore != null && keystore.isFile) {
            create("release") {
                storeFile = keystore
                storePassword = System.getenv("RADIOCOVE_ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RADIOCOVE_ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("RADIOCOVE_ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.9.0")
    implementation("net.java.dev.jna:jna:5.15.0@aar")
    testImplementation("junit:junit:4.13.2")
}

val repoRoot: File = rootDir.parentFile
val cargo = if (OperatingSystem.current().isWindows) "cargo.exe" else "cargo"
val hostLibrary = when {
    OperatingSystem.current().isWindows -> "radiocove_mobile.dll"
    OperatingSystem.current().isMacOsX -> "libradiocove_mobile.dylib"
    else -> "libradiocove_mobile.so"
}
val rustSources = fileTree(repoRoot.resolve("crates")) { include("**/*.rs", "**/Cargo.toml", "**/*.json") }
// -Pdebug-rust builds the Rust core without optimisations (faster to compile, slower to decode).
val rustRelease = !project.hasProperty("debug-rust")

val cargoAndroid by tasks.registering(Exec::class) {
    description = "Builds libradiocove_mobile.so for the phone ABIs"
    workingDir = repoRoot
    inputs.files(rustSources)
    inputs.property("release", rustRelease)
    inputs.property("abis", abis)
    outputs.dir("src/main/jniLibs")
    doFirst {
        environment("ANDROID_HOME", android.sdkDirectory.path)
        environment("ANDROID_NDK_HOME", android.ndkDirectory.path)
    }
    commandLine(
        listOf(
            cargo, "ndk",
        ) + abis.flatMap { listOf("-t", it) } + listOf(
            "--platform", "26", "-o", "android/app/src/main/jniLibs", "build", "-p", "radiocove-mobile", "--lib",
        ) + (if (rustRelease) listOf("--release") else emptyList()),
    )
}

val cargoHost by tasks.registering(Exec::class) {
    description = "Builds radiocove-mobile for this computer, to read its interface"
    workingDir = repoRoot
    inputs.files(rustSources)
    outputs.file(repoRoot.resolve("target/debug/$hostLibrary"))
    commandLine(cargo, "build", "-p", "radiocove-mobile", "--lib")
}

val kotlinBindings by tasks.registering(Exec::class) {
    description = "Writes the Kotlin side of radiocove-mobile"
    dependsOn(cargoHost)
    workingDir = repoRoot
    inputs.file(repoRoot.resolve("target/debug/$hostLibrary"))
    outputs.dir("src/main/java/uniffi")
    commandLine(
        cargo, "run", "-q", "-p", "radiocove-mobile", "--bin", "uniffi-bindgen", "--",
        "generate", "--library", "target/debug/$hostLibrary", "--language", "kotlin",
        "--out-dir", "android/app/src/main/java", "--no-format",
    )
}

tasks.named("preBuild") {
    if (!project.hasProperty("skipCargo")) {
        dependsOn(cargoAndroid, kotlinBindings)
    }
}
