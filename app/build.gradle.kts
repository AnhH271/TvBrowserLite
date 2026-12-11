plugins {
    id("com.android.application")
}

android {
    namespace = "com.tvlite.browser"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tvlite.browser"
        minSdk = 26          // GeckoView (Firefox engine) needs Android 8.0+
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        create("release") {
            // Fixed key so every new build installs over the old one.
            storeFile = file("tvlite.jks")
            storePassword = "tvlite123"
            keyAlias = "tvlite"
            keyPassword = "tvlite123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    // One APK per CPU type keeps each file small.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    packaging {
        jniLibs { useLegacyPackaging = true }   // compressed native libs = smaller APK
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // "+" = newest stable GeckoView (Firefox engine) at build time.
    // Rebuild any time to pick up the latest web engine.
    implementation("org.mozilla.geckoview:geckoview:+")
}
