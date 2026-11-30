plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val testKeystorePath = providers.environmentVariable("TEST_KEYSTORE_FILE").orNull
val testKeystorePassword = providers.environmentVariable("TEST_KEYSTORE_PASSWORD").orNull
val hasTestSigning = !testKeystorePath.isNullOrBlank() && !testKeystorePassword.isNullOrBlank()
require(testKeystorePath.isNullOrBlank() == testKeystorePassword.isNullOrBlank()) {
    "Set both TEST_KEYSTORE_FILE and TEST_KEYSTORE_PASSWORD, or neither."
}

val buildNumber = providers.environmentVariable("BUILD_NUMBER").orElse("1").get().toInt()
require(buildNumber in 1..2_100_000_000) { "BUILD_NUMBER must be a positive Android version code." }

android {
    namespace = "com.mytracker.app"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.mytracker.app"
        minSdk = 26
        targetSdk = 36
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
    }

    signingConfigs {
        if (hasTestSigning) {
            create("persistentTest") {
                storeFile = file(requireNotNull(testKeystorePath))
                storePassword = testKeystorePassword
                keyAlias = "my-tracker-test"
                keyPassword = testKeystorePassword
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            if (hasTestSigning) {
                signingConfig = signingConfigs.getByName("persistentTest")
            }
        }
        release {
            // Production signing and distribution belong to F29.
            isMinifyEnabled = false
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

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
}
