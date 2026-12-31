package app.relay.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** The engine tinyASR (Apache-2.0), see android/hear: it understands speech on the phone itself, also without the internet. */
internal object TinyEars {
    val there: Boolean by lazy { try { System.loadLibrary("ears"); true } catch (_: Throwable) { false } } // no engine for this kind of processor: then the buttons remain
    external fun load(asr: String, vad: String): Long
    external fun begin(models: Long, language: String): Long
    external fun push(session: Long, pcm: FloatArray, count: Int): ByteArray?
    external fun finish(session: Long): ByteArray?
    external fun end(session: Long)
    external fun free(models: Long)
    // A recording from its beginning to its end, with fewer mistakes than live; it keeps a small part of the sound, however long it is.
    external fun open(models: Long, language: String): Long
    external fun feed(file: Long, pcm: FloatArray, count: Int)
    external fun last(file: Long)
    external fun next(file: Long): ByteArray?
    external fun shut(file: Long)
    // Which of two languages is spoken.
    external fun judge(lid: String, vad: String): Long
    external fun which(judge: Long, pcm: FloatArray, count: Int, languages: String): Float
    external fun dismiss(judge: Long)
}

/** A language somebody can answer in. [file] is fetched once, only after a yes, and kept if every byte is right. */
class Tongue(val code: String, val name: String, val file: String, val size: Long, val sha256: String)

/** Whether a recognition has something to say: the words so far, and whether the speaker has ended. Reads what tinyASR answers. */
internal class Hearsay {
    @Serializable private data class Word(val text: String = "")
    @Serializable private data class Told(val type: String = "", val words: List<Word> = emptyList(), val open: List<Word> = emptyList(), val tail: List<Word> = emptyList(), val p: Float = 0f)
    private val sure = ArrayList<String>(); private var open = emptyList<String>()
    var ended = false; private set
    val text get() = (sure + open).joinToString(" ").trim()

    fun take(answer: ByteArray?) {
        val all = runCatching { json.decodeFromString<List<Told>>(answer?.decodeToString().orEmpty().ifEmpty { "[]" }) }.getOrDefault(emptyList())
        for (t in all) when (t.type) {
            "commit" -> { sure += t.words.mapNotNull { word(it.text) }; open = emptyList() }
            "replace" -> { sure.clear(); sure += t.words.mapNotNull { word(it.text) }; open = emptyList() }
            "partial" -> open = (t.open + t.tail).mapNotNull { word(it.text) }
            "eou" -> if (t.p > 0.5f && text.isNotEmpty()) ended = true
        }
        // Words become sure in a pause of a second and a half. With nothing open behind them the speaker has ended.
        if (all.any { it.type == "commit" } && open.isEmpty() && text.isNotEmpty()) ended = true
    }
    private companion object { val json = Json { ignoreUnknownKeys = true } }
}

/** The recogniser puts single signs between words and behind Tamil ones. Nobody said them. */
internal fun word(x: String): String? = x.trim().let { w -> if (w.none(Char::isLetterOrDigit)) null else if (w.any { it in '\u0b80'..'\u0bff' }) w.trimEnd('\'') else w }

/** The packs of [TinyEars]: fetching, removing, listening. */
class Tongues(private val c: Context, private val scope: CoroutineScope, private val http: OkHttpClient = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build(), private val from: String = PLACE) {
    private val dir = File(c.noBackupFilesDir, "models")
    /** What is on its way: which language, and how much of it is here. */
    val coming = MutableStateFlow<Pair<String, Float>?>(null)
    /** Counts what has changed, so that a page looks again. */
    val turn = MutableStateFlow(0)
    private fun pack(t: Tongue) = File(dir, if (t === JUDGE) "which.bin" else "${t.code}.tzf")
    private val silence get() = File(dir, "silence.onnx")
    internal fun files(t: Tongue) = pack(t).path to silence.path
    fun has(t: Tongue) = pack(t).exists() && silence.exists()
    val can get() = TinyEars.there
    /** It can tell Tamil from English. */
    val judges get() = pack(JUDGE).exists() && silence.exists()
    internal fun judging() = pack(JUDGE).path to silence.path

    private var job: kotlinx.coroutines.Job? = null
    fun fetch(t: Tongue, onFault: (Exception) -> Unit) = fetch(t.code, listOf(t), onFault)
    /** Several one after the other, told as one under the name [code]. */
    fun fetch(code: String, all: List<Tongue>, onFault: (Exception) -> Unit) {
        if (coming.value != null) return
        coming.value = code to 0f; val whole = all.sumOf { it.size }.coerceAtLeast(1)
        job = scope.launch {
            try { var had = 0L; for (t in all) { bring(t) { coming.value = code to ((had + it * t.size) / whole).coerceIn(0f, 1f) }; had += t.size; turn.value++ } } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { onFault(x) }
        }.also { it.invokeOnCompletion { coming.value = null; turn.value++ } } // also when it was stopped before it began
    }

    /** What is here of it stays, and it goes on from there another time. */
    fun halt() { job?.cancel() }

    internal suspend fun bring(t: Tongue, onShare: (Float) -> Unit = { coming.value = t.code to it }) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        if (dir.usableSpace < t.size * 3 + 50_000_000) throw IllegalStateException("no_space")
        if (!silence.exists()) one(SILENCE, SILENCE_SUM, silence) { }
        one(t.file, t.sha256, pack(t), onShare)
    }

    /** It comes packed. The packed file is judged, then opened beside its place, so that a half one never has the name of a whole one. */
    private suspend fun one(name: String, sum: String, to: File, onShare: (Float) -> Unit) {
        val part = File(dir, "$name.part")
        http.bring(from + name, part, sum, onShare)
        val open = File(dir, "$name.open")
        try { GZIPInputStream(part.inputStream().buffered()).use { s -> open.outputStream().use { s.copyTo(it, 1 shl 17) } }; check(open.renameTo(to)) } finally { open.delete(); part.delete() }
    }

    fun drop(t: Tongue) { pack(t).delete(); File(dir, "${t.file}.part").delete(); if (ALL.none { pack(it).exists() }) silence.delete(); turn.value++ }

    /**
     * Listens until the speaker has ended, or [LONGEST]. [heard] gets the words as they grow; nothing is written down. False: it could not listen.
     * Nothing said within [PATIENCE] ends it too.
     */
    suspend fun listen(t: Tongue, sound: Sound? = null, heard: (String) -> Unit): Boolean = withContext(Dispatchers.Default) {
        if (!TinyEars.there || !has(t)) return@withContext false
        val models = TinyEars.load(pack(t).path, silence.path); if (models == 0L) return@withContext false
        try {
            val session = TinyEars.begin(models, t.code); if (session == 0L) return@withContext false
            try {
                (sound ?: microphone() ?: return@withContext false).use { mic ->
                    val part = FloatArray(RATE / 10); val said = Hearsay(); var last = ""; var millis = 0; var quietSince = 0
                    while (millis < LONGEST) {
                        ensureActive()
                        val n = mic.read(part); if (n <= 0) break
                        millis += n * 1000 / RATE
                        said.take(TinyEars.push(session, part, n))
                        if (said.text != last) { last = said.text; quietSince = millis; withContext(Dispatchers.Main) { heard(last) } }
                        if (said.ended || last.isEmpty() && millis >= PATIENCE || last.isNotEmpty() && millis - quietSince >= PAUSE) break
                    }
                    said.take(TinyEars.finish(session))
                    if (said.text != last) withContext(Dispatchers.Main) { heard(said.text) }
                }
                true
            } finally { TinyEars.end(session) }
        } finally { TinyEars.free(models) }
    }

    /** Where the sound comes from: 16,000 numbers a second between -1 and 1. */
    interface Sound : AutoCloseable { fun read(to: FloatArray): Int }

    @SuppressLint("MissingPermission") // asked for before this is offered; without it no recorder begins
    internal fun microphone(): Sound? {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (least <= 0) return null
        val r = try { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, RATE * 16)) } catch (_: Exception) { return null }
        if (r.state != AudioRecord.STATE_INITIALIZED || runCatching { r.startRecording() }.isFailure || r.recordingState != AudioRecord.RECORDSTATE_RECORDING) { r.release(); return null }
        return object : Sound {
            private val raw = ShortArray(RATE / 10)
            override fun read(to: FloatArray): Int { val n = r.read(raw, 0, minOf(raw.size, to.size)); for (i in 0 until n) to[i] = raw[i] / 32_768f; return n }
            override fun close() { runCatching { r.stop() }; r.release() }
        }
    }

    companion object {
        const val RATE = 16_000
        private const val PATIENCE = 7_000; private const val PAUSE = 1_800; private const val LONGEST = 14_000
        /** The project's own files at one fixed state: what was tried is what everybody gets. */
        const val PLACE = "https://raw.githubusercontent.com/dkaraush/tinyasr/c2e03f26442ab2e4b9e14c3919a85eede2f86d84/models/"
        private const val SILENCE = "silero_vad.onnx.gz"
        internal var SILENCE_SUM = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"
        val TAMIL = Tongue("ta", "Tamil", "ta-te-kn-ml.tzf.gz", 38_749_394, "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853")
        val ENGLISH = Tongue("en", "English", "en-ru-uk.tzf.gz", 33_400_935, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53")
        val ALL = listOf(TAMIL, ENGLISH)
        /** Tells which of them is spoken, for recordings with both. */
        val JUDGE = Tongue("which", "Tamil or English", "tinylid.bin.gz", 3_878_012, "3c5a84e8ef21c8245f07a9fe1f3ea2c0bf1366b2a2db7ecc26668d491ecf8e79")
        /** What was chosen, or else what the phone itself speaks. */
        fun of(code: String) = ALL.find { it.code == code } ?: if (java.util.Locale.getDefault().language == "ta") TAMIL else ENGLISH
    }
}
