package app.relay

import app.relay.ai.Assistant
import app.relay.ai.BOTH
import app.relay.ai.Dictated
import app.relay.ai.Hears
import app.relay.ai.Narrow
import app.relay.ai.Pieces
import app.relay.ai.Tongues
import app.relay.ai.Writing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** A recording on its way into words: cut in the pauses, each piece in its language, the words growing, and never more of the sound kept than a piece. */
class ScribeTest {
    /** Loud 0.5 is Tamil, 0.3 is English, 0.4 is doubtful; anything quieter is nobody. Every second of speech is a word. */
    private class Pretended : Hears {
        val log = ArrayList<String>(); private var n = 0L; private val had = HashMap<Long, Int>(); private val told = HashMap<Long, Int>(); private val over = HashSet<Long>(); private val code = HashMap<Long, String>(); var times: (Int) -> Float = { it.toFloat() }; var deaf = false; var open = 0; var odd: String? = null
        override fun open(code: String): Long { if (deaf) return 0; log += "open $code"; open++; return (++n).also { this.code[it] = code } }
        var most = 0
        override fun feed(file: Long, x: FloatArray, n: Int) { most = maxOf(most, n); had[file] = (had[file] ?: 0) + (0 until n).count { abs(x[it]) > 0.05f } }
        override fun last(file: Long) { over += file }
        override fun next(file: Long): ByteArray? { odd?.let { o -> odd = null; return o.encodeToByteArray() }; val k = (told[file] ?: 0); return if ((had[file] ?: 0) >= (k + 1) * 16_000) { told[file] = k + 1; """[{"text":" ${code[file]}$k ","start":${times(k)},"end":${times(k) + 1},"more":7}]""".encodeToByteArray() } else if (over.remove(file)) "[]".encodeToByteArray() else null }
        override fun shut(file: Long) { open--; log += "shut" }
        override fun tamil(x: FloatArray, n: Int): Float { val m = (0 until n).maxOf { abs(x[it]) }; return if (m < 0.05f) -1f else if (m > 0.45f) 0.95f else if (m > 0.35f) 0.5f else 0.05f }
    }
    private fun sound(vararg s: Pair<Float, Float>) = FloatArray(s.sumOf { (it.first * 16_000).toInt() }).also { x -> var i = 0; for ((sec, v) in s) repeat((sec * 16_000).toInt()) { x[i++] = if (i % 2 == 0) v else -v } }
    private fun write(p: Pretended, code: String, x: FloatArray): Pair<String, List<String>> = runBlocking { val grew = ArrayList<String>(); Writing(p, code) { grew += it }.use { w -> for (at in x.indices step 1_600) { val k = minOf(1_600, x.size - at); w.put(x.copyOfRange(at, at + k), k) }; w.end() to grew } }

    @Test fun theWordsGrow() { val p = Pretended(); val (all, grew) = write(p, "en", sound(3f to 0.3f)); assertEquals("en0 en1 en2", all); assertEquals(listOf("en0", "en0 en1", "en0 en1 en2"), grew); assertEquals(listOf("open en", "shut"), p.log) }
    @Test fun bothLanguagesAreHeardEachInItsOwn() { val p = Pretended(); val (all, _) = write(p, BOTH, sound(3f to 0.5f, 0.6f to 0f, 3f to 0.5f, 0.6f to 0f, 4f to 0.3f, 0.6f to 0f, 2.5f to 0.5f)); assertEquals("in the order in which it was said, neighbours together", "ta0 ta1 ta2 ta3 ta4 ta5 en0 en1 en2 en3 ta0 ta1", all); assertEquals(0, p.open) }
    /** The Tamil file leaves English words out. Where they were nothing is heard for a while, and there the English one listens. */
    @Test fun englishWordsAreFoundInTheHolesOfTamil() {
        val p = Pretended(); p.times = { if (it == 0) 0f else it + 1.5f }; assertEquals("ta0 en0 ta1 ta2 ta3", write(p, BOTH, sound(4f to 0.5f)).first); assertEquals(0, p.open)
        val q = Pretended(); assertEquals("without a hole nothing is put in", "ta0 ta1 ta2 ta3", write(q, BOTH, sound(4f to 0.5f)).first); assertEquals(listOf("open ta", "shut"), q.log)
        val r = Pretended(); r.times = { -1e30f }; assertTrue("strange times do no harm", "ta0" in write(r, BOTH, sound(4f to 0.5f)).first)
    }
    /** While somebody dictates, the words stand there before the stretch is complete, and in the end they are the same. */
    @Test fun whoeverWatchesSeesTheWordsOfAnOpenStretch() = runBlocking {
        val p = Pretended(); val grew = ArrayList<String>(); val x = sound(5f to 0.5f, 0.6f to 0f, 3f to 0.5f, 0.6f to 0f)
        Writing(p, BOTH, true) { grew += it }.use { w -> for (at in x.indices step 1_600) w.put(x.copyOfRange(at, at + 1_600), 1_600); assertTrue("before the end: $grew", grew.isNotEmpty() && grew[0].startsWith("ta0 ta1")); assertEquals("ta0 ta1 ta2 ta3 ta4 ta5 ta6 ta7", w.end()) }
        assertEquals(0, p.open); assertEquals("nobody watches a recording", 1, write(Pretended(), BOTH, x).second.size)
    }
    /** However long somebody speaks without a pause, no stretch is longer than twenty seconds. */
    @Test fun longTamilIsHeardInStretches() { val p = Pretended(); val all = write(p, BOTH, sound(70f to 0.5f)).first; assertEquals(70, all.split(' ').count { it.startsWith("ta") }); assertTrue(p.most <= 20 * 16_000); assertEquals(0, p.open) }
    /** Only what is surely English is heard without Tamil. */
    @Test fun aDoubtfulPieceIsHeardAsTamil() { val p = Pretended(); write(p, BOTH, sound(3f to 0.3f, 0.6f to 0f, 3f to 0.4f)); assertEquals(listOf("open en", "shut", "open ta", "shut"), p.log.take(4)) }
    @Test fun whereNobodySpeaksNothingIsWritten() { val p = Pretended(); val (all, grew) = write(p, BOTH, sound(65f to 0.01f)); assertEquals("", all); assertTrue(grew.isEmpty()); assertTrue("nothing was even opened", p.log.isEmpty()); assertEquals("", write(Pretended(), "ta", FloatArray(0)).first) }
    @Test fun strangeAnswersAreNoWords() { val p = Pretended(); p.odd = "no list at all"; assertEquals("en0", write(p, "en", sound(1.5f to 0.3f)).first); val q = Pretended(); q.odd = """[{"text":"  "},{"start":2}]"""; assertEquals("en0", write(q, "en", sound(1.5f to 0.3f)).first); assertEquals(listOf("வரேன்", "don't"), Writing.told("""[{"text":"வரேன்'"},{"text":"'"},{"text":"don't"}]""".encodeToByteArray()).map { it.text }) }
    /** As it really came from the sound of rain. */
    @Test fun rainIsNoWord() { val p = Pretended(); p.odd = """[{"text":"ம்"},{"text":"ம்."},{"text":"'"}]"""; assertEquals("", write(p, "ta", sound(0.5f to 0.3f)).first); assertTrue(Writing.hums("ம். ம். ஆ")); assertFalse(Writing.hums("ம் வரேன்")) }
    /** What Gemma really wrote for silence, noise and tunes. */
    @Test fun aModelThatTalksAboutTheRecordingHasHeardNobody() {
        for (x in listOf("I do not have access to any voice message to transcribe.", "I need a voice message to write down the content. Please provide one.", "I did not find any speech in the given audio.", "I can't hear any voice message in this prompt.",
            "I cannot fulfill this request. The voice message contains no discernible words in a language I can understand.", "I can't understand the content of that voice message.")) assertTrue(x, Assistant.chatter(x))
        for (x in listOf("I can't come today", "I do not have the keys", "Send me a voice message")) assertFalse(x, Assistant.chatter(x))
    }
    @Test fun withoutMemoryForItItSaysSo() { val p = Pretended(); p.deaf = true; assertEquals("no_ears", runCatching { write(p, "ta", sound(1f to 0.5f)) }.exceptionOrNull()?.message) }
    @Test fun whateverEndsItTheRecogniserIsLetGo() = runBlocking {
        val p = Pretended(); val x = sound(1.2f to 0.3f); val job = launch { Writing(p, "en") { throw CancellationException("left") }.use { it.put(x, x.size) } }; job.join(); assertEquals(0, p.open)
        val q = Pretended(); val on = launch { Writing(q, "en") { kotlinx.coroutines.awaitCancellation() }.use { it.put(x, x.size) } }; kotlinx.coroutines.yield(); on.cancelAndJoin(); assertEquals(0, q.open)
    }

    @Test fun aPieceEndsInAPauseAndNeverGrowsPastTwentySeconds() = runBlocking {
        val p = Pieces(); val long = ArrayList<Int>(); val x = sound(70f to 0.3f); p.put(x, x.size) { _, n -> long += n }; p.rest { _, n -> long += n }; assertEquals(listOf(320_000, 320_000, 320_000, 160_000), long)
        val q = Pieces(); val cut = ArrayList<Int>(); val y = sound(1f to 0.3f, 0.6f to 0f, 1.5f to 0.3f, 0.6f to 0f, 1f to 0.3f); q.put(y, y.size) { _, n -> cut += n }; q.rest { _, n -> cut += n }; assertEquals("a first short word stays with what follows", 2, cut.size); assertEquals("nothing is lost", y.size, cut.sum()); assertEquals(3.5f, cut[0] / 16_000f, 0.11f)
    }
    @Test fun highTonesDoNotFoldDownAndTheTimeStays() {
        for ((rate, channels) in listOf(48_000 to 1, 48_000 to 2, 44_100 to 1, 16_000 to 1, 8_000 to 1)) {
            fun top(hz: Double): Pair<Int, Float> { val n = Narrow(rate, channels); val b = ShortBuffer.wrap(ShortArray(rate * channels) { (20_000 * sin(2 * PI * hz * (it / channels) / rate)).toInt().toShort() }); var many = 0; var top = 0f; n.put(b, rate) { many++; top = maxOf(top, abs(it)) }; return many to top }
            val (many, top) = top(300.0); assertEquals("$rate", 16_000, many); assertEquals("$rate", 0.6f, top, 0.03f); if (rate == 48_000) assertTrue("a tone far above the voice", top(16_000.0).second < 0.02f)
        }
    }

    private class Mic(var left: Int = Int.MAX_VALUE) : Tongues.Sound { var shut = false; override fun read(to: FloatArray): Int = if (left-- > 0) to.size else 0; override fun close() { shut = true } }
    private fun parts(d: Dictated, most: Int = 100_000): Int { val x = FloatArray(1_600); var n = 0; while (n < most && d.read(x) > 0) n++; return n }
    @Test fun dictationEndsByItself() {
        assertEquals("nobody says anything", Dictated.PATIENCE / 100, parts(Dictated(Mic(), { false }))); val d = Dictated(Mic(), { false }); parts(d, 30); d.said(); assertEquals("silence after the last word", Dictated.PAUSE / 100, parts(d))
        var n = 0; val x = FloatArray(1_600); val e = Dictated(Mic(), { false }); while (e.read(x) > 0) { e.said(); n++ }; assertEquals("not for ever", Dictated.LONGEST / 100, n)
        assertEquals("both languages come later, piece by piece", Dictated.SLOW / 100, parts(Dictated(Mic(), { false }, true)))
        var stop = false; val f = Dictated(Mic(), { stop }); parts(f, 3); stop = true; assertEquals(0, f.read(x)); val m = Mic(5); val g = Dictated(m, { false }); assertEquals("the microphone went", 5, parts(g)); g.close(); assertTrue(m.shut)
    }
}
