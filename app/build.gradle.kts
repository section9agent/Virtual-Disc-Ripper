plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val vdrVersion: String = (project.findProperty("vdrVersion") as String?) ?: "1.0.0"
val vdrRepo: String = (project.findProperty("vdrRepo") as String?) ?: "section9agent/Virtual-Disc-Ripper"

fun versionCodeOf(v: String): Int {
    val p = v.split(".").map { it.filter(Char::isDigit).ifEmpty { "0" }.toInt() } + listOf(0, 0, 0)
    return p[0] * 10000 + p[1] * 100 + p[2]
}

android {
    namespace = "com.section9agent.vdr"
    compileSdk = 35
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.section9agent.vdr"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeOf(vdrVersion).coerceAtLeast(1)
        versionName = vdrVersion
        buildConfigField("String", "GITHUB_REPO", "\"$vdrRepo\"")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=none", "-DCMAKE_BUILD_TYPE=Release")
                cFlags += listOf("-O2")
            }
        }
    }

    signingConfigs {
        create("release") {
            // Uses repository secrets when they exist, otherwise the keystore committed in keystore/
            val ksFile = System.getenv("VDR_KEYSTORE_FILE") ?: rootProject.file("keystore/vdr-release.jks").path
            storeFile = file(ksFile)
            storePassword = System.getenv("VDR_KEYSTORE_PASSWORD") ?: "vdr-section9"
            keyAlias = System.getenv("VDR_KEY_ALIAS") ?: "vdr"
            keyPassword = System.getenv("VDR_KEY_PASSWORD") ?: "vdr-section9"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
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
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    packaging {
        jniLibs { useLegacyPackaging = false }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
