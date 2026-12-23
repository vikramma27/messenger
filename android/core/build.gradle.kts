plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Everything that is not screen: storage, encryption, network and the message engine.
android {
    sourceSets["test"].kotlin.directories += "src/shared" // the test server and phones, also used by :app

    namespace = "app.relay.core"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                // The engine tests start the real server; scripts/test.* builds it first.
                it.systemProperty("relay.server", rootDir.resolve("../server/build/relay-test" + if (System.getProperty("os.name").startsWith("Windows")) ".exe" else "").path)
            }
        }
    }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    coreLibraryDesugaring(libs.desugar)
    api(libs.core)
    api(libs.coroutines)
    api(libs.serialization)
    api(libs.okhttp)
    api(libs.room.runtime)
    api(libs.room.ktx)
    api(libs.room.paging)
    ksp(libs.room.compiler)
    implementation(libs.sqlite)
    implementation(libs.sqlcipher)
    implementation(libs.tink)
    implementation(libs.libsignal.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.test.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.room.testing)
    testImplementation(libs.libsignal.client) // carries the desktop build of the native library
}
