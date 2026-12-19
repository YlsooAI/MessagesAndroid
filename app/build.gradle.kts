import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Signing details live in local.properties (never committed) or in environment variables.
val signingProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(key: String): String? =
    signingProperties.getProperty(key)?.takeIf(String::isNotBlank)
        ?: System.getenv(key)?.takeIf(String::isNotBlank)

val releaseKeystore = signingValue("YAVQO_STORE_FILE")
    ?.let(::file)
    ?.takeIf { it.exists() }

android {
    namespace = "com.yavqo.helloworld"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.yavqo.helloworld"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "0.0.3"

        // JarvisAI key for the Sunlight chat. Lives in local.properties or the environment.
        val jarvisKey = signingValue("JARVIS_API_KEY").orEmpty().replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "JARVIS_API_KEY", "\"$jarvisKey\"")
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = signingValue("YAVQO_STORE_PASSWORD")
                keyAlias = signingValue("YAVQO_KEY_ALIAS")
                keyPassword = signingValue("YAVQO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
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

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
