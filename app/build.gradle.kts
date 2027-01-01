plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// The app moved to URUJ Labs (com.urujlabs.storagexray). Building with -Pxray.legacy=true makes the
// last update of the old app (com.uruj.storagexray), which hands its data to the new one.
val legacy = providers.gradleProperty("xray.legacy").orNull == "true"

android {
    // Code stays in its old package; only the id the phone sees changed.
    namespace = "com.uruj.storagexray"
    compileSdk = 35

    defaultConfig {
        applicationId = if (legacy) "com.uruj.storagexray" else "com.urujlabs.storagexray"
        buildConfigField("boolean", "LEGACY", legacy.toString())
        // The old app's last update is labelled apart, so the two icons and the uninstall prompt are clear.
        manifestPlaceholders["appLabel"] = if (legacy) "Old Storage X-ray" else "@string/app_name"
        // Android 10 and newer. Android 8 and 9 lack the storage APIs the history relies on
        // in a consistent way, and they are a tiny share of phones now.
        minSdk = 29
        targetSdk = 35
        // Cloud builds number themselves, so the phone sees each one as a newer version.
        val build = (System.getenv("XRAY_VERSION_CODE") ?: System.getenv("GITHUB_RUN_NUMBER"))?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.1.$build"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        getByName("debug") {
            // The cloud build (.github/workflows/build-apk.yml) passes a fixed key, so each new build
            // installs over the last one: the URUJ Labs key for the app, and the old cached key for the
            // old app's last update. Locally and in tests the usual ~/.android key is used.
            if (legacy) {
                System.getenv("STORAGE_XRAY_DEBUG_KEYSTORE")?.let { storeFile = file(it) }
            } else System.getenv("STORAGE_XRAY_RELEASE_KEYSTORE")?.let {
                storeFile = file(it)
                storePassword = System.getenv("STORAGE_XRAY_RELEASE_PASSWORD")
                keyAlias = System.getenv("STORAGE_XRAY_RELEASE_ALIAS") ?: "storagexray"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    kotlinOptions { jvmTarget = "17" }

    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.process)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.work.runtime)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.exifinterface)
    implementation(libs.media3.transformer)
    implementation(libs.media3.common)
    implementation(libs.media3.effect)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(platform(libs.compose.bom))
}
