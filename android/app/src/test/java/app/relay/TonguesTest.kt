package app.relay

import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Hearsay
import app.relay.ai.Tongue
import app.relay.ai.Tongues
import app.relay.core.until
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The language packs for spoken answers: fetched whole or not at all, gone on with after a break, removed without a rest; and what the recogniser's answers mean. */
@RunWith(RobolectricTestRunner::class)
class TonguesTest {
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val dir get() = File(app.noBackupFilesDir, "models")
    private lateinit var server: HttpServer
    private val files = HashMap<String, ByteArray>(); private val asked = ArrayList<String>()
    private val was = Tongues.SILENCE_SUM
    private fun packed(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun sum(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Before fun up() {
        dir.deleteRecursively()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val b = files[x.requestURI.path.drop(1)]; val from = x.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0; asked += "${x.requestURI.path}@$from"
                when { b == null -> x.sendResponseHeaders(404, -1); from >= b.size -> x.sendResponseHeaders(416, -1); else -> { x.sendResponseHeaders(if (from > 0) 206 else 200, (b.size - from).toLong()); x.responseBody.write(b, from, b.size - from) } }
                x.close()
            }
            start()
        }
        val s = packed("silence".encodeToByteArray()); files["silero_vad.onnx.gz"] = s; Tongues.SILENCE_SUM = sum(s)
    }
    @After fun down() { server.stop(0); Tongues.SILENCE_SUM = was; dir.deleteRecursively() }
    private fun tongues() = Tongues(app, CoroutineScope(Dispatchers.IO), from = "http://127.0.0.1:${server.address.port}/")
    private val words = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private fun pack(code: String = "ta") = packed(words).let { files["$code.gz"] = it; Tongue(code, code, "$code.gz", it.size.toLong(), sum(it)) }

    @Test fun itComesOnceAndLeavesNothingBehind() = runBlocking {
        val t = pack(); val x = tongues(); assertFalse(x.has(t)); x.bring(t); assertTrue(x.has(t)); assertTrue(File(dir, "ta.tzf").readBytes().contentEquals(words))
        assertEquals("nothing half is left", setOf("ta.tzf", "silence.onnx"), dir.list()!!.toSet()); x.drop(t); assertFalse(x.has(t)); assertEquals(emptySet<String>(), dir.list()!!.toSet())
    }
    @Test fun theSecondLanguageKeepsTheFirst() = runBlocking {
        val x = tongues(); val ta = pack(); val en = pack("en"); x.bring(ta); x.bring(en); assertEquals("the part for both comes once", 1, asked.count { "silero" in it }); x.drop(en); assertTrue(x.has(ta))
    }
    @Test fun aBreakGoesOnWhereItStopped() = runBlocking {
        val t = pack(); dir.mkdirs(); File(dir, "ta.gz.part").writeBytes(files["ta.gz"]!!.copyOf(1_000)); tongues().bring(t); assertTrue("/ta.gz@1000" in asked); assertTrue(File(dir, "ta.tzf").readBytes().contentEquals(words))
    }
    @Test fun aWrongFileIsNeverUsed() = runBlocking {
        val good = pack(); files["ta.gz"] = packed("something else".encodeToByteArray()); val x = tongues()
        val fault = runCatching { x.bring(good) }.exceptionOrNull(); assertEquals("damaged", fault?.message); assertFalse(x.has(good)); assertFalse(File(dir, "ta.tzf").exists()); assertFalse("the next try begins anew", File(dir, "ta.gz.part").exists())
    }
    @Test fun severalComeAsOneAndAreStoppedAndGoOn() = runBlocking {
        val x = tongues(); val ta = pack(); val en = pack("en"); val shares = ArrayList<Pair<String, Float>>(); val watching = CoroutineScope(Dispatchers.Unconfined); watching.launch { x.coming.collect { if (it != null) shares += it } }
        x.fetch("both", listOf(ta, en)) { throw it }; x.fetch("ta", listOf(ta)) { }; until("both are here") { x.has(ta) && x.has(en) && x.coming.value == null }
        assertTrue("told under one name", shares.all { it.first == "both" }); assertEquals("never back", shares.map { it.second }.sorted(), shares.map { it.second }); watching.cancel()
        x.fetch("ta", listOf(ta)) { throw it }; x.halt(); until("stopped") { x.coming.value == null }; x.fetch("ta", listOf(ta)) { throw it }; until("goes again") { x.coming.value == null && x.has(ta) }
    }
    /** On this computer there is no engine: whoever asks gets a no, and no crash. */
    @Test fun withoutAnEngineItSaysNo() = runBlocking { val t = pack(); val x = tongues(); x.bring(t); assertFalse(x.listen(t) { }) }

    @Test fun whatTheRecogniserSays() {
        val h = Hearsay(); fun say(x: String) = h.take(x.encodeToByteArray())
        h.take(null); say("[]"); say("not json"); assertEquals("", h.text); say("""[{"type":"eou","at":1.0,"p":0.9}]"""); assertFalse("silence is no end of anything", h.ended)
        say("""[{"type":"partial","open":[{"text":"இன்னும்","start":0.1,"end":0.2}],"tail":[{"text":"அஞ்சு"}]}]"""); assertEquals("இன்னும் அஞ்சு", h.text)
        say("""[{"type":"partial","open":[{"text":"இன்னும்"}],"tail":[]}]"""); assertEquals("a guess may be taken back", "இன்னும்", h.text)
        say("""[{"type":"commit","words":[{"text":"இன்னும்"},{"text":"அஞ்சு"}]},{"type":"partial","open":[],"tail":[{"text":"நிமி"}]},{"type":"eou","at":2.0,"p":0.2}]"""); assertEquals("இன்னும் அஞ்சு நிமி", h.text); assertFalse("a pause for thought", h.ended)
        say("""[{"type":"commit","words":[{"text":"நிமிஷம்."}]},{"type":"eou","at":3.0,"p":0.93},{"type":"new","x":1}]"""); assertEquals("இன்னும் அஞ்சு நிமிஷம்.", h.text); assertTrue(h.ended)
        val odd = Hearsay(); odd.take("""[{"type":"commit","words":[{"text":"'"}]}]""".encodeToByteArray()); assertEquals("a sign alone is no word", "", odd.text); assertFalse("and ends nothing", odd.ended)
        // As it really came in the trial with natural voices: no word about an end, only sure words and nothing behind them.
        val real = Hearsay(); real.take("""[{"type":"partial","open":[{"text":"பத்து"},{"text":"நிமிஷம்.'"}],"tail":[]}]""".encodeToByteArray()); assertFalse(real.ended)
        real.take("""[{"type":"commit","words":[{"text":"பத்து"},{"text":"நிமிஷம்.'."}]},{"type":"partial","open":[],"tail":[]}]""".encodeToByteArray()); assertTrue(real.ended); assertEquals("பத்து நிமிஷம்.'.", real.text)
    }
}
