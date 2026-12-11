import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

kotlin {
    jvmToolchain(17)
}

/** Set when the release key is missing or incomplete. A release build then stops. */
var releaseSigningProblem: String? = null
var releasePasswordsMatch = false

android {
    namespace = "com.music.myusiq"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.music.myusiq"
        minSdk = 26
        targetSdk = 37
        versionCode = (project.property("MYUSIQ_VERSION_CODE") as String).toInt()
        versionName = project.property("MYUSIQ_VERSION_NAME") as String

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    lint {
        // Translations (hi/ta/ml) are added incrementally; the ~110 hardcoded
        // layout strings still awaiting round 2 are tracked as i18n debt, so
        // MissingTranslation must not fail the build until they land.
        disable += "MissingTranslation"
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

        // Never fall back to the debug key: a Play upload signed with it is
        // rejected, and a sideload update breaks the signature.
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
    /**
     * Two channels of the same app: same package name, same signing key, so either
     * one installs over the other.
     * - play: Google Play. No install permission, no updater code, no update check.
     * - sideload: the GitHub APK. Keeps the in-place updater.
     */
    flavorDimensions += "channel"
    productFlavors {
        create("play") {
            dimension = "channel"
            isDefault = true
        }
        create("sideload") {
            dimension = "channel"
        }
    }
    buildFeatures {
        viewBinding = true
        resValues = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
// A release task without a real key stops here, at configuration time, with a
// message that names what is missing.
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
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.gridlayout)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.material)
    implementation(libs.glide)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.arch.core.testing)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.sqlite.jdbc)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    implementation(libs.androidx.media)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.cast)
    implementation(libs.androidx.mediarouter)
    implementation(libs.play.services.cast.framework)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.dynamicanimation.ktx)
    implementation(libs.jsoup)
    implementation(libs.jaudiotagger)
    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.coroutines.android)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.play.services.wearable)
    implementation(libs.play.app.update)
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    ksp(libs.androidx.room.compiler)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.expandProjection", "true")
}

// --------------------------------------------------------------- test devices
//
// One connected test run once uninstalled the app from the wrong phone because
// two devices were attached. Every instrumented run now sees exactly one
// device, prints the serial it will use, and stops before installing anything
// when more than one is attached.

val testSerialProperty = providers.gradleProperty("testSerial")

tasks.matching { it.name.startsWith("connected") && it.name.endsWith("AndroidTest") }.configureEach {
    doFirst {
        val process = ProcessBuilder("adb", "devices").redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor()
        val devices = output.lineSequence()
            .drop(1)
            .map { it.trim().split(' ', '	').filter { part -> part.isNotEmpty() } }
            .filter { parts -> parts.size >= 2 && parts[1] == "device" }
            .map { parts -> parts[0] }
            .toList()
        if (devices.size != 1) {
            throw GradleException(
                "Refusing to run instrumented tests: " + devices.size + " devices attached " +
                    devices + ". Attach exactly one device."
            )
        }
        logger.lifecycle("Instrumented tests will run on one device only: " + devices.single())
    }
}

/** Installs the debug and test APKs on the one attached device and runs the tests there. */
tasks.register("instrumentedTest") {
    group = "verification"
    description = "Runs the instrumented tests on exactly one attached device."
    dependsOn("assembleDebug", "assembleDebugAndroidTest")
    val requestedSerial = testSerialProperty
    val debugApk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    val testApk = layout.buildDirectory.file("outputs/apk/androidTest/debug/app-debug-androidTest.apk")
    doLast {
        val listProcess = ProcessBuilder("adb", "devices").redirectErrorStream(true).start()
        val listOutput = listProcess.inputStream.bufferedReader().readText()
        listProcess.waitFor()
        val devices = listOutput.lineSequence()
            .drop(1)
            .map { it.trim().split(' ', '	').filter { part -> part.isNotEmpty() } }
            .filter { parts -> parts.size >= 2 && parts[1] == "device" }
            .map { parts -> parts[0] }
            .toList()
        if (devices.size != 1) {
            throw GradleException(
                "Refusing to run instrumented tests: " + devices.size + " devices attached " +
                    devices + ". Attach exactly one device."
            )
        }
        val serial = devices.single()
        val asked = requestedSerial.orNull
        if (asked != null && asked != serial) {
            throw GradleException("Refusing to run: testSerial=" + asked + " is not the attached device " + serial + ".")
        }
        fun adb(vararg args: String): String {
            val process = ProcessBuilder(listOf("adb", "-s", serial) + args.toList())
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw GradleException("adb " + args.joinToString(" ") + " failed: " + output)
            return output
        }
        logger.lifecycle("Instrumented tests on one device only: " + serial)
        adb("install", "-r", "-t", debugApk.get().asFile.absolutePath)
        adb("install", "-r", "-t", testApk.get().asFile.absolutePath)
        val result = adb("shell", "am", "instrument", "-w", "com.music.myusiq.test/androidx.test.runner.AndroidJUnitRunner")
        println(result)
        if (!result.contains("OK (") || result.contains("FAILURES")) {
            throw GradleException("Instrumented tests failed on " + serial + ": " + result)
        }
    }
}
