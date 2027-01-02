plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ru.letspav.jarvis"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.letspav.jarvis"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "0.4.7"
    }

    flavorDimensions += "runtime"
    productFlavors {
        create("production") {
            dimension = "runtime"
            buildConfigField("boolean", "LOCAL_RUNTIME_TEST", "false")
        }
        create("localRuntime") {
            dimension = "runtime"
            applicationIdSuffix = ".localtest"
            versionNameSuffix = "-localtest"
            buildConfigField("boolean", "LOCAL_RUNTIME_TEST", "true")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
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
