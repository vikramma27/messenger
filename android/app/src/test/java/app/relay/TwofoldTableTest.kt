package app.relay

import android.content.pm.ActivityInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Event
import app.relay.core.Kv
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Refused
import app.relay.core.Relay
import app.relay.core.SHORT_OPENING
import app.relay.core.Room
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.games.Tables
import app.relay.games.action
import app.relay.games.d
import app.relay.games.flag
import app.relay.games.int
import app.relay.games.ints
import app.relay.games.myTurn
import app.relay.games.obj
import app.relay.games.objs
import app.relay.games.str
import app.relay.games.triesWords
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Twofold with the real service as referee: whole games by touch, alone and with others, two phones, lost connections, time that runs out. */
@RunWith(RobolectricTestRunner::class)
class TwofoldTableTest {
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
    private fun timers(vararg v: Pair<String, String>) {
        relay.down()
        val f = File(relay.dir, "config.json")
        val o = Json.parseToJsonElement(f.readText()).jsonObject
        f.writeText(JsonObject(o + ("vars" to JsonObject((SHORT_OPENING + v).mapValues { JsonPrimitive(it.value) }))).toString())
        relay.up(); e.kick(); other.e.kick()
        runBlocking { app.phone.online(); other.online() }
    }
    private fun turn(cell: Int) = action("turn") { put("cell", cell) }
    private suspend fun mine(cell: Int, id: String) = app.graph.tables.act(id, turn(cell))
    private suspend fun theirs(cell: Int, id: String): Room = other.e.net().play(id, turn(cell))
    /** A running game of two, this person begins. */
    private fun game(clock: Int = 0): Room = rule.work {
        val t = app.graph.tables.create("pairs", clock)
        other.e.net().joinRoom(t.id, t.secret)
        app.graph.tables.op(t.id, "start")
        e.net().room(t.id)
    }

    // ---- the tray under a finger

    private fun cloths(): List<SemanticsNode> = rule.onAllNodes(SemanticsMatcher("a cloth") { n -> n.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("cloth ") == true }).fetchSemanticsNodes(false).sortedBy { it.config[SemanticsProperties.TestTag].drop(6).toInt() }
    private fun name(cell: Int) = cloths()[cell].config[SemanticsProperties.ContentDescription].first()
    /** The tray takes a touch: it says so by offering its cloths. */
    private fun ready() = cloths().any { it.config.getOrNull(SemanticsActions.OnClick) != null }
    private fun finger(cell: Int, slid: Boolean = false) {
        val at = cloths().map { n -> n.positionInRoot + Offset(n.size.width / 2f, n.size.height / 2f) }
        val tray = rule.onNodeWithTag("tray", useUnmergedTree = true)
        val o = tray.fetchSemanticsNode().positionInRoot
        tray.performTouchInput { if (slid) { down(at[(cell + 1) % at.size] - o); moveTo(at[cell] - o) } else down(at[cell] - o); up() }
        rule.waitForIdle()
    }

    /** What lies under the cloths as far as this phone was told, and the proof with every table that it is told no more. */
    private class Memory {
        val known = HashMap<Int, Int>()
        private var last = -1L
        fun see(t: Room) {
            val g = t.game ?: return
            val cards = g.ints("cards"); val found = g.ints("found"); val open = g.ints("open")
            for (i in cards.indices) if (found[i] < 0 && i !in open) assertEquals("the phone is never told what lies under a folded cloth: ${t.game}", -1, cards[i])
            if (t.rev > last) for (x in t.events.orEmpty()) if (x.type == "draught") x.d.ints("cells").let { (a, b) -> assertTrue("a draught tells the places alone", x.d.toString().length < 24); val k = known.remove(a); known.remove(b)?.let { known[a] = it }; if (k != null) known[b] = k }
            last = t.rev
            for (i in open) known[i] = cards[i]
            for (i in cards.indices) if (found[i] >= 0) known.remove(i)
        }
        fun choice(t: Room, k: Int): Int {
            val g = t.game!!; val free = g.objs("legal").map { it.int("cell") }; val open = g.ints("open")
            if (open.size == 1) { val p = g.ints("cards")[open[0]]; free.firstOrNull { known[it] == p }?.let { return it } }
            else free.firstOrNull { a -> known[a] != null && free.any { it != a && known[it] == known[a] } }?.let { return it }
            val new = free.filter { it !in known }.ifEmpty { free }
            return new[k * 7 % new.size]
        }
    }

    private fun lobby(tap: String) { go(Page.NewGame("pairs")); rule.see("Turn two folds of cloth."); rule.tap(tap); rule.see("Start the game") }

    /** From the start to the last pair: every cloth of this person is turned by a finger or, now and then, as a screen reader does it. */
    private fun playOut(look: String): Int {
        rule.tap("Start the game")
        until("start") { table().status == "playing" }
        val m = Memory(); var n = 0; var locked = 0
        while (table().status == "playing") {
            m.see(table())
            until("my turn after $n cloths", 60) { m.see(table()); table().status == "done" || table().myTurn() && table().game!!.str("phase") != "look" && ready() }
            val t = table(); if (t.status == "done") break
            m.see(t)
            val c = m.choice(t, n)
            if (n % 6 == 5) { val x = cloths()[c]; rule.runOnUiThread { x.config[SemanticsActions.OnClick].action?.invoke() }; rule.waitForIdle() } else finger(c, slid = n % 6 == 2)
            until("cloth $c", 20) { table().rev > t.rev }
            m.see(table())
            if (table().game!!.str("phase") == "look") {
                // The third touch while two that differ lie open.
                until("the second cloth is answered") { app.graph.tables.pending.value.isEmpty() }
                val rev = table().rev
                if (locked++ < 3) { (0 until table().game!!.int("size")).firstOrNull { table().game!!.ints("cards")[it] < 0 }?.let { finger(it) }; if (table().rev == rev) assertTrue("a third cloth is never on its way", app.graph.tables.pending.value.isEmpty()) }
            }
            if (++n == 9) rule.shot("twofold/game-middle$look")
        }
        val g = table().game!!
        println("PLAYED Twofold$look: $n cloths of mine, ${g.obj("result")}")
        assertTrue("every pair is found", g.ints("found").none { it < 0 })
        assertEquals("the piles hold them all", g.int("size") / 2, g.objs("players").sumOf { it.int("pairs") })
        rule.see("Play again")
        assertEquals("phone and service have come to the same table", runBlocking { e.net().room(table().id) }.rev, table().rev)
        return n
    }

    private fun whole(look: String, computers: Int = 1, plain: Boolean = false, hints: Boolean = false) {
        timers("LOOK_MS" to "700", "BOT_DELAY_MS" to "200", "COUNT_IN_MS" to "0")
        lobby("Play against the app")
        for (n in 3..computers + 1) { rule.tap("Add a computer player"); until("a table of $n") { table().seats?.size == n } }
        assertEquals("the draught is on unless somebody switches it off", true, table().twist)
        if (plain) { rule.tap("Draught"); until("plain rules") { table().twist == false } }
        if (hints) { rule.tap("Hints"); until("hints") { e.settings.value.gameHints } }
        rule.shot("twofold/game-table$look")
        playOut(look)
        assertEquals(if (computers > 1) 24 else 20, table().game!!.int("size"))
        if (plain) assertFalse("no misses are counted without the draught", "misses" in table().game!!)
        rule.shot("twofold/game-end$look")
        rule.tap("Play again")
        rule.see("Start the game")
    }

    @Test fun aWholeGameAgainstTheApp() = whole("")
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aWholeGameAtNightWithHints() { runBlocking { e.save { it.copy(theme = Theme.DARK) } }; whole("-dark", hints = true) }
    @Test fun aWholeGameInThePlainRules() = whole("-plain", plain = true)
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aWholeGameOfSix() = whole("-six", computers = 5)

    /** Alone against the own best, which stays on the phone: the fewest tries of all games that were played to their end. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aloneAgainstTheOwnBest() {
        timers("LOOK_MS" to "300", "COUNT_IN_MS" to "0")
        fun kept() = runBlocking { e.tx { kv("games/best/pairs/20/draught") } }?.decodeToString()
        rule.work { e.tx { put(Kv("games/best/pairs/20/draught", "nonsense".encodeToByteArray())) } } // damaged: as if there were none
        lobby("Play alone")
        assertEquals(1, table().seats!!.size)
        playOut("-alone")
        val first = table().game!!.objs("players")[0].int("tries")
        rule.see("All pairs found"); rule.see("${triesWords(first)}. Your best so far."); rule.shot("twofold/game-alone-end")
        until("it is kept") { kept() == "$first" }
        rule.tap("Play again"); rule.see("Start the game"); rule.tap("Start the game"); until("start") { table().status == "playing" }
        rule.see("Your best: ${triesWords(first)}")
        // A worse game changes nothing, and somebody else's game neither: only a tray that was emptied counts.
        rule.work { e.tx { put(Kv("games/best/pairs/20/draught", "3".encodeToByteArray())) } }
        val id = table().id
        rule.work { val m = Memory(); var k = 0; while (true) { val now = e.net().room(id); if (now.status != "playing") break; m.see(now); if (now.game!!.str("phase") == "look") { Thread.sleep(40); continue }; mine(m.choice(now, k++), id); m.see(e.net().room(id)) } }
        val second = table().game!!.objs("players")[0].int("tries")
        rule.see("${triesWords(second)}. Your best: 3 tries.")
        assertEquals("3", kept())
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun itStandsWithTheOthersOnThePlayPage() {
        rule.tap("Play"); rule.see("Twofold"); rule.shot("twofold/play")
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        rule.tap("More"); rule.tap("Rules"); rule.see("Two of the same are a pair."); rule.see("After three misses in a row at the table a draught passes"); rule.shot("twofold/rules")
    }

    // ---- two phones

    /** What one person unfolds lies open on the other phone within a second, and what a hand holds is seen there. */
    @Test fun twoPhonesSeeTheSame() {
        val t = game(); go(Page.Game(t.id)); other.e.net().at(t.id)
        until("both are here") { tables()[t.id]?.here == listOf(0, 1) }
        until("the tray") { ready() }
        val heard = CopyOnWriteArrayList<Event.Signal>()
        val listen = Thread { runBlocking { withTimeoutOrNull(60_000) { other.e.events.collect { if (it is Event.Signal) heard += it } } } }.apply { isDaemon = true; start() }
        Thread.sleep(200)
        val at = cloths()[7].let { it.positionInRoot + Offset(it.size.width / 2f, it.size.height / 2f) }; val tray = rule.onNodeWithTag("tray", useUnmergedTree = true); val o = tray.fetchSemanticsNode().positionInRoot
        tray.performTouchInput { down(at - o) }; rule.waitForIdle()
        until("the other phone hears which cloth is held") { heard.isNotEmpty() }
        assertEquals(Event.Signal(t.id, 0, "hold", 7), heard.first())
        tray.performTouchInput { up() }; rule.waitForIdle()
        until("it lies open") { table().game!!.ints("open") == listOf(7) }
        assertEquals("the other person sees the same cloth", table().game!!.ints("cards"), rule.work { other.e.net().room(t.id) }.game!!.ints("cards"))
        // Two that differ: then it is the other's turn, and what they turn is here at once.
        val m = Memory(); m.see(table())
        rule.work { while (true) { val now = e.net().room(t.id); m.see(now); if (now.game!!.int("turn") == 1) break; if (now.game!!.str("phase") == "look" || !now.myTurn()) { Thread.sleep(50); continue }; mine(now.game!!.objs("legal").last().int("cell"), t.id) } }
        until("Contact's turn") { table().game!!.int("turn") == 1 }
        val c = rule.work { other.e.net().room(t.id) }.game!!.objs("legal")[2].int("cell")
        val before = table().rev; val began = System.nanoTime()
        runBlocking { theirs(c, t.id) }
        rule.waitUntil(5_000) { rule.waitForIdle(); table().rev > before }
        val ms = (System.nanoTime() - began) / 1_000_000
        assertTrue("a cloth reaches the other phone within a second, took $ms ms", ms < 1000)
        rule.see("Contact turned ")
        until("and lies open here") { name(c).endsWith(", turned") }
        listen.interrupt()
    }

    /** The service refuses: a third cloth, an open one, one that is on no tray, another's turn. Nothing changes, and the tray goes on. */
    @Test fun whatTheServiceRefusesChangesNothing() {
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        rule.work { mine(3, t.id) }
        val rev = tables()[t.id]!!.rev
        for (odd in listOf(3, 20, -1)) assertTrue("cloth $odd is refused", rule.work { runCatching { mine(odd, t.id) }.exceptionOrNull() } is Refused)
        assertTrue("Contact is not on turn", rule.work { runCatching { theirs(11, t.id) }.exceptionOrNull() } is Refused)
        assertEquals(rev, rule.work { e.net().room(t.id) }.rev)
        until("the tray still takes a touch") { ready() }
        finger(12); until("the second cloth") { tables()[t.id]!!.rev == rev + 1 }
        if (tables()[t.id]!!.game!!.str("phase") == "look") {
            // Straight to the service: the app itself would not even send it.
            assertTrue("a third cloth is refused to me", rule.work { runCatching { e.net().play(t.id, turn(13)) }.exceptionOrNull() } is Refused)
            assertTrue("and to the other", rule.work { runCatching { theirs(13, t.id) }.exceptionOrNull() } is Refused)
            until("they fold back by themselves") { tables()[t.id]!!.game!!.int("turn") == 1 }
        }
    }

    /** The same moment, two touches: two cloths at the most, never three. */
    @Test fun threeTouchesAtOnceAreTwoCloths() {
        val t = game()
        rule.work { coroutineScope { (1..3).map { c -> async { runCatching { e.net().play(t.id, turn(c)) } } }.awaitAll() } }
        val now = rule.work { e.net().room(t.id) }
        assertTrue("two lie open, or a pair was found: ${now.game}", now.game!!.ints("open").size <= 2 && now.rev <= t.rev + 3)
        until("nothing on its way") { app.graph.tables.pending.value.isEmpty() }
    }

    // ---- broken connections and starting anew

    /** Without a connection the tray offers nothing and remembers no touch; one that was on its way goes exactly once when it is back. */
    @Test fun aClothDuringALostConnection() {
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        val rev = table().rev
        relay.down()
        rule.see("Offline. The game goes on when you are back.")
        finger(5); assertTrue("no touch is taken", app.graph.tables.pending.value.isEmpty())
        rule.shot("twofold/offline")
        rule.runOnUiThread { app.graph.scope.launch { runCatching { mine(5, t.id) } } }
        until("the cloth waits") { app.graph.tables.pending.value.containsKey(t.id) }
        relay.up(); e.kick()
        until("it went") { !app.graph.tables.pending.value.containsKey(t.id) && table().rev > rev }
        assertEquals("exactly one cloth", rev + 1, runBlocking { other.e.net().room(t.id) }.rev)
        assertEquals(listOf(5), table().game!!.ints("open"))
    }

    /** Turns cloths of mine until two that differ lie open; gives both. */
    private fun differ(id: String): List<Int> = rule.work {
        var two = emptyList<Int>()
        while (two.isEmpty()) { val now = e.net().room(id); if (now.game!!.str("phase") == "look") two = now.game!!.ints("open") else if (now.myTurn()) mine(now.game!!.objs("legal").let { it[it.size / 2].int("cell") }, id) else Thread.sleep(50) }
        two
    }

    /** The connection breaks while two that differ lie open: they fold back on this phone too, and the game goes on when it is back. */
    @Test fun theLockEndsWithoutAConnection() {
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        val two = differ(t.id)
        until("both lie open here") { two.all { name(it).endsWith(", turned") } }
        relay.down()
        until("no connection") { e.online.value != Online.ON }
        until("they fold back without any word") { two.all { name(it).endsWith(", hidden") } }
        relay.up(); e.kick(); rule.work { app.phone.online(); other.online() }
        until("the service folded them long ago") { table().game!!.int("turn") == 1 && table().game!!.str("phase") == "one" }
        rule.work { theirs(two[0], t.id) }
        until("and it goes on") { name(two[0]).endsWith(", turned") }
    }

    /** Everything ends while two lie open, the app and the service: the tray afterwards is the one from before, with nobody locked out. */
    @Test fun everythingStartedAnewInTheMiddle() {
        val t = game(); val two = differ(t.id)
        val before = rule.work { e.net().room(t.id) }
        relay.down(); until("no connection") { e.online.value != Online.ON }
        val anew = Tables(app.graph)
        rule.runOnUiThread { anew.start(e) }
        until("the phone knows the tray without a connection") { anew.rooms.value[t.id]?.game?.ints("found") == before.game!!.ints("found") }
        assertEquals("a kept table says that its two are of an old time", 0L, anew.rooms.value[t.id]!!.got)
        relay.up(); e.kick(); rule.work { app.phone.online(); other.online() }
        until("the service folds them back after its own start") { runBlocking { e.net().room(t.id) }.game!!.str("phase") == "one" }
        val after = rule.work { e.net().room(t.id) }
        assertEquals(before.game!!.ints("found"), after.game!!.ints("found")); assertEquals(1, after.game!!.int("turn"))
        go(Page.Game(t.id)); until("the tray") { cloths().size == 20 && two.all { name(it).endsWith(", hidden") } }
        rule.work { theirs(two[1], t.id) }
        until("Contact turned one") { name(two[1]).endsWith(", turned") }
    }

    /** The table is opened while two that differ lie there: they are seen until their time is over. */
    @Test fun openedWhileTwoLieOpen() {
        timers("LOOK_MS" to "6000", "COUNT_IN_MS" to "0")
        val t = game(); val two = differ(t.id)
        go(Page.Game(t.id)); until("both are seen") { cloths().size == 20 && two.all { name(it).endsWith(", turned") } }
        rule.shot("twofold/opened-in-the-look")
        assertEquals("the other phone, coming back, sees them too", two.toSet(), rule.work { other.e.net().room(t.id) }.game!!.let { g -> g.ints("open").toSet().also { o -> o.forEach { assertTrue(g.ints("cards")[it] >= 0) } } })
        until("they fold back", 30) { two.all { name(it).endsWith(", hidden") } && table().game!!.int("turn") == 1 }
    }

    /** The app is left in the middle of an act and opened again: the present at once, and it can be played. */
    @Test fun leftInTheMiddleAndOpenedAgain() {
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val two = differ(t.id)
        rule.work { while (true) { val now = other.e.net().room(t.id); if (now.myTurn()) break; Thread.sleep(50) }; theirs(two[0], t.id) }
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        until("what lies open now is there") { name(two[0]).endsWith(", turned") && name(two[1]).endsWith(", hidden") }
    }

    /** A turned phone keeps the table; the grid changes its shape, and the same cloth lies open. */
    @Test fun aTurnedPhoneKeepsTheTray() {
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        finger(6); until("open") { name(6).endsWith(", turned") }
        val kept = app.packageManager.getActivityInfo(rule.activity.componentName, 0).configChanges
        assertTrue("Android leaves the page alone when the phone is turned", kept and ActivityInfo.CONFIG_ORIENTATION != 0 && kept and ActivityInfo.CONFIG_SCREEN_SIZE != 0)
        RuntimeEnvironment.setQualifiers("w892dp-h412dp-land")
        rule.runOnUiThread { val c = app.resources.configuration; rule.activity.onConfigurationChanged(c); rule.activity.window.decorView.dispatchConfigurationChanged(c) }
        until("the same cloth lies open") { cloths().size == 20 && name(6).endsWith(", turned") }
        val rev = table().rev; finger(9); until("and the next can be turned") { table().rev > rev }
    }

    /** A phone that lies down is as broad as a tablet: beside the list the cloths were 25 dp small. A table has the whole window there, and the list is back after it. */
    @Config(qualifiers = "w914dp-h411dp-land")
    @Test fun aTableHasTheWholeWindowOnAPhoneThatLiesDown() {
        rule.see("Nothing open") // two pages side by side
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        val density = app.resources.displayMetrics.density
        val least = cloths().minOf { minOf(it.size.width, it.size.height) } / density
        assertTrue("a cloth is only $least dp", least >= 43.9f)
        val said = rule.words(); assertFalse("no list beside the table: $said", "Chats" in said || "Assistant" in said)
        rule.shot("twofold-lying-app")
        finger(6); until("open") { name(6).endsWith(", turned") }
        rule.runOnUiThread { nav.back() }; rule.waitForIdle()
        rule.see("Nothing open"); rule.see("Chats"); rule.see("Assistant")
    }

    // ---- time, leaving, the end

    /** The time is up: the app turns a cloth for me, and never one that it could only choose by looking under it. */
    @Test fun whenMyTimeIsUpTheAppTurnsForMe() {
        timers("CLOCK_SECOND_MS" to "100", "CLOCK_ALLOWANCE_MS" to "200", "COUNT_IN_MS" to "0", "LOOK_MS" to "300")
        val t = game(clock = 15); go(Page.Game(t.id)); other.e.net().at(t.id)
        until("the turn has passed without a touch", 60) { tables()[t.id]!!.game!!.let { it.int("turn") == 1 || it.objs("players")[0].int("pairs") > 0 } }
        assertTrue("tried in my name", tables()[t.id]!!.game!!.objs("players")[0].int("tries") >= 1)
    }

    /** Somebody leaves a table of three: the pairs stay with them, the others play on. */
    @Test fun aThirdPersonLeavesAndTheOthersPlayOn() {
        timers("LOOK_MS" to "300", "BOT_DELAY_MS" to "100", "COUNT_IN_MS" to "0")
        val t = rule.work {
            val t = app.graph.tables.create("pairs")
            other.e.net().joinRoom(t.id, t.secret); app.graph.tables.op(t.id, "addBot"); app.graph.tables.op(t.id, "start"); e.net().room(t.id)
        }
        assertEquals(24, t.game!!.int("size"))
        go(Page.Game(t.id)); until("the tray") { ready() }
        rule.work { other.e.net().leaveRoom(t.id) }
        until("Contact is out") { tables()[t.id]!!.game!!.objs("players")[1].flag("out") }
        rule.see("Contact left the game."); rule.shot("twofold/left")
        until("the tray") { tables()[t.id]!!.myTurn() && ready() }
        val rev = tables()[t.id]!!.rev; finger(4); until("it goes on") { tables()[t.id]!!.rev > rev }
        until("nobody waits for who left", 30) { if (tables()[t.id]!!.myTurn() && ready() && tables()[t.id]!!.game!!.str("phase") != "look") finger(tables()[t.id]!!.game!!.objs("legal").first().int("cell")); tables()[t.id]!!.game!!.int("turn") == 2 }
    }

    /** One of two leaves: the other has won, and the tray takes nothing more. */
    @Test fun afterTheEndNothingIsTaken() {
        val t = game(); go(Page.Game(t.id)); until("the tray") { ready() }
        rule.work { mine(2, t.id); other.e.net().leaveRoom(t.id) }
        until("over") { tables()[t.id]!!.status == "done" }
        rule.see("You won"); rule.see("Contact left the game."); rule.shot("twofold/given-up")
        assertFalse("nothing is offered", ready())
        assertTrue("refused by the service too", rule.work { runCatching { mine(0, t.id) }.exceptionOrNull() } is Refused)
        assertTrue("and still nobody is told what lay under the rest", tables()[t.id]!!.game!!.let { g -> g.ints("cards").indices.none { g.ints("found")[it] < 0 && it != 2 && g.ints("cards")[it] >= 0 } })
    }
}
