import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// The product name, id and link scheme live in one file for the app, the server and the website.
val brand = Properties().apply { rootDir.resolve("../brand.properties").inputStream().use(::load) }
fun brand(key: String): String = brand.getProperty(key)

// Release signing comes from a file that is never committed, or from the build server's secrets.
val keys = Properties().apply { rootDir.resolve("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
fun key(name: String): String? = keys.getProperty(name) ?: System.getenv("RELAY_SIGN_" + name.uppercase())

/** The phone's built-in model needs a closed library from Google. `-PphoneAi=false` builds without it. */
val phoneAi = providers.gradleProperty("phoneAi").getOrElse("true").toBoolean()

android {
    sourceSets["test"].kotlin.directories += "../core/src/shared"
    sourceSets["main"].kotlin.directories += if (phoneAi) "src/phoneai" else "src/nophoneai"

    namespace = "app.relay"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "29.0.14206865"
    defaultConfig {
        applicationId = brand("id")
        minSdk = 26
        targetSdk = 36
        versionCode = brand("code").toInt()
        versionName = brand("version")
        resValue("string", "app_name", brand("name"))
        buildConfigField("String", "SCHEME", "\"${brand("scheme")}\"")
        // The one service the app speaks to. A test build may name another one: -Pserver=host:port -PserverPin=<key>.
        buildConfigField("String", "SERVER", "\"${providers.gradleProperty("server").getOrElse(brand("server"))}\"")
        buildConfigField("String", "SERVER_PIN", "\"${providers.gradleProperty("serverPin").getOrElse("")}\"")
        manifestPlaceholders["scheme"] = brand("scheme")
        manifestPlaceholders["host"] = brand("server").substringBefore(':')
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (key("file") != null) create("release") {
            storeFile = file(key("file")!!)
            storePassword = key("password")
            keyAlias = key("alias")
            keyPassword = key("password")
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" } // can be installed next to the real app: two accounts on one phone
        release {
            isMinifyEnabled = true
            isShrinkResources = false // it cannot see what is looked up by name and once took the message sounds out; it saved less than a megabyte
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    splits.abi { // one small file per kind of processor
        isEnable = true
        reset()
        include("arm64-v8a", "x86_64")
        isUniversalApk = false
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true // compressed inside the APK: a much smaller download
            excludes += "**/libsignal_jni_testing.so"
        }
        resources.excludes += listOf("**/*.dylib", "**/*.dll", "**/libsignal_jni*.so", "META-INF/{AL2.0,LGPL2.1,LICENSE*,NOTICE*,DEPENDENCIES}", "META-INF/versions/9/OSGI-INF/**", "DebugProbesKt.bin", "**/*.proto")
    }
    androidResources {
        localeFilters += "en" // the app speaks English; the libraries bring eighty more languages
        ignoreAssetsPatterns += "!libsignal-testing.md" // the same acknowledgements again, for a library that is not in the app
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "2g"
            it.testLogging { events(org.gradle.api.tasks.testing.logging.TestLogEvent.STARTED, org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showCauses = false } // the reason stands in the log, and which test was running when one stands still
            providers.gradleProperty("cores").orNull?.let { n -> it.jvmArgs("-XX:ActiveProcessorCount=$n") } // a small computer, to find what only goes wrong there
            it.setForkEvery(1) // a test that stops the screen clock would stop it for the next class too
            it.systemProperty("relay.server", rootDir.resolve("../cloud/dev-server.mjs").path)
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        }
    }
    lint {
        warningsAsErrors = false
        abortOnError = true
        checkDependencies = true
    }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

// The exact versions inside the app are written down in gradle.lockfile. After a change: ./gradlew :app:dependencies --configuration releaseRuntimeClasspath --write-locks
configurations.matching { it.name == "releaseRuntimeClasspath" }.configureEach { resolutionStrategy.activateDependencyLocking() }

dependencies {
    constraints { implementation("com.google.guava:guava:33.7.2-android") { because("33.5.0, which other parts ask for, has the known weakness GHSA-xxph-c9ww-hj94") } }
    implementation(project(":core"))
    coreLibraryDesugaring(libs.desugar)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.material3)
    implementation(libs.activity)
    implementation(libs.splash)
    implementation(libs.nav3.runtime)
    implementation(libs.nav3.ui)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.nav3)
    implementation(libs.lifecycle.process)
    implementation(libs.lifecycle.service)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)
    implementation(libs.work)
    implementation(libs.biometric)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.media3.exoplayer)
    implementation(libs.emoji.picker)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.telecom)
    implementation(libs.webrtc)
    implementation(libs.zxing)
    if (phoneAi) implementation(libs.genai.prompt)
    implementation(libs.litertlm)

    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.test.ext)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.room.testing)
    testImplementation(libs.tink)
    testImplementation(libs.test.core)
    testImplementation(libs.libsignal.client)
    testImplementation(libs.work.testing)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.ext)
}
