import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.asdoos.wristgate"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.asdoos.wristgate"
        minSdk = 34
        targetSdk = 36
        versionCode = 10
        versionName = "0.8.2"
    }

    // Release signing comes from environment variables, so no key or password lives in the repo:
    // WRISTGATE_KEYSTORE, WRISTGATE_KEY_ALIAS, WRISTGATE_STORE_PASSWORD, WRISTGATE_KEY_PASSWORD.
    // Without them the release build is unsigned (e.g. for F-Droid, which signs itself).
    val keystore = providers.environmentVariable("WRISTGATE_KEYSTORE").orNull?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                keyAlias = providers.environmentVariable("WRISTGATE_KEY_ALIAS").get()
                storePassword = providers.environmentVariable("WRISTGATE_STORE_PASSWORD").get()
                keyPassword = providers.environmentVariable("WRISTGATE_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    androidResources {
        // only the app's own languages, so library texts never show up in a third one
        localeFilters += listOf("en", "de")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    // real org.json for JVM tests (Android's is only a stub there)
    testImplementation(libs.org.json)
}
