import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val testKeystorePath = providers.environmentVariable("TEST_KEYSTORE_FILE").orNull
val testKeystorePassword = providers.environmentVariable("TEST_KEYSTORE_PASSWORD").orNull
val hasTestSigning = !testKeystorePath.isNullOrBlank() && !testKeystorePassword.isNullOrBlank()
require(testKeystorePath.isNullOrBlank() == testKeystorePassword.isNullOrBlank()) {
    "Set both TEST_KEYSTORE_FILE and TEST_KEYSTORE_PASSWORD, or neither."
}

val buildNumber = providers.environmentVariable("BUILD_NUMBER").orElse("1").get().toInt()
require(buildNumber in 1..2_100_000_000) { "BUILD_NUMBER must be a positive Android version code." }

val supabaseProperties = Properties().apply {
    val config = rootProject.file("supabase.local.properties")
    if (config.exists()) config.inputStream().use { load(it) }
}
fun publicConfig(name: String): String = providers.environmentVariable(name)
    .orNull ?: supabaseProperties.getProperty(name, "")
val supabaseUrl = publicConfig("SUPABASE_URL")
val supabaseKey = publicConfig("SUPABASE_PUBLISHABLE_KEY")
if (providers.environmentVariable("REQUIRE_AUTH_CONFIG").orNull == "true") {
    require(supabaseUrl.isNotBlank() && supabaseKey.isNotBlank()) {
        "Configure SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY before making an installable APK."
    }
}
require(supabaseUrl.isBlank() || supabaseUrl.matches(Regex("https://[a-z0-9-]+\\.supabase\\.co"))) {
    "SUPABASE_URL must be an HTTPS hosted Supabase project URL."
}
require(supabaseKey.isBlank() || supabaseKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))) {
    "Only a publishable key is allowed in the Android app."
}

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
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabaseKey\"")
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
            // Production credentials are never used for local review.
            isMinifyEnabled = false
        }
        create("candidate") {
            initWith(getByName("release"))
            isDebuggable = false
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-rc"
            matchingFallbacks += listOf("release")
            if (hasTestSigning) signingConfig = signingConfigs.getByName("persistentTest")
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
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.androidx.work.runtime)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.ktor.client.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.serialization.json)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
