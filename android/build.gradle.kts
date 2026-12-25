plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false // puts the wanted Kotlin version on the classpath
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.roborazzi) apply false
}

// -Ppart=2/4: only the second of four parts of a module's tests; at GitHub the parts run side by side. Every test class is in exactly
// one part (one that is not found in the sources is in the first), and the parts are about equally long. Without -Ppart all tests run.
providers.gradleProperty("part").orNull?.let { part ->
    val (mine, parts) = part.split('/').map(String::toInt)
    subprojects {
        val sources = layout.projectDirectory.dir("src/test").asFile
        tasks.withType<Test>().configureEach {
            val classes = sources.walk().filter { it.extension == "kt" }.flatMap { file ->
                val text = file.readText()
                val begins = Regex("""(?m)^(?:\w+ )*class (\w+)([^{\n]*)""").findAll(text).toList()
                begins.mapIndexed { i, b ->
                    val body = text.substring(b.range.first, begins.getOrNull(i + 1)?.range?.first ?: text.length)
                    Triple(b.groupValues[1], Regex(""":\s*(\w+)\(""").find(b.groupValues[2])?.groupValues?.get(1), Regex("""@Test\b""").findAll(body).count())
                }
            }.toList()
            val own = classes.associate { it.first to it.third }
            val load = IntArray(parts)
            val where = classes.map { (name, parent, tests) -> name to tests + (own[parent] ?: 0) }.filter { it.second > 0 } // one class may run another's tests again
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
                .associate { (name, tests) -> val k = load.indices.minByOrNull { load[it] }!!; load[k] += tests + 3; name to k + 1 } // starting a class takes about as long as three tests
            println("Part $part: ${where.count { it.value == mine }} of ${where.size} test classes")
            exclude(Spec<FileTreeElement> { f -> !f.isDirectory && (where[f.name.removeSuffix(".class").substringBefore('$')] ?: 1) != mine })
        }
    }
}
