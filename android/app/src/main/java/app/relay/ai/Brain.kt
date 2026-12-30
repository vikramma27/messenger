package app.relay.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Something that can write. The rest of the app does not know which one is behind it. */
interface Brain : AutoCloseable {
    val name: String
    /** How many characters of a chat it can take in at once. */
    val reach: Int
    /** The answer so far, growing. */
    fun ask(rules: String, text: String): Flow<String>
    /** It would take long, and much memory, to answer now. Nothing that was not asked for should wake it. */
    val asleep: Boolean get() = false
    /** Gives the memory back if nothing is being written. The next question starts it again. */
    fun rest() = Unit
    /** Whether it writes this language (en, ta, tl) well enough to be asked in it. */
    fun writes(language: String): Boolean = true
    /** A voice message written down, by a model that hears ([wav]: 16 kHz mono WAV); null when this one cannot. */
    fun hear(wav: ByteArray, language: String): Flow<String>? = null
}

/** A model that belongs to Android itself and is shared by all apps. */
interface Own : Brain {
    /** Why the phone's own model gave no answer. */
    class Refused(val why: Why, cause: Throwable? = null) : Exception(why.name, cause)
    enum class Why { BUSY, REST, HIDDEN, LONG, GONE, OTHER }

    val id: String
    suspend fun status(): Status
    /** How much is here, from 0 to 1. Android keeps it, not this app. */
    fun download(): Flow<Float>
    sealed interface Status {
        data object Ready : Status
        data object Can : Status
        /** [code] is Google's reason, or 0 when it gives none. */
        data class No(val code: Int) : Status
    }
}

/** "nano-v4-fast" becomes "Gemini Nano 4, fast". */
fun nanoName(name: String): String? = Regex("nano-v(\\d+)(?:-([a-z]+))?.*").matchEntire(name.trim().lowercase())?.let { "Gemini Nano ${it.groupValues[1]}" + (it.groupValues[2].takeIf { w -> w.isNotEmpty() && w != "full" }?.let { w -> ", $w" } ?: "") }

/** What the measurement of 25 December 2026 found (docs/TECHNOLOGY_SELECTION.md). A model kept on a phone since before is judged by it too. Nothing for a model nobody measured, or one that was often wrong: such a one is never recommended. */
fun tongues(name: String) = when {
    name.startsWith("Gemma 4 E4B") -> "en ta tl"
    name.startsWith("Gemma 4 E2B") -> "en ta"
    name.startsWith("Qwen3 1.7B") -> "en"
    else -> ""
}
const val GEMMA_SMALL = "Good at English, and writes Tamil with a few mistakes. No Tanglish."
const val GEMMA_LARGE = "Good at English and Tamil, and writes Tanglish with a few mistakes. Slower, for phones with much memory."

/** A model file the person downloaded, or could. */
@Serializable
class Model(val id: String, val name: String, val about: String, val url: String, val size: Long, val sha256: String, /** Memory the phone should have, in GB. */ val memory: Int, val reach: Int, val licence: String = "apache-2.0",
    /** The languages it writes well enough, as measured (android/minds); empty: by its name, see [tongues]. */
    val languages: String = "") {
    fun writes(language: String) = language == "en" || language in tongues(name).ifEmpty { languages.ifEmpty { "en" } }.split(' ')
    /** Gemma 4 takes sound as well as text: it writes voice messages down where Android cannot (below Android 13). */
    val hears get() = name.startsWith("Gemma 4")
}

val MODELS: List<Model> get() = offered
/** Tests offer their own. */
internal var offered = listOf(
    Model("small", "Qwen3 0.6B", "English only, and often wrong. The smallest one, for phones where nothing larger fits.", "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
        343_000_000, "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0", 4, 5_000, languages = "en"),
    Model("middle", "Qwen3 1.7B", "English only. Its answers are mostly right, and it takes some seconds to begin.", "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
        977_184_032, "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8", 5, 5_000, languages = "en"),
    Model("large", "Gemma 4 E2B", GEMMA_SMALL, "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        2_482_000_000, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", 8, 10_000, languages = "en ta"),
)

class FileBrain(private val c: Context, private val m: Model, private val file: File) : Brain {
    override val name = m.name
    override val reach = m.reach
    @Volatile private var engine: Engine? = null
    @Volatile private var closed = false
    private val lock = Mutex()
    override val asleep get() = m.size > 1_000_000_000 && engine == null
    override fun writes(language: String) = m.writes(language)

    private fun start(): Engine = engine ?: run {
        fun make(b: Backend) = Engine(EngineConfig(file.path, b, audioBackend = if (m.hears) Backend.CPU() else null, cacheDir = File(c.cacheDir, "ai").apply { mkdirs() }.path)).also { try { it.initialize() } catch (x: Exception) { it.close(); throw x } }
        (try { make(Backend.GPU()) } catch (_: Exception) { make(Backend.CPU()) }).also { engine = it } // not every graphics chip can do it
    }

    override fun ask(rules: String, text: String): Flow<String> = flow {
        lock.withLock { try {
            check(!closed) { "closed" }
            val talk: Conversation = start().createConversation(ConversationConfig(Contents.of(Rules.system(m.name, rules))))
            talk.use {
                var all = ""
                it.sendMessageStream(Rules.say(m.name, text)).collect { r ->
                    all += r.contents.contents.filterIsInstance<Content.Text>().joinToString("") { p -> p.text }
                    if (Rules.lost(all)) throw IllegalStateException(LOST) // thinks on and on: on a phone that would be minutes without a word
                    emit(Rules.clean(all))
                }
            }
        } finally { if (closed) free() } }
    }.flowOn(Dispatchers.Default)

    override fun hear(wav: ByteArray, language: String): Flow<String>? = if (!m.hears) null else flow {
        lock.withLock { try {
            check(!closed) { "closed" }
            start().createConversation(ConversationConfig(Contents.of(Rules.hear(language)))).use {
                var all = ""
                it.sendMessageAsync(Contents.of(Content.AudioBytes(wav), Content.Text("Write down this voice message."))).collect { r ->
                    all += r.contents.contents.filterIsInstance<Content.Text>().joinToString("") { p -> p.text }
                    emit(Rules.clean(all))
                }
            }
        } finally { if (closed) free() } }
    }.flowOn(Dispatchers.Default)

    private fun free() { engine?.close(); engine = null }
    // The engine is native code: taking it away in the middle of a sentence would end the whole app.
    override fun rest() { if (lock.tryLock()) try { free() } finally { lock.unlock() } }
    override fun close() { closed = true; rest() }
}

/** Downloads a model, goes on where it stopped, and keeps it only if every byte is right. */
class Models(c: Context, private val http: OkHttpClient = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()) {
    private val dir = File(c.noBackupFilesDir, "models")
    fun file(m: Model) = File(dir, "${m.id}.litertlm")
    fun has(m: Model) = file(m).exists()
    fun started(m: Model) = File(dir, "${m.id}.part").length()
    fun drop(m: Model) { file(m).delete(); File(dir, "${m.id}.part").delete(); File(dir, "${m.id}.json").delete() }
    /** Remembers what a file is, before it is downloaded: the list it came from may change. */
    fun note(m: Model) { dir.mkdirs(); File(dir, "${m.id}.json").writeText(Json.encodeToString(m)) }
    fun find(id: String): Model? = MODELS.find { it.id == id } ?: runCatching { Json.decodeFromString<Model>(File(dir, "$id.json").readText()) }.getOrNull()
    /** Every model whose file is complete. */
    fun here(): List<Model> = dir.list().orEmpty().filter { it.endsWith(".litertlm") }.mapNotNull { find(it.removeSuffix(".litertlm")) }

    /** Every model that was begun and is not complete, also one that is on no list any more. */
    fun begun(): List<Model> = dir.list().orEmpty().filter { it.endsWith(".part") }.mapNotNull { find(it.removeSuffix(".part")) }

    suspend fun fetch(m: Model, onShare: (Float) -> Unit) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val part = File(dir, "${m.id}.part")
        if (dir.usableSpace < m.size - part.length() + 300_000_000) throw IllegalStateException("no_space")
        http.bring(m.url, part, m.sha256, onShare)
        check(part.renameTo(file(m)))
    }
}

/** Brings a file to [part], goes on where it stopped, and lets it stand only if every byte is right. */
internal suspend fun OkHttpClient.bring(url: String, part: File, sha256: String, onShare: (Float) -> Unit) = withContext(Dispatchers.IO) {
    val http = this@bring
    val from = part.length()
    http.newCall(Request.Builder().url(url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()).execute().use { r ->
        if (r.code != 416) { // 416: everything is here already
            if (!r.isSuccessful) throw IOException("http ${r.code}")
            val more = r.code == 206
            val all = r.body.contentLength() + if (more) from else 0
            RandomAccessFile(part, "rw").use { f ->
                if (!more) f.setLength(0)
                f.seek(f.length())
                val b = ByteArray(1 shl 17)
                val s = r.body.byteStream()
                while (true) { kotlinx.coroutines.currentCoroutineContext().let { if (!it[kotlinx.coroutines.Job]!!.isActive) throw kotlinx.coroutines.CancellationException() }; val n = s.read(b); if (n < 0) break; f.write(b, 0, n); onShare(f.filePointer.toFloat() / all) }
            }
        }
    }
    onShare(1f)
    val d = MessageDigest.getInstance("SHA-256")
    part.inputStream().use { s -> val b = ByteArray(1 shl 20); while (true) { val n = s.read(b); if (n < 0) break; d.update(b, 0, n) } }
    if (d.digest().joinToString("") { "%02x".format(it) } != sha256) { part.delete(); throw IllegalStateException("damaged") }
}
