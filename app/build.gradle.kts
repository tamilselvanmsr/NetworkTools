plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.tamilselvanmsr.networktools"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.tamilselvanmsr.networktools"
        minSdk = 26
        versionCode = 5
        versionName = "1.4.0"
    }

    // Android only lets an app read the kernel's neighbour table (which holds the MAC address of
    // every device on the network) when the app targets API 31 or lower. Google Play requires a
    // recent target. So: "full" is the build to sideload, "play" is the one a store would accept.
    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
            isDefault = true
            targetSdk = 31
        }
        create("play") {
            dimension = "distribution"
            targetSdk = 36
            versionNameSuffix = "-play"
        }
    }

    signingConfigs {
        // A committed, non-production key: CI and local builds share it, so either installs over the other.
        create("shared") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // Set these variables to sign with a real upload key instead.
        create("upload") {
            storeFile = System.getenv("KEYSTORE_PATH")?.let { file(it) }
            storePassword = System.getenv("STORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (System.getenv("KEYSTORE_PATH") != null) "upload" else "shared")
        }
    }

    // The phone's own command line needs a little native code. Gradle fetches this version by itself.
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        ndkBuild {
            path = file("src/main/cpp/Android.mk")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            // Bouncy Castle brings a megabyte of tables for Picnic, a signature that nothing here uses, and the texts of its certificate checker.
            excludes += listOf("org/bouncycastle/pqc/legacy/picnic/**", "org/bouncycastle/x509/**")
            // A file system for desktop Java, and code for newer versions of it.
            excludes += listOf("META-INF/services/java.nio.file.spi.FileSystemProvider", "META-INF/versions/**", "META-INF/DEPENDENCIES")
            // The licences of the libraries travel with them.
            merges += listOf("META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    lint {
        // Deliberate for the "full" flavour, see above.
        disable += "ExpiredTargetSdkVersion"
        disable += "OldTargetApi"
        disable += "GradleDependency"
        disable += "AndroidGradlePluginVersion"
        disable += "NewerVersionAvailable"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// Whoever builds both flavours at once gets them one after the other: side by side, they need more memory than Gradle has.
for ((later, earlier) in listOf("compilePlayReleaseKotlin" to "compileFullReleaseKotlin", "minifyPlayReleaseWithR8" to "minifyFullReleaseWithR8")) {
    tasks.matching { it.name == later }.configureEach { mustRunAfter(earlier) }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.kotlinx.coroutines.android)
    // Encrypted protocols are no place for code of one's own.
    implementation(libs.jsch)
    implementation(libs.smbj)
    implementation(libs.bouncycastle)
    implementation(libs.sshd.core)
    implementation(libs.sshd.sftp)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
