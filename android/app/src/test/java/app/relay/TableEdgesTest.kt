package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Stage
import app.relay.core.Event
import app.relay.core.Kv
import app.relay.core.mono
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.SHORT_OPENING
import app.relay.core.Room
import app.relay.core.Seat
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.games.Tables
import app.relay.games.Tally
import app.relay.games.action
import app.relay.games.closing
import app.relay.games.myTurn
import app.relay.ui.Page
import app.relay.work.Notifier
import java.io.File
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.After
import app.relay.games.about
import app.relay.games.gameKinds
import app.relay.ui.gameName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The rare moments around a game table, with the real service: restarts, two phones, lost ways back, refusals. */
@RunWith(RobolectricTestRunner::class)
class TableEdgesTest {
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

    private fun until(what: String, seconds: Int = 20, ok: () -> Boolean) =
        try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what: ${tables()}. There is: ${rule.words()}", x) }
    private fun tables() = app.graph.tables.rooms.value
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun home() { rule.runOnUiThread { nav.home() }; rule.see("Chats") }
    private fun titles() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }
    private fun swipe() = app.getSystemService(NotificationManager::class.java).cancelAll()
    /** The service with short waits, before anybody has a table. */
    private fun timers(vararg v: Pair<String, String>) {
        relay.down()
        val f = File(relay.dir, "config.json")
        val o = Json.parseToJsonElement(f.readText()).jsonObject
        f.writeText(JsonObject(o + ("vars" to JsonObject((SHORT_OPENING + v).mapValues { JsonPrimitive(it.value) }))).toString())
        relay.up(); e.kick(); other.e.kick()
        runBlocking { app.phone.online(); other.online() }
    }
    /** A running game of two, this person begins; opened over the service, with no page in front. */
    private fun game(kind: String = "beads", four: Boolean = true): Room = rule.work {
        val t = app.graph.tables.create(kind, 0)
        if (!four) app.graph.tables.four(t.id, false)
        other.e.net().joinRoom(t.id, t.secret, turns = false) // of Hushword the kind where all guess at once
        app.graph.tables.op(t.id, "start")
        e.net().room(t.id)
    }
    private fun drop(col: Int) = action("drop") { put("col", col) }
    private suspend fun mine(col: Int, id: String) = app.graph.tables.act(id, drop(col))
    private suspend fun theirs(col: Int, id: String) { other.e.net().play(id, drop(col)) }

    // ---- what is said of a table

    /** The app is ended and starts anew, or the line comes back: the service tells of every table again, the person hears nothing twice. */
    /** Called back to the table, but the game was over before the person came: nobody waits there any more, and nothing says so. */
    @Test fun aCallBackGoesWhenTheGameIsOver() {
        val t = game()
        until("it began") { "Your turn" in titles() }
        fun tell(r: Room) { rule.work { e.events.emit(Event.Table(r)) }; rule.waitForIdle() }
        val called = rule.work { e.net().room(t.id) }.copy(calledAt = System.currentTimeMillis())
        tell(called)
        until("they wait") { "The others are waiting for you at the table" in titles() }
        tell(called.copy(status = "done", turnAt = 0))
        until("nobody waits any more") { "The others are waiting for you at the table" !in titles() }
    }

    /** The table is only the small window of a call: the board is not seen there, and the turn is said. With the board in front it is not. */
    @Test fun aTurnIsSaidWhileTheTableIsASmallWindow() {
        val t = game(); until("it began") { "Your turn" in titles() }
        go(Page.Game(t.id)); until("at the table") { e.open.value == "game/${t.id}" }
        rule.runOnUiThread { app.graph.visible.value = true; app.graph.aside.value = false }; swipe()
        rule.work { mine(0, t.id); theirs(1, t.id); kotlinx.coroutines.delay(1_000) }; rule.waitForIdle(); assertFalse("the board is seen", "Your turn" in titles())
        rule.runOnUiThread { app.graph.aside.value = true }
        rule.work { mine(2, t.id); theirs(3, t.id) }
        until("said beside the small window") { "Your turn" in titles() }
        rule.runOnUiThread { app.graph.aside.value = false }
    }

    @Test fun aTurnIsSaidOnceAlsoAfterANewStart() {
        val t = game()
        rule.work { mine(0, t.id); theirs(1, t.id) }
        val since = rule.work { e.net().room(t.id).turnAt } // the first turn was said too: this one is meant
        until("my turn is said") { runBlocking { e.tx { kv(Notifier.SAID) } }?.decodeToString().orEmpty().contains("$since") && "Your turn" in titles() }
        swipe()
        val before = e.connects.value
        relay.down(); relay.up(); e.kick()
        until("a new line") { e.connects.value > before && e.online.value == Online.ON }
        val anew = Notifier(app.graph)
        rule.runOnUiThread { anew.start(e) }
        rule.waitForIdle()
        val now = rule.work { e.net().room(t.id) }
        rule.work { e.events.emit(Event.Table(now)); kotlinx.coroutines.delay(500) }
        rule.waitForIdle()
        assertTrue("nothing twice: ${titles()}", titles().isEmpty())
        rule.work { mine(0, t.id); theirs(1, t.id) }
        until("the next turn is said") { "Your turn" in titles() }
    }

    /** The other phone of this person makes the move: "Your turn" goes here too. */
    @Test fun aMoveOnTheOtherPhoneTakesYourTurnAway() {
        val t = game()
        rule.work { mine(0, t.id); theirs(1, t.id) }
        until("my turn is said") { "Your turn" in titles() }
        rule.work { e.net().play(t.id, drop(0)) } // not through this phone's own table keeper
        until("it is gone") { titles().isEmpty() }
    }

    /** Nudged in one turn and again in a later one: both are heard. The service begins to count anew each turn. */
    @Test fun aNudgeInALaterTurnIsHeardToo() {
        timers("NUDGE_AFTER_MS" to "1200")
        val t = game()
        repeat(2) { round ->
            until("Contact may nudge ($round)") { rule.work { other.e.net().room(t.id) }.canNudge }
            rule.work { other.e.net().roomOp(t.id, "nudge") }
            until("nudge $round is heard") { "The others are waiting for your move" in titles() }
            swipe()
            rule.work { mine(round, t.id); theirs(6, t.id) }
            until("my turn again") { tables()[t.id]!!.myTurn() }
        }
    }

    /** Called back while this phone has no connection: it hears of it when it is back. */
    @Test fun aCallBackWaitsForThePhone() {
        val t = game()
        rule.work { mine(0, t.id) } // Contact's turn: nothing else is news
        until("quiet") { titles().isEmpty() }
        e.wanted.value = false
        until("no connection") { e.online.value != Online.ON }
        rule.work { other.e.net().roomOp(t.id, "call", 0) }
        e.wanted.value = true; e.kick()
        until("the call back is heard", 40) { "The others are waiting for you at the table" in titles() }
        swipe()
        rule.work { other.e.net().at(t.id); kotlinx.coroutines.delay(700) }
        rule.waitForIdle()
        assertTrue("once: ${titles()}", titles().isEmpty())
    }

    /** Where all guess at once it is always everybody's turn: the start is news, and that somebody has finished; a guess is not. */
    @Test fun inHushwordTheOneWhoStillGuessesHearsThatOthersAreDone() {
        val t = game("words")
        until("the start is news") { "Your turn" in titles() }
        swipe()
        rule.work { other.e.net().play(t.id, action("guess") { put("cloth", 0); put("word", "stone") }); kotlinx.coroutines.delay(700) }
        rule.waitForIdle()
        assertTrue("a guess is no news: ${titles()}", titles().isEmpty())
        rule.work { other.e.net().play(t.id, action("stop")) }
        until("somebody is done") { "The other one has stopped" in titles() }
        // The same with one word, each on their own rows.
        val u = game("words", four = false)
        swipe()
        rule.work { other.e.net().play(u.id, action("stop")) }
        until("somebody is done with one word") { "The others are waiting for your word" in titles() }
    }

    /** The person has turned the app's notifications off in Android: the game goes on without them. */
    @Test fun withoutTheRightToNotifyTheGameGoesOn() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        val t = game()
        rule.work { mine(0, t.id); theirs(1, t.id) }
        until("my turn") { tables()[t.id]!!.myTurn() }
        go(Page.Game(t.id))
        until("the board is there") { e.open.value == "game/${t.id}" }
        rule.work { mine(2, t.id) }
        until("moved") { !tables()[t.id]!!.myTurn() }
    }

    // ---- leaving

    /** Left on another phone of this person: the table goes here without a word, and leaving it again is no error. */
    @Test fun aTableLeftOnTheOtherPhoneGoesQuietly() {
        val t = game()
        until("the table") { t.id in tables() }
        val now = rule.work { e.net().room(t.id).also { e.net().leaveRoom(t.id) } } // as the other phone does it; the service tells this one (edges.test.ts)
        app.graph.tables.keep(now.copy(left = true), null)
        until("gone here") { t.id !in tables() }
        assertTrue("not called closed: ${app.graph.tables.closed.value}", app.graph.tables.closed.value.isEmpty())
        assertFalse("no turn is waited for any more: ${titles()}", "Your turn" in titles())
        rule.work { app.graph.tables.leave(t.id) }
        // Left here, from the list of the tables: the sign goes too.
        val u = game()
        rule.work { mine(0, u.id); theirs(1, u.id) }
        until("the turn is said") { "Your turn" in titles() }
        rule.work { app.graph.tables.leave(u.id) }
        until("and not any more") { "Your turn" !in titles() }
    }

    /** The invitation cannot be sent: no empty table stays behind. */
    @Test fun noEmptyTableStaysWhenTheInvitationFails() {
        val failed = rule.work { runCatching { app.graph.tables.open("beads") { error("not sent") } } }
        assertEquals("not sent", failed.exceptionOrNull()?.message)
        assertTrue("nothing here", tables().isEmpty())
        assertTrue("nothing at the service", rule.work { e.net().rooms().rooms }.isEmpty())
    }

    // ---- the way between pages

    /** From one table straight to another, as a notification does it: this person is at the second one. */
    @Test fun fromOneTableToTheOther() {
        val a = game(); val b = game("words")
        go(Page.Game(a.id)); until("at the first") { e.open.value == "game/${a.id}" }
        rule.runOnUiThread { nav.home(); nav.go(Page.Game(b.id)) }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle()
        assertEquals("game/${b.id}", e.open.value)
        until("the others see it") { rule.work { other.e.net().room(b.id) }.here.contains(0) }
        home()
        until("left") { e.open.value == null }
    }

    /** Back in the same moment as "Play against the app": the person stays where they went, and the table is one touch away. */
    @Test fun goingBackWhileATableIsOpened() {
        go(Page.NewGame("beads"))
        rule.see("Play against the app")
        val m = hasText("Play against the app", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)
        val tap = rule.onAllNodes(m).fetchSemanticsNodes(false).first().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { tap(); nav.back() }
        rule.see("Your table is open. You find it under Play.")
        assertFalse("not pulled to the table: ${nav.stack}", nav.stack.any { it is Page.Game })
        rule.tap("Open")
        rule.see("Start the game")
    }

    /** The chat over the table is read like any chat: what comes is read at once and rings nowhere. */
    @Test fun whatComesIntoTheChatOverTheTableIsRead() {
        go(Page.NewGame("words", other.id))
        rule.tap("Open a table")
        rule.see("The others do not see your hints")
        rule.tap("Open chat")
        until("the chat is in front, and what was said of it before is gone") { e.beside.value == other.id && titles().none { it == "Contact" } }
        rule.work { other.e.chats.send(e.me.value!!.id, "I am on my way") }
        rule.see("I am on my way")
        until("read") { runBlocking { e.tx { unread(other.id) } }.isEmpty() }
        assertTrue("no notification: ${titles()}", titles().none { it == "Contact" })
        assertTrue("still at the table: ${e.open.value}", e.open.value?.startsWith("game/") == true)
        rule.runOnUiThread { nav.home() }
        until("the chat is not in front any more") { e.beside.value == null }
    }

    // ---- at the board

    /** The common opening is touched: nothing happens, nothing can be moved before it is over, then it can. */
    @Test fun noMoveDuringTheCountIn() {
        timers("OPENING_MS" to "6000")
        val t = rule.work { app.graph.tables.create("beads", 30).also { other.e.net().joinRoom(it.id, it.secret) } }
        go(Page.Game(t.id)); other.e.net().at(t.id)
        until("both here") { tables()[t.id]?.here == listOf(0, 1) }
        rule.tap("Start the game")
        until("the count-in") { (tables()[t.id]?.startsIn ?: 0) > 0 }
        val cloth = rule.onAllNodes(hasTestTag("beginning"))
        until("the opening is seen") { cloth.fetchSemanticsNodes(false).isNotEmpty() }
        cloth.onFirst().performTouchInput { click() }
        rule.waitForIdle(); assertTrue("a touch does not take it away", cloth.fetchSemanticsNodes(false).isNotEmpty())
        rule.see("Get ready: the game begins in")
        assertTrue("nothing to do yet: ${offers()}", offers().none { it.startsWith("Drop on") })
        until("now it can") { offers().any { it.startsWith("Drop on") } }
        assertFalse("nothing was refused", "has not begun yet" in rule.words())
    }
    private fun offers() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes(false)
        .flatMap { it.config.getOrNull(SemanticsActions.CustomActions).orEmpty() }.map { it.label }

    /** Two quick touches: one move goes, the second is dropped and not said to be an error. */
    @Test fun aSecondQuickTouchIsNoSecondMove() {
        val t = game()
        val rev = tables()[t.id]!!.rev
        rule.work { coroutineScope { listOf(async { mine(2, t.id) }, async { mine(3, t.id) }).awaitAll() } }
        assertEquals("one move", rev + 1, rule.work { e.net().room(t.id) }.rev)
        until("nothing on its way") { app.graph.tables.pending.value.isEmpty() }
    }

    /** Somebody this person has blocked sits at the table: the game itself goes on, and the table can be left at any time. */
    @Test fun aBlockedContactAtTheTable() {
        val t = game()
        rule.work { e.chats.block(other.id, true); mine(0, t.id); theirs(1, t.id) }
        until("their move is here") { tables()[t.id]!!.myTurn() }
        go(Page.Game(t.id))
        until("the board") { offers().any { it.startsWith("Drop on") } }
        rule.work { app.graph.tables.leave(t.id) }
        until("left") { t.id !in tables() }
    }

    /** What was asked about a table, or sent, just before it is left comes after the leaving: the table does not come back. Sitting down again does. */
    @Test fun wordFromBeforeTheLeavingDoesNotBringTheTableBack() {
        val t = game()
        val old = tables()[t.id]!!; val before = mono()
        rule.work { app.graph.tables.leave(t.id) }
        app.graph.tables.keep(old, before)
        assertTrue("an answer that comes late", t.id !in tables())
        app.graph.tables.keep(old, null)
        assertTrue("what the service had sent by itself", t.id !in tables())
        app.graph.tables.take(listOf(old), before)
        assertTrue("the whole list, asked for before", t.id !in tables())
        Thread.sleep(5)
        app.graph.tables.keep(old, mono())
        assertTrue("asked for afterwards, as when somebody sits down again", t.id in tables())
        app.graph.tables.keep(old.copy(rev = old.rev + 1), null)
        assertEquals("and what the service says from then on counts", old.rev + 1, tables()[t.id]!!.rev)
    }

    /** A table of the game that was taken out says so and offers nothing else. */
    @Test fun aTableOfTheGameThatWasTakenOut() {
        until("the list") { app.graph.tables.fresh.value }
        rule.runOnUiThread { app.graph.tables.keep(Room("oldroom1", "santhai", "s", 0, "playing", 1, listOf(Seat(e.me.value!!.id)), 0, 2, 4), null) }
        go(Page.Game("oldroom1"))
        rule.see("This game is no longer part of the app"); rule.gone("Bazaar"); rule.gone("Buy streets")
    }

    /** Nothing speaks of that game any more, and every game there is has a name and a line of its own. */
    @Test fun noTextSpeaksOfTheGameThatWasTakenOut() {
        val unknown = about("santhai")
        assertEquals("Game", gameName("santhai")); assertFalse(unknown, "street" in unknown || "money" in unknown)
        for (k in gameKinds) { assertTrue(k, gameName(k) != "Game" && about(k) != unknown) }
        assertEquals(gameKinds.size, gameKinds.map { about(it) }.toSet().size)
    }

    // ---- what the phone keeps

    /** What was written down is damaged: it is left out, and the service's list fills the page. */
    @Test fun damagedSavedTablesAreLeftOut() {
        val t = game()
        rule.work { e.tx { put(Kv("games/tables", "{broken".encodeToByteArray())); put(Kv("games/said", "[1".encodeToByteArray())); put(Kv("games/scores", "x".encodeToByteArray())) } }
        val anew = Tables(app.graph)
        rule.runOnUiThread { anew.start(e) }
        rule.work { anew.refresh() }
        assertEquals(setOf(t.id), anew.rooms.value.keys)
        assertNull(rule.work { Tables.lastScores(e) })
        val said = Notifier(app.graph)
        rule.runOnUiThread { said.start(e) }
        rule.work { mine(0, t.id); theirs(1, t.id) }
        until("still said") { "Your turn" in titles() }
    }

    /** The app is ended while a move waits for the connection: nothing of the move is kept, it is still my turn, and the next move counts once. */
    @Test fun anAppEndedWhileAMoveWaitsKeepsTheTurn() {
        val t = game()
        val rev = tables()[t.id]!!.rev
        relay.down()
        until("no connection") { e.online.value != Online.ON }
        val process = Job()
        CoroutineScope(process + Dispatchers.Main).launch { runCatching { mine(2, t.id) } }
        until("the move waits") { t.id in app.graph.tables.pending.value }
        rule.runOnUiThread { process.cancel() }
        until("it is gone with the app") { app.graph.tables.pending.value.isEmpty() }
        val anew = Tables(app.graph)
        rule.runOnUiThread { anew.start(e) }
        until("the table is there without a connection, and it is my turn") { anew.rooms.value[t.id]?.myTurn() == true }
        relay.up(); e.kick(); rule.work { app.phone.online() }
        assertEquals("the service never had the move", rev, rule.work { e.net().room(t.id) }.rev)
        rule.work { anew.act(t.id, drop(4)) }
        assertEquals("one move", rev + 1, rule.work { e.net().room(t.id) }.rev)
    }

    /** No room to write down a table, a score or what was said: the game goes on, and is written down once there is room. */
    @Test fun aFullPhoneDoesNotStopTheGame() {
        val t = game()
        go(Page.Game(t.id)); until("the board") { offers().any { it.startsWith("Drop on") } }
        rule.work { e.tx { e.db.openHelper.writableDatabase.execSQL("CREATE TEMP TRIGGER full BEFORE INSERT ON Kv WHEN NEW.k LIKE 'games/%' BEGIN SELECT RAISE(FAIL, 'database or disk is full'); END") } }
        rule.work { mine(0, t.id); theirs(1, t.id); Tally.refresh(e) }
        until("my turn again") { tables()[t.id]!!.myTurn() }
        rule.work { e.tx { e.db.openHelper.writableDatabase.execSQL("DROP TRIGGER full") } }
        rule.work { mine(0, t.id) }
        val rev = tables()[t.id]!!.rev
        until("written down") { runBlocking { e.tx { kv("games/tables") } }?.decodeToString()?.contains("\"rev\":$rev") == true }
    }

    // ---- something comes over the table

    /** Half a word is typed when the app lock closes over the table, and when the phone is turned: it is still there. While locked, this person is not at the table. */
    @Test fun aHalfTypedWordStaysThroughTheLockAndATurnedPhone() {
        val t = game("words")
        go(Page.Game(t.id))
        for (x in listOf("R", "I", "V")) rule.tap(x)
        rule.see("typing: R I V")
        until("at the table") { runBlocking { other.e.net().room(t.id) }.here == listOf(0) }
        app.graph.lock.shown.value = true; rule.waitForIdle()
        until("not at the table while it is locked") { runBlocking { other.e.net().room(t.id) }.here.isEmpty() }
        app.graph.lock.shown.value = false; rule.waitForIdle()
        rule.see("typing: R I V")
        until("back at the table") { runBlocking { other.e.net().room(t.id) }.here == listOf(0) }
        val kept = app.packageManager.getActivityInfo(rule.activity.componentName, 0).configChanges
        assertTrue("Android leaves the page alone when the phone is turned", kept and ActivityInfo.CONFIG_ORIENTATION != 0 && kept and ActivityInfo.CONFIG_SCREEN_SIZE != 0)
        RuntimeEnvironment.setQualifiers("w892dp-h412dp-land")
        rule.runOnUiThread { val c = app.resources.configuration; rule.activity.onConfigurationChanged(c); rule.activity.window.decorView.dispatchConfigurationChanged(c) }
        rule.see("typing: R I V")
    }

    /** Somebody calls during a game: the board can be used until the call lies over it, then this person is away, and comes back to the same game. */
    @Test fun aCallOverTheTableTakesNothingFromTheGame() {
        val far = BenchGraph(app, other).also { it.state.value = Graph.State.Open(other.e); it.calls.start(other.e) }
        val t = game()
        go(Page.Game(t.id)); until("the board") { offers().any { it.startsWith("Drop on") } }
        rule.runOnUiThread { far.scope.launch { far.calls.ring(e.me.value!!.id, false) } }
        until("it rings") { app.graph.calls.now.value?.stage == Stage.ASKING }
        rule.work { mine(0, t.id); theirs(1, t.id) }
        until("the game goes on while it rings") { tables()[t.id]!!.myTurn() }
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED) // the page of the call lies over the app
        try {
            val end = System.nanoTime() + 20_000_000_000L
            while (runBlocking { other.e.net().room(t.id) }.here.isNotEmpty()) {
                check(System.nanoTime() < end) { "still said to be at the table" }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)); Thread.sleep(50)
            }
            rule.runOnUiThread { app.graph.calls.decline() }
        } finally { rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED) }
        until("back at the table") { runBlocking { other.e.net().room(t.id) }.here == listOf(0) }
        until("the board waits for me") { offers().any { it.startsWith("Drop on") } }
        val rev = tables()[t.id]!!.rev
        rule.work { mine(3, t.id) }
        assertEquals(rev + 1, rule.work { e.net().room(t.id) }.rev)
    }

    /** The scores without a connection: what the service told last. */
    @Test fun scoresWithoutAConnection() {
        val t = game("words")
        rule.work { other.e.net().play(t.id, action("stop")); e.net().play(t.id, action("stop")) }
        rule.work { Tally.refresh(e) }
        val kept = rule.work { Tables.lastScores(e) }
        assertNotNull(kept); assertTrue("$kept", kept!!.any { it.with == other.id && it.kind == "words" })
        relay.down()
        rule.work { Tally.refresh(e) }
        go(Page.HeadToHead(other.id))
        rule.see("level at 0 each with 1 draw")
        rule.see("Play again")
    }

    /** Two days before a table goes for being forgotten it says when; before that, and for a table that stays, nothing. */
    @Test fun aForgottenTableSaysWhenItGoes() {
        val now = 1_800_000_000_000L; val day = 86_400_000L
        val t = Room("r", "beads", "s", 0, "playing", 1, emptyList(), 0, 2, 2)
        assertNull(closing(app, t, now))
        assertNull(closing(app, t.copy(until = now + 2 * day + 1), now))
        assertTrue(closing(app, t.copy(until = now + 2 * day), now)!!.contains("The table will be removed"))
        assertTrue(closing(app, t.copy(until = now + 1000), now)!!.contains("unless somebody plays"))
    }
}
