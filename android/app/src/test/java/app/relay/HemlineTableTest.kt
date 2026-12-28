package app.relay

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Refused
import app.relay.core.Event
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.SHORT_OPENING
import app.relay.core.Room
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.games.HemGeo
import app.relay.games.Tables
import app.relay.games.action
import app.relay.games.flag
import app.relay.games.int
import app.relay.games.ints
import app.relay.games.myTurn
import app.relay.games.obj
import app.relay.games.objs
import app.relay.games.sidesOf
import app.relay.games.str
import app.relay.ui.Page
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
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

/** Hemline with the real service as referee: whole games by touch, two phones, lost connections, time that runs out. */
@RunWith(RobolectricTestRunner::class)
class HemlineTableTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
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

    private fun tables() = app.graph.tables.rooms.value
    private fun table() = tables().values.maxByOrNull { it.rev } ?: throw AssertionError("no table yet")
    private fun until(what: String, seconds: Int = 20, ok: () -> Boolean) = try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what: ${tables()}. There is: ${rule.words()}", x) }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun dark() { runBlocking { e.save { it.copy(theme = Theme.DARK) } }; rule.waitForIdle() }
    private fun timers(vararg v: Pair<String, String>) {
        relay.down()
        val f = File(relay.dir, "config.json")
        val o = Json.parseToJsonElement(f.readText()).jsonObject
        f.writeText(JsonObject(o + ("vars" to JsonObject((SHORT_OPENING + v).mapValues { JsonPrimitive(it.value) }))).toString())
        relay.up(); e.kick(); other.e.kick()
        runBlocking { app.phone.online(); other.online() }
    }
    private fun sew(line: Int) = action("line") { put("edge", line) }
    private suspend fun mine(line: Int, id: String) = app.graph.tables.act(id, sew(line))
    private suspend fun theirs(line: Int, id: String) { other.e.net().play(id, sew(line)) }
    /** A running game of two, this person begins. */
    private fun game(clock: Int = 0): Room = rule.work {
        val t = app.graph.tables.create("boxes", clock)
        other.e.net().joinRoom(t.id, t.secret)
        app.graph.tables.op(t.id, "start")
        e.net().room(t.id)
    }

    private fun offers(): List<CustomAccessibilityAction> = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes(false)
        .filter { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.startsWith("Row ") == true }.flatMap { it.config[SemanticsActions.CustomActions] }
    /** The board takes a touch: it says so by offering its lines. */
    private fun ready() = offers().isNotEmpty()
    private fun board() = rule.onNodeWithTag("board", useUnmergedTree = true)
    /** Sews a line with a finger: a touch between its pins, or from one pin to the other. */
    private fun finger(line: Int, drawn: Boolean = false) {
        val g = HemGeo(board().fetchSemanticsNode().boundsInRoot.width, table().game!!.int("size"))
        val (a, b) = g.ends(line)
        if (drawn) board().performTouchInput { down(g.pin(a)); for (k in 1..5) moveTo(g.pin(a) + (g.pin(b) - g.pin(a)) * (k / 5f)); up() }
        else board().performTouchInput { val m = (g.pin(a) + g.pin(b)) / 2f; down(m + Offset(2f, 2f)); up() }
        rule.waitForIdle()
    }
    /** What a careful player would do: close what is ready, else nothing that gives a patch away, else whatever is left. */
    private fun choice(t: Room, k: Int): Int {
        val legal = t.game!!.objs("legal")
        val from = legal.filter { it.int("closes", 0) > 0 }.ifEmpty { legal.filter { !it.flag("risk") } }.ifEmpty { legal }
        return from[k * 7 % from.size].int("edge")
    }

    /** Plays from the lobby to the last line; every line of this person is sewn by a finger or, each fifth, as a screen reader does it. */
    private fun whole(look: String, computers: Int = 1, plain: Boolean = false, hints: Boolean = false) {
        go(Page.NewGame("boxes"))
        rule.see("Dots and boxes on cloth.")
        rule.tap("Play against the app")
        rule.see("Start the game")
        for (n in 3..computers + 1) { rule.tap("Add a computer player"); until("a table of $n") { table().seats?.size == n } }
        assertEquals("the gold thread is on unless somebody switches it off", true, table().twist)
        if (plain) { rule.tap("Gold thread"); until("plain rules") { table().twist == false } }
        if (hints) { rule.tap("Hints"); until("hints") { e.settings.value.gameHints } }
        rule.shot("hemline/table$look")
        rule.tap("Start the game")
        until("start") { table().status == "playing" }
        assertEquals(if (computers == 1) 5 else 6, table().game!!.int("size"))
        assertEquals("gold", if (plain) 0 else 3, table().game!!.ints("gold").size)
        var n = 0; var closed = 0; var warned = false
        while (table().status == "playing") {
            until("my turn after $n lines", 40) { table().status == "done" || table().myTurn() && ready() }
            val t = table(); if (t.status == "done") break
            if (offers().any { "leaves a patch" in it.label }) warned = true
            val line = choice(t, n)
            if (n % 5 == 4) { // the same line by its name
                val g = t.game!!.int("size"); val b = (0 until g * g).first { line in sidesOf(g, it) }; val side = listOf("top", "right", "bottom", "left")[sidesOf(g, b).indexOf(line)]
                val node = rule.onAllNodes(SemanticsMatcher("patch") { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.startsWith("Row ${b / g + 1}, patch ${b % g + 1}:") == true }).fetchSemanticsNodes(false).single()
                rule.runOnUiThread { assertTrue(node.config[SemanticsActions.CustomActions].first { it.label.startsWith("Sew $side") }.action()) }
            } else finger(line, drawn = n % 5 == 2)
            until("line $line", 20) { table().rev > t.rev }
            assertEquals("the line is mine", t.you, table().game!!.ints("edges")[line])
            if (table().game!!.int("turn") == t.you) closed++
            if (++n == 8) rule.shot("hemline/middle$look")
        }
        val g = table().game!!
        println("PLAYED Hemline$look: $n lines of mine, $closed of them closed something, warned $warned, ${g.obj("result")}")
        assertEquals("a warning only for who asked for hints", hints, warned)
        assertTrue("every line is sewn", g.ints("edges").none { it < 0 } && g.ints("boxes").none { it < 0 })
        assertEquals("the points are all there", (if (computers == 1) 25 else 36) + if (plain) 0 else 6, g.objs("players").sumOf { it.int("points") })
        rule.see("Play again")
        rule.shot("hemline/end$look")
        // phone and service have come to the same table
        assertEquals(runBlocking { e.net().room(table().id) }.rev, table().rev)
        rule.tap("Play again")
        rule.see("Start the game")
        assertEquals("the next one begins the next round, so this person is the last", computers, table().you)
    }

    @Test fun aWholeGameAgainstTheApp() = whole("")
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aWholeGameAtNightWithHints() { dark(); whole("-dark", hints = true) }
    @Test fun aWholeGameInThePlainRules() = whole("-plain", plain = true)
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aWholeGameOfFour() = whole("-four", computers = 3)

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun itStandsWithTheOthersOnThePlayPage() {
        rule.tap("Play"); rule.see("Hemline"); rule.shot("hemline/play")
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        rule.tap("More"); rule.tap("Rules"); rule.see("Whoever sews the fourth side of a patch keeps it"); rule.see("Each of them counts three."); rule.shot("hemline/rules")
    }

    /** Two people, two phones: where a needle is held arrives as one number, and a line is there within a second. */
    @Test fun twoPhonesSewTogether() {
        val t = game(); go(Page.Game(t.id)); other.e.net().at(t.id)
        until("both are here") { tables()[t.id]?.here == listOf(0, 1) }
        until("the board") { ready() }
        val heard = CopyOnWriteArrayList<Event.Signal>()
        val listen = Thread { runBlocking { withTimeoutOrNull(60_000) { other.e.events.collect { if (it is Event.Signal) heard += it } } } }.apply { isDaemon = true; start() }
        Thread.sleep(200)
        val g = HemGeo(board().fetchSemanticsNode().boundsInRoot.width, 5)
        board().performTouchInput { down((g.pin(7) + g.pin(8)) / 2f) }; rule.waitForIdle()
        until("the other phone hears where the needle is") { heard.isNotEmpty() }
        assertEquals(Event.Signal(t.id, 0, "needle", 6), heard.first())
        board().performTouchInput { up() }; rule.waitForIdle()
        until("Contact's turn") { !table().myTurn() }
        runBlocking { other.e.net().tell(t.id, "needle", 40) }
        until("their needle") { app.graph.tables.live.value[t.id]?.get(1)?.let { it.what == "needle" && it.value == 40 } == true }
        runBlocking { other.e.net().tell(t.id, "needle", 84) }; Thread.sleep(300); rule.waitForIdle()
        assertEquals("a number that is on no cloth is not carried", 40, app.graph.tables.live.value[t.id]?.get(1)?.value)
        val before = table().rev; val began = System.nanoTime()
        runBlocking { theirs(40, t.id) }
        rule.waitUntil(5_000) { rule.waitForIdle(); table().rev > before }
        val ms = (System.nanoTime() - began) / 1_000_000
        assertTrue("a line reaches the other phone within a second, took $ms ms", ms < 1000)
        rule.see("Contact sewed the ")
        listen.interrupt()
    }

    /** The service refuses: a line that is sewn, one that is on no cloth, and another's turn. Nothing changes, and the board goes on. */
    @Test fun whatTheServiceRefusesChangesNothing() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        rule.work { mine(3, t.id); theirs(10, t.id) }
        until("my turn") { tables()[t.id]!!.myTurn() && ready() }
        val rev = tables()[t.id]!!.rev
        for (odd in listOf(3, 10, 60, -1)) assertTrue("line $odd is refused", rule.work { runCatching { mine(odd, t.id) }.exceptionOrNull() } is Refused)
        assertTrue("Contact is not on turn", rule.work { runCatching { theirs(11, t.id) }.exceptionOrNull() } is Refused)
        assertEquals(rev, rule.work { e.net().room(t.id) }.rev)
        finger(20); until("the board still takes a line") { tables()[t.id]!!.rev == rev + 1 }
    }

    /** Two quick touches, and the same line from two sides at once: one line goes. */
    @Test fun twoTouchesAtOnceAreOneLine() {
        val t = game(); val rev = tables()[t.id]!!.rev
        rule.work { coroutineScope { listOf(async { runCatching { mine(2, t.id) } }, async { runCatching { mine(9, t.id) } }).awaitAll() } }
        assertEquals("one line", rev + 1, rule.work { e.net().room(t.id) }.rev)
        until("nothing on its way") { app.graph.tables.pending.value.isEmpty() }
    }

    /** Without a connection the board offers nothing and takes no touch; a line that was on its way goes exactly once when it is back. */
    @Test fun aLineDuringALostConnection() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        val rev = table().rev
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        assertTrue("nothing is offered", offers().isEmpty())
        finger(5); assertTrue("and no touch is taken", app.graph.tables.pending.value.isEmpty())
        rule.shot("hemline/offline")
        rule.runOnUiThread { app.graph.scope.launch { runCatching { mine(5, t.id) } } }
        until("the line waits") { app.graph.tables.pending.value.containsKey(t.id) }
        relay.up(); e.kick()
        until("it went") { !app.graph.tables.pending.value.containsKey(t.id) && table().rev > rev }
        assertEquals("exactly one line", rev + 1, runBlocking { other.e.net().room(t.id) }.rev)
        assertEquals(0, table().game!!.ints("edges")[5])
    }

    /** Ended in the middle of a row, and the service started anew: the row, the gold and the turn are as they were. */
    @Test fun aRowGoesOnAfterEverythingStartedAnew() {
        val t = game()
        rule.work { // three sides of the first patch, and a line of Contact far away between them
            mine(sidesOf(5, 0)[0], t.id); theirs(24, t.id); mine(sidesOf(5, 0)[1], t.id); theirs(20, t.id); mine(sidesOf(5, 0)[2], t.id)
            theirs(sidesOf(5, 0)[3], t.id)
        }
        val before = rule.work { e.net().room(t.id) }
        assertEquals("Contact closed it and is on turn again", listOf(0), before.game!!.ints("run"))
        relay.down(); until("no connection") { e.online.value != Online.ON }
        val anew = Tables(app.graph)
        rule.runOnUiThread { anew.start(e) }
        until("the phone knows the cloth without a connection") { anew.rooms.value[t.id]?.game?.ints("boxes")?.get(0) == 1 }
        relay.up(); e.kick(); rule.work { app.phone.online(); other.online() }
        val after = rule.work { e.net().room(t.id) }
        assertEquals(before.game, after.game)
        rule.work { theirs(28, t.id) }
        until("and then it is my turn") { tables()[t.id]!!.myTurn() }
        go(Page.Game(t.id)); until("the board") { ready() }
        rule.see("Contact 1 point".takeIf { 0 !in before.game!!.ints("gold") } ?: "Contact 3 points")
    }

    /** The time is up in the middle of my turn: the app sews for me, something that gives nothing away. */
    @Test fun whenMyTimeIsUpTheAppSewsForMe() {
        timers("CLOCK_SECOND_MS" to "100", "CLOCK_ALLOWANCE_MS" to "200", "COUNT_IN_MS" to "0")
        val t = game(clock = 15); go(Page.Game(t.id)); other.e.net().at(t.id)
        val rev = tables()[t.id]!!.rev
        until("a line without a touch", 30) { tables()[t.id]!!.rev > rev }
        val g = tables()[t.id]!!.game!!
        assertTrue("sewn in my name", g.ints("edges").any { it == 0 }); assertTrue("and nothing given away", g.ints("boxes").all { it < 0 })
    }

    /** Somebody leaves a table of three: the patches stay, the others play on to the end. */
    @Test fun aThirdPersonLeavesAndTheOthersPlayOn() {
        val t = rule.work {
            val t = app.graph.tables.create("boxes")
            other.e.net().joinRoom(t.id, t.secret); app.graph.tables.op(t.id, "addBot"); app.graph.tables.op(t.id, "start"); e.net().room(t.id)
        }
        go(Page.Game(t.id)); until("the board") { ready() }
        finger(0); until("Contact's turn") { tables()[t.id]!!.game!!.int("turn") == 1 }
        rule.work { other.e.net().leaveRoom(t.id) }
        until("Contact is out") { tables()[t.id]!!.game!!.objs("players")[1].flag("out") }
        until("it comes back to me") { tables()[t.id]!!.myTurn() && ready() }
        rule.see("Left"); rule.shot("hemline/left")
        val rev = tables()[t.id]!!.rev; finger(choice(tables()[t.id]!!, 3)); until("it goes on") { tables()[t.id]!!.rev > rev }
    }

    /** The app is left in the middle of an act and opened again: the present at once, and it can be sewn. */
    @Test fun leftInTheMiddleAndOpenedAgain() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.work { mine(1, t.id); theirs(8, t.id); mine(20, t.id); theirs(29, t.id) }
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        until("everything that was sewn is there") { tables()[t.id]!!.game!!.ints("edges").count { it >= 0 } == 4 && ready() }
        finger(12); until("my line") { tables()[t.id]!!.game!!.ints("edges")[12] == 0 }
    }

    /** A table that is over stays a picture: no line is offered, none is taken. */
    @Test fun afterTheEndNothingIsTaken() {
        val t = game()
        rule.work { var k = 0; while (true) { val now = e.net().room(t.id); if (now.status != "playing") break; val l = (if (now.myTurn()) now else other.e.net().room(t.id)); val line = choice(l, k++); if (now.myTurn()) mine(line, t.id) else theirs(line, t.id) } }
        go(Page.Game(t.id)); rule.see("Play again")
        assertTrue(offers().isEmpty())
        assertTrue("refused by the service too", rule.work { runCatching { mine(0, t.id) }.exceptionOrNull() } is Refused)
        assertTrue("both see the same result", rule.work { other.e.net().room(t.id) }.game!!.obj("result") == rule.work { e.net().room(t.id) }.game!!.obj("result"))
        assertFalse("a draw between two cannot be", tables()[t.id]!!.game!!.obj("result")!!.int("winner") < 0)
        assertEquals("over", tables()[t.id]!!.game!!.str("phase"))
        assertTrue(rule.onAllNodes(hasTestTag("finale")).fetchSemanticsNodes(false).size <= 1)
    }
}
