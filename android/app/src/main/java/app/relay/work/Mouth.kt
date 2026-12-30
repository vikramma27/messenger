package app.relay.work

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.relay.core.Engine
import app.relay.graph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** Reads something out. Tests put a silent one in. */
interface Mouth {
    /** Comes back when all of it was said, or when this phone cannot. */
    suspend fun say(text: String)
    fun stop()
}

/** The voice that Android has on this phone. Only one that speaks without the internet is taken: what somebody wrote for a morning is not sent to anybody to be read out. */
class PhoneMouth(private val c: Context) : Mouth {
    private var engine: TextToSpeech? = null

    override suspend fun say(text: String) {
        if (c.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return // somebody is on the phone
        try {
            val t = open() ?: return
            t.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            for (part in parts(text)) {
                val v = runCatching { t.voices }.getOrNull().orEmpty().filter { !it.isNetworkConnectionRequired && it.locale.language == part.second && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                val best = v.sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country == "IN" }.thenByDescending { it.quality }).firstOrNull() ?: continue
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

    override fun stop() { val t = engine; engine = null; runCatching { t?.stop() }; runCatching { t?.shutdown() } }

    internal companion object {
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
        e.wakes.accepted(id, Morning.clock(), long)
    }

    fun hush() { at?.stop(); at = null; work?.cancel(); work = null }
}
