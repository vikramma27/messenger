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

/** Google's wake-up signal (Firebase Cloud Messaging) needs its library. `-Pgoogle=false` builds without it: the app's own line only. */
val google = providers.gradleProperty("google").getOrElse("true").toBoolean()

/**
 * The owner's Firebase project: google-services.json, written here by the build server from the secret GOOGLE_SERVICES and
 * never committed. Only five values are taken out of it; no Google build plugin. Without the file: the app's own line, as before.
 */
@Suppress("UNCHECKED_CAST")
val firebase: Map<String, String> = run {
    val f = file("google-services.json")
    if (!google || !f.exists()) return@run emptyMap()
    val j = groovy.json.JsonSlurper().parse(f) as Map<String, Any?>
    val info = j["project_info"] as Map<String, Any?>
    val clients = j["client"] as List<Map<String, Any?>>
    fun client(pkg: String) = clients.firstOrNull { ((it["client_info"] as Map<String, Any?>)["android_client_info"] as Map<String, Any?>)["package_name"] == pkg }
    fun appOf(pkg: String) = (client(pkg)?.get("client_info") as Map<String, Any?>?)?.get("mobilesdk_app_id")?.toString().orEmpty()
    fun keyOf(pkg: String) = ((client(pkg)?.get("api_key") as List<Map<String, Any?>>?)?.firstOrNull()?.get("current_key"))?.toString().orEmpty()
    val id = brand("id")
    mapOf(
        "project" to info["project_id"].toString(), "sender" to info["project_number"].toString(),
        "app" to appOf(id), "key" to keyOf(id), "appDebug" to appOf("$id.debug"), "keyDebug" to keyOf("$id.debug").ifEmpty { keyOf(id) },
    )
}
fun firebase(k: String) = "\"" + firebase[k].orEmpty() + "\""

android {
    sourceSets["test"].kotlin.directories += "../core/src/shared"
    sourceSets["main"].kotlin.directories += if (phoneAi) "src/phoneai" else "src/nophoneai"
    sourceSets["main"].kotlin.directories += if (google) "src/google" else "src/nogoogle"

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
        // The website: the pages of the repository that also holds the installer.
        buildConfigField("String", "PAGES", brand("download").split('/').let { "\"https://${it[3]}.github.io/${it[4]}/\"" })
        // The small file that names the newest version, and the installer beside it. A test build may look elsewhere: brand.properties, updates=
        buildConfigField("String", "UPDATES", "\"${brand.getProperty("updates") ?: (brand("download").substringBeforeLast('/') + "/update.json")}\"")
        buildConfigField("String", "INSTALLER", "\"${brand("download").substringAfterLast('/')}\"")
        // The one service the app speaks to. A test build may name another one: -Pserver=host:port -PserverPin=<key>.
        buildConfigField("String", "SERVER", "\"${providers.gradleProperty("server").getOrElse(brand("server"))}\"")
        buildConfigField("String", "SERVER_PIN", "\"${providers.gradleProperty("serverPin").getOrElse("")}\"")
        manifestPlaceholders["scheme"] = brand("scheme")
        manifestPlaceholders["host"] = brand("server").substringBefore(':')
        buildConfigField("String", "FCM_PROJECT", firebase("project"))
        buildConfigField("String", "FCM_SENDER", firebase("sender"))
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
        debug { // can be installed next to the real app: two accounts on one phone
            applicationIdSuffix = ".debug"
            buildConfigField("String", "FCM_APP", firebase("appDebug"))
            buildConfigField("String", "FCM_KEY", firebase("keyDebug"))
        }
        release {
            buildConfigField("String", "FCM_APP", firebase("app"))
            buildConfigField("String", "FCM_KEY", firebase("key"))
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
    implementation(libs.lottie) // paints the moving emoji (ui/Moving.kt); it never loads anything itself
    if (phoneAi) implementation(libs.genai.prompt)
    if (google) implementation(libs.firebase.messaging)
    if (google) implementation(libs.play.fitness) // only the step recorder that lies on the phone: no account, nothing sent
    if (google) implementation(libs.play.auth) // only the pass to the app's own folder in the person's Drive; no sign-in to anything of ours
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
