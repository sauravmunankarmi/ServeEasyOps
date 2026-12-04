import java.util.Properties

buildscript {
    val fcm = providers.gradleProperty("enableFcm").orNull == "true"
    val telemetry = providers.gradleProperty("enableTelemetry").orNull == "true"
    if (fcm || telemetry) {
        repositories {
            google()
            mavenCentral()
        }
        dependencies { classpath("com.google.gms:google-services:4.6.0") }
    }
    if (telemetry) dependencies { classpath("com.google.firebase:firebase-crashlytics-gradle:3.0.8") }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val enableFcm = providers.gradleProperty("enableFcm").orNull == "true"
val enableTelemetry = providers.gradleProperty("enableTelemetry").orNull == "true"
if (enableFcm || enableTelemetry) apply(plugin = "com.google.gms.google-services")
if (enableTelemetry) apply(plugin = "com.google.firebase.crashlytics")

val localProperties = Properties().apply {
    val local = rootProject.file("local.properties")
    if (local.isFile) local.inputStream().use(::load)
}
val mapsKey = localProperties.getProperty("MAPS_API_KEY").orEmpty().trim()
val debugSigningKeys = listOf(
    "MOCK_DEBUG_STORE_FILE",
    "MOCK_DEBUG_STORE_PASSWORD",
    "MOCK_DEBUG_KEY_ALIAS",
    "MOCK_DEBUG_KEY_PASSWORD",
)
val missingDebugSigningKeys = debugSigningKeys.filter { localProperties.getProperty(it).isNullOrBlank() }
val useLocalDebugSigning = missingDebugSigningKeys.size < debugSigningKeys.size
check(!useLocalDebugSigning || missingDebugSigningKeys.isEmpty()) {
    "Missing debug signing properties in local.properties: ${missingDebugSigningKeys.joinToString()}"
}

android {
    namespace = "com.android.serveeasyops"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.android.serveeasyops"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["mapsApiKey"] = mapsKey
        manifestPlaceholders["fcmEnabled"] = enableFcm.toString()
        buildConfigField("boolean", "FCM_ENABLED", enableFcm.toString())
        buildConfigField("boolean", "TELEMETRY_ENABLED", enableTelemetry.toString())
        buildConfigField("boolean", "HAS_MAPS_KEY", mapsKey.isNotEmpty().toString())
    }

    flavorDimensions += "environment"
    productFlavors {
        create("mock") {
            dimension = "environment"
            applicationIdSuffix = ".mock"

            buildConfigField("String", "BASE_URL", "\"https://mock.example.invalid/\"")
            buildConfigField("boolean", "USE_MOCK_API", "true")
            val dataset = providers.gradleProperty("mockBookingDataset").orElse("contract").get()
            require(dataset in setOf("contract", "pitch")) { "mockBookingDataset must be contract or pitch" }
            buildConfigField("boolean", "USE_PITCH_BOOKINGS", (dataset == "pitch").toString())
        }
        create("staging") {
            dimension = "environment"
            applicationIdSuffix = ".staging"

            buildConfigField("String", "BASE_URL", "\"https://staging.example.com/\"")
            buildConfigField("boolean", "USE_MOCK_API", "false")
            buildConfigField("boolean", "USE_PITCH_BOOKINGS", "false")
        }
    }

    sourceSets.getByName("main").kotlin.directories.add(
        if (enableFcm) "src/fcm/java" else "src/noFcm/java",
    )
    sourceSets.getByName("main").kotlin.directories.add(
        if (enableTelemetry) "src/telemetry/java" else "src/noTelemetry/java",
    )
    sourceSets.getByName("test").resources.directories.add("src/mock/assets")
    sourceSets.getByName("androidTest").assets.directories.add("schemas")

    signingConfigs {
        if (useLocalDebugSigning) {
            create("localDebug") {
                storeFile = rootProject.file(localProperties.getProperty("MOCK_DEBUG_STORE_FILE"))
                storePassword = localProperties.getProperty("MOCK_DEBUG_STORE_PASSWORD")
                keyAlias = localProperties.getProperty("MOCK_DEBUG_KEY_ALIAS")
                keyPassword = localProperties.getProperty("MOCK_DEBUG_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (useLocalDebugSigning) signingConfig = signingConfigs.getByName("localDebug")
        }
        release {
            optimization {
                enable = true
                packageScope = setOf("com.android.serveeasyops.**", "androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

val ktlint by configurations.creating {
    isCanBeConsumed = false
}

tasks.register<JavaExec>("ktlintCheck") {
    group = "verification"
    description = "Checks handwritten Kotlin in every Android source set."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    workingDir(projectDir)
    args("src/**/*.kt")
}

dependencies {
    add(ktlint.name, libs.ktlint.cli)
    if (enableFcm || enableTelemetry) implementation(platform(libs.firebase.bom))
    if (enableFcm) {
        implementation(libs.firebase.messaging)
    }
    if (enableTelemetry) {
        implementation(libs.firebase.crashlytics)
        implementation(libs.firebase.analytics)
    }
    implementation(libs.maps.compose)
    implementation(libs.play.services.location)
    debugImplementation("com.android.service_catalogue:flutter_debug:1.0")
    releaseImplementation("com.android.service_catalogue:flutter_release:1.0")
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.paging)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.retrofit.core)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    "mockImplementation"(libs.mockwebserver)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.paging.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
