package app.relay.work

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.WakeKind
import app.relay.core.WakeUp
import app.relay.graph
import app.relay.ui.ChannelSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** Reads something out. Tests put a silent one in. */
interface Mouth {
    /** Comes back when all of it was said, or when this phone cannot. */
    suspend fun say(text: String)
    fun stop()
    /** Plays what somebody has recorded, to its end. */
    suspend fun play(open: () -> MediaDataSource, millis: Long) {}
    /** Is there a voice for this language on the phone? */
    suspend fun has(code: String): Boolean = true
}

/** The voice that Android has on this phone. Only one that speaks without the internet is taken: what somebody wrote for a morning is not sent to anybody to be read out. */
class PhoneMouth(private val c: Context, private val usage: Int = AudioAttributes.USAGE_ALARM) : Mouth {
    private var engine: TextToSpeech? = null

    override suspend fun say(text: String) {
        if (c.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return // somebody is on the phone
        try {
            val t = open() ?: return
            t.setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            for (part in parts(text)) {
                val best = voice(t, part.second) ?: continue
                t.voice = best
                val done = CompletableDeferred<Unit>()
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { done.complete(Unit) }
                    @Suppress("OVERRIDE_DEPRECATION") override fun onError(id: String?) { done.complete(Unit) }
                    override fun onStop(id: String?, interrupted: Boolean) { done.complete(Unit) }
                })
                if (t.speak(part.first, TextToSpeech.QUEUE_ADD, Bundle(), "morning") == TextToSpeech.SUCCESS) withTimeoutOrNull(length(part.first) * 2 + 3_000) { done.await() }
            }
        } finally { stop() }
    }

    private suspend fun open(): TextToSpeech? {
        val ready = CompletableDeferred<Boolean>()
        val t = TextToSpeech(c) { ready.complete(it == TextToSpeech.SUCCESS) }
        engine = t
        return t.takeIf { withTimeoutOrNull(4_000) { ready.await() } == true }
    }

    /** The best voice of this phone for a language. A speaking service that has only just begun does not know its voices at once: it is asked for some seconds. */
    private suspend fun voice(t: TextToSpeech, code: String): Voice? {
        repeat(TRIES) { n ->
            if (n > 0) delay(300)
            val all = runCatching { t.voices }.getOrNull().orEmpty().filter { !it.isNetworkConnectionRequired && it.locale.language == code && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            all.sortedWith(compareByDescending<Voice> { it.locale.country == "IN" }.thenByDescending { it.quality }).firstOrNull()?.let { return it }
        }
        return null
    }

    override suspend fun has(code: String): Boolean = try { open()?.let { voice(it, code) } != null } finally { stop() }

    @Volatile private var tape: MediaPlayer? = null
    override suspend fun play(open: () -> MediaDataSource, millis: Long) {
        if (c.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
        val done = CompletableDeferred<Unit>(); val p = MediaPlayer(); tape = p
        try {
            withContext(Dispatchers.IO) {
                p.setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                p.setDataSource(open()); p.setOnCompletionListener { done.complete(Unit) }; p.setOnErrorListener { _, _, _ -> done.complete(Unit); true }; p.prepare(); p.start()
            }
            withTimeoutOrNull(millis + 3_000) { done.await() }
        } catch (x: CancellationException) { throw x } catch (_: Exception) { /* a file that cannot be read: the words were said */ } finally { tape = null; runCatching { p.release() } }
    }

    override fun stop() { val t = engine; engine = null; runCatching { t?.stop() }; runCatching { t?.shutdown() }; runCatching { tape?.stop() } }

    internal companion object {
        private const val TRIES = 10
        private fun tamil(x: Char) = x in '\u0b80'..'\u0bff'
        /** The sentences with the language of each: Tamil letters need a Tamil voice. */
        fun parts(text: String): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            for (s in text.split(Regex("(?<=[.!?\\n])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }) {
                val code = if (s.any(::tamil)) "ta" else if (s.any { it.isLetterOrDigit() }) Locale.ENGLISH.language else continue
                val last = out.lastOrNull()
                if (last != null && last.second == code) out[out.size - 1] = "${last.first} $s" to code else out += s to code
            }
            return out
        }
        /** About so long it takes to say this, in milliseconds. */
        fun length(text: String): Long = 1_200L + text.length * 75L
    }
}

/** What the phone says in the morning. It goes on when the page has closed, and is quiet as soon as it rings again. */
internal object MorningVoice {
    internal var mouth: (Context) -> Mouth = ::PhoneMouth
    private var at: Mouth? = null
    private var work: Job? = null

    fun say(c: Context, text: String): Job { hush(); val app = c.applicationContext; val m = mouth(app); at = m; return app.graph.scope.launch { m.say(text) }.also { work = it } }
    /** The recording of a wake-up, once it is on this phone. */
    suspend fun tape(e: Engine, w: WakeUp): FileRow? = if (w.kind != WakeKind.VOICE || w.voice.isEmpty()) null else e.tx { files(w.voice).firstOrNull { it.kind == FileKind.VOICE && it.state == FileState.READY } }
    /** After "I am coming": the greeting where it is wished for, then the whole recording. An answer ends both. */
    suspend fun welcome(c: Context, e: Engine, w: WakeUp, who: String?, text: String): Job {
        val f = tape(e, w); hush(); val app = c.applicationContext; val m = mouth(app); at = m; val speaks = e.settings.value.wakeSpeaks
        return app.graph.scope.launch { if (speaks) m.say(greeting(who, text)); if (f != null) m.play({ ChannelSource { e.media.seek(f) } }, f.millis.coerceIn(0, 60_000)) }.also { work = it }
    }
    /** Looks the evening before whether there is a voice. The phone's speaking service begins to fetch one by itself when it is asked for the first time. */
    suspend fun ready(c: Context): Boolean = mouth(c.applicationContext).has(Locale.ENGLISH.language)
    /** What is said to somebody who is coming: only what the page may show, too. */
    fun greeting(who: String?, text: String): String = buildString {
        append("Good morning. "); if (who != null) append("$who wakes you. ")
        if (text.isNotBlank()) { append(text.trim()); append(if (text.trim().last().isLetterOrDigit()) ". " else " ") }
        append("Are you awake?")
    }
    /** They are coming. While the phone speaks, the time for the answer has not begun. */
    suspend fun accept(e: Engine, id: String) {
        val w = e.tx { wake(id) } ?: return
        val long = if (e.settings.value.wakeSpeaks) Morning.words(e, w).let { PhoneMouth.length(greeting(it.first, it.second)) } else 0
        e.wakes.accepted(id, Morning.clock(), long + (tape(e, w)?.millis ?: 0).coerceIn(0, 60_000))
    }

    fun hush() { at?.stop(); at = null; work?.cancel(); work = null }
}
