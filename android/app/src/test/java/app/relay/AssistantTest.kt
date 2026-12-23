package app.relay

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Assistant
import app.relay.ai.Mind
import app.relay.ai.Model
import app.relay.ai.Models
import app.relay.ai.Simple
import app.relay.core.Phone
import com.sun.net.httpserver.HttpServer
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
}
