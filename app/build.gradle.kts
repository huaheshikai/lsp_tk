plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.eigenlux.roamer"
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }

    defaultConfig {
        applicationId = "com.eigenlux.roamer"
        minSdk = 31
        targetSdk = 36
        // CI (release workflow) derives these from the git tag; local builds fall back to 2 / "1.0.1".
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 2
        versionName = System.getenv("VERSION_NAME") ?: "1.0.1"
    }

    signingConfigs {
        create("release") {
            System.getenv("KEYSTORE_FILE")?.let { path ->
                storeFile = file(path)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "src/main/keepRules/rules.keep",
            )
            if (System.getenv("KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    packaging {
        // Keep META-INF/xposed/* module descriptor while stripping unused metadata.
        resources.excludes += listOf("META-INF/*", "META-INF/androidx/**", "META-INF/com/**", "kotlin/**", "**.properties")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        // ModSettingsActivity is created by the hook inside TikTok, not declared in this manifest.
        disable += "Instantiatable"
    }
}

dependencies {
    // libxposed API 102 (provided by the LSPosed framework at runtime)
    compileOnly(libs.libxposed.api)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
