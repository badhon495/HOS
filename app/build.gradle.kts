import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

// OAuth web client id for the optional Google Drive backup, from local.properties (gitignored), same as dhikr.
// Empty when not set up: the app still builds and Settings says Drive backup isn't configured.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val driveWebClientId = localProps.getProperty("DRIVE_WEB_CLIENT_ID") ?: ""

android {
    namespace = "com.hos.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.badhon495.hos"
        // 26 (not dhikr's 24) so java.time is available without desugaring.
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "DRIVE_WEB_CLIENT_ID", "\"$driveWebClientId\"")
        androidResources.localeFilters += listOf("en")
    }

    // Release key from local.properties (gitignored). Without it, release builds come out unsigned.
    val releaseStore = localProps.getProperty("RELEASE_STORE_FILE")
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = file(releaseStore)
            storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")
            keyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")
            keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")
        }
    }

    // "play" has Google Drive backup (Play Services). "fdroid" has no proprietary libraries, so no Drive.
    flavorDimensions += "store"
    productFlavors {
        create("play") { dimension = "store" }
        create("fdroid") {
            dimension = "store"
            buildConfigField("String", "DRIVE_WEB_CLIENT_ID", "\"\"")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Release-speed build for measuring and generating the baseline profile. Own package id,
        // so installing it never touches the debug app's data. Debug-signed: not for distribution.
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".bench"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            // Lets simpleperf/Perfetto attach to this release-speed build; the real release stays non-profileable.
            isProfileable = true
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // Exported Room schemas feed MigrationTestHelper.
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

baselineProfile {
    mergeIntoMain = true
}

// The baseline profile plugin adds nonMinifiedRelease/benchmarkRelease variants copied from release.
// Give them the ".bench" id and debug signing so generating a profile never replaces the installed app.
androidComponents {
    onVariants(selector().withBuildType("nonMinifiedRelease")) { v ->
        v.applicationId.set("com.badhon495.hos.bench")
        v.signingConfig.setConfig(android.signingConfigs.getByName("debug"))
    }
    onVariants(selector().withBuildType("benchmarkRelease")) { v ->
        v.applicationId.set("com.badhon495.hos.bench")
        v.signingConfig.setConfig(android.signingConfigs.getByName("debug"))
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    "playImplementation"(libs.androidx.credentials)
    "playImplementation"(libs.androidx.credentials.play.services.auth)
    "playImplementation"(libs.google.id)
    "playImplementation"(libs.play.services.auth)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.glance.appwidget)
    implementation(libs.biometric)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.ext.junit)
}
