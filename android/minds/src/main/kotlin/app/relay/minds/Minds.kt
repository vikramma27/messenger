package app.relay.minds

import app.relay.ai.Rules
import app.relay.ai.Simple
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.util.zip.ZipFile

/** A model file that downloads without an account. The first two are the ones the app offers today. */
class Pick(val id: String, val name: String, val url: String, val size: Long, val sha256: String, val reach: Int)

val PICKS = listOf(
    Pick("small", "Qwen3 0.6B", "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm", 343_490_560, "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0", 5_000),
    Pick("large", "Gemma 4 E2B", "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm", 2_481_831_936, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", 10_000),
    Pick("mid", "Qwen3 1.7B", "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", 977_184_032, "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8", 5_000),
    Pick("e4b", "Gemma 4 E4B", "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm", 3_486_040_064, "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", 10_000),
)

/** One question as the app would put it. [chat]: lines of [who, text], for CHATS [chat title, who, day, text];[language]: chosen answer language, or null where the app takes the text's own. */
@Serializable
class Question(val id: String, val task: String, val language: String? = null, val chat: List<List<String>> = emptyList(), val text: String = "", val question: String = "", val expect: String = "")

@Serializable
class Answer(val id: String, val task: String, val language: String, val prompt: String, val answer: String, val raw: String, val firstWord: Double?, val seconds: Double, val words: Int, val wordsPerSecond: Double?, val stopped: Boolean)

@Serializable
class Run(val model: String, val file: String, val bytes: Long, val engine: String, val backend: String, val loadSeconds: Double, val memoryBeforeMb: Long, val memoryPeakMb: Long, val machine: String, val answers: List<Answer>)

private val json = Json { prettyPrint = true; encodeDefaults = true }

/** Arguments: models (ids, comma between; "look" for the engine's classes), questions file, folder for answers, start of question ids. Peak memory is right only for one model per run. */
fun main(a: Array<String>) {
    val out = File(a[2]).apply { mkdirs() }
    for (id in a[0].split(',')) when (id) { "look" -> look(out); "hear" -> hear(a, out); else -> measure(PICKS.first { it.id == id }, a, out) }
}

@Serializable
class Heard(val file: String, val said: String, val written: String, val seconds: Double)

/** Speech to text with the large model's own ears (Gemma 4 E2B takes sound), the way the app does it below Android 13. Files: sounds/<lang>-<name>.wav with sounds/<lang>-<name>.txt = what is said. */
fun hear(a: Array<String>, out: File) {
    val pick = PICKS.first { it.id == "large" }
    val file = fetch(pick, File("models"))
    val engine = Engine(EngineConfig(file.path, Backend.CPU(), null, Backend.CPU(), null, null, File("cache").apply { mkdirs() }.path)).also { it.initialize() }
    val heard = File(File(a[1]).parentFile, "sounds").listFiles { f -> f.name.endsWith(".wav") }!!.sorted().map { w ->
        val t0 = System.nanoTime(); var all = ""
        runBlocking {
            engine.createConversation(ConversationConfig(Contents.of(Rules.hear(w.name.substringBefore('-'))))).use { talk ->
                talk.sendMessageAsync(Contents.of(Content.AudioBytes(w.readBytes()), Content.Text("Write down this voice message."))).collect { r -> all += r.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text } }
            }
        }
        Heard(w.name, File(w.path.removeSuffix(".wav") + ".txt").takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim().orEmpty(), Rules.clean(all).trim(), (System.nanoTime() - t0) / 1e9).also { println("${it.file}: ${"%.1f".format(it.seconds)} s | ${it.written}") }
    }
    engine.close()
    File(out, "hear.json").writeText(json.encodeToString(heard), Charsets.UTF_8)
    println("memory: ${memory("VmHWM")} MB at most")
}

fun measure(pick: Pick, a: Array<String>, out: File) {
    val all = Json.decodeFromString<List<Question>>(File(a[1]).readText(Charsets.UTF_8)).filter { a.getOrNull(3).isNullOrEmpty() || it.id.startsWith(a[3]) }
    val file = fetch(pick, File("models"))
    val before = memory("VmRSS")
    val t0 = System.nanoTime()
    val engine = Engine(EngineConfig(file.path, Backend.CPU(), cacheDir = File("cache").apply { mkdirs() }.path)).also { it.initialize() }
    val load = (System.nanoTime() - t0) / 1e9
    println("${pick.name}: loaded in ${"%.1f".format(load)} s")
    val answers = all.map { q -> ask(engine, pick, q).also { println("${q.id}: ${it.firstWord?.let { f -> "%.1f s".format(f) }} ${"%.1f".format(it.wordsPerSecond ?: 0.0)} w/s | ${it.answer.replace('\n', ' ').take(160)}") } }
    engine.close()
    val run = Run(pick.name, file.name, file.length(), "LiteRT-LM JVM ${Engine::class.java.`package`?.implementationVersion ?: "0.21.0"}", "CPU", load, before, memory("VmHWM"),
        "${System.getProperty("os.name")} ${System.getProperty("os.arch")}, ${Runtime.getRuntime().availableProcessors()} cores", answers)
    File(out, "${pick.id}.json").writeText(json.encodeToString(run), Charsets.UTF_8)
    println("memory: ${run.memoryBeforeMb} MB before, ${run.memoryPeakMb} MB at most")
}

/** The question exactly as the app builds it (Assistant.kt), and the answer with its times. At most three minutes each. */
fun ask(engine: Engine, pick: Pick, q: Question): Answer {
    val lines = q.chat.joinToString("\n") { "${it[0]}: ${it[1]}" }
    val (task, language, body) = when (q.task) {
        "REPLY" -> Triple("REPLY", Simple.language(q.chat.takeLast(4).joinToString("\n") { it[1] }), lines)
        "REPLIES" -> Triple("REPLY", Simple.language(q.chat.last()[1]), Rules.replies(lines))
        "SUM" -> Triple("SUM", q.language ?: "en", lines)
        "REWRITE" -> Triple("REWRITE", Simple.language(q.text), q.text)
        "CHATS" -> Triple("CHATS", q.language ?: "en", q.chat.joinToString("\n") { "[${it[0]}] ${it[1]}, ${it[2]}: ${it[3]}" } + "\n\nQuestion: ${q.question}")
        "ABOUT" -> Triple("ASK", q.language ?: "en", "$lines\n\nQuestion about these messages: ${q.question}")
        else -> Triple(q.task, q.language ?: "en", q.text)
    }
    val rules = Rules.of(task, language)
    var all = ""; var first: Long? = null
    val t0 = System.nanoTime()
    val done = try { runBlocking {
        withTimeoutOrNull(180_000) {
            engine.createConversation(ConversationConfig(Contents.of(Rules.system(pick.name, rules)))).use { talk ->
                talk.sendMessageStream(Rules.say(pick.name, body.takeLast(pick.reach))).collect { r ->
                    all += r.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                    if (Rules.lost(all)) throw Lost() // the app stops here too and says that no answer came
                    if (first == null && Rules.clean(all).isNotBlank()) first = System.nanoTime()
                }
            }
        }
    } } catch (_: Lost) { null }
    val end = System.nanoTime()
    val text = Rules.clean(all).trim()
    val words = text.split(Regex("\\s+")).count { it.isNotEmpty() }
    val f = first?.let { (it - t0) / 1e9 }
    val wps = first?.let { s -> ((end - s) / 1e9).takeIf { it > 0.2 }?.let { words / it } }
    return Answer(q.id, task, language, "$rules\n---\n$body", text, all, f, (end - t0) / 1e9, words, wps, done == null)
}

class Lost : Exception()

/** Downloads once, goes on where it stopped, keeps the file only if every byte is right. */
fun fetch(p: Pick, dir: File): File {
    dir.mkdirs()
    val file = File(dir, "${p.id}.litertlm")
    if (file.length() == p.size) return file
    val part = File(dir, "${p.id}.part")
    val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build()
    repeat(5) {
        val r = http.send(HttpRequest.newBuilder(URI(p.url)).header("Range", "bytes=${part.length()}-").build(), HttpResponse.BodyHandlers.ofInputStream())
        if (r.statusCode() == 200) part.delete()
        r.body().runCatching { use { i -> java.io.FileOutputStream(part, true).use { i.copyTo(it, 1 shl 20) } } }
        if (part.length() >= p.size) {
            val md = MessageDigest.getInstance("SHA-256")
            part.inputStream().use { i -> val b = ByteArray(1 shl 20); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            val sum = md.digest().joinToString("") { "%02x".format(it) }
            check(sum == p.sha256) { "${p.name}: checksum $sum is not ${p.sha256}" }
            part.renameTo(file); return file
        }
    }
    error("${p.name}: download stopped at ${part.length()} bytes")
}

/** Kilobytes of this process from /proc, in MB: VmRSS now, VmHWM the most ever. */
fun memory(key: String): Long = File("/proc/self/status").takeIf { it.exists() }?.readLines()?.firstOrNull { it.startsWith("$key:") }?.split(Regex("\\s+"))?.get(1)?.toLong()?.div(1024) ?: -1

/** What the engine offers: its public classes and methods, and which processors its Android build brings native code for. */
fun look(out: File) {
    val text = StringBuilder()
    val jar = File(Engine::class.java.protectionDomain.codeSource.location.toURI())
    ZipFile(jar).use { z ->
        z.entries().asSequence().map { it.name }.filter { !it.endsWith(".class") && !it.endsWith("/") }.forEach { text.appendLine("file $it") }
        z.entries().asSequence().map { it.name }.filter { it.startsWith("com/google/ai/edge/litertlm/") && it.endsWith(".class") }.sorted().forEach { n ->
            val c = runCatching { Class.forName(n.removeSuffix(".class").replace('/', '.'), false, Engine::class.java.classLoader) }.getOrNull() ?: return@forEach
            if (!java.lang.reflect.Modifier.isPublic(c.modifiers)) return@forEach
            text.appendLine("class ${c.name}")
            c.declaredConstructors.filter { java.lang.reflect.Modifier.isPublic(it.modifiers) }.forEach { text.appendLine("  new(${it.parameterTypes.joinToString { t -> t.simpleName }})") }
            c.declaredMethods.filter { java.lang.reflect.Modifier.isPublic(it.modifiers) }.forEach { text.appendLine("  ${it.name}(${it.parameterTypes.joinToString { t -> t.simpleName }}): ${it.returnType.simpleName}") }
        }
    }
    val aar = File("litertlm-android.aar")
    if (!aar.exists()) HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build()
        .send(HttpRequest.newBuilder(URI("https://dl.google.com/android/maven2/com/google/ai/edge/litertlm/litertlm-android/0.21.0/litertlm-android-0.21.0.aar")).build(), HttpResponse.BodyHandlers.ofFile(aar.toPath()))
    ZipFile(aar).use { z -> z.entries().asSequence().filter { it.name.startsWith("jni/") }.forEach { text.appendLine("aar ${it.name} ${it.size}") } }
    File(out, "look.txt").writeText(text.toString())
    println(text)
}
