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
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.games.myTurn
import app.relay.ui.Page
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The three games on screen, with the real server as referee: every move is made by touching what a player sees. */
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
    @Test fun shadesAgainstTheApp() = play("vannam", 8, "=Ink", "=Marigold", "=Leaf", "=Rose", "can be played", "Pass", "Draw a card")

    /** The same tables in the dark theme, at the size and sharpness of the pictures on the website. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun homewardAtNight() { dark(); play("ludo", 12, "Move here", "Roll", look = "-dark") }
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun shadesAtNight() { dark(); play("vannam", 6, "=Ink", "=Marigold", "=Leaf", "=Rose", "can be played", "Pass", "Draw a card", look = "-dark") }
    private fun dark() { runBlocking { e.save { it.copy(theme = Theme.DARK) } }; rule.waitForIdle() }

    @Test fun bazaarAgainstTheApp() = play("santhai", 12, "Roll the dice", "Buy for", "Leave the auction", "Decline the trade", "Pay ", "Do not buy", "End turn")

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
}
