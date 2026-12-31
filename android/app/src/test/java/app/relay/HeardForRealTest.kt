package app.relay

import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Assistant
import app.relay.ai.BOTH
import app.relay.ai.PhoneScribe
import app.relay.ai.Spoken
import app.relay.ai.TinyEars
import app.relay.ai.Tongues
import app.relay.core.Hit
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The whole way without anything pretended but the microphone: a recording, the real recogniser, the text as it comes into the field, and what the assistant
 * finds for it in the chats without a large model. Only in the workflow Hear, which brings the recogniser for that computer, the language files and the voices.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = BenchApp::class)
class HeardForRealTest {
    private class Recording(f: File) : Tongues.Sound {
        private val s = f.readBytes().let { ByteBuffer.wrap(it, 44, it.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer() }; private var quiet = 16_000
        override fun read(to: FloatArray): Int { var n = 0; while (n < to.size && s.hasRemaining()) to[n++] = s.get() / 32_768f; while (n < to.size && quiet-- > 0) to[n++] = 0f; return n }
        override fun close() = Unit
    }

    @Test fun fromTheSoundToTheAnswer() {
        assumeTrue("only where the real recogniser is", System.getenv("EARS_MODELS") != null)
        val job = CoroutineScope(Dispatchers.IO).async { all() }; while (!job.isCompleted) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }; runBlocking { job.await() } // the words come on the main thread
    }
    private suspend fun all() {
        val models = System.getenv("EARS_MODELS"); val sounds = File(System.getenv("EARS_SOUNDS")); val out = File(System.getenv("EARS_SAYS")); fun say(x: String) = out.appendText(x + "\n")
        val app = ApplicationProvider.getApplicationContext<BenchApp>(); assertTrue("the recogniser of this computer", TinyEars.there)
        val dir = File(app.noBackupFilesDir, "models").apply { mkdirs() }; for ((a, b) in listOf("ta-te-kn-ml.tzf" to "ta.tzf", "en-ru-uk.tzf" to "en.tzf", "silero_vad.onnx" to "silence.onnx", "tinylid.bin" to "which.bin")) File(models, a).copyTo(File(dir, b), true)
        var next: File? = null; val tongues = Tongues(app, CoroutineScope(Dispatchers.IO)); val scribe = PhoneScribe(tongues) { Recording(next!!) }; for (c in listOf("en", "ta", BOTH)) assertTrue(scribe.has(c))
        val relay = Relay(); val me = relay.join("Local User", "local_user"); val b = relay.join("Host", "host_one"); befriend(me, b); me.e.save { it.copy(ai = true) }; val brain = Assistant(BenchGraph(app, me).also { it.state.value = Graph.State.Open(me.e) }, { emptyList() })
        suspend fun hears(f: String, code: String): String { next = File(sounds, f); var got = ""; kotlinx.coroutines.withTimeout(120_000) { assertTrue(scribe.listen(code, { false }) { got = it }) }; return if (code == BOTH) Spoken.latin(got, brain.spelling()) else got }
        suspend fun writes(all: List<String>) { val n = me.e.tx { written(null, 0, Long.MAX_VALUE, 9_999) }.size; all.forEach { b.e.chats.send(me.id, it) }; until("all came", 120) { me.e.tx { written(null, 0, Long.MAX_VALUE, 9_999) }.size == n + all.size } }
        try {
            // Questions, asked by a computer's voice.
            writes(listOf("The wedding is on 12 March at Madurai", "The wifi password is lotus77", "The rent is 8500 rupees", "கல்யாணம் மார்ச் 12 அன்று மதுரையில்", "வாடகை 8500 ரூபாய்", "என் பிறந்த நாள் ஏப்ரல் 4", "meeting 5 May la irukku", "office Anna Nagar la irukku"))
            var right = 0; val found = HashMap<String, Int>(); val asks = Json.parseToJsonElement(File(sounds, "ask.json").readText()).jsonArray.map { it.jsonObject }
            val wants = listOf("12 March", "lotus77", "8500", "12", "8500", "4", "5 May", "Anna Nagar", "Madurai|மதுரை")
            for ((i, x) in asks.withIndex()) {
                fun of(k: String) = x.getValue(k).jsonPrimitive.content
                val t = hears(of("file"), of("code")); val r = brain.recall(t); val a = r.told?.said ?: r.all.firstOrNull()?.message?.body.orEmpty(); val ok = wants[i].split('|').any { it in a }; if (ok) right++; say("asked ${of("code")} | said: ${of("text")} | heard: $t | answer: $a | ${if (ok) "right" else "WRONG"}") }
            say("questions of a computer's voice: $right of ${asks.size} answered right")
            // Sentences of real people: spoken, the message with these words has to be found among all the others.
            val said = Json.parseToJsonElement(File(sounds, "said.json").readText()).jsonObject.mapValues { it.value.jsonPrimitive.content }
            for (code in listOf("en", "ta", BOTH)) {
                val rows = if (code == BOTH) Json.parseToJsonElement(File(sounds, "inside.json").readText()).jsonArray.map { it.jsonObject }.map { o -> o.getValue("file").jsonPrimitive.content to o.getValue("words").jsonArray.joinToString(" ") { it.jsonPrimitive.content } }.map { (f, t) -> f to Spoken.latin(t) }
                    else said.filterKeys { it.startsWith("$code-clean-") }.entries.map { it.key to it.value }.distinctBy { it.second }.sortedBy { it.first }
                val chat = rows.take(120); writes(chat.map { it.second }); var first = 0; var among = 0; var typed = 0; val tried = chat.filterIndexed { i, _ -> i % (chat.size / 20).coerceAtLeast(1) == 0 }.take(20)
                for ((f, t) in tried) {
                    fun List<Hit>.at() = indexOfFirst { it.message.body == t }
                    val r = brain.recall(hears(f, code)).all.at(); if (r == 0) first++; if (r in 0..4) among++; if (brain.recall(t).all.at() == 0) typed++ }
                found[code] = among; say("sentences of people, $code: of ${tried.size} spoken the right message of ${chat.size} came first $first times, among the first five $among times; typed without a mistake it comes first $typed times")
            }
            // What a computer's voice says in Tamil is hardly understood, so only the English questions count here; for Tamil and mixed speech, real people do.
            assertTrue("questions right: $right", right >= 2); assertTrue("found: $found", found.getValue("en") >= 18 && found.getValue("ta") >= 16 && found.getValue(BOTH) >= 14)
        } finally { b.close(); me.close(); relay.close() }
    }
}
