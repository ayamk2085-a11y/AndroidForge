import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun prop(key: String): String = localProps.getProperty(key, "")

fun escapeForBuildConfig(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.familyguard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.familyguard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "TURN_URL", "\"${escapeForBuildConfig(prop("TURN_URL"))}\"")
        buildConfigField("String", "TURN_USERNAME", "\"${escapeForBuildConfig(prop("TURN_USERNAME"))}\"")
        buildConfigField("String", "TURN_CREDENTIAL", "\"${escapeForBuildConfig(prop("TURN_CREDENTIAL"))}\"")
        // Ubah ke false untuk memakai Firebase sungguhan
        buildConfigField("boolean", "DEBUG_MOCK_MODE", "true")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play)

    implementation(libs.datastore.preferences)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.zxing.core)

    implementation(libs.stream.webrtc)
    implementation(libs.accompanist.permissions)
    // ListenableFuture dari ProcessCameraProvider.getInstance() membutuhkan Guava di compile classpath
    implementation("com.google.guava:guava:33.3.1-android")
}

// google-services.json bersifat opsional: build tetap hijau tanpa file ini (mode mock)
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
