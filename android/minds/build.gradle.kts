plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

// The app's assistant on a computer: the same engine (LiteRT-LM, its desktop build), the same model files, the same
// instructions. Runs the questions in questions.json and writes every answer with its times to build/reports/tests/minds.
// On GitHub: check=":minds:run -Pmodel=small" (small, mid, large, e4b; "look" lists the engine's classes).

val shared = layout.buildDirectory.dir("shared")
val share = tasks.register<Sync>("share") { // the app's own words for the model, not a copy that could drift
    from("../app/src/main/java/app/relay/ai") { include("Rules.kt", "Simple.kt") }
    into(shared.map { it.dir("app/relay/ai") })
}
kotlin {
    jvmToolchain(21)
    sourceSets["main"].kotlin.srcDir(shared)
}
tasks.named("compileKotlin") { dependsOn(share) }

dependencies {
    implementation("com.google.ai.edge.litertlm:litertlm-jvm:${libs.versions.litertlm.get()}")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:${libs.versions.coroutines.get()}")
    implementation(libs.serialization)
}

application { mainClass = "app.relay.minds.MindsKt" }
tasks.named<JavaExec>("run") {
    val model = providers.gradleProperty("model").orElse("small")
    val only = providers.gradleProperty("only").orElse("")
    args(model.get(), layout.projectDirectory.file("questions.json").asFile.path, layout.buildDirectory.dir("reports/tests/minds").get().asFile.path, only.get())
    maxHeapSize = "2g"
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) } // the engine's desktop build is made for Java 25
    workingDir = layout.buildDirectory.get().asFile
}
