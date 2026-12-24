package app.relay

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import app.relay.ai.Assistant
import app.relay.ai.Brain
import app.relay.ai.MODELS
import app.relay.ai.Mind
import app.relay.ai.Model
import app.relay.ai.Models
import app.relay.ai.Simple
import app.relay.ai.offered
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.work.ModelWork
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.security.MessageDigest
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AssistantTest {
    @Test fun knowsTheThreeWaysToWrite() {
        assertEquals("ta", Simple.language("எப்படி இருக்கீங்க?"))
        assertEquals("tl", Simple.language("Epdi irukka? naalaiku varuva?"))
        assertEquals("en", Simple.language("How are you doing today?"))
        assertEquals("en", Simple.language("I bought a new poster"))
    }

    @Test fun repliesInTheLanguageOfTheMessage() {
        assertTrue("Sapten, nee?" in Simple.replies("sapta?"))
        assertTrue("You're welcome" in Simple.replies("Thanks a lot!"))
        assertTrue("பரவாயில்லை" in Simple.replies("மிக்க நன்றி"))
        assertEquals(listOf("Yes", "No", "I'll tell you soon"), Simple.replies("Blue or green?"))
        assertTrue(Simple.replies("The train was late.").isEmpty())
    }

    @Test fun pointsQuoteAndNeverInvent() {
        val l = listOf("Contact" to "Can you bring the tent?", "Me" to "Yes", "Contact" to "We start on Saturday at 6 am", "Contact" to "Map: https://example.org/map", "Contact" to "ok")
        val p = Simple.points(l)
        assertTrue("Contact: Can you bring the tent?" in p && "Saturday at 6 am" in p && "https://example.org/map" in p)
        assertFalse("• Contact: ok" in p)
        l.forEach { (_, t) -> assertTrue(p.lines().none { it.startsWith("• ") && l.none { x -> it.contains(x.second) || x.second.contains(it.substringAfter(": ")) } }) }
    }

    /** A model store that hands out a part, breaks off, and goes on when asked again. */
    @Test fun downloadGoesOnAndIsChecked() = runBlocking {
        val data = Random(1).nextBytes(900_000)
        val asked = ArrayList<String?>()
        var stopAt = 300_000
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/m") { x ->
                val range = x.requestHeaders.getFirst("Range"); asked += range
                val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                x.sendResponseHeaders(if (from > 0) 206 else 200, (data.size - from).toLong())
                runCatching { x.responseBody.write(data, from, minOf(stopAt, data.size - from)); x.responseBody.flush() }
                x.close()
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${server.address.port}/m"
            val sum = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
            val good = Model("t", "Test", "", url, data.size.toLong(), sum, 1, 100)
            val m = Models(ApplicationProvider.getApplicationContext())
            assertTrue(runCatching { m.fetch(good) {} }.isFailure)
            assertFalse(m.has(good))
            assertTrue(m.started(good) in 1..300_000)
            stopAt = Int.MAX_VALUE
            var share = 0f
            m.fetch(good) { share = it }
            assertTrue(m.has(good)); assertEquals(1f, share)
            assertTrue(asked.last()!!.startsWith("bytes="))
            assertTrue(m.file(good).readBytes().contentEquals(data))
            m.drop(good); assertFalse(m.has(good))
            val bad = Model("t", "Test", "", url, data.size.toLong(), "00", 1, 100)
            assertEquals("damaged", runCatching { m.fetch(bad) {} }.exceptionOrNull()?.message)
            assertFalse(m.has(bad)); assertEquals(0L, m.started(bad))
        } finally { server.stop(0) }
    }

    @Test fun staysSilentWhenOff() = runBlocking {
        val phone = Phone("Local User phone")
        try {
            val g = BenchGraph(ApplicationProvider.getApplicationContext(), phone).also { it.state.value = Graph.State.Open(phone.e) }
            var made = 0
            val a = Assistant(g) { made++; null }
            assertNull(a.ask(Assistant.Task.ASK, "Hello"))
            assertEquals(0, made); assertEquals(Mind.Off, a.mind.value)
            phone.e.save { it.copy(ai = true) }
            assertNull(a.ask(Assistant.Task.ASK, "Hello")) // on, but no model on this phone
            assertEquals(Mind.Simple(false), a.mind.value)
        } finally { phone.close() }
    }

    // ---- a model that only repeats what it was given

    private class Echo(private val hold: kotlinx.coroutines.CompletableDeferred<Unit>? = null) : Brain {
        override val name = "Echo"; override val reach = 5_000
        var given = ""; var rested = 0; var writing = false
        override fun ask(rules: String, text: String) = kotlinx.coroutines.flow.flow { given = text; writing = true; hold?.await(); writing = false; emit("answer") }
        override fun rest() { if (!writing) rested++ }
        override fun close() = Unit
    }

    /** The assistant with [brain] behind a model file that is there. */
    private fun bench(brain: Brain, patience: Long = 60_000, work: suspend (Phone, Assistant) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val phone = Phone("Local User phone")
        try {
            val g = BenchGraph(app, phone).also { it.state.value = Graph.State.Open(phone.e) }
            val a = Assistant(g, { null }, { _, _ -> brain }, patience)
            a.models.file(MODELS.first()).apply { parentFile!!.mkdirs(); writeText("model") }
            runBlocking { phone.e.save { it.copy(ai = true) }; work(phone, a) }
            a.models.drop(MODELS.first())
        } finally { phone.close() }
    }

    private suspend fun Phone.chat(id: String, name: String, vararg texts: String, locked: Boolean = false, from: Long = 1_000_000) = e.tx {
        put(Contact(id, handle = name.lowercase(), name = name)); put(Chat(id, ChatKind.DIRECT, locked = locked))
        texts.forEachIndexed { i, s -> add(Message(guid = "$id-$i", chat = id, sender = if (s.startsWith("Me: ")) "" else id, mine = s.startsWith("Me: "), at = from + i * 1_000, body = s.removePrefix("Me: "))) }
    }

    @Test fun aQuestionIsAnsweredFromTheChats() { val echo = Echo(); bench(echo) { p, a ->
        p.chat("c1", "Contact", "The train leaves at seven", "Bring the blue umbrella", "Me: I will bring the umbrella", "Good night")
        p.chat("c2", "Guest", "Rain tomorrow, take an umbrella", "Lunch at noon")
        p.chat("c3", "Host", "The umbrella hides a secret", locked = true)
        val found = a.find("Who said something about the umbrella?")
        assertEquals(setOf("c1-1", "c1-2", "c2-0"), found.map { it.message.guid }.toSet())
        assertEquals("answer", a.answer("Who said something about the umbrella?", found)!!.last())
        assertTrue(echo.given, "Contact" in echo.given && "Me, " in echo.given && "blue umbrella" in echo.given && echo.given.endsWith("Question: Who said something about the umbrella?"))
        assertFalse("a locked chat stays closed", "secret" in echo.given)
        assertTrue("a name alone means the end of that chat", a.find("What did Guest say?").any { it.message.guid == "c2-1" })
        assertTrue(a.find("volcano").isEmpty()); assertTrue(a.find("what is this?").isEmpty())
    } }

    @Test fun theModelLeavesTheMemory() { val echo = Echo(); bench(echo, patience = 200) { _, a ->
        a.ask(Assistant.Task.ASK, "Hello")!!.last(); assertEquals(0, echo.rested)
        idle { echo.rested > 0 }
        val before = echo.rested
        (ApplicationProvider.getApplicationContext<Application>()).onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        idle { echo.rested > before }
    } }

    @Test fun nobodyTakesTheModelAwayInTheMiddleOfASentence() { val hold = kotlinx.coroutines.CompletableDeferred<Unit>(); val echo = Echo(hold); bench(echo) { _, a ->
        val answer = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).async { a.ask(Assistant.Task.ASK, "Hello")!!.last() }
        idle { echo.writing }
        a.rest(); Thread.sleep(100); assertEquals(0, echo.rested)
        hold.complete(Unit); assertEquals("answer", answer.await())
    } }

    /** Lets the main thread work until [done]. */
    private fun idle(done: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!done()) { assertTrue("waited too long", System.currentTimeMillis() < end); org.robolectric.shadows.ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(5) } }

    @Test fun guessesWhoSpeaksWhat() {
        assertEquals("ta", Simple.speech(listOf("எப்படி இருக்கீங்க?", "நாளைக்கு வரேன்", "ok sure"), "en"))
        assertEquals("ta", Simple.speech(listOf("Epdi irukka, seri vaa", "naan varen, neenga?", "See you there"), "en"))
        assertEquals("en", Simple.speech(listOf("How are you?", "See you there", "Good night"), "ta"))
        assertEquals("ta", Simple.speech(emptyList(), "tl")); assertEquals("en", Simple.speech(listOf("ok"), "en"))
        assertEquals(listOf("umbrella", "kudai", "குடை"), Simple.words("Who said the umbrella / kudai / குடை?"))
    }

    @Test fun theDownloadGoesOnWithoutTheApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val data = Random(3).nextBytes(400_000)
        var broken = true
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val from = x.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                val part = data.copyOfRange(from, data.size)
                x.sendResponseHeaders(if (from > 0) 206 else 200, part.size.toLong())
                try { if (broken) { broken = false; x.responseBody.write(part, 0, 150_000); x.responseBody.flush() } else x.responseBody.use { it.write(part) } } finally { x.close() }
            }
            start()
        }
        val was = offered
        val m = Model("test", "Test", "", "http://127.0.0.1:${server.address.port}/", data.size.toLong(), MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }, 1, 100)
        offered = listOf(m)
        try {
            fun go() = runBlocking { TestListenableWorkerBuilder<ModelWork>(app).setInputData(Data.Builder().putString("id", "test").build()).build().fetchOnly() }
            assertEquals("the line broke: it tries again by itself", ListenableWorker.Result.retry(), go())
            val half = Models(app).started(m); assertTrue("$half", half in 1 until data.size)
            assertEquals(ListenableWorker.Result.success(), go())
            assertTrue(Models(app).file(m).readBytes().contentEquals(data))
        } finally { offered = was; server.stop(0); Models(app).drop(m) }
    }
}
