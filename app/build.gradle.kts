import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "dev.animeshvarma.aetherion"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.animeshvarma.aetherion"
        minSdk = 29
        targetSdk = 36
        // Schema: Positional logic (Major*10000 + Minor*100 + Patch).
        // Example: 10208 = 10000 (v1.x.x Major) + 200 (vx.2.x Minor) + 8 (vx.x.8 Patch).
        //
        // Dev Schema: Tens place >= 5 designates alpha/dev builds.
        // Note: Dev builds use the last production base to ensure incremental ordering.
        // Example: 451 = 400 (prior minor base for v0.4.x) + 50 (dev offset) + 1 (build).
        // Dev schema: production base + 50 + build number, so dev builds sort above the
        // release they precede and below the next one. v1.0.0 development starts at 10051.
        // Example: 10051 = 10000 (v1.0.0 base) + 50 (dev offset) + 1 (build).
        // Release builds override both from the tag; dev builds use these defaults.
        versionCode = 1
        versionName = "0.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // Chaquopy 17.2 / Python 3.14 supports 64-bit ABIs only.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        javaCompileOptions {
            annotationProcessorOptions {
                arguments += mapOf("room.schemaLocation" to "$projectDir/schemas")
            }
        }
    }

    signingConfigs {
        create("release") {
            val props = Properties()
            val propsFile = File(
                System.getenv("AETHERION_RELEASE_PROPERTIES")
                    ?: File(System.getProperty("user.home"), ".config/aetherion/release.properties").absolutePath
            )
            if (propsFile.isFile) {
                propsFile.inputStream().use { props.load(it) }
            }
            fun value(env: String, key: String): String? =
                System.getenv(env)?.takeIf { it.isNotBlank() }
                    ?: props.getProperty(key)?.takeIf { it.isNotBlank() }
            val storePath = value("AETHERION_RELEASE_STORE_FILE", "storeFile")
            val storePass = value("AETHERION_RELEASE_STORE_PASSWORD", "storePassword")
            val alias = value("AETHERION_RELEASE_KEY_ALIAS", "keyAlias")
            val keyPass = value("AETHERION_RELEASE_KEY_PASSWORD", "keyPassword")
            if (storePath != null && storePass != null && alias != null && keyPass != null) {
                storeFile = file(storePath)
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val props = Properties()
            val propsFile = File(
                System.getenv("AETHERION_RELEASE_PROPERTIES")
                    ?: File(System.getProperty("user.home"), ".config/aetherion/release.properties").absolutePath
            )
            if (propsFile.isFile) {
                propsFile.inputStream().use { props.load(it) }
            }
            val hasStore = System.getenv("AETHERION_RELEASE_STORE_FILE")?.isNotBlank() == true ||
                !props.getProperty("storeFile").isNullOrBlank()
            if (hasStore) {
                signingConfig = signingConfigs.getByName("release")
            }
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

    composeCompiler {
        enableStrongSkippingMode = true
    }
}

chaquopy {
    defaultConfig {
        // Override with AETHERION_PYTHON or place a matching python3.14 on PATH.
        version = "3.14"
        buildPython(System.getenv("AETHERION_PYTHON") ?: "python3.14")
    }
    sourceSets.getByName("main") {
        // Vendored Aetherion-SDK source snapshot + app scripts.
        srcDir("src/main/python")
    }
}


dependencies {
    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.material)

    // UI - Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.androidx.compose.material3)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // Networking
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.okio)
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-kotlinx-serialization:2.11.0")
    // zstd transport for first-party requests (BSD-2-Clause zstd-jni + BSD-3-Clause zstd).
    // 1.5.7-11 keeps compileSdk 35 compatibility and ships 16 KB-aligned arm64-v8a/x86_64
    // libraries without the misaligned RELRO end that triggered Android 17 compatibility warning.
    implementation("com.github.luben:zstd-jni:1.5.7-11@aar")
    implementation("org.chromium.net:cronet-embedded:143.7445.0")
    testImplementation("io.airlift:aircompressor:2.0.3")

    // Serialization
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.serialization.protobuf)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)

    // DI - Hilt
    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    kapt(libs.room.compiler)

    // Crypto
    implementation(libs.bouncycastle)

    // Testing
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.hilt.testing)
    kaptAndroidTest(libs.hilt.compiler)
}

kapt {
    correctErrorTypes = true
}