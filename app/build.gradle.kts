import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ktlint)
}

// Conditionally apply Firebase plugins only when google-services.json is supplied locally.
// This allows reviewers to build and run the mock variant immediately out of the box,
// while dropping in google-services.json activates real FCM, Analytics, and Crashlytics.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

val localProps =
    Properties().apply {
        val file = rootProject.file("local.properties")
        if (file.exists()) {
            file.inputStream().use { load(it) }
        }
    }

fun readSecret(key: String): String? =
    System.getenv(key)?.takeIf { it.isNotBlank() } ?: localProps.getProperty(key)?.takeIf { it.isNotBlank() }

val mapsApiKey = readSecret("MAPS_API_KEY") ?: "REPLACE_WITH_MAPS_API_KEY"

val installedNdkVersion =
    (readSecret("sdk.dir") ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT"))
        ?.let { file("$it/ndk") }
        ?.takeIf { it.isDirectory }
        ?.listFiles()
        ?.filter { it.isDirectory && file("${it.absolutePath}/source.properties").exists() }
        ?.maxByOrNull { it.name }
        ?.name

android {
    namespace = "com.fourteenzones.serveeasy"
    compileSdk = 36
    if (installedNdkVersion != null) {
        ndkVersion = installedNdkVersion
    }

    defaultConfig {
        applicationId = "com.fourteenzones.serveeasy"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
    }

    flavorDimensions += "environment"
    productFlavors {
        create("mock") {
            dimension = "environment"
            applicationIdSuffix = ".mock"
            versionNameSuffix = "-mock"
            buildConfigField("String", "BASE_URL", "\"http://127.0.0.1:8080/\"")
            buildConfigField("String", "WS_URL", "\"ws://127.0.0.1:8080/ws/admin/bookings\"")
            buildConfigField("boolean", "IS_MOCK_BUILD", "true")
        }
        create("staging") {
            dimension = "environment"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            buildConfigField("String", "BASE_URL", "\"https://staging-api.serveeasy.fourteenzones.example/\"")
            buildConfigField("String", "WS_URL", "\"wss://staging-api.serveeasy.fourteenzones.example/ws/admin/bookings\"")
            buildConfigField("boolean", "IS_MOCK_BUILD", "false")
        }
    }

    signingConfigs {
        create("release") {
            val storeFilePath = readSecret("RELEASE_STORE_FILE")
            if (storeFilePath != null) {
                val resolved =
                    file(storeFilePath).let {
                        if (it.exists()) it else rootProject.file(storeFilePath)
                    }
                if (resolved.exists()) {
                    storeFile = resolved
                    storePassword = readSecret("RELEASE_STORE_PASSWORD")
                    keyAlias = readSecret("RELEASE_KEY_ALIAS")
                    keyPassword = readSecret("RELEASE_KEY_PASSWORD")
                }
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":feature-bookings"))
    implementation(project(":flutter"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.work.runtime.ktx)

    // Location & Firebase
    implementation(libs.play.services.location)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.analytics)

    // Bonus: Jetpack Glance home-screen widget
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
