package app.relay

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import app.relay.ai.Assistant
import app.relay.ai.Brain
import app.relay.ai.Catalogue
import app.relay.ai.MODELS
import app.relay.ai.Mind
import app.relay.ai.Model
import app.relay.ai.Models
import app.relay.ai.Own
import app.relay.ai.Simple
import app.relay.ai.nanoName
import app.relay.ai.offered
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.work.ModelWork
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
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
            val a = Assistant(g, { made++; emptyList() })
            assertNull(a.ask(Assistant.Task.ASK, "Hello"))
            assertEquals(0, made); assertEquals(Mind.Off, a.mind.value)
            phone.e.save { it.copy(ai = true) }
            assertNull(a.ask(Assistant.Task.ASK, "Hello")) // on, but no model on this phone
            assertEquals(Mind.Simple(null), a.mind.value)
        } finally { phone.close() }
    }

    // ---- a model that only repeats what it was given

    private class Echo(private val hold: kotlinx.coroutines.CompletableDeferred<Unit>? = null, private val tongues: Set<String>? = null) : Brain {
        override val name = "Echo"; override val reach = 5_000
        override fun writes(language: String) = tongues?.contains(language) ?: true
        var given = ""; var rules = ""; var rested = 0; var writing = false
        override fun ask(rules: String, text: String) = kotlinx.coroutines.flow.flow { given = text; this@Echo.rules = rules; writing = true; hold?.await(); writing = false; emit("answer") }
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
            val a = Assistant(g, { emptyList() }, { _, _ -> brain }, patience)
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

    /** What was asked for is lifted out of all chats or of one, from its first message on; hidden chats are left alone. */
    @Test fun aThingIsLiftedOutOfTheChats() { val echo = Echo(); bench(echo) { p, a ->
        p.chat("c1", "Contact", "My birthday is on 14 March 1998", "The wifi password is Sunflower22", *Array(120) { "Good morning $it" })
        p.chat("c2", "Guest", "My birthday is on 2 May", "The wifi password is Winter77", from = 900_000_000)
        p.chat("c3", "Host", "My birthday is on 7 June, and the vault code is 1234", locked = true)
        val r = a.recall("When is Contact's birthday?")
        assertEquals("14 March 1998", r.told!!.said); assertEquals("c1-0", r.source!!.message.guid); assertEquals("c1-0", r.all.first().message.guid); assertNull(r.also)
        assertEquals("2 May", a.recall("Guest birthday?").told!!.said)
        assertNull("hidden stays hidden", a.recall("When is Host's birthday?").told); assertNull(a.recall("What is the vault code?").told); assertTrue(a.recall("vault").all.isEmpty())
        // In all chats the newer one, and it says that there is another; in one chat only what stands there.
        val w = a.recall("What is the wifi password?"); assertEquals("Winter77", w.told!!.said); assertEquals("Sunflower22", w.also)
        val one = a.recall("What is the wifi password?", "c1"); assertEquals("Sunflower22", one.told!!.said); assertNull(one.also)
        assertEquals("asked in one chat it is about whoever is there", "14 March 1998", a.recall("When is the birthday?", "c1").told!!.said)
        assertTrue(a.recall("volcano").all.isEmpty()); assertTrue(a.recall("🙂 ?!").all.isEmpty())
        assertEquals("the model was not asked", "", echo.given)
        assertEquals("a name alone means their last words", "Good morning 119", a.recall("What did Contact say?").all.first().message.body)
    } }

    /** A question about one chat reaches the model with what was found further back, not only with the end of the chat. */
    @Test fun theModelIsGivenWhatStandsFurtherBack() { val echo = Echo(); bench(echo) { p, a ->
        p.chat("c1", "Contact", "The boat needs new paint before the summer", *Array(90) { "Good morning $it" })
        val r = a.recall("What about the boat?", "c1")
        assertEquals("answer", a.aboutChat("c1", false, "What about the boat?", r.all)!!.last())
        assertTrue(echo.given, "The boat needs new paint" in echo.given && "Good morning 89" in echo.given && echo.given.endsWith("What about the boat?"))
    } }

    /** Asked for a day, not for a word: what was written then. */
    @Test fun aDayIsAskedFor() { bench(Echo()) { p, a ->
        val now = System.currentTimeMillis()
        p.chat("c1", "Contact", "The boat is sold", from = now - 86_400_000); p.chat("c2", "Guest", "Good morning", from = now)
        assertEquals(listOf("The boat is sold"), a.recall("What did we talk about yesterday?").all.map { it.message.body }.distinct())
        assertEquals(listOf("The boat is sold"), a.recall("What did Contact say yesterday?").all.map { it.message.body }.distinct())
    } }

    @Test fun theModelLeavesTheMemory() { val echo = Echo(); bench(echo, patience = 200) { _, a ->
        a.ask(Assistant.Task.ASK, "Hello")!!.last(); assertEquals(0, echo.rested)
        idle { echo.rested > 0 }
        val before = echo.rested
        (ApplicationProvider.getApplicationContext<Application>()).onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        idle { echo.rested > before }
    } }

    @Test fun aModelThatIsHereAnswersWhileAnotherComes() { val echo = Echo(); bench(echo) { _, a ->
        a.mind.value = Mind.Loading("another", 0.3f, waits = true) // waits for Wi-Fi, perhaps for days
        assertEquals("answer", a.ask(Assistant.Task.ASK, "Hello")?.last())
    } }

    @Test fun aRewriteStaysInTheLanguageOfTheText() { val echo = Echo(); bench(echo) { p, a ->
        p.e.save { it.copy(aiLanguage = "en") }
        a.rewrite("நாளைக்கு வரேன்")!!.last(); assertTrue(echo.rules, "Tamil script" in echo.rules)
        a.rewrite("naalaiku varuven da")!!.last(); assertTrue(echo.rules, "Tanglish" in echo.rules)
        a.rewrite("I will come tomorrow")!!.last(); assertTrue(echo.rules, "Write in English" in echo.rules)
    } }

    /** A drafted reply is in the language the chat is written in, whatever language is chosen for answers. */
    @Test fun aDraftedReplyIsInTheLanguageOfTheChat() { val echo = Echo(); bench(echo) { p, a ->
        p.e.save { it.copy(aiLanguage = "en") }
        p.chat("c7", "Contact", "நாளைக்கு வருவியா?", "Me: சரி")
        a.aboutChat("c7", reply = true)!!.last()
        assertTrue(echo.rules, "Tamil script" in echo.rules)
        p.chat("c6", "Guest", "Are you coming tomorrow?")
        a.aboutChat("c6", reply = true)!!.last()
        assertTrue(echo.rules, "Write in English" in echo.rules)
    } }

    @Test fun aChatWithoutWrittenMessagesIsNotGuessedAbout() { val echo = Echo(); bench(echo) { p, a ->
        p.e.tx { put(Contact("c9", handle = "guest", name = "Guest")); put(Chat("c9", ChatKind.DIRECT)) }
        assertEquals(app.relay.ai.NOTHING_WRITTEN, a.aboutChat("c9", reply = true)!!.last())
        assertEquals(app.relay.ai.NOTHING_WRITTEN, a.aboutChat("c9", reply = false, question = "When do we meet?")!!.last())
        assertEquals("the model was not asked", "", echo.given)
        p.chat("c8", "Contact", "We meet at six")
        assertEquals("answer", a.aboutChat("c8", reply = true)!!.last())
    } }

    /** Android's own model library refuses to start once; "Look again" really looks again. */
    @Test fun aRefusedStartOfTheBuiltInModelIsTriedAgain() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val phone = Phone("Local User phone")
        try {
            val g = BenchGraph(app, phone).also { it.state.value = Graph.State.Open(phone.e) }
            var tries = 0
            val a = Assistant(g, { if (tries++ == 0) throw IllegalStateException("not started") else listOf(Built("phone", Own.Status.Ready)) })
            runBlocking {
                phone.e.save { it.copy(ai = true) }
                a.wake()
                assertEquals(Own.Status.No(0), a.nanos.value!!.single().status)
                a.lookAgain()
                assertEquals(Mind.Ready("Gemini Nano 4"), a.mind.value)
            }
        } finally { phone.close() }
    }

    /** No room for even the note about a model: the list says so, the app goes on. The folder is a file here, as a full disk refuses. */
    @Test fun aFullPhoneSaysSoWhenAModelIsFetched() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val phone = Phone("Local User phone")
        val dir = java.io.File(app.noBackupFilesDir, "models")
        try {
            dir.deleteRecursively(); dir.writeText("")
            val g = BenchGraph(app, phone).also { it.state.value = Graph.State.Open(phone.e) }
            val a = Assistant(g, { emptyList() })
            runBlocking { phone.e.save { it.copy(ai = true) } }
            a.fetch(MODELS.first())
            assertEquals("no_space", a.failed.value?.message)
        } finally { dir.delete(); phone.close() }
    }

    /** The phone filled up while the model came: the next try sees that it does not fit any more and says so; what is here already stays for later. */
    @Test fun aModelThatDoesNotFitAnyMoreSaysSo() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val was = offered
        val m = Model("huge", "Huge", "", "http://127.0.0.1:9/", Long.MAX_VALUE / 2, "00", 1, 100)
        offered = listOf(m)
        val models = Models(app)
        val part = java.io.File(models.file(m).parentFile!!.apply { mkdirs() }, "huge.part").apply { writeBytes(ByteArray(500)) }
        try {
            val r = runBlocking { TestListenableWorkerBuilder<ModelWork>(app).setInputData(Data.Builder().putString("id", "huge").build()).build().fetchOnly() }
            assertTrue("$r", r is ListenableWorker.Result.Failure && r.outputData.getString("why") == "no_space")
            assertEquals(500, models.started(m))
        } finally { offered = was; part.delete() }
    }

    /** "Too many requests" from the model site is a pause, not the end; "not found" is the end. */
    @Test fun aBusyModelSiteIsTriedAgain() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        var answer = 429
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x -> x.sendResponseHeaders(answer, -1); x.close() }
            start()
        }
        val was = offered
        val m = Model("test", "Test", "", "http://127.0.0.1:${server.address.port}/", 1_000, "00", 1, 100)
        offered = listOf(m)
        try {
            fun go() = runBlocking { TestListenableWorkerBuilder<ModelWork>(app).setInputData(Data.Builder().putString("id", "test").build()).build().fetchOnly() }
            assertEquals(ListenableWorker.Result.retry(), go())
            answer = 404
            assertEquals("gone", (go() as ListenableWorker.Result.Failure).outputData.getString("why"))
        } finally { offered = was; server.stop(0); Models(app).drop(m) }
    }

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

    @Test fun theListHoldsOnlyWhatRunsOnAPhone() {
        val all = Catalogue.choose(javaClass.getResource("/models.json")!!.readText())
        println("MODELS " + all.joinToString { it.repo + " = " + it.file })
        assertTrue("${all.size}", all.size in 6..20)
        assertTrue(all.any { it.repo == "gemma-4-E2B-it-litert-lm" && it.file == "gemma-4-E2B-it.litertlm" }); assertTrue(all.any { it.repo == "Qwen3-1.7B" })
        assertTrue(all.none { Regex("embed|whisper|parakeet|kokoro|tts|-VL|Tensor|Qualcomm|MediaTek|intel|web|gpu", RegexOption.IGNORE_CASE).containsMatchIn(it.repo + it.file) })
        assertEquals(all.size, all.map { it.repo }.toSet().size)
        assertEquals("Gemma 4 E2B", Catalogue.title("gemma-4-E2B-it-litert-lm")); assertEquals("Qwen2.5 1.5B", Catalogue.title("Qwen2.5-1.5B-Instruct"))
        assertEquals(listOf(4, 7, 14), listOf(343_000_000L, 2_482_000_000L, 7_000_000_000L).map(Catalogue::memory))
        assertEquals("Gemma 4 E2B", Catalogue.best(MODELS, 12)!!.name); assertEquals("Qwen3 1.7B", Catalogue.best(MODELS, 6)!!.name); assertNull("the smallest is often wrong: it can be taken, but nobody is told to", Catalogue.best(MODELS, 4))
    }

    @Test fun theListComesFromTheSiteOnceADay() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var asked = 0; var there = true
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                if (x.requestMethod == "HEAD") { x.responseHeaders.add("X-Linked-Size", "977184032"); x.responseHeaders.add("X-Linked-ETag", "\"" + "a".repeat(64) + "\""); x.responseHeaders.add("Location", "http://127.0.0.1:9/"); x.sendResponseHeaders(302, -1) }
                else { asked++; val b = AssistantTest::class.java.getResource("/models.json")!!.readBytes(); if (there) { x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } } else x.sendResponseHeaders(503, -1) }
                x.close()
            }
            start()
        }
        try {
            var now = System.currentTimeMillis()
            fun list() = Catalogue(app, "http://127.0.0.1:${server.address.port}") { now }
            assertEquals(MODELS.map { it.id }, list().known().map { it.id })
            there = false; assertTrue(runCatching { runBlocking { list().look() } }.isFailure)
            there = true; val all = runBlocking { list().look() }
            val q = all.first { it.id == "Qwen3-4B" }
            assertEquals(977184032L, q.size); assertEquals(5, q.memory); assertEquals("apache-2.0", q.licence); assertTrue(q.url.endsWith("/litert-community/Qwen3-4B/resolve/main/qwen3_4b_mixed_int4.litertlm"))
            assertEquals("each model once", all.size, all.map { it.name }.toSet().size)
            val before = asked; runBlocking { list().look() }; assertEquals(before, asked)
            now += 90_000_000; there = false; assertEquals("the old list is better than none", all.size, runBlocking { list().look() }.size)
        } finally { server.stop(0) }
    }

    /** With poor reception one of twenty questions fails: the model must not be gone for a day because of it. */
    @Test fun aModelIsNotLostBecauseOneQuestionFailed() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val fails = java.util.concurrent.atomic.AtomicInteger(1); val lists = java.util.concurrent.atomic.AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                if (x.requestMethod == "HEAD") {
                    if ("Qwen3-4B" in x.requestURI.path && fails.getAndUpdate { maxOf(0, it - 1) } > 0) x.sendResponseHeaders(503, -1)
                    else { x.responseHeaders.add("X-Linked-Size", "977184032"); x.responseHeaders.add("X-Linked-ETag", "\"" + "a".repeat(64) + "\""); x.sendResponseHeaders(302, -1) }
                } else { lists.incrementAndGet(); val b = AssistantTest::class.java.getResource("/models.json")!!.readBytes(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
                x.close()
            }
            start()
        }
        try {
            java.io.File(app.noBackupFilesDir, "models/list.json").delete()
            var now = System.currentTimeMillis()
            fun look() = runBlocking { Catalogue(app, "http://127.0.0.1:${server.address.port}") { now }.look() }.map { it.id }
            assertTrue("asked again at once", "Qwen3-4B" in look())
            // It fails for good this time: what was known before stays, and the site is asked again after a while, not only tomorrow.
            now += 90_000_000; fails.set(1_000)
            val asked = lists.get()
            assertTrue("known before", "Qwen3-4B" in look()); assertEquals(asked + 1, lists.get())
            look(); assertEquals("not at every look", asked + 1, lists.get())
            now += 11 * 60_000; fails.set(0)
            assertTrue("Qwen3-4B" in look()); assertEquals("not only tomorrow", asked + 2, lists.get())
            now += 11 * 60_000; look(); assertEquals("whole again: once a day", asked + 2, lists.get())
        } finally { server.stop(0) }
    }

    private class Built(override val id: String, var now: Own.Status) : Own {
        override val name = "Gemini Nano 4"; override val reach = 6_000; var fetched = 0
        override suspend fun status() = now
        override fun download() = kotlinx.coroutines.flow.flow { fetched++; emit(0.5f); now = Own.Status.Ready; emit(1f) }
        override fun ask(rules: String, text: String) = kotlinx.coroutines.flow.flowOf("nano")
        override fun close() = Unit
    }

    /** Android can take very long to say whether it has a model, or fall over: the short answers in a chat do not wait for that, and the page says at last what there is. */
    @Test fun anAndroidThatDoesNotAnswerHoldsNothingUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val phone = Phone("Local User phone")
        try {
            val g = BenchGraph(app, phone).also { it.state.value = Graph.State.Open(phone.e) }
            val fallen = object : Own by Built("phone-fast", Own.Status.Ready) { override suspend fun status(): Own.Status = throw IllegalStateException("not bound") }
            val mute = object : Own by Built("phone", Own.Status.Ready) { override suspend fun status(): Own.Status = awaitCancellation() }
            val a = Assistant(g, { listOf(fallen, mute) })
            runBlocking {
                phone.e.save { it.copy(ai = true) }
                phone.chat("c1", "Contact", "Shall I pick you up?")
                assertEquals("the short answers come at once", listOf("Yes", "No, sorry", "Let me check"), withTimeoutOrNull(5_000) { a.replies("c1") })
                assertEquals("and the search has an end", Unit, withTimeoutOrNull(15_000) { a.wake() })
                assertEquals(Mind.Simple(null), a.mind.value)
                assertEquals(listOf<Own.Status>(Own.Status.No(0), Own.Status.No(0)), a.nanos.value!!.map { it.status })
            }
        } finally { phone.close() }
    }

    @Test fun thePhonesOwnModelIsFoundAndUsed() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val phone = Phone("Local User phone")
        try {
            val g = BenchGraph(app, phone).also { it.state.value = Graph.State.Open(phone.e) }
            val stable = Built("phone", Own.Status.No(606)); val preview = Built("phone-preview", Own.Status.No(0))
            val a = Assistant(g, { listOf(stable, preview) })
            runBlocking {
                phone.e.save { it.copy(ai = true) }
                a.wake()
                assertEquals(Mind.Simple(null), a.mind.value); assertEquals(Own.Status.No(606), a.nanos.value!!.first().status)
                preview.now = Own.Status.Can
                a.lookAgain()
                if (preview.fetched == 0) { assertEquals(Mind.Simple("phone-preview"), a.mind.value); a.fetch("phone-preview") } // on Wi-Fi it fetches by itself
                idle { a.mind.value == Mind.Ready("Gemini Nano 4") }
                assertEquals(1, preview.fetched); assertEquals("phone-preview", phone.e.settings.value.aiEngine)
                assertEquals("nano", a.ask(Assistant.Task.ASK, "Hello")!!.last())
            }
        } finally { phone.close() }
        assertEquals(listOf("Gemini Nano 4, fast", "Gemini Nano 3", "Gemini Nano 4", null), listOf("nano-v4-fast", "nano-v3", "NANO-V4-full", "something").map(::nanoName))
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
    /** Translation (requirements 4.5): the text goes to the model as it is, with the order to translate into the chosen language. */
    @Test fun aTranslationIsAskedIntoTheChosenLanguage() { val echo = Echo(); bench(echo) { _, a ->
        for ((to, said) in listOf("ta" to "Tamil script", "tl" to "Tanglish", "en" to "Write in English")) {
            assertEquals("answer", a.ask(Assistant.Task.TRANSLATE, "Naalaiku office leave", to)!!.last())
            assertTrue(echo.rules, echo.rules.startsWith("Translate the text. Give only the translation.") && said in echo.rules)
            assertEquals("the text itself, nothing added", "Naalaiku office leave", echo.given)
        }
    } }

    private fun licences() = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.map { java.io.File(it, "docs/DEPENDENCY_LICENSES.md") }.first { it.exists() }.readText()

    /** The licences of the models stand apart from those of the engine, in the document and in the app (requirements 6). */
    @Test fun theModelsAndTheirLicencesAreNamedApartFromTheEngine() {
        val doc = licences()
        val part = doc.substringAfter("<!-- models -->").substringBefore("<!-- /models -->")
        val shown = ApplicationProvider.getApplicationContext<Application>().assets.open("licences.txt").bufferedReader().readText()
        for (m in MODELS) {
            assertTrue("${m.name} in DEPENDENCY_LICENSES.md", part.lines().any { m.name in it && ("Apache-2.0" in it) == (m.licence == "apache-2.0") })
            assertTrue("${m.name} in the app's licences", m.name in shown)
        }
        assertTrue("the engine is a part of the app", Regex("\\| com\\.google\\.ai\\.edge\\.litertlm:litertlm-android \\| [^|]+ \\| Apache-2\\.0 \\|").containsMatchIn(doc))
    }

    /** No paid and no cloud model is a part of the app (requirements 4.5): only engines that run on the phone. */
    @Test fun noPaidOrCloudModelIsPartOfTheApp() {
        val parts = Regex("^\\| ([\\w.-]+:[\\w.-]+) \\|", RegexOption.MULTILINE).findAll(licences()).map { it.groupValues[1] }.toList()
        assertTrue(parts.size.toString(), parts.size > 100)
        val cloud = Regex("openai|anthropic|generativeai|firebase-ai|vertexai|aiplatform|cohere|mistral|langchain|ollama", RegexOption.IGNORE_CASE)
        assertEquals(emptyList<String>(), parts.filter { cloud.containsMatchIn(it) })
        val ai = parts.filter { Regex("litertlm|mlkit:genai", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        assertTrue(ai.toString(), ai.isNotEmpty() && ai.all { it.startsWith("com.google.ai.edge.litertlm:") || it.startsWith("com.google.mlkit:genai-") })
    }
    /** A model that the measurement found weak at Tamil or Tanglish (android/minds) is not asked in them: it says so instead (rows 206, 207). */
    @Test fun aModelWeakAtTamilIsNotAskedInTamil() { val echo = Echo(tongues = setOf("en")); bench(echo) { p, a ->
        assertEquals(app.relay.ai.cannot("Echo", "ta"), a.ask(Assistant.Task.TRANSLATE, "I will be late", "ta")!!.last())
        assertEquals(app.relay.ai.cannot("Echo", "tl"), a.rewrite("sorry da, ippo free ah?")!!.last())
        assertEquals("the model was not asked", "", echo.given)
        assertEquals("answer", a.ask(Assistant.Task.TRANSLATE, "Naalaiku varen", "en")!!.last())
        p.e.save { it.copy(aiReplies = true) }
        p.chat("c5", "Contact", "Saptiya? Enna panra?")
        assertEquals("the simple replies, not the weak model", Simple.replies("Saptiya? Enna panra?"), a.replies("c5"))
    } }

    /** Which languages each model is offered for, as measured: Qwen3 English only, the smaller Gemma 4 no Tanglish, the larger all three; an unmeasured model English only. */
    @Test fun eachModelIsOfferedOnlyForTheLanguagesItWrites() {
        val small = MODELS.first { it.name == "Qwen3 0.6B" }; val large = MODELS.first { it.name == "Gemma 4 E2B" }
        assertTrue(small.writes("en")); assertFalse(small.writes("ta")); assertFalse(small.writes("tl")); assertFalse(MODELS.first { it.name == "Qwen3 1.7B" }.writes("ta"))
        for (m in MODELS) assertEquals("the memory it asks for: ${m.name}", maxOf(Catalogue.memory(m.size), m.memory), m.memory)
        assertTrue(large.writes("ta")); assertFalse(large.writes("tl"))
        assertFalse("one kept on the phone since an earlier version", Model("x", "Gemma 4 E2B", "", "", 1, "", 8, 10_000, languages = "en ta tl").writes("tl"))
        assertFalse("not measured", Model("x", "Gemma 3 1B", "", "", 1, "", 4, 5_000).writes("ta"))
        assertTrue("Tanglish" in Catalogue.about("gemma-4-E4B-it-litert-lm") && "No Tanglish" in Catalogue.about("gemma-4-E2B-it-litert-lm"))
        assertTrue("the advice leads to a model that can", Model("x", "Gemma 4 E4B", "", "", 1, "", 9, 10_000).writes("tl") && "Gemma 4 E4B" in app.relay.ai.cannot("Gemma 4 E2B", "tl") && "Gemma 4 E2B" in app.relay.ai.cannot("Qwen3 0.6B", "ta"))
        assertFalse(Model("x", "Qwen3 1.7B", "", "", 1, "", 4, 5_000).writes("ta"))
        assertTrue(Model("x", "Gemma 4 E4B", "", "", 1, "", 9, 10_000).writes("tl"))
        assertTrue("an old note without languages still reads", kotlinx.serialization.json.Json.decodeFromString<Model>("""{"id":"x","name":"Phi","about":"","url":"","size":1,"sha256":"","memory":4,"reach":1}""").writes("en"))
    }

    /** A model that thinks on and on is stopped: no answer, said so, instead of minutes of nothing (seen with Qwen3 in the measurement). */
    @Test fun aModelThatThinksOnAndOnIsStopped() {
        assertFalse(app.relay.ai.Rules.lost("<think>short</think>The answer"))
        assertFalse(app.relay.ai.Rules.lost("<think>" + "a".repeat(1_000)))
        assertTrue(app.relay.ai.Rules.lost("<think>" + "a".repeat(1_600)))
        assertFalse(app.relay.ai.Rules.lost("<think>" + "a".repeat(1_600) + "</think>Yes"))
        assertEquals("The answer", app.relay.ai.Rules.clean("<think>short</think>The answer"))
        assertTrue(app.relay.ai.Rules.system("Qwen3 0.6B", "Rules.").endsWith("/no_think")); assertEquals("Rules.", app.relay.ai.Rules.system("Gemma 4 E2B", "Rules."))
    }
    /** Below Android 13 (and here: Robolectric has no recogniser) voice becomes text only with a model that hears; the settings say which, never a dead button (row 214). */
    @Config(sdk = [32]) // Android 12 has no recogniser of its own that works without the internet
    @Test fun withoutAndroidsRecogniserAModelThatHearsWritesVoiceDown() { val echo = Echo(); bench(echo) { _, a ->
        assertFalse(a.ears.can)
        assertFalse("Qwen3 is here, it does not hear", a.canHear)
        assertTrue(app.relay.ui.hearing(false, false), "Gemma 4 E2B" in app.relay.ui.hearing(false, false))
        val large = MODELS.first { it.name == "Gemma 4 E2B" }
        assertTrue(large.hears); assertFalse(MODELS.first { it.name == "Qwen3 0.6B" }.hears)
        a.models.file(large).apply { parentFile!!.mkdirs(); writeText("model") }
        try {
            assertTrue(a.canHear)
            assertTrue(app.relay.ui.hearing(false, true).startsWith("Gemma 4 writes voice messages down"))
        } finally { a.models.drop(large) }
        assertTrue(app.relay.ai.Rules.hear("ta").contains("Tamil script") && !app.relay.ai.Rules.hear("en").contains("Tamil"))
    } }
}
