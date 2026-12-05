plugins {
    alias(libs.plugins.android.test)
}

// Black-box smoke test of the optimised app. It drives the R8-built "qa" variant of :app through
// UiAutomator, so it tests what release users run (same code, same shrinking) rather than a debug
// build. The qa app has its own package, so running this never touches your real install.
//
// Run with a device or emulator connected:  ./gradlew :smoketest:connectedQaAndroidTest
android {
    namespace = "com.example.dosagecalculator.smoketest"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        minSdk = 24
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    targetProjectPath = ":app"
    // The test drives the app from outside instead of being loaded into its process.
    experimentalProperties["android.experimental.self-instrumenting"] = true

    buildTypes {
        create("qa") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

androidComponents {
    beforeVariants(selector().all()) { it.enable = it.buildType == "qa" }
}

dependencies {
    implementation(libs.androidx.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.uiautomator)
}
