plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val generatedJniLibsDir = layout.buildDirectory.dir("generated/jniLibs")

android {
    namespace = "ru.letspav.jarvis"
    compileSdk = 35
    ndkVersion = "29.0.13113456"

    buildTypes {
        getByName("debug") {
            // Install preview builds alongside the user's existing app until its signing key is recovered; each preview uses a unique package ID.
            applicationIdSuffix = ".preview14"
            versionNameSuffix = "-preview"
        }
    }

    defaultConfig {
        applicationId = "ru.letspav.jarvis"
        minSdk = 26
        targetSdk = 35
        versionCode = 20
        versionName = "0.4.14"

        ndk {
            abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_PLATFORM=android-26",
                    "-DGGML_NATIVE=OFF",
                    "-DGGML_OPENMP=OFF",
                    "-DGGML_LLAMAFILE=OFF",
                    "-DLLAMA_OPENSSL=OFF"
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../native/android/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    sourceSets.getByName("main").jniLibs.srcDir(generatedJniLibsDir)

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

val ndkHostTag = when {
    System.getProperty("os.name").lowercase().contains("win") -> "windows-x86_64"
    System.getProperty("os.name").lowercase().contains("mac") &&
        System.getProperty("os.arch").lowercase().contains("aarch64") -> "darwin-arm64"
    System.getProperty("os.name").lowercase().contains("mac") -> "darwin-x86_64"
    else -> "linux-x86_64"
}

val androidCppRuntime = file(
    "${android.ndkDirectory}/toolchains/llvm/prebuilt/$ndkHostTag/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
)

val copyAndroidCppRuntime by tasks.registering(Copy::class) {
    from(androidCppRuntime)
    into(generatedJniLibsDir.map { it.dir("arm64-v8a") })
}

tasks.named("preBuild").configure {
    dependsOn(copyAndroidCppRuntime)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
