import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(17)
}

/** Set when the release key is missing or incomplete. A release build then stops. */
var releaseSigningProblem: String? = null
var releasePasswordsMatch = false

android {
    namespace = "com.music.myusiq.wear"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.music.myusiq"
        minSdk = 26
        targetSdk = 37
        versionCode = (project.property("MYUSIQ_VERSION_CODE") as String).toInt()
        versionName = project.property("MYUSIQ_VERSION_NAME") as String
    }

    signingConfigs {
        val keystorePropertiesFile = rootProject.file("keystore.properties")
        val keystoreProperties = Properties()
        if (keystorePropertiesFile.exists()) {
            keystoreProperties.load(keystorePropertiesFile.inputStream())
        }

        val storeFilePath = System.getenv("RELEASE_STORE_FILE")
            ?: keystoreProperties.getProperty("storeFile")
            ?: "release.jks"
        val storePass = System.getenv("RELEASE_STORE_PASSWORD")
            ?: keystoreProperties.getProperty("storePassword")
        val alias = System.getenv("RELEASE_KEY_ALIAS")
            ?: keystoreProperties.getProperty("keyAlias")
        val keyPass = System.getenv("RELEASE_KEY_PASSWORD")
            ?: keystoreProperties.getProperty("keyPassword")

        val keystoreFile = rootProject.file(storeFilePath)

        // Never fall back to the debug key: the watch APK ships with the same
        // signature as the phone app.
        val problem = when {
            !keystoreFile.exists() -> "keystore file not found: ${keystoreFile.absolutePath}"
            storePass.isNullOrBlank() -> "storePassword is missing"
            alias.isNullOrBlank() -> "keyAlias is missing"
            keyPass.isNullOrBlank() -> "keyPassword is missing"
            else -> null
        }
        releaseSigningProblem = problem
        create("release") {
            if (problem == null) {
                storeFile = keystoreFile
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
                releasePasswordsMatch = storePass == keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".beta"
            matchingFallbacks += listOf("release")
        }
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val releaseRequested = gradle.startParameter.taskNames.any {
    it.contains("Release", ignoreCase = true) || it.contains("Beta", ignoreCase = true)
}
if (releaseRequested) {
    releaseSigningProblem?.let { problem ->
        throw GradleException(
            "Release signing is not configured: $problem. " +
                "Put storeFile, storePassword, keyAlias and keyPassword in keystore.properties, " +
                "or set RELEASE_STORE_FILE, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS and " +
                "RELEASE_KEY_PASSWORD. The build stops on purpose: the debug key must not ship."
        )
    }
    if (releasePasswordsMatch) {
        logger.warn("WARNING: storePassword and keyPassword are the same value. Use two different passwords for a release key.")
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.wear.compose.material3)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.play.services.wearable)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.palette.ktx)
}
