package app.relay

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Event
import app.relay.core.MessageKind
import app.relay.core.Phone
import app.relay.core.Room
import app.relay.core.Seat
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.games.Tables
import app.relay.games.action
import app.relay.games.flag
import app.relay.games.myTurn
import app.relay.games.obj
import app.relay.games.objs
import app.relay.games.str
import app.relay.ui.Page
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.put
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
class GamesTest {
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
    private fun table() = app.graph.tables.rooms.value.values.maxBy { it.rev }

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
        val end = System.currentTimeMillis() + 60_000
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
    @Test fun shadesAgainstTheApp() = play("vannam", 8, "=Ink", "=Marigold", "=Leaf", "=Rose", "can be played", "can be given", "Pass", "Draw a card")

    /** The same tables in the dark theme, at the size and sharpness of the pictures on the website. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun homewardAtNight() { dark(); play("ludo", 12, "Move here", "Roll", look = "-dark") }
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun shadesAtNight() { dark(); play("vannam", 6, "=Ink", "=Marigold", "=Leaf", "=Rose", "can be played", "can be given", "Pass", "Draw a card", look = "-dark") }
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
    private fun until(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what: ${table()}. There is: ${rule.words()}", x) }
    private fun rows(seat: Int = 0) = table().game!!.objs("players")[seat].objs("rows")

    @Test fun theHiddenWordAlone() {
        go(Page.NewGame("words"))
        rule.shot("words-new")
        rule.tap("Play alone")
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
        rule.tap("Start the game")
        until("start") { table().status == "playing" }
        fun theirs(type: String, w: String = "") = runBlocking { other.e.net().play(t.id, action(type) { if (w.isNotEmpty()) put("word", w) }) }
        theirs("guess", "light")
        word("stone")
        until("both") { rows(0).size == 1 && rows(1).size == 1 }
        assertTrue("the other's word is sent along", rows(1).single().let { it.str("word").isEmpty() && it.str("marks").length == 5 })
        assertTrue(offers().toString(), rule.words().contains("Contact"))
        assertEquals(0, table().timeLeft)
        theirs("stop")
        until("the clock runs") { table().timeLeft > 0 }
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
    @Test fun allGamesOnTheirPage() { rule.tap("Play"); rule.see("Hushword"); rule.see("Beadfall"); rule.shot("play") }

    /** A friend takes a seat, the connection breaks in the middle, and both go on with the same table. */
    @Test fun aFriendJoinsAndTheTableSurvivesABreak() {
        go(Page.NewGame("ludo", other.id))
        rule.tap("Open a table")
        rule.see("Waiting for someone to join")
        val t = table()
        runBlocking { until("invitation") { other.text(e.me.value!!.id).isNotEmpty() || other.e.dao.latest(e.me.value!!.id, 10).isNotEmpty() }; other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact")
        rule.tap("Start the game")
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

    // ---- the time for a turn (F2)

    /** A table from a chat is calm: a day for a turn, said in words, in the lobby and in the rules. */
    @Test fun aDayForATurnIsSaidInWords() {
        go(Page.NewGame("beads", other.id))
        rule.tap("Open a table")
        rule.see("In your own time: a day for a turn")
        rule.see("At least 2 players are needed to start.") // the lobby with one person
        rule.see("Three missed turns in a row take a person out of the game.")
        val t = table()
        runBlocking { other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact")
        rule.tap("Start the game")
        until("start") { table().status == "playing" }
        until("a calm clock") { rule.words().let { "24 hours left" in it || "23 hours left" in it } }
        assertFalse("no seconds at a calm pace", rule.words().contains("seconds left"))
        rule.tap("More"); rule.tap("Rules")
        rule.see("This table is played in your own time: a day for a turn.")
        rule.shot("game-calm-rules")
    }

    /** The host makes it quick; when a person is away, the app plays for them and the table says so. */
    @Test fun theAppPlaysForSomebodyWhoIsAway() {
        go(Page.NewGame("beads", other.id))
        rule.tap("Open a table")
        rule.tap("Quick: a minute for a turn")
        rule.see("Somebody who is offline has 20 seconds.")
        val t = table()
        runBlocking { other.e.net().joinRoom(t.id, t.secret) }
        rule.see("Contact")
        rule.tap("Start the game")
        until("start") { table().status == "playing" && table().myTurn() }
        other.e.wanted.value = false // Contact puts the phone away
        offer("Drop on thread 4,", "Drop on thread")
        until("Contact's turn") { !table().myTurn() }
        try { rule.waitUntil(60_000) { rule.waitForIdle(); "The app played for Contact" in rule.words() } }
        catch (x: Throwable) { throw AssertionError("nobody played for Contact: ${table()}. There is: ${rule.words()}", x) }
        rule.shot("game-played-for")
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
        rule.see("In your own time: a day for a turn")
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
        rule.see("In your own time: a day for a turn")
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
