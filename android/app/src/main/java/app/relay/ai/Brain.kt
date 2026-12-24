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
}

/** Whether the phone has a model of its own: no, it can be fetched, or it is ready. */
enum class Own { NO, CAN, YES }

/** A model file the person downloaded. */
class Model(val id: String, val name: String, val about: String, val url: String, val size: Long, val sha256: String, /** Memory the phone should have, in GB. */ val memory: Int, val reach: Int)

val MODELS: List<Model> get() = offered
/** Tests offer their own. */
internal var offered = listOf(
    Model("small", "Small", "Good at English. Weak at Tamil and Tanglish. Works on most phones.", "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
        343_000_000, "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0", 4, 5_000),
    Model("large", "Large", "Good at English, Tamil and Tanglish. Needs a phone with 8 GB of memory.", "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        2_482_000_000, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", 8, 10_000),
)

class FileBrain(private val c: Context, private val m: Model, private val file: File) : Brain {
    override val name = m.name
    override val reach = m.reach
    @Volatile private var engine: Engine? = null
    @Volatile private var closed = false
    private val lock = Mutex()
    override val asleep get() = m.size > 1_000_000_000 && engine == null

    private fun start(): Engine = engine ?: run {
        fun make(b: Backend) = Engine(EngineConfig(file.path, b, cacheDir = File(c.cacheDir, "ai").apply { mkdirs() }.path)).also { try { it.initialize() } catch (x: Exception) { it.close(); throw x } }
        (try { make(Backend.GPU()) } catch (_: Exception) { make(Backend.CPU()) }).also { engine = it } // not every graphics chip can do it
    }

    override fun ask(rules: String, text: String): Flow<String> = flow {
        lock.withLock { try {
            check(!closed) { "closed" }
            val talk: Conversation = start().createConversation(ConversationConfig(Contents.of(rules)))
            talk.use {
                var all = ""
                it.sendMessageStream(if (m.id == "small") "$text /no_think" else text).collect { r ->
                    all += r.contents.contents.filterIsInstance<Content.Text>().joinToString("") { p -> p.text }
                    emit(all.replace(THINKING, "").trimStart())
                }
            }
        } finally { if (closed) free() } }
    }.flowOn(Dispatchers.Default)

    private fun free() { engine?.close(); engine = null }
    // The engine is native code: taking it away in the middle of a sentence would end the whole app.
    override fun rest() { if (lock.tryLock()) try { free() } finally { lock.unlock() } }
    override fun close() { closed = true; rest() }

    private companion object { val THINKING = Regex("<think>.*?(</think>|$)", RegexOption.DOT_MATCHES_ALL) }
}

/** Downloads a model, goes on where it stopped, and keeps it only if every byte is right. */
class Models(c: Context, private val http: OkHttpClient = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()) {
    private val dir = File(c.noBackupFilesDir, "models")
    fun file(m: Model) = File(dir, "${m.id}.litertlm")
    fun has(m: Model) = file(m).exists()
    fun started(m: Model) = File(dir, "${m.id}.part").length()
    fun drop(m: Model) { file(m).delete(); File(dir, "${m.id}.part").delete() }

    suspend fun fetch(m: Model, onShare: (Float) -> Unit) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val part = File(dir, "${m.id}.part")
        if (dir.usableSpace < m.size - part.length() + 300_000_000) throw IllegalStateException("no_space")
        val from = part.length()
        http.newCall(Request.Builder().url(m.url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()).execute().use { r ->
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
        if (d.digest().joinToString("") { "%02x".format(it) } != m.sha256) { part.delete(); throw IllegalStateException("damaged") }
        check(part.renameTo(file(m)))
    }
}
