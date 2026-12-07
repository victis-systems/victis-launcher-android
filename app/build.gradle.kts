plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "systems.victis.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "systems.victis.launcher"
        minSdk = 29
        targetSdk = 35
        versionCode = 5
        versionName = "0.3.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ""
        }
    }

    // Reproducible builds for F-Droid: no build time or dependency blob baked into the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets["test"].java.srcDir("src/test/java")
}

dependencies {
    // Framework only: no AndroidX, no Google libraries.
    testImplementation("junit:junit:4.13.2")
}
