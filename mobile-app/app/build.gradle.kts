import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Supabase URL and publishable key live in mobile-app/local.properties, which Git ignores (CLAUDE.md rule 9).
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun localProp(key: String) = localProps.getProperty(key, "").trim()

android {
    namespace = "com.isdayou.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.isdayou.app"
        minSdk = 28          // Android 9.0 — manuscript Section 2.4
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "SUPABASE_URL", "\"${localProp("SUPABASE_URL").trimEnd('/')}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${localProp("SUPABASE_ANON_KEY")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // The model must be stored uncompressed so it can be memory-mapped.
    androidResources {
        noCompress += "tflite"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true   // needed by Robolectric (log database tests)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)   // splash screen with the IsdaYou symbol (also on Android 9–11)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.litert)                    // TensorFlow Lite (LiteRT) runtime
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // Used from Step 3 onward (map, zones, logs, sync). Declared now so the setup is done once.
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime.ktx)
    implementation(libs.play.services.location)
    implementation(libs.osmdroid)
    implementation(libs.okhttp)
    implementation(libs.datastore.preferences)   // Step 4: random install id (later the upload device_id)

    testImplementation(libs.junit)
    testImplementation(libs.sqlite.jdbc)   // runs the Room migration and advisory SQL in plain unit tests
    testImplementation(libs.robolectric)   // Step 4: runs the real Room log database in plain unit tests
    testImplementation(libs.androidx.test.core)
}
