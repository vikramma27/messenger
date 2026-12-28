package app.relay

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Event
import app.relay.core.MessageKind
import app.relay.core.Phone
import app.relay.core.mono
import app.relay.core.Room
import app.relay.core.Seat
import app.relay.core.Relay
import app.relay.core.SHORT_OPENING
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.games.Tables
import app.relay.games.action
import app.relay.games.flag
import app.relay.games.int
import app.relay.games.myTurn
import app.relay.games.obj
import app.relay.games.objs
import app.relay.games.str
import app.relay.ui.Page
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The games on screen, with the real server as referee: every move is made by touching what a player sees. */
@RunWith(RobolectricTestRunner::class)
open class GamesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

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
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun table() = app.graph.tables.rooms.value.values.maxByOrNull { it.rev } ?: throw AssertionError("no table yet")

    // Waiting must keep the main thread turning, or an answer that has arrived is never taken: hence waitForIdle in every condition.

    /** Touches the first of these that can be touched now. "=" in front: the whole text must be the same. */
    private fun touch(vararg names: String): String? {
        for (n in names) {
            val m = (if (n[0] == '=') hasText(n.drop(1)) else hasText(n, substring = true) or hasContentDescription(n, substring = true)) and
                SemanticsMatcher("can be tapped") { it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.Disabled) == null }
            val all = rule.onAllNodes(m)
            if (all.fetchSemanticsNodes(false).isEmpty()) continue
            all.onFirst().performSemanticsAction(SemanticsActions.OnClick)
            rule.waitForIdle()
            return n
        }
        return null
    }

    private fun play(kind: String, moves: Int, vararg names: String, look: String = "") {
        go(Page.NewGame(kind))
        rule.tap("Play against the app")
        rule.see("Start the game")
        rule.shot("game-$kind-table$look")
        val id = table().id
        rule.tap("Start the game")
        fun now() = app.graph.tables.rooms.value.getValue(id)
        try { rule.waitUntil(20_000) { rule.waitForIdle(); now().status == "playing" } } catch (x: Throwable) { throw AssertionError("$kind does not start: ${now()}. There is: ${rule.words()}", x) }
        val done = ArrayList<String>()
        val end = System.currentTimeMillis() + 90_000
        while (done.size < moves && now().status == "playing") {
            check(System.currentTimeMillis() < end) { "$kind stands still after $done; my turn: ${now().myTurn()}. There is: ${rule.words()}" }
            val rev = now().rev
            val what = touch(*names)
            if (what == null) { Thread.sleep(50); rule.waitForIdle(); continue }
            done += what
            runCatching { rule.waitUntil(5_000) { rule.waitForIdle(); now().rev > rev } } // choosing a colour first does not change the table yet
        }
        rule.shot("game-$kind$look")
        println("PLAYED $kind: $done")
        assertTrue("$kind: only $done", done.size >= moves || now().status == "done")
        // The app's own players may still be moving: phone and service must come to the same table, not be there at once.
        var there = -1L
        try { rule.waitUntil(20_000) { rule.waitForIdle(); there = runBlocking { e.net().room(id) }.rev.toLong(); now().rev.toLong() == there } }
        catch (x: Throwable) { throw AssertionError("$kind: the phone is at ${now().rev}, the service at $there", x) }
    }

    @Test fun homewardAgainstTheApp() = play("ludo", 12, "Move here", "Roll")
    /** Nobody has to draw or to pass: only cards are touched, and the match goes on all the same. */
    @Test fun shadesAgainstTheApp() = play("vannam", 8, "=Blue", "=Yellow", "=Green", "=Red", "can be played", "can be given")

    /** The same tables in the dark theme, at the size and sharpness of the pictures on the website. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun homewardAtNight() { dark(); play("ludo", 12, "Move here", "Roll", look = "-dark") }
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun shadesAtNight() { dark(); play("vannam", 6, "=Blue", "=Yellow", "=Green", "=Red", "can be played", "can be given", look = "-dark") }
    private fun dark() { runBlocking { e.save { it.copy(theme = Theme.DARK) } }; rule.waitForIdle() }


    // ---- the hidden word and the beads: their boards are one drawing, so moves are made with the keys and with what a screen reader offers

    private fun key(name: String) {
        val m = SemanticsMatcher("key $name") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == name || it.startsWith("$name, ") } && n.config.getOrNull(SemanticsActions.OnClick) != null }
        rule.onAllNodes(m).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }
    private fun word(w: String) { w.uppercase().forEach { key("$it") }; key("Send the guess") }
    private fun offers() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes(false).flatMap { it.config[SemanticsActions.CustomActions] }
    /** Does the first thing the board offers that begins like this. */
    private fun offer(vararg starts: String): String? {
        val a = starts.firstNotNullOfOrNull { s -> offers().firstOrNull { it.label.startsWith(s) } } ?: return null
        rule.runOnUiThread { a.action() }
        rule.waitForIdle()
        return a.label
    }
    /** A move that must be made: the board may not offer it yet (it is still busy right after the start), so this waits for the offer instead of doing nothing. */
    private fun play(vararg starts: String) {
        until("the board offers ${starts.first()}") { starts.any { s -> offers().any { it.label.startsWith(s) } } }
        offer(*starts)
    }
    private fun until(what: String, seconds: Int = 20, ok: () -> Boolean) = try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what: ${table()}. There is: ${rule.words()}", x) }
    private fun rows(seat: Int = 0) = table().game!!.objs("players")[seat].objs("rows")

    @Test fun theHiddenWordAlone() {
        go(Page.NewGame("words"))
        rule.shot("words-new")
        rule.tap("Play alone")
        rule.see("Four words in a row"); rule.tap("Four words in a row")
        until("one word is chosen") { table().four == false }
        rule.see("The others do not see your hints")
        assertFalse("hints are off when the app is new", e.settings.value.gameHints)
        rule.shot("words-table")
        rule.tap("Start the game")
        until("start") { table().status == "playing" }
        word("zzzzz")
        rule.see("This word is not in the list. It costs no guess.")
        assertEquals(0, rows().size)
        repeat(5) { key("Delete the last letter") }
        word("stone"); until("first guess") { rows().size == 1 }
        assertFalse("no hint unless asked for", rule.words().let { "Lamp" in it || "still fit" in it })
        rule.shot("words-plain")
        rule.tap("More"); rule.tap("Turn hints on")
        word("crate"); until("second guess") { rows().size == 2 || table().status == "done" }
        if (table().game!!.flag("lamp")) {
            rule.see("still fit")
            rule.tap("Lamp"); rule.see("It costs one guess"); rule.tap("Light the lamp")
            until("lamp") { rows().size == 3 }
        }
        rule.shot("words-lamp")
        for (w in listOf("bumpy", "light", "whack", "fudge", "vinyl")) {
            if (table().status == "done") break
            val n = rows().size
            word(w); until(w) { rows().size == n + 1 || table().status == "done" }
            if (rows().size == 6) rule.shot("words-six")
        }
        if (table().status != "done") { rule.tap("Give up"); rule.tap("Give up") }
        until("end") { table().status == "done" }
        rule.see("Play again")
        assertEquals(5, table().game!!.str("answer").length)
        rule.shot("words-end")
        rule.tap("Play again"); rule.see("Start the game")
    }

    /** Two phones at once: each sees the other's colours and not the letters, and the one who is late sees the time. */
    @Test fun aFriendGuessesTheSameWord() {
        rule.work { app.graph.tables.keepClock("words", 0) } // without a timer; half a minute is chosen beforehand
        go(Page.NewGame("words", other.id))
        rule.tap("Open a table")
        rule.see("The others do not see your hints")
        val t = table()
        runBlocking { other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact")
        val rev = table().rev
        rule.tap("Hints")
        until("hints") { e.settings.value.gameHints }
        assertEquals("nobody else hears of it", rev to false, table().rev to other.e.settings.value.gameHints)
        rule.tap("Hints")
        until("no hints") { !e.settings.value.gameHints }
        assertEquals("four words are the rule for two", true, table().four)
        rule.tap("Four words in a row") // the host chooses the game with one word
        until("one word") { table().four == false }
        rule.tap("Start the game"); rule.tap("Start without waiting")
        until("start") { table().status == "playing" }
        fun theirs(type: String, w: String = "") = runBlocking { other.e.net().play(t.id, action(type) { if (w.isNotEmpty()) put("word", w) }) }
        theirs("guess", "light")
        word("stone")
        until("both") { rows(0).size == 1 && rows(1).size == 1 }
        assertTrue("the other's word is sent along", rows(1).single().let { it.str("word").isEmpty() && it.str("marks").length == 5 })
        assertTrue(offers().toString(), rule.words().contains("Contact"))
        assertEquals(0, table().timeLeft)
        theirs("stop")
        assertEquals("without a timer nobody is hurried", 0 to 0L, table().clock to table().timeLeft)
        rule.shot("words-two")
        rule.tap("Give up"); rule.tap("Give up")
        until("end") { table().status == "done" }
        rule.see("You stopped here"); rule.see("The word was") // both gave up: the page says where you stopped and shows the word
        assertEquals("light", rows(1).single().str("word"))
        rule.shot("words-two-end")
    }

    private fun beads(look: String = "", hints: Boolean = false, plain: Boolean = false) {
        go(Page.NewGame("beads"))
        rule.tap("Play against the app")
        rule.tap("Pull a bead")
        until("plain rules") { table().twist == false }
        if (!plain) { rule.tap("Pull a bead"); until("with the twist") { table().twist == true } }
        if (hints) { rule.tap("Hints"); until("hints") { e.settings.value.gameHints } }
        rule.shot("beads-table$look")
        rule.tap("Start the game")
        until("start") { table().status == "playing" }
        var pulled = false; var warned = false; var n = 0
        while (table().status == "playing" && n < 45) {
            until("my turn") { table().status == "done" || table().myTurn() && offers().any { it.label.startsWith("Drop on thread") } }
            if (table().status == "done") break
            val rev = table().rev
            if (offers().any { "finish four" in it.label }) warned = true
            // The service always says which drop is risky; only this phone's switch decides whether it is shown, also in the plain rules.
            val risky = table().game!!.objs("legal").any { it.str("type") == "drop" && it.flag("risk") }
            assertEquals("hints $hints, risky $risky", hints && risky, offers().any { it.label.startsWith("Drop on thread") && "finish four" in it.label })
            if (!pulled && n > 3) pulled = offer("Pull your bead") != null
            if (rev == table().rev) offer(*listOf(3, 5, 2, 6, 4, 1, 7).drop(n % 3).map { "Drop on thread $it," }.toTypedArray(), "Drop on thread")
            until("the move") { table().rev > rev }
            if (++n == 6) rule.shot("beads-middle$look")
        }
        println("PLAYED beads: $n moves, pulled $pulled, warned $warned, ${table().game?.obj("result")}")
        if (!hints) assertFalse("no hint unless asked for", warned)
        until("end") { table().status == "done" }
        rule.see("Play again")
        rule.shot("beads-end$look")
        rule.tap("Play again")
        rule.see("Start the game")
        assertEquals("the other one begins the next round", 1, table().you)
    }
    @Test fun beadsAgainstTheApp() = beads()
    @Test fun beadsPlainRulesWithHints() = beads("-plain", hints = true, plain = true)
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun beadsAtNight() { dark(); beads("-dark", hints = true) }
    /** A whole game of Rosewood, my shots with what a screen reader offers, to the end and to the next round. */
    private fun rosewood(look: String = "") {
        timers("BOT_DELAY_MS" to "1", "CLOCK_ALLOWANCE_MS" to "0") // the service does not wait until the shot was seen
        go(Page.NewGame("carrom"))
        rule.shot("rosewood-new$look")
        rule.tap("Play against the app")
        rule.see("Start the game")
        rule.shot("rosewood-table$look")
        rule.tap("Start the game")
        until("start") { table().status == "playing" }
        var n = 0
        var steps = 0
        while (table().status == "playing" && n < 90) {
            until("my turn", 40) { table().status == "done" || table().myTurn() && offers().any { it.label.startsWith("Further to") } }
            if (table().status == "done") break
            val rev = table().rev
            // Every third shot is one of the finger. Where no coin can be reached from here, the striker goes on along its line, and back from the end of it.
            if (n % 3 == 1) {
                val s = rule.onNode(hasTestTag("striker")).fetchSemanticsNode().boundsInRoot.center.x - rule.onNode(hasTestTag("rosewood")).fetchSemanticsNode().boundsInRoot.left
                rule.onNode(hasTestTag("rosewood")).performTouchInput { down(Offset(s, height * 0.807f)); for (m in 1..4) moveBy(Offset(4f * density, 20f * density)); up() }
            }
            else if (offer("Shoot at a pale coin", "Shoot at the queen", "Shoot at") == null) { offer(if (steps++ / 20 % 2 == 0) "Further to the right" else "Further to the left"); continue }
            until("the shot") { table().rev > rev }
            if (++n == 5) rule.shot("rosewood-middle$look")
        }
        println("PLAYED rosewood: $n shots of mine, ${table().game?.obj("result")}")
        until("end", 60) { table().status == "done" }
        rule.see("Play again")
        rule.shot("rosewood-end$look")
        rule.tap("Play again")
        rule.see("Start the game")
        assertEquals("the other one begins the next round", 1, table().you)
    }
    @Test fun rosewoodAgainstTheApp() = rosewood()
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun rosewoodAtNight() { dark(); rosewood("-dark") }

    /** Two phones at one board: each sees where the other aims; without a connection nothing can be shot, and back again it can. */
    @Test fun rosewoodOnTwoPhones() {
        val t = liveTable("carrom")
        val heard = java.util.concurrent.CopyOnWriteArrayList<Event.Signal>()
        val listen = Thread { runBlocking { kotlinx.coroutines.withTimeoutOrNull(60_000) { other.e.events.collect { if (it is Event.Signal) heard += it } } } }.apply { isDaemon = true; start() }
        Thread.sleep(200)
        app.graph.tables.tell(t.id, "flick", 31_000)
        rule.waitUntil(5_000) { heard.isNotEmpty() }
        assertEquals(Event.Signal(t.id, 0, "flick", 31_000), heard.first())
        runBlocking { other.e.net().tell(t.id, "flick", 20_000) }
        until("Contact's aim") { app.graph.tables.live.value[t.id]?.get(1)?.let { it.what == "flick" && it.value == 20_000 } == true }
        listen.interrupt()
        until("my turn") { offers().any { it.label.startsWith("Shoot at") } }
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        until("nothing is offered") { offers().none { it.label.startsWith("Shoot at") } }
        relay.up(); e.kick()
        play("Shoot at")
        until("Contact sees the shot") { runBlocking { other.e.net().room(t.id) }.events.orEmpty().any { it.type == "shot" } }
    }

    /** 245: the chat of the invitation opens on top of the game, and what is written there arrives. */
    @Test fun theChatOpensInsideAGame() {
        go(Page.NewGame("words", other.id))
        rule.tap("Open a table")
        rule.see("The others do not see your hints")
        rule.tap("Open chat")
        rule.write("Message", "Your turn soon")
        rule.tap("Send")
        until("it arrives while the table stays open") { other.text(e.me.value!!.id).any { it.body == "Your turn soon" } }
        assertEquals("lobby", table().status)
    }
    @Test fun allGamesOnTheirPage() { rule.tap("Play"); rule.see("Hushword"); rule.see("Beadfall"); rule.shot("play") }

    /** A friend takes a seat, the connection breaks in the middle, and both go on with the same table. */
    @Test fun aFriendJoinsAndTheTableSurvivesABreak() {
        go(Page.NewGame("ludo", other.id))
        rule.tap("Open a table")
        rule.see("Waiting for someone to join")
        rule.see("3 open seats"); rule.shot("lobby-seats") // one row for all of them, not the same row three times
        assertEquals(1, rule.onAllNodes(hasText("Waiting for someone to join")).fetchSemanticsNodes().size)
        val t = table()
        runBlocking { until("invitation") { other.text(e.me.value!!.id).isNotEmpty() || other.e.dao.latest(e.me.value!!.id, 10).isNotEmpty() }; other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact"); rule.see("2 open seats")
        rule.tap("Start the game"); rule.tap("Start without waiting")
        rule.waitUntil(20_000) { rule.waitForIdle(); table().status == "playing" }
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        rule.shot("game-offline")
        relay.up()
        e.kick()
        rule.gone("Offline. The game goes on when you are back.", 40)
        assertEquals(runBlocking { other.e.net().room(t.id) }.rev, table().rev)
        assertEquals("playing", table().status)
    }

    // ---- the turn timer

    /** The service with short timers: [v] are its settings (tests only), the rest stays as it was. */
    private fun timers(vararg v: Pair<String, String>) {
        relay.down()
        val f = File(relay.dir, "config.json")
        val o = Json.parseToJsonElement(f.readText()).jsonObject
        f.writeText(JsonObject(o + ("vars" to JsonObject((SHORT_OPENING + v).mapValues { JsonPrimitive(it.value) }))).toString())
        relay.up(); e.kick(); other.e.kick()
    }
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes(false).isNotEmpty()
    /** Where the board begins: it must never move while a game runs. */
    private fun boardTop() = rule.onAllNodes(hasTestTag("table-board")).fetchSemanticsNodes(false).single().boundsInRoot.top

    /** Off unless the host switches it on: the lobby, the invitation and the rules say so; the choice is kept on this phone. */
    @Test fun theTurnTimerIsOffUntilTheHostSwitchesItOn() {
        go(Page.NewGame("beads", other.id))
        rule.tap("Open a table")
        rule.see("No timer")
        rule.see("Nobody is hurried and the app never plays for anyone.")
        val t = table()
        assertEquals(0, t.clock)
        until("the invitation says it") { runBlocking { e.dao.latest(other.id, 10) }.any { it.message.kind == MessageKind.GAME && t.id in it.message.extra && "\"clock\":0" in it.message.extra } }
        runBlocking { other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact")
        rule.tap("Turn timer")
        until("on") { table().clock == 30 }
        assertEquals("the guest sees it", 30, runBlocking { other.e.net().room(t.id) }.clock)
        rule.tap("15 s")
        until("15") { table().clock == 15 }
        rule.see("15 seconds a turn")
        rule.see("When the time is up, the app makes a simple move for that person")
        until("kept for the next table") { runBlocking { app.graph.tables.lastClock() } == 15 } // written once the service has said yes
        rule.shot("lobby-timer")
        other.e.net().at(t.id)
        until("both are at the table") { table().here == listOf(0, 1) }
        rule.tap("Start the game")
        until("start") { table().status == "playing" && table().myTurn() }
        rule.see("Your turn, 15 seconds.") // the clock on the stage
        val top = boardTop()
        play("Drop on thread 4,", "Drop on thread")
        until("Contact's turn") { !table().myTurn() }
        rule.see("Contact's turn, 15 seconds.")
        assertEquals("the board does not move when the turn passes", top, boardTop(), 0.5f)
        rule.shot("game-timer")
        rule.tap("More"); rule.tap("Rules")
        rule.see("15 seconds a turn. When the time is up")
    }

    /** A guest who looks at the lobby sees the host's change at once. */
    @Test fun theGuestSeesTheTimerChangeAtOnce() {
        val t = runBlocking { other.e.net().createRoom("ludo") }
        go(Page.Game(t.id, t.secret))
        // the first test of a run starts slowly; if it never comes, the message says what this phone knew
        try { rule.see("Waiting for the host to start.", 60) } catch (x: AssertionError) {
            throw AssertionError("${x.message}\nonline=${e.online.value} open=${e.open.value} tables=${app.graph.tables.rooms.value.keys} closed=${app.graph.tables.closed.value.keys} joined=${runCatching { runBlocking { e.net().room(t.id) }.you }.getOrElse { it.toString() }}", x)
        }
        rule.see("No timer")
        runBlocking { other.e.net().setClock(t.id, 60) }
        rule.see("60 seconds a turn")
        runBlocking { other.e.net().setClock(t.id, 0) }
        rule.see("No timer")
    }

    /** A quick finger: "10 s" and "Start the game" came while the choice before was still on its way, and were lost without a word. */
    @Test fun noChoiceBeforeTheStartIsLost() {
        go(Page.NewGame("beads"))
        rule.tap("Play against the app")
        rule.tap("Turn timer"); rule.tap("60 s"); rule.tap("10 s"); rule.tap("Start the game")
        until("it runs") { table().status == "playing" }
        assertEquals("the last tap counts", 10, table().clock)
    }

    /** Alone against the computer the timer counts down as well; the time is up: the app makes one move and says so. */
    @Test fun theTimerRunsAgainstTheComputer() {
        go(Page.NewGame("beads"))
        rule.tap("Play against the app")
        rule.tap("Turn timer")
        until("on") { table().clock == 30 }
        rule.tap("10 s")
        until("10") { table().clock == 10 }
        rule.see("Computer players have no timer.")
        rule.tap("Start the game")
        until("my turn") { table().status == "playing" && table().myTurn() }
        rule.see("Your turn, 10 seconds.")
        rule.shot("game-timer-alone")
        rule.see("5 seconds left.")
        rule.shot("game-timer-alone-close")
        until("the app played") { table().seats!![0].played == 1 }
        rule.see("The app played for you.")
        until("my turn again") { table().myTurn() && table().timeLeft > 0 }
        rule.see("Your turn, 10 seconds.")
    }

    /** With a timer, a person without a connection is not trapped: the table says so, and after a while the app plays for them. */
    @Test fun theAppPlaysForSomebodyWhoIsAway() {
        timers("CLOCK_SECOND_MS" to "200", "CLOCK_ALLOWANCE_MS" to "300", "CLOCK_GRACE_MS" to "300", "ABSENT_MS" to "1500")
        go(Page.NewGame("beads", other.id))
        rule.tap("Open a table")
        rule.tap("Turn timer")
        until("on") { table().clock == 30 }
        rule.see("Somebody without a connection gets their time when they are back.")
        val t = table()
        runBlocking { other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact")
        rule.tap("Start the game"); rule.tap("Start without waiting")
        until("start") { table().status == "playing" && table().myTurn() }
        other.e.wanted.value = false // Contact puts the phone away
        until("Contact is away") { !table().seats!![1].online }
        play("Drop on thread 4,", "Drop on thread")
        try { rule.waitUntil(30_000) { rule.waitForIdle(); "The app played for Contact" in rule.words() } }
        catch (x: Throwable) { throw AssertionError("nobody played for Contact: ${table()}. There is: ${rule.words()}", x) }
        rule.shot("game-played-for")
    }

    /** Without a timer nobody is hurried; after a long wait the others can nudge, and the host can let the app play that turn. */
    @Test fun withoutATimerTheTableCanNudgeAndLetTheAppPlay() {
        timers("NUDGE_AFTER_MS" to "1500")
        go(Page.NewGame("beads", other.id))
        rule.tap("Open a table")
        until("the table") { app.graph.tables.rooms.value.isNotEmpty() } // the service has just started again
        val t = table()
        runBlocking { other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact")
        rule.tap("Start the game"); rule.tap("Start without waiting")
        until("start") { table().status == "playing" && table().myTurn() }
        assertFalse("no clock without a timer", rule.words().contains(" seconds."))
        val top = boardTop()
        play("Drop on thread 4,", "Drop on thread")
        until("Contact's turn") { !table().myTurn() }
        rule.see("The table has waited a whole day.")
        rule.shot("game-waited")
        assertTrue("the line above the board is read to its end", rule.uncut("The table has waited a whole day."))
        rule.tap("Let the app play this turn")
        until("played for") { table().myTurn() }
        rule.see("The app played for Contact.")
        assertEquals("the board does not move", top, boardTop(), 0.5f)
        until("Contact may nudge") { runBlocking { other.e.net().room(t.id) }.canNudge }
        runBlocking { other.e.net().roomOp(t.id, "nudge") }
        rule.see("The others nudged you.")
        assertEquals(1, table().nudged)
    }

    // ---- playing live: two engines against the real service

    /** A table with Contact seated and started; this phone is on its page. */
    private fun liveTable(kind: String = "beads", clock: Int = 0, contactHere: Boolean = true, over: Boolean = true): Room {
        go(Page.NewGame(kind, other.id))
        rule.tap("Open a table")
        until("the table") { app.graph.tables.rooms.value.isNotEmpty() }
        val t = table()
        runBlocking { other.e.net().joinRoom(t.id, t.secret); if (clock > 0) app.graph.tables.clock(t.id, clock) }
        if (contactHere) other.e.net().at(t.id)
        // the first test of a run starts slowly
        until("who is at the table", 60) { table().here == if (contactHere) listOf(0, 1) else listOf(0) }
        rule.tap("Start the game")
        if (!contactHere) rule.tap("Start without waiting")
        until("start") { table().status == "playing" }
        if (over) until("the opening is over") { table().let { it.startsIn <= 0 || mono() > it.starts + 300 } }
        return table()
    }

    /** An answer of the service that was overtaken by its own news does not take the news back: who is at the table changes without a new revision. */
    @Test fun aLateAnswerDoesNotSendAnybodyAway() {
        liveTable()
        val tables = app.graph.tables
        val both = table()
        assertEquals(listOf(0, 1), both.here)
        val alone = both.copy(here = listOf(0))
        val asked = mono()
        Thread.sleep(20)
        tables.keep(both, null)
        tables.keep(alone, asked)
        assertEquals("the answer about this table was older than the news", listOf(0, 1), table().here)
        tables.take(listOf(alone), asked)
        assertEquals("the list was older than the news", listOf(0, 1), table().here)
        // a question asked after the news has the newer answer, and news always counts
        Thread.sleep(20)
        tables.take(listOf(alone), mono())
        assertEquals("the list is newer", listOf(0), table().here)
        tables.keep(both, null)
        Thread.sleep(20)
        tables.keep(alone, mono())
        assertEquals("the answer is newer", listOf(0), table().here)
        tables.keep(both, null)
        tables.keep(alone, null)
        assertEquals("news after news", listOf(0), table().here)
    }

    /** Who is at the table, signals both ways (small numbers only), and a move on the other phone within a second. */
    @Test fun twoPhonesPlayLive() {
        val t = liveTable()
        val heard = java.util.concurrent.CopyOnWriteArrayList<Event.Signal>()
        val listen = Thread { runBlocking { kotlinx.coroutines.withTimeoutOrNull(60_000) { other.e.events.collect { if (it is Event.Signal) heard += it } } } }.apply { isDaemon = true; start() }
        Thread.sleep(200)
        until("the table knows Contact is here") { table().here == listOf(0, 1) }
        app.graph.tables.tell(t.id, "aim", 3)
        rule.waitUntil(5_000) { heard.isNotEmpty() }
        assertEquals("only the seat, the kind and one number", Event.Signal(t.id, 0, "aim", 3), heard.single())
        runBlocking { other.e.net().tell(t.id, "aim", 5) }
        until("Contact's aim") { app.graph.tables.live.value[t.id]?.get(1)?.let { it.what == "aim" && it.value == 5 } == true }
        // the time from Contact's move to this phone's table
        play("Drop on thread 4,", "Drop on thread")
        until("Contact's turn") { !table().myTurn() }
        val before = table().rev
        val sent = System.nanoTime()
        runBlocking { other.e.net().play(t.id, action("drop") { put("col", 2) }) }
        rule.waitUntil(5_000) { rule.waitForIdle(); table().rev > before }
        val ms = (System.nanoTime() - sent) / 1_000_000
        println("from one phone's move to the other phone's table: $ms ms")
        assertTrue("a move reaches the other phone within a second, took $ms ms", ms < 1000)
        other.e.net().at("") // Contact leaves the page
        until("Contact left the page") { table().here == listOf(0) }
        rule.see("Contact is not at the table.")
        rule.tap("Call back")
        until("Contact is called") { runBlocking { other.e.net().room(t.id) }.events.orEmpty().any { it.type == "call" } }
        listen.interrupt()
    }

    /** Against the computer nobody is away and nobody nudges: no empty strip stands above the board. */
    @Test fun noEmptyStripAboveTheBoard() {
        go(Page.NewGame("beads")); rule.tap("Play against the app"); rule.see("Start the game"); rule.tap("Start the game")
        until("my turn") { table().status == "playing" && table().myTurn() }; rule.waitForIdle()
        val bar = rule.onNode(hasTestTag("table-board")).fetchSemanticsNode().boundsInRoot.top / rule.density.density
        assertTrue("the table begins under the title: $bar", bar < 100f)
        rule.shot("game-no-strip")
    }

    /** News about somebody stands in the bar, where there is room for it: the board stays where it is when they go and when they come. */
    @Test fun theBoardNeverMovesForNews() {
        val t = liveTable()
        rule.gone("Start the game"); rule.waitForIdle()
        val top = boardTop()
        other.e.net().at("")
        until("Contact left the page") { table().here == listOf(0) }
        rule.see("Contact is not at the table."); rule.waitForIdle(); rule.shot("game-news")
        assertEquals("the board stays where it is", top, boardTop(), 0.5f)
        assertTrue("the news is read to its end", rule.uncut("Contact is not at the table."))
        other.e.net().at(t.id)
        until("Contact is back") { table().here == listOf(0, 1) }
        rule.gone("Contact is not at the table."); rule.waitForIdle()
        assertEquals("and when they are back", top, boardTop(), 0.5f)
    }

    /** With a timer and both at the table: a common count-in; the time of the first turn starts after it. */
    @Test fun aCountInWhenBothAreAtTheTable() {
        timers("OPENING_MS" to "5000")
        val t = liveTable(clock = 30, over = false)
        assertTrue("a count-in: ${t.startsIn}", t.startsIn in 1..5000)
        assertEquals("the opening of all", 5000L, t.opens)
        rule.see("Get ready: the game begins in")
        assertTrue("the first turn's time starts after it", t.timeLeft > 30_000)
        rule.gone("Get ready: the game begins in", 10)
    }

    /** A move made while the connection is gone is neither lost nor made twice: it goes when the connection is back. */
    @Test fun aMoveDuringALostConnection() {
        val t = liveTable()
        until("my turn") { table().myTurn() }
        val rev = table().rev
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        val move = kotlinx.coroutines.CompletableDeferred<Unit>()
        rule.runOnUiThread { app.graph.scope.launch { runCatching { app.graph.tables.act(t.id, action("drop") { put("col", 3) }) }; move.complete(Unit) } }
        until("the move waits") { app.graph.tables.pending.value.containsKey(t.id) }
        relay.up(); e.kick()
        until("the move went") { move.isCompleted }
        val now = runBlocking { other.e.net().room(t.id) }
        assertEquals("exactly one move", rev + 1, now.rev)
        assertEquals(1, now.game!!.int("turn"))
        until("this phone has it") { table().rev == now.rev }
        assertFalse(app.graph.tables.pending.value.containsKey(t.id))
    }

    /** The app goes to the background (or the screen goes off): within seconds the others see this person is not at the table. */
    @Test fun leavingTheAppEndsBeingAtTheTable() {
        val t = liveTable()
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        val start = System.nanoTime()
        try {
            // the app's own clock moves on (the process says it is stopped after 0.7 s); the service is asked for real
            while (runBlocking { other.e.net().room(t.id) }.here != listOf(1)) {
                check(System.nanoTime() - start < 20_000_000_000L) { "Contact still sees this person at the table" }
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
                Thread.sleep(50)
            }
        } finally { rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED) }
        val ms = (System.nanoTime() - start) / 1_000_000
        println("from the background to the others knowing: $ms ms")
        assertTrue("within seconds: $ms ms", ms < 5000)
        until("back at the table") { runBlocking { other.e.net().room(t.id) }.here == listOf(0, 1) }
    }

    private fun notes() = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).allNotifications
    private fun titled(s: String) = notes().filter { it.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() == s }

    /** A nudge and a call back are each heard once, on the games channel, and open the table. */
    @Test fun aNudgeAndACallBackAreHeardOnce() {
        timers("NUDGE_AFTER_MS" to "1500")
        val t = liveTable(contactHere = false)
        until("my turn") { table().myTurn() }
        rule.runOnUiThread { rule.activity.nav!!.home() } // this person looks at something else
        rule.see("Chats")
        until("Contact may nudge") { runBlocking { other.e.net().room(t.id) }.canNudge }
        runBlocking { other.e.net().roomOp(t.id, "nudge") }
        until("the nudge is heard") { titled("The others are waiting for your move").isNotEmpty() }
        val n = titled("The others are waiting for your move").single()
        assertEquals("games", n.channelId)
        assertEquals("open:game/${t.id}", org.robolectric.Shadows.shadowOf(n.contentIntent).savedIntent.data.toString())
        app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        other.e.net().at(t.id) // the table changes again (Contact comes to it): the nudge is not said twice
        until("Contact here") { table().here == listOf(1) }
        rule.waitForIdle()
        assertTrue("heard once: ${notes().map { it.extras.getCharSequence(android.app.Notification.EXTRA_TITLE) }}", titled("The others are waiting for your move").isEmpty())
        runBlocking { other.e.net().roomOp(t.id, "call", 0) }
        until("the call back is heard") { titled("The others are waiting for you at the table").isNotEmpty() }
        val c = titled("The others are waiting for you at the table").single()
        assertEquals("open:game/${t.id}", org.robolectric.Shadows.shadowOf(c.contentIntent).savedIntent.data.toString())
        app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        other.e.net().at("")
        until("Contact gone") { table().here.isEmpty() }
        rule.waitForIdle()
        assertTrue("the call back is heard once", titled("The others are waiting for you at the table").isEmpty())
    }

    /**
     * The race behind a lobby that showed nothing (or "closed"): the list of tables was asked for, a table was joined and started
     * while the answer was on its way, and the older answer took it away again.
     */
    @Test fun aListAskedForBeforeATableWasJoinedDoesNotTakeItAway() {
        until("the list", 60) { app.graph.tables.fresh.value }
        val asked = mono()
        val stale = runBlocking { e.net().rooms().rooms }
        val t = runBlocking { other.e.net().createRoom("beads") }
        runBlocking { app.graph.tables.join(t.id, t.secret); other.e.net().roomOp(t.id, "start") }
        until("started here") { app.graph.tables.rooms.value[t.id]?.status == "playing" }
        rule.runOnUiThread { app.graph.tables.take(stale, asked) }
        assertTrue("the table stays", t.id in app.graph.tables.rooms.value)
        assertFalse("and is not said to be closed", t.id in app.graph.tables.closed.value)
    }

    /** Both let the time run out: the app plays for both, then the table waits; a touch, or opening the table again, is being back. */
    @Test fun theTableWaitsUntilSomebodyIsBack() {
        timers("CLOCK_SECOND_MS" to "50", "CLOCK_ALLOWANCE_MS" to "100", "CLOCK_GRACE_MS" to "100", "COUNT_IN_MS" to "0", "BOT_DELAY_MS" to "1")
        val t = liveTable(clock = 10)
        until("the table waits", 60) { table().resting }
        rule.see("The app plays for you. Touch the table to go on yourself.")
        rule.shot("game-resting")
        assertTrue("the line above the board is read to its end", rule.uncut("The app plays for you. Touch the table to go on yourself."))
        rule.onAllNodes(hasTestTag("table-board")).onFirst().performTouchInput { click() }
        until("back by a touch") { !table().seats!![0].auto && !table().resting }
        // away again; then this person leaves the table and opens it again: that is being back too
        until("waits again", 60) { table().resting }
        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.see("Chats")
        go(Page.Game(t.id, t.secret))
        until("back by opening the table") { !table().seats!![0].auto }
        assertTrue("Contact is still played for", runBlocking { other.e.net().room(t.id) }.seats!![1].auto)
    }

    // ---- games without a connection (F18)

    /** A table exists, the service goes away and the app starts anew: the table is still listed, with the time it is from. */
    @Test fun tablesAreKeptWithoutAConnection() {
        go(Page.NewGame("beads"))
        rule.tap("Play against the app")
        rule.see("Start the game")
        val id = table().id
        until("written down on the phone") { runBlocking { e.tx { kv("games/tables") } }?.decodeToString()?.contains(id) == true }
        relay.down()
        val anew = Tables(app.graph)
        rule.runOnUiThread { anew.start(e) }
        until("the table from the phone") { id in anew.rooms.value }
        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.tap("Play")
        rule.see("Not connected. As of")
        rule.see("Beadfall · Against the app")
        assertFalse("never \"no games\" when it is only unknown", rule.words().contains("Start a game with people you know"))
        rule.shot("play-offline")
        relay.up(); e.kick()
        rule.gone("Not connected. As of", 40)
    }

    // ---- short ways (F30)

    /** From a person to a table in two taps: Play, then the game. The invitation is in the chat. */
    @Test fun fromAPersonToATableInTwoTaps() {
        go(Page.Info(other.id))
        rule.tap("Play")
        rule.see("Play with Contact")
        rule.tap("Beadfall")
        rule.see("Waiting for someone to join")
        rule.see("No timer")
        val t = table()
        runBlocking { until("invitation") { other.e.dao.latest(e.me.value!!.id, 20).any { it.message.kind == MessageKind.GAME } } }
    }

    /** Somebody who is not the host asks for another round; the host decides. */
    @Test fun aGuestAsksForAnotherRound() {
        val t = runBlocking { other.e.net().createRoom("words") }
        go(Page.Game(t.id, t.secret))
        rule.see("Waiting for the host to start.")
        runBlocking { other.e.net().roomOp(t.id, "start") }
        until("start") { table().status == "playing" }
        runBlocking { other.e.net().play(t.id, action("stop")); e.net().play(t.id, action("stop")) }
        until("end") { table().status == "done" }
        rule.tap("Ask for another round")
        rule.see("You asked for another round. The host decides.")
        assertTrue("the host is told", runBlocking { other.e.net().room(t.id) }.seats!![1].again)
    }

    // ---- every way leads somewhere sensible

    @Test fun anInvitationToATableThatIsOver() {
        val t = runBlocking { other.e.net().createRoom("words").also { other.e.net().roomOp(it.id, "start") } }
        go(Page.Game(t.id, t.secret))
        rule.see("This game began without you.")
    }

    @Test fun anInvitationToAFullTable() {
        val t = runBlocking { other.e.net().createRoom("beads").also { other.e.net().roomOp(it.id, "addBot") } }
        go(Page.Game(t.id, t.secret))
        rule.see("All seats at this table are taken.")
    }

    @Test fun theHostLeavesAndAPersonLeavesAndReturns() {
        val t = runBlocking { other.e.net().createRoom("ludo") }
        go(Page.Game(t.id, t.secret))
        rule.see("Waiting for the host to start.")
        rule.see("2 of 4 seats are taken. The host can start now.") // it said "You can start now", and there was nothing to start with
        rule.tap("Leave table"); rule.tap("Leave")
        until("left") { t.id !in app.graph.tables.rooms.value }
        go(Page.Game(t.id, t.secret)) // the invitation again
        rule.see("Waiting for the host to start.")
        runBlocking { other.e.net().leaveRoom(t.id) }
        rule.see("Start the game") // the table is now this person's
        rule.see("At least 2 players are needed to start.")
    }

    @Config(qualifiers = "w892dp-h412dp-land")
    @Test fun theLobbyTurnedSideways() {
        go(Page.NewGame("ludo", other.id))
        rule.tap("Open a table")
        rule.see("Start the game")
        rule.see("No timer")
        rule.shot("lobby-land")
    }

    @Test fun aTableOfAnUnknownKind() {
        val me = e.me.value!!.id
        until("the list from the service") { app.graph.tables.fresh.value } // or it would take the made-up table away again
        e.events.tryEmit(Event.Table(Room("unknownroom1", "chess", "s", 0, "lobby", 1, listOf(Seat(me)), 0, 2, 4)))
        until("listed") { "unknownroom1" in app.graph.tables.rooms.value }
        go(Page.Game("unknownroom1"))
        rule.see("Unknown game")
        assertFalse("nothing to start", rule.words().contains("Start the game"))
    }
}
