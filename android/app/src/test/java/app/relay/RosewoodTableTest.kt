package app.relay

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Refused
import app.relay.core.Relay
import app.relay.core.SHORT_OPENING
import app.relay.core.Room
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.games.BASE
import app.relay.games.Tables
import app.relay.games.WHOLE
import app.relay.games.d
import app.relay.games.flag
import app.relay.games.int
import app.relay.games.ints
import app.relay.games.myTurn
import app.relay.games.obj
import app.relay.games.objs
import app.relay.games.shootAction
import app.relay.games.str
import app.relay.ui.Page
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rosewood with the real service as referee: shots by touch, lost connections, time that runs out, people who leave. Whole games are in GamesTest. */
@RunWith(RobolectricTestRunner::class)
class RosewoodTableTest {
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

    private fun table(id: String) = app.graph.tables.rooms.value.getValue(id)
    private fun until(what: String, seconds: Int = 20, ok: () -> Boolean) = try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what: ${app.graph.tables.rooms.value}. There is: ${rule.words()}", x) }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun timers(vararg v: Pair<String, String>) {
        relay.down()
        val f = File(relay.dir, "config.json")
        val o = Json.parseToJsonElement(f.readText()).jsonObject
        f.writeText(JsonObject(o + ("vars" to JsonObject((SHORT_OPENING + v).mapValues { JsonPrimitive(it.value) }))).toString())
        relay.up(); e.kick(); other.e.kick()
        runBlocking { app.phone.online(); other.online() }
    }

    /** So soft that the striker reaches no coin: the turn passes on and every coin stays where it is. */
    private val soft = shootAction(0f, 0f, 1f, 2, false)
    private val hard = shootAction(0f, 0f, 1f, 90, false)
    private suspend fun mine(a: JsonObject, id: String) = app.graph.tables.act(id, a)
    private suspend fun theirs(a: JsonObject, id: String) { other.e.net().play(id, a) }
    /** A running game, this person begins. */
    private fun game(clock: Int = 0, bot: Boolean = false): Room = rule.work {
        val t = app.graph.tables.create("carrom", clock)
        other.e.net().joinRoom(t.id, t.secret)
        if (bot) app.graph.tables.op(t.id, "addBot")
        app.graph.tables.op(t.id, "start")
        e.net().room(t.id)
    }
    private fun offers(): List<CustomAccessibilityAction> = rule.onAllNodes(hasTestTag("rosewood")).fetchSemanticsNodes(false).flatMap { it.config.getOrNull(SemanticsActions.CustomActions).orEmpty() }
    /** The board takes a touch: the striker says that it can be moved. */
    private fun ready() = rule.onAllNodes(hasTestTag("striker")).fetchSemanticsNodes(false).any { !it.config.getOrNull(SemanticsActions.CustomActions).isNullOrEmpty() }
    private fun place() = rule.onNodeWithTag("striker").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
    /** Pulls the striker straight back and lets go. */
    private fun finger() {
        rule.onNodeWithTag("rosewood").performTouchInput {
            down(Offset(width / 2f, height / 2f + BASE * width / (2 * WHOLE)))
            for (n in 1..4) moveBy(Offset(0f, 22f * density))
            up()
        }
        rule.waitForIdle()
    }
    private fun lying(r: Room) = r.game!!.ints("lying")

    @Test fun aFingerShootsAndBothPhonesShowTheSame() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        finger()
        until("the shot") { table(t.id).rev > t.rev }
        val now = rule.work { other.e.net().room(t.id) }
        assertEquals("both phones have the same board", lying(now), lying(table(t.id)))
        val shot = table(t.id).events.orEmpty().first { it.type == "shot" }.d
        assertEquals(0, shot.int("dx")); assertTrue("$shot", shot.int("power") > 5)
    }

    /** What is not allowed: another's turn, a place off the line, backwards, a strength that is not there, powder twice. Nothing changes, and the board goes on. */
    @Test fun whatTheServiceRefusesChangesNothing() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        assertTrue("Contact is not on turn", rule.work { runCatching { theirs(soft, t.id) }.exceptionOrNull() } is Refused)
        for (odd in listOf(shootAction(30_000f, 0f, 1f, 50, false), JsonObject(soft + ("dy" to JsonPrimitive(-1))), JsonObject(soft + ("power" to JsonPrimitive(101))), JsonObject(soft + ("type" to JsonPrimitive("drop")))))
            assertTrue("refused: $odd", rule.work { runCatching { mine(odd, t.id) }.exceptionOrNull() } is Refused)
        assertEquals("nothing changed", t.rev, rule.work { e.net().room(t.id) }.rev)
        rule.work { mine(JsonObject(soft + ("powder" to JsonPrimitive(true))), t.id); theirs(soft, t.id) }
        assertTrue("powder only once", rule.work { runCatching { mine(JsonObject(soft + ("powder" to JsonPrimitive(true))), t.id) }.exceptionOrNull() } is Refused)
        until("the board goes on") { table(t.id).myTurn() && ready() }
        val rev = table(t.id).rev; finger(); until("a shot is still taken") { table(t.id).rev > rev }
    }

    @Test fun twoShotsAtOnceAreOne() {
        val t = game()
        rule.work { coroutineScope { listOf(async { runCatching { mine(soft, t.id) } }, async { runCatching { mine(hard, t.id) } }).awaitAll() } }
        assertEquals("one shot", t.rev + 1, rule.work { e.net().room(t.id) }.rev)
        until("nothing on its way") { app.graph.tables.pending.value.isEmpty() }
    }

    /** Without a connection the board offers nothing and takes no touch; a shot that was on its way goes exactly once when it is back. */
    @Test fun aShotDuringALostConnection() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        until("nothing is offered") { !ready() && offers().isEmpty() }
        finger(); assertTrue("and no touch is taken", app.graph.tables.pending.value.isEmpty())
        rule.shot("rosewood-offline")
        rule.runOnUiThread { app.graph.scope.launch { runCatching { mine(hard, t.id) } } }
        until("the shot waits") { app.graph.tables.pending.value.containsKey(t.id) }
        relay.up(); e.kick()
        until("it went") { !app.graph.tables.pending.value.containsKey(t.id) && table(t.id).rev > t.rev }
        val there = rule.work { other.e.net().room(t.id) }
        assertEquals("exactly one shot", t.rev + 1, there.rev)
        assertEquals("the phone and the service have the same board", lying(there), lying(table(t.id)))
    }

    /** Phone and service both start anew in the middle: every coin, the powder and the turn are as they were. */
    @Test fun everythingStartedAnewInTheMiddle() {
        val t = game()
        rule.work { mine(JsonObject(hard + ("powder" to JsonPrimitive(true))), t.id) }
        val before = rule.work { e.net().room(t.id) }
        relay.down(); until("no connection") { e.online.value != Online.ON }
        val anew = Tables(app.graph)
        rule.runOnUiThread { anew.start(e) }
        until("the phone knows the board without a connection") { anew.rooms.value[t.id]?.game?.ints("lying") == lying(before) }
        relay.up(); e.kick(); rule.work { app.phone.online(); other.online() }
        val after = rule.work { e.net().room(t.id) }
        assertEquals(before.game, after.game)
        assertEquals("the powder is used", false, after.game!!.objs("players")[0].flag("powder"))
    }

    /** The time is up in my turn: the app shoots in my name, and the table says so. */
    @Test fun whenMyTimeIsUpTheTurnPassesOn() {
        timers("CLOCK_SECOND_MS" to "100", "CLOCK_ALLOWANCE_MS" to "200", "COUNT_IN_MS" to "0")
        val t = game(clock = 15); go(Page.Game(t.id)); other.e.net().at(t.id)
        until("it is Contact's turn without a touch", 30) { table(t.id).rev > t.rev }
        val g = table(t.id)
        assertTrue("nobody shot", g.events.orEmpty().none { it.type == "shot" } && g.game!!.ints("lying").size == 57)
        assertTrue("it passed on", g.seats.orEmpty()[0].played > 0)
        until("said in words") { "time ran out" in rule.words() }
    }

    /** Somebody leaves a table of three: what they won stays in their net, the others play on. */
    @Test fun aThirdPersonLeavesAndTheOthersPlayOn() {
        val t = game(bot = true)
        go(Page.Game(t.id)); until("the board") { ready() }
        rule.work { mine(soft, t.id) }
        until("Contact's turn") { table(t.id).game!!.int("turn") == 1 }
        rule.work { other.e.net().leaveRoom(t.id) }
        until("Contact is out") { table(t.id).game!!.objs("players")[1].flag("out") }
        until("it comes back to me", 60) { table(t.id).status == "done" || table(t.id).myTurn() && ready() }
        rule.see("Left"); rule.shot("rosewood-left")
        val rev = table(t.id).rev; finger(); until("it goes on") { table(t.id).rev > rev }
    }

    /** The app is left and opened again, and shots were made meanwhile: the present at once, and it can be shot. */
    @Test fun leftInTheMiddleAndOpenedAgain() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.work { mine(soft, t.id); theirs(soft, t.id); mine(soft, t.id); theirs(soft, t.id) }
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        until("the present is there") { table(t.id).rev == t.rev + 4 && ready() }
        finger(); until("my shot") { table(t.id).rev > t.rev + 4 }
    }

    /** The phone is turned while the striker stands to one side: the page is built anew, the striker stands where it stood. */
    @Test fun turnedWithTheStrikerToOneSide() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        val go = rule.onNodeWithTag("striker").fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Further to the right" }
        rule.runOnUiThread { repeat(6) { go.action() } }; rule.waitForIdle()
        val at = place(); assertTrue("$at", at > 0.55f)
        rule.activityRule.scenario.recreate(); until("the board again") { ready() }
        assertEquals(at, place(), 0.002f)
    }

    /** A game that is over stays a picture: nothing is offered, nothing is taken; who left has lost, on both phones. */
    @Test fun afterTheEndNothingIsTaken() {
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        rule.work { other.e.net().leaveRoom(t.id) }
        until("the end") { table(t.id).status == "done" }
        rule.see("Play again")
        assertTrue(offers().isEmpty()); assertTrue(!ready())
        assertTrue("refused by the service too", rule.work { runCatching { mine(soft, t.id) }.exceptionOrNull() } is Refused)
        assertEquals(0, table(t.id).game!!.obj("result")!!.int("winner")); assertEquals("over", table(t.id).game!!.str("phase"))
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun itStandsWithTheOthersOnThePlayPage() {
        rule.tap("Play"); rule.see("Rosewood"); rule.shot("rosewood-play")
        val t = game(); go(Page.Game(t.id)); until("the board") { ready() }
        rule.tap("More"); rule.tap("Rules"); rule.see("pull it back like a sling"); rule.see("powder the board"); rule.shot("rosewood-rules")
    }
}
