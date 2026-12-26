package app.relay

import app.relay.ui.plain
import androidx.compose.ui.test.performScrollTo
import android.provider.Settings.Global
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Dawns
import app.relay.ui.Daylight
import app.relay.ui.Met
import app.relay.ui.Page
import app.relay.ui.Spot
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The film of the places, with a paused clock and the real pages: several moments of every movement, day and night, in build/shots/film. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class FilmTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private val others = ArrayList<Phone>()

    @Before fun setUp() { relay = Relay(); Daylight.held = 10f }
    @After fun tearDown() { Daylight.held = null; plain = false; others.forEach { it.close() }; app.phone.close(); relay.close() }

    private fun begin(people: Int = 4) {
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        val said = listOf("Bring both books", "The boat leaves at six", "Photos from the garden", "Whose turn is it?")
        listOf("Contact" to "contact_one", "Host" to "host", "Guest" to "guest", "Player" to "player").take(people).forEachIndexed { i, (n, h) ->
            val p = rule.work { relay.join(n, h) }; others += p; rule.work { befriend(app.phone, p) }
            rule.work { p.e.chats.send(app.phone.id, said[i]); until("arrives") { app.phone.text(p.id).any { it.body == said[i] } } }
        }
        rule.see("Chats"); rule.clock(24)
    }
    private fun calls() = rule.work {
        val t = e.now() - 3_600_000
        fun put(i: Int, who: Phone, mine: Boolean, seconds: Int, end: Int) = CallRow("c$i", who.id, if (mine) app.phone.id else who.id, mine, i % 2 == 0, t - i * 4_000_000, if (seconds > 0) t - i * 4_000_000 else 0, t - i * 4_000_000 + seconds * 1000L, end, true)
        listOf(put(1, others[0], false, 2_460, CallEnd.DONE), put(2, others[1], true, 95, CallEnd.DONE), put(3, others[2], false, 0, CallEnd.MISSED), put(4, others[3], true, 900, CallEnd.DONE), put(5, others[0], false, 12, CallEnd.DONE), put(6, others[1], false, 0, CallEnd.MISSED), put(7, others[2], true, 3_300, CallEnd.DONE)).forEach { e.chats.saveCall(it) }
    }
    /** From here on things move, and only as far as the test lets the clock run. */
    private fun moving(afterwards: () -> Unit = {}) {
        Global.putFloat(app.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle(); afterwards(); rule.waitForIdle(); rule.clock(24); rule.mainClock.autoAdvance = false; pass(1_500)
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun shot(name: String) = captureScreenRoboImage("build/shots/film/$name.png")
    private fun moments(name: String, vararg at: Long) { var was = 0L; at.forEach { t -> pass(t - was); was = t; shot("$name-${t}ms") } }
    /** The store answers in its own time, which the paused clock does not know. */
    private fun soon(text: String) { for (i in 0..60) { if (rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).isNotEmpty()) return; Thread.sleep(40); pass(16) }; throw AssertionError("not there: $text. There is: ${rule.words()}") }
    private fun touch(text: String) { soon(text); press(text) }
    private fun press(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).onLast().performClick()
    private fun look(night: Boolean) { Daylight.held = if (night) 22.5f else 10f; rule.work { e.save { it.copy(theme = if (night) Theme.DARK else Theme.LIGHT) } } }
    private fun bothWays(block: (String) -> Unit) { for (n in listOf(false, true)) { look(n); block(if (n) "night" else "day") } }

    /** 1. The cloth of each place, as it hangs there, still. */
    @Test fun theClothOfEachPlace() {
        begin(); calls()
        for ((hour, name) in listOf(7f to "morning", 12.5f to "noon", 18.4f to "evening", 23f to "night")) {
            Daylight.held = hour; rule.work { e.save { it.copy(theme = if (hour == 23f) Theme.DARK else Theme.LIGHT) } }
            rule.activityRule.scenario.recreate(); rule.clock(24); rule.see("Chats"); rule.shot("film/1-hour-$name")
        }
        bothWays { t ->
            rule.runOnUiThread { nav.home() }; rule.activityRule.scenario.recreate(); rule.clock(24); rule.see("Chats")
            for (s in Spot.entries) { rule.runOnUiThread { nav.home(); nav.tab = s }; rule.waitForIdle(); rule.shot("film/1-place-${s.name.lowercase()}-$t") }
            for ((p, n) in listOf(Page.You to "you", Page.Settings() to "settings", Page.Settings("privacy") to "privacy", Page.Info(others[0].id) to "contact", Page.Info(others[2].id) to "contact2", Page.Profile to "profile")) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle(); rule.shot("film/1-page-$n-$t") }
        }
    }

    /** 1. The same cloth on phones before Android 13, which have no shader: hanging, gathered, drawn aside, and as the two cloths of the vault. */
    @Test fun theClothOfAnOlderPhone() {
        plain = true
        begin(); calls(); rule.work { app.graph.vault.create("258025"); app.graph.vault.close() }; moving()
        bothWays { t ->
            rule.runOnUiThread { nav.home(); nav.tab = Spot.CHATS }; pass(1_500); shot("1-old-chats-$t")
            touch("Calls"); moments("1-old-turn-$t", 112); pass(1_000)
            rule.runOnUiThread { nav.go(Page.Info(others[0].id)) }; pass(1_500); shot("1-old-contact-$t")
            rule.runOnUiThread { nav.home(); nav.go(Page.Vault) }; pass(1_500); shot("1-old-vault-$t")
        }
    }

    /** 1. Scrolled, the cloth gathers into the bar; pulled down it falls open, and pulled further it is plucked. */
    @Test fun theClothGathersAndIsPlucked() {
        begin(); calls(); rule.runOnUiThread { nav.go(Page.Settings()) }; moving()
        bothWays { t ->
            pass(1_500)
            rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.7f)); moveBy(Offset(0f, -60f)); moveBy(Offset(0f, -90f)) }; pass(16); shot("1-gather-$t-1")
            rule.onRoot().performTouchInput { moveBy(Offset(0f, -90f)) }; pass(16); shot("1-gather-$t-2")
            rule.onRoot().performTouchInput { moveBy(Offset(0f, -300f)) }; pass(32); rule.onRoot().performTouchInput { up() }; pass(900); shot("1-gather-$t-3-slim")
            rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.3f)); moveBy(Offset(0f, 300f)); moveBy(Offset(0f, 500f)); moveBy(Offset(0f, 300f)) }; pass(16); shot("1-pull-$t-1")
            rule.onRoot().performTouchInput { up() }; moments("1-pluck-$t", 32, 96, 192, 400); pass(1_500)
        }
    }

    /** 2. From the icon to the list. */
    @Test fun theAppOpens() {
        begin(); moving()
        for (first in listOf(true, false)) for (night in listOf(false, true)) {
            look(night); Dawns.forget(app, first)
            rule.activityRule.scenario.recreate(); rule.clock(24)
            val n = "2-${if (first) "first" else "again"}-${if (night) "night" else "day"}"
            if (first) moments(n, 16, 100, 200, 300, 400, 500, 600, 700, 900) else moments(n, 16, 80, 140, 200, 300)
            pass(1_000)
        }
    }

    /** 3. The room turns, to both sides. */
    @Test fun theRoomTurns() {
        begin(); calls(); moving()
        bothWays { t ->
            rule.runOnUiThread { nav.tab = Spot.CHATS }; pass(1_500)
            touch("Calls"); moments("3-calls-$t", 16, 64, 112, 176, 256, 400); pass(1_000)
            touch("Status"); moments("3-status-$t", 48, 112, 192); pass(1_000)
        }
    }

    /** 4. The row becomes the page, and goes back into its row. */
    @Test fun theRowBecomesThePage() {
        begin(); calls(); moving()
        bothWays { t ->
            rule.runOnUiThread { nav.home(); nav.tab = Spot.CHATS }; pass(1_500)
            touch("The boat leaves"); moments("4-chat-$t", 16, 48, 96, 160, 240, 400); pass(1_000)
            rule.runOnUiThread { nav.back() }; moments("4-back-$t", 32, 96, 160, 240, 400); pass(1_000)
            touch("You"); moments("4-you-$t", 48, 112, 200, 400, 600); pass(1_000)
            rule.mainClock.autoAdvance = true; rule.onAllNodes(hasText("Settings")).onLast().performScrollTo(); rule.mainClock.autoAdvance = false; pass(1_000); rule.onAllNodes(hasText("Settings")).onLast().performClick(); moments("4-settings-$t", 48, 112, 200, 400); pass(1_000)
        }
    }

    /** 5. Switches, day and night, a colour, the threads of the calls. */
    @Test fun theSettingsMove() {
        begin(); calls(); moving()
        bothWays { t ->
            rule.runOnUiThread { nav.home(); nav.go(Page.Settings("privacy")) }; pass(1_500)
            touch("Read receipts"); moments("5-switch-$t", 32, 80, 128, 192, 320); pass(1_000)
            rule.runOnUiThread { nav.home(); nav.tab = Spot.CHATS }; pass(1_000)
            touch("Calls"); moments("5-threads-$t", 200, 400, 700, 1_000); pass(1_000)
            rule.runOnUiThread { nav.home(); nav.go(Page.Info(others[1].id)) }; pass(1_500)
        }
        look(false); rule.runOnUiThread { nav.home(); nav.go(Page.Settings()) }; pass(1_500)
        for ((k, n) in listOf("Night" to "nightfall", "Day" to "sunrise")) { touch(k); var i = 0; repeat(14) { pass(70); Thread.sleep(40); shot("5-$n-${"%02d".format(i++)}") }; pass(1_000) }
    }

    /** 5. Another colour runs into the cloth. */
    @Test fun theDyeRunsIn() {
        begin(1); moving()
        bothWays { t ->
            rule.runOnUiThread { nav.home(); nav.go(Page.Profile) }; pass(1_500)
            rule.onAllNodes(hasContentDescription(if (t == "day") "Spruce" else "Rose", substring = true)).onLast().performClick(); moments("5-dye-$t", 48, 160, 280, 420, 700); pass(1_000)
        }
    }

    /** 6. The seam is pulled tight, and cut. */
    @Test fun theVaultOpens() {
        begin(1); rule.work { app.graph.vault.create("258025"); app.graph.vault.close() }; moving()
        bothWays { t ->
            rule.runOnUiThread { nav.home(); nav.go(Page.Vault) }; pass(1_500); shot("6-shut-$t")
            "111111".forEach { d -> touch("$d"); pass(100) }; pass(600); shot("6-typed-$t")
            touch("Continue"); rule.waitUntil(20_000) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(16); rule.words().contains("Wrong") }; moments("6-wrong-$t", 48, 80, 128, 200, 320); pass(1_500)
            "258025".forEach { d -> touch("$d"); pass(60) }
            touch("Continue"); rule.waitUntil(20_000) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(16); app.graph.vault.space != null }; moments("6-open-$t", 16, 100, 180, 260, 340, 420, 520, 700)
            rule.work { app.graph.vault.close() }; pass(1_000)
        }
    }

    /** 7. The thread of the bar tears and is tied again; what is searched is pulled out of the cloth; two threads meet. */
    @Test fun lostFoundAndMet() {
        begin(); moving()
        bothWays { t ->
            rule.runOnUiThread { nav.home(); nav.tab = Spot.CHATS }; pass(1_500)
            touch("Search"); pass(1_500); rule.write("Search", "o"); moments("7-search-$t", 180, 260, 360, 520, 900)
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; pass(1_000)
            rule.runOnUiThread { nav.met = Met(others[0].id, app.phone.id, "Contact", "Local User") }; moments("7-met-$t", 80, 200, 340, 480, 640, 800, 1_000, 1_250)
            pass(1_000)
        }
        // The service goes away and comes back.
        look(false); pass(500); relay.down(); rule.waitUntil(30_000) { rule.waitForIdle(); e.online.value != Online.ON }
        pass(4_000); moments("7-lost", 48, 144, 300, 700, 1_500)
        relay.up(); rule.runOnUiThread { e.kick() }; rule.waitUntil(60_000) { rule.waitForIdle(); e.online.value == Online.ON }
        moments("7-found", 48, 144, 300, 460, 620, 800, 1_100)
    }
}
