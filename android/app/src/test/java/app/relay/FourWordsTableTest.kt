package app.relay

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Event
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Room
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.mono
import app.relay.core.until
import app.relay.games.Draft
import app.relay.games.action
import app.relay.games.cloths
import app.relay.games.myTurn
import app.relay.games.sizesOf
import app.relay.games.int
import app.relay.games.objs
import app.relay.games.str
import app.relay.ui.Page
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Hushword together with the real service as referee: one plays by touch, the other over their own connection. */
@RunWith(RobolectricTestRunner::class)
class FourWordsTableTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private val heard = CopyOnWriteArrayList<Event.Signal>()
    private var listen: Thread? = null

    @Before fun setUp() {
        relay = Relay()
        other = runBlocking { relay.join("Contact", "contact_one") }
        runBlocking {
            until("engine") { e.ready.value }
            e.wanted.value = true
            e.account.join(relay.door(), "local_user", "Local User")
            app.phone.online()
            befriend(app.phone, other)
            e.save { it.copy(introDone = true) }
        }
        rule.see("Chats")
        listen = Thread { runCatching { runBlocking { other.e.events.collect { if (it is Event.Signal) heard += it } } } }.apply { isDaemon = true; start() }
    }
    @After fun tearDown() { listen?.interrupt(); other.close(); app.phone.close(); relay.close() }

    private fun tables() = app.graph.tables.rooms.value
    private fun until(what: String, seconds: Int = 20, ok: () -> Boolean) =
        try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what: ${tables()}. There is: ${rule.words()}", x) }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }

    /** Without [turns] the other one has an app that does not know them yet: both guess at the same time, on seven rows, and every word has five letters.
     * Both at a running table: this person has its page open, the other one says they are there. */
    private fun game(clock: Int = 0, turns: Boolean = false): Room {
        val t = rule.work { app.graph.tables.create("words", clock).also { other.e.net().joinRoom(it.id, it.secret, turns = turns) } }
        go(Page.Game(t.id)); other.e.net().at(t.id)
        until("both here") { tables()[t.id]?.here == listOf(0, 1) }
        rule.tap("Start the game")
        until("it has begun") { tables()[t.id]?.let { it.status == "playing" && it.startsIn <= 0 || it.status == "playing" && it.got > 0 && mono() > it.got + it.startsIn + 500 } == true } // half a second more: on a busy machine the way to the service is guessed too long, and it still said "not yet"
        assertTrue("four words", now(t.id).fourWords)
        return now(t.id)
    }
    private fun now(id: String) = tables().getValue(id)
    private fun their(id: String) = runBlocking { other.e.net().room(id) }

    private fun described(part: String) = rule.onAllNodes(hasContentDescription(part, substring = true)).fetchSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
    private fun cloth(n: Int) = described("Word $n: ").firstOrNull { it.startsWith("Word $n: ") } ?: "no cloth $n: ${rule.words()}"
    private fun loom() = rule.onAllNodes(hasTestTag("loom")).fetchSemanticsNodes(false).single().config[SemanticsProperties.ContentDescription].single()
    private fun press(name: String) {
        val n = rule.onAllNodes(hasContentDescription(name, substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes(false).firstOrNull { val d = it.config[SemanticsProperties.ContentDescription].first(); if (name.length == 1) d == name || d.startsWith("$name,") else d.startsWith(name) }
            ?: throw AssertionError("nothing to press: $name. There is: ${rule.words()}")
        rule.runOnUiThread { n.config[SemanticsActions.OnClick].action!!.invoke() }; rule.waitForIdle()
    }
    private fun type(word: String) = word.uppercase().forEach { press("$it") }
    private fun titles() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }

    /** Everyday words of the game; a word that all rows of a cloth allow. */
    private fun fit(t: Room, n: Int, skip: Int = 0): String {
        val w = cloths(t.game!!)[n]
        val all = everyday(w.size).filter { a -> w.rows.all { r -> if (r.lamp) a[r.pos] == r.letter else Woven.marks(r.word, a) == r.marks } }
        return all.getOrNull(skip % all.size.coerceAtLeast(1)) ?: throw AssertionError("no everyday word fits ${w.rows.map { it.word to it.marks }}")
    }

    // ---- a whole game

    /** From the lobby to the end: letters are seen while they are typed, both ways; both play at once, one word after the other; the points are the service's; the closing page says who found what; and another round is four words again. */
    @Test fun aWholeGameBetweenTwo() {
        val t = game()
        rule.shot("four-start")
        runBlocking { other.e.net().tell(t.id, "draft", Draft(0, "cr").number) }
        until("their letters") { cloth(1).endsWith("Contact is typing") && "Contact is typing: C R." in loom() }
        rule.shot("four-typing")
        type("sto")
        until("mine are told") { heard.any { it.room == t.id && it.what == "draft" && it.value == Draft(0, "sto").number } }
        repeat(3) { press("Delete the last letter") }
        var n = 0; var last = 0
        while (now(t.id).status == "playing" && n < 30) {
            // After each word everybody sees it for a moment; then the next one begins without a touch.
            until("a word is open, or it is over") { now(t.id).status != "playing" || cloths(now(t.id).game!!).any { it.open } }
            val k = cloths(now(t.id).game!!).firstOrNull { it.open }?.n ?: break
            if (k > last) { rule.waitForIdle(); assertTrue("word ${k + 1} came by itself: ${loom()}", loom().startsWith("Word ${k + 1} on the loom")); if (k == 1) rule.shot("four-second"); last = k }
            val rev = now(t.id).rev
            if (n % 2 == 0) { type(fit(now(t.id), k, n)); press("Send the guess") } else runBlocking { other.e.net().play(t.id, action("guess") { put("cloth", k); put("word", fit(now(t.id), k, n)) }) }
            until("the row is there") { now(t.id).rev > rev }
            if (n == 2) rule.shot("four-middle")
            if (cloths(now(t.id).game!!).getOrNull(k)?.open == false && k == 0) { until("what it brought") { described("Word 1 was").isNotEmpty() }; rule.shot("four-between") }
            n++
        }
        until("the end") { now(t.id).status == "done" }
        val a = now(t.id).game!!; val b = their(t.id).game!!
        assertEquals("both see the same", a.objs("players").map { it.toString() }, b.objs("players").map { it.toString() })
        assertEquals("the points are those of the rows", cloths(a).flatMap { it.rows }.groupBy { it.by }.mapValues { x -> x.value.sumOf { it.points } }.filterValues { it > 0 }, a.objs("players").associate { it.int("seat") to it.int("points") }.filterValues { it > 0 })
        rule.see("Play again")
        val said = rule.words()
        // A line for each person, or a table with the same four numbers for each: both say it aloud in this order.
        for (p in a.objs("players")) assertTrue("the closing page: $said", Regex("${p.int("words")} words?(,| \u00b7) ${p.int("letters")} letters? found(,| \u00b7) ${p.int("placed")} placed").containsMatchIn(said.replace('\u00a0', ' ')))
        assertEquals("nothing stands crooked", emptyList<String>(), rule.crooked())
        rule.shot("four-end")
        assertEquals("counted between the two as Hushword", listOf("words"), now(t.id).duels!!.map { it.kind })
        rule.tap("Play again")
        rule.see("Four words in a row")
        assertEquals("the next round is Hushword in its lobby", "words", now(t.id).plays)
    }

    /** Two computers at the table: one guesses after the other, and the letters of each are seen on the loom while they type; all three guess the same word. */
    @Test fun withTwoComputersTheLettersOfEachAreSeen() {
        val t = rule.work { app.graph.tables.create("words", 0).also { app.graph.tables.op(it.id, "addBot"); app.graph.tables.op(it.id, "addBot") } }
        go(Page.Game(t.id)); rule.see("Four words in a row"); rule.tap("Start the game")
        until("it has begun") { now(t.id).let { it.fourWords && mono() > it.got + it.startsIn + 500 } }
        assertEquals("three share ten rows", 10, now(t.id).game!!.int("tries"))
        val typing = HashSet<Int>()
        until("each of them types, letter by letter", 60) {
            if (now(t.id).myTurn() && cloths(now(t.id).game!!).any { it.open } && "nothing yet" in loom()) { type(fit(now(t.id), now(t.id).game!!.int("at"), typing.size)); press("Send the guess") }
            for (i in 1..2) if ("Computer ${i + 1} is typing: " in loom()) typing += i
            typing.size == 2
        }
        rule.shot("four-three")
        until("and both have sent a word", 60) { cloths(now(t.id).game!!).flatMap { it.rows }.map { it.by }.containsAll(listOf(1, 2)) }
        assertEquals("nothing stands crooked", emptyList<String>(), rule.crooked())
    }

    /** Alone: four words one after the other, each with its points, the next one by itself, and one end for all four. */
    @Test fun aloneFourWordsOneAfterTheOther() {
        go(Page.NewGame("words"))
        rule.see("Four words, one after the other, just for you."); rule.tap("Play alone"); rule.see("Four words in a row"); rule.tap("Start the game")
        until("it has begun") { tables().values.any { it.fourWords && it.status == "playing" } }
        val id = tables().values.first { it.fourWords }.id
        assertEquals("one seat, eight rows, six of them count", listOf(1, 8, 6), listOf(now(id).seats!!.size, now(id).game!!.int("tries"), now(id).game!!.int("par")))
        var last = 0; var n = 0
        while (now(id).status == "playing" && n < 34) {
            until("a word is open, or it is over") { now(id).status != "playing" || cloths(now(id).game!!).any { it.open } }
            val k = cloths(now(id).game!!).firstOrNull { it.open }?.n ?: break
            if (k > last) { rule.waitForIdle(); assertTrue("word ${k + 1} came by itself: ${loom()}", loom().startsWith("Word ${k + 1} on the loom")); last = k }
            val rev = now(id).rev
            type(fit(now(id), k, n)); press("Send the guess"); until("the row is there") { now(id).rev > rev }; n++
        }
        until("the end") { now(id).status == "done" }
        val a = now(id).game!!
        assertEquals("four words were played", 4, cloths(a).count { it.rows.isNotEmpty() })
        assertEquals("the points are those of the rows", cloths(a).flatMap { it.rows }.sumOf { it.points }, a.objs("players")[0].int("points"))
        rule.see("Play again")
        val said = rule.words()
        assertTrue("one end for all four: $said", listOf("All four words found", "of four found", "No word found").any { it in said })
        assertEquals("nothing stands crooked", emptyList<String>(), rule.crooked())
        rule.shot("four-alone-end")
        rule.tap("Play again"); rule.see("Four words in a row")
    }

    /** Against the app: it shows what it types before it sends it, and what it sends is that. */
    @Test fun theComputerTypesWhereOneCanSeeIt() {
        go(Page.NewGame("words"))
        rule.see("You guess in turns, on shared rows.")
        rule.tap("Play against the app"); rule.see("Four words in a row"); rule.tap("Start the game")
        until("it has begun") { tables().values.any { it.fourWords } }
        val id = tables().values.first { it.fourWords }.id
        var typed: Draft? = null
        until("it types", 40) { app.graph.tables.drafts.value[id]?.get(1)?.let { Draft.of(it, Draft.placesOf(sizesOf(now(id).game!!))) }?.takeIf { it.word.length == cloths(now(id).game!!)[it.cloth].size }?.also { typed = it } != null || now(id).myTurn().also { if (it && "nothing yet" in loom()) { type(fit(now(id), now(id).game!!.int("at"))); press("Send the guess") } } && false }
        until("and sends that", 40) { cloths(now(id).game!!)[typed!!.cloth].rows.any { it.by == 1 && it.word == typed!!.word } }
        rule.shot("four-computer")
        rule.tap("Stop looking for the words"); rule.tap("Stop")
        until("it goes on alone and comes to the end", 60) { now(id).status == "done" }
        rule.see("Play again")
    }

    // ---- the line

    /** The line breaks while both type: the other one's letters go (nothing is known of them), mine stay; when it is back both are seen again. */
    @Test fun lettersComeBackAfterALostLine() {
        val t = game()
        type("cra")
        until("mine are told") { heard.any { it.value == Draft(0, "cra").number } }
        runBlocking { other.e.net().tell(t.id, "draft", Draft(0, "li").number) }
        until("theirs are seen") { cloth(1).endsWith("Contact is typing") }
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        until("nothing is said of what is not heard") { "typing" !in cloth(1) }
        type("n")
        heard.clear()
        relay.up(); e.kick(); other.e.kick()
        until("mine are told anew", 40) { other.e.net().at(t.id); heard.any { it.value == Draft(0, "cran").number } }
        until("and theirs are asked for", 40) { heard.any { it.what == "draft" && it.value == -1 } }
        runBlocking { other.e.net().tell(t.id, "draft", Draft(0, "lig").number) }
        until("theirs are seen again") { cloth(1).endsWith("Contact is typing") }
        assertTrue(loom(), loom().endsWith("You are typing: C R A N."))
    }

    /** However quickly somebody types: at most four signs in any second, the newest always arrives, and it is said once more when the hands rest. */
    @Test fun quickTypingIsToldWithFewSigns() {
        val t = game()
        kotlinx.coroutines.runBlocking { delay(1500) }; heard.clear()
        val at = CopyOnWriteArrayList<Long>(); val watch = Thread { runCatching { runBlocking { other.e.events.collect { if (it is Event.Signal && it.what == "draft") at += System.nanoTime() / 1_000_000 } } } }.apply { isDaemon = true; start() }
        rule.work { repeat(60) { k -> app.graph.tables.draft(t.id, Draft(1, "abcde".take(k % 6)).number); delay(25) }; app.graph.tables.draft(t.id, Draft(1, "zebra").number) }
        until("the newest, twice") { heard.count { it.value == Draft(1, "zebra").number } >= 2 }
        watch.interrupt()
        assertTrue("few signs: $at", at.indices.none { i -> at.count { it in at[i] until at[i] + 1000 } > 5 }) // four, and one that the network pushed closer
        assertEquals("the last word is the true one", Draft(1, "zebra").number, heard.last { it.what == "draft" }.value)
    }

    /** A guess sent while the line is away goes when it is back, and counts once. */
    @Test fun aGuessDuringALostLineCountsOnce() {
        val t = game()
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        type("house"); press("Send the guess")
        assertTrue("it waits, and is told so: ${loom()}", "On its way: H O U S E." in loom())
        rule.see("Sending as soon as the connection is back")
        relay.up(); e.kick(); other.e.kick()
        until("it is there", 40) { cloths(now(t.id).game!!)[0].rows.size == 1 }
        assertEquals(listOf("house"), cloths(their(t.id).game!!)[0].rows.map { it.word })
    }

    /** The same guess from both in the same moment: one row; whoever was second reads who tried it, and loses nothing. */
    @Test fun theSameGuessInTheSameMoment() {
        val t = game()
        type("house")
        runBlocking { other.e.net().play(t.id, action("guess") { put("cloth", 0); put("word", "house") }) }
        assumeFalse("by chance it was the word itself: nothing is left to guess", cloths(their(t.id).game!!)[0].rows.single().whole)
        press("Send the guess") // this phone may know of their row already, or not yet
        until("their row") { cloths(now(t.id).game!!)[0].rows.size == 1 }
        rule.waitForIdle()
        assertTrue("said why: ${rule.words()}", "Contact tried HOUSE here already" in rule.words() || "This word was tried here already." in rule.words())
        assertTrue("the letters are still there: ${loom()}", loom().endsWith("You are typing: H O U S E."))
        assertEquals(1, cloths(their(t.id).game!!)[0].rows.size)
    }

    // ---- people come and go

    /** The other one's page is closed: their letters go at once; they are back when the page is opened again. */
    @Test fun lettersOfSomebodyWhoClosesTheTableGo() {
        val t = game()
        runBlocking { other.e.net().tell(t.id, "draft", Draft(0, "sho").number) }
        until("theirs") { cloth(1).endsWith("Contact is typing") }
        other.e.net().at("")
        until("gone") { "typing" !in cloth(1) }
    }

    @Test fun theOtherOneLeavesAndThisPersonHasWon() {
        val t = game()
        runBlocking { other.e.net().play(t.id, action("guess") { put("cloth", 0); put("word", "house") }); other.e.net().leaveRoom(t.id) }
        rule.see("You won")
        assertEquals("done", now(t.id).status)
    }

    /** One stops: the other hears it at the table and goes on; the words stay hidden from whoever has stopped until the end. */
    @Test fun oneStopsTheOtherGoesOn() {
        val t = game()
        runBlocking { other.e.net().play(t.id, action("stop")) }
        rule.see("Contact has stopped. You play on.")
        assertFalse("nothing is told to them", their(t.id).game!!.objs("cloths").any { it.str("answer").isNotEmpty() })
        type("house"); press("Send the guess")
        until("I play on") { cloths(now(t.id).game!!)[0].rows.size == 1 }
        rule.tap("Stop looking for the words"); rule.tap("Stop")
        until("the end") { now(t.id).status == "done" }
        rule.see("Left open")
    }

    /** An app that does not know four words sits down: the lobby says what will be played, and it is one word. */
    @Test fun withAnOlderAppItIsOneWord() {
        val t = rule.work { app.graph.tables.create("words") }
        rule.work { other.e.net().joinRoom(t.id, t.secret, four = false) }
        go(Page.Game(t.id))
        rule.see("The app of Contact is older and does not know four words. You play for one word.")
        rule.shot("four-old-app")
        rule.tap("Start the game"); rule.tap("Start without waiting")
        until("one word") { now(t.id).status == "playing" }
        assertEquals("words", now(t.id).plays)
        rule.see("Send the guess")
        assertTrue("today's board: ${rule.words()}", described("on the loom").isEmpty())
    }

    // ---- one guesses after the other

    /** A whole game in turns: only whoever has the turn guesses, the other sees each letter on the loom; the words have more than one length, and somebody else begins each. */
    @Test fun aWholeGameInTurns() {
        val t = game(turns = true); val sizes = sizesOf(t.game!!)
        assertTrue("$sizes", sizes.toSet().size > 1); assertEquals(9, t.game!!.int("tries"))
        val began = ArrayList<Int>(); var n = 0; var before = -1; var at = -1; var seen = false
        while (now(t.id).status == "playing" && n < 40) {
            until("a word is open, or it is over") { now(t.id).status != "playing" || cloths(now(t.id).game!!).any { it.open } }
            val g = now(t.id).game!!; if (now(t.id).status != "playing") break
            val k = g.int("at"); val turn = g.int("turn"); val rev = now(t.id).rev; val word = fit(now(t.id), k, n + 1)
            assertEquals(sizes[k], word.length)
            if (k != at) began += turn else assertTrue("one after the other", turn != before)
            at = k; before = turn
            if (turn == 0) { type(word); press("Send the guess") }
            else {
                if (!seen) {
                    press("Q"); rule.see("Contact is guessing"); assertFalse(loom(), "You are typing" in loom())
                    runBlocking { other.e.net().tell(t.id, "draft", Draft(k, word.take(3)).digits(6)) }
                    until("their letters on the loom") { "Contact is typing: ${word.take(3).uppercase().toList().joinToString(" ")}." in loom() }
                    rule.shot("turns-waiting"); seen = true
                }
                runBlocking { other.e.net().play(t.id, action("guess") { put("cloth", k); put("word", word) }) }
            }
            until("the row is there") { now(t.id).rev > rev }; n++
        }
        until("the end") { now(t.id).status == "done" }
        assertTrue("seen while waiting", seen)
        assertTrue("somebody else begins each word: $began", began.zipWithNext().all { (a, b) -> a != b })
        rule.see("Play again")
    }

    /** With a time limit and nobody who types: turns pass, no row is used, nothing is written; then the table rests, and a touch brings it back. What was begun is still there. */
    @Test fun theTimeRunsOutAndTheLettersWait() {
        quick(); val t = game(clock = 15, turns = true)
        until("my turn") { now(t.id).myTurn() }
        type("s")
        until("it has passed on") { !now(t.id).myTurn() }
        assertFalse("not seen now: ${loom()}", "You are typing" in loom())
        until("and nobody plays: it rests", 60) { now(t.id).resting }
        rule.shot("turns-rests")
        assertTrue("no word that nobody typed", cloths(now(t.id).game!!).all { it.rows.isEmpty() })
        rule.onNodeWithTag("table-board").performTouchInput { click(androidx.compose.ui.geometry.Offset(5f, 5f)) }
        until("a touch brings it back") { !now(t.id).resting }
        until("my turn again", 40) { now(t.id).myTurn() && "You are typing: S." in loom() }
        assertTrue("still nothing", cloths(now(t.id).game!!).all { it.rows.isEmpty() })
    }

    // ---- the clock

    /** With a timer: whoever lets it run out has nothing written for them, however often, and the page says that it ran out. */
    @Test fun theClockWritesNothingForAnybody() {
        quick()
        val t = game(clock = 10)
        until("the time has run out", 40) { now(t.id).seats.orEmpty().any { it.played > 0 } }
        rule.shot("four-clock")
        until("and again, until the table rests", 40) { now(t.id).resting }
        assertTrue("nobody has written a word", cloths(now(t.id).game!!).all { it.rows.isEmpty() })
        assertTrue("still running", now(t.id).status == "playing")
    }

    /** The service again with short seconds. */
    private fun quick() {
        relay.down()
        val f = File(relay.dir, "config.json")
        val o = Json.parseToJsonElement(f.readText()).jsonObject
        f.writeText(JsonObject(o + ("vars" to JsonObject(listOf("CLOCK_SECOND_MS" to "150", "CLOCK_ALLOWANCE_MS" to "300", "CLOCK_GRACE_MS" to "300", "COUNT_IN_MS" to "500", "OPENING_MS" to "900").associate { it.first to JsonPrimitive(it.second) }))).toString())
        relay.up(); e.kick(); other.e.kick(); runBlocking { app.phone.online(); other.online() }
    }
}

/** The everyday words that the service hides, of [n] letters. */
internal fun everyday(n: Int): List<String> = known.getOrPut(n) {
    val text = File(System.getProperty("relay.server")!!).parentFile!!.resolve("src/games/wordlist.ts").readText()
    Regex("""words: "([a-z]+)"""").findAll(text).toList()[n - 4].groupValues[1].chunked(n)
}
private val known = HashMap<Int, List<String>>()
