package app.relay

import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Assistant.Task
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.ui.AssistantLock
import app.relay.ui.Daylight
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.ui.Talk
import app.relay.ui.Turn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The lock of the assistant, with the person's own code. A finger and the phone's own lock need Android itself: scripts/device/volume.py, assistant. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class AssistantLockTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private val lock get() = app.graph.assistantLock
    private lateinit var relay: Relay
    private val secret = "The blue pot hides the key"

    @Before fun setUp() {
        Talk.turns.clear(); Daylight.held = 10f; relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, ai = true, theme = Theme.LIGHT) }; app.graph.code.set("258025") }
        rule.see("Chats")
    }
    @After fun tearDown() { Talk.turns.clear(); Daylight.held = null; app.phone.close(); relay.close() }

    private fun turn(text: String = secret) = Turn(Task.ASK, "Where is the key?", "", null).also { t -> t.text = text; t.busy = false; rule.runOnUiThread { Talk.turns += t } }
    private fun locked(asked: Boolean = true) = rule.work { e.save { it.copy(aiLock = true, aiLockAsked = asked) } }
    private fun page() { rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT }; rule.waitForIdle() }
    private fun chats() { rule.runOnUiThread { nav.tab = Spot.CHATS }; rule.see("Chats"); rule.waitForIdle() }
    private fun code(c: String) { c.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
    private fun asks() = rule.see("Your code for this app")
    private fun away() { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }
    private fun later(seconds: Long) = ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds))
    private fun hides(why: String) { val w = rule.words(); assertFalse("$why: $w", secret in w || "Where is the key?" in w) }
    private fun noLock() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(false)
        org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(app.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(false)
    }

    // ---- the offer

    @Test fun offeredOnceWithOneTouch() {
        page(); rule.see("Lock the assistant?"); rule.tap("Lock it"); rule.gone("Lock the assistant?")
        assertTrue(e.settings.value.run { aiLock && aiLockAsked }); rule.see("Sum up a chat") // whoever switched it on is not asked at once
        turn(); rule.see(secret); away(); asks(); hides("left"); code("258025"); rule.see(secret)
    }

    @Test fun notNowIsNeverAskedAgain() {
        page(); rule.tap("Not now"); rule.gone("Lock the assistant?"); chats(); page(); rule.see("Sum up a chat"); assertFalse("Lock the assistant?" in rule.words())
        rule.activityRule.scenario.recreate(); rule.see("Sum up a chat"); assertFalse("Lock the assistant?" in rule.words()); assertFalse(e.settings.value.aiLock)
        away(); rule.see("Sum up a chat")
    }

    // ---- closed means closed

    @Test fun nothingIsSeenBeforeTheCode() {
        turn(); locked(); page(); asks(); hides("at once")
        code("111111"); rule.see("Wrong code"); hides("a wrong code"); rule.tap("Close"); rule.see("Locked"); hides("no code")
        assertTrue("nor in the recent apps", rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        rule.tap("Open"); code("258025"); rule.see(secret); assertTrue("also while it is open", rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        chats(); rule.holds("the other places as before") { rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0 }
    }

    /** Picture by picture: also while the room turns to the assistant, and after the phone was turned. */
    @Test fun notForAMoment() {
        turn(); locked(); rule.mainClock.autoAdvance = false
        rule.runOnUiThread { nav.tab = Spot.ASSISTANT }
        repeat(40) { rule.mainClock.advanceTimeByFrame(); hides("picture $it") }
        rule.mainClock.autoAdvance = true; asks()
        rule.activityRule.scenario.recreate(); hides("turned"); rule.see("Locked"); hides("turned and at rest")
        rule.runOnUiThread { rule.activity.asking.value = null }; rule.tap("Open"); code("258025"); rule.see(secret)
        rule.activityRule.scenario.recreate(); rule.see(secret); assertEquals("open stays open when the phone is turned", null, rule.activity.asking.value)
    }

    @Test fun leavingTheAppShutsIt() {
        turn(); locked(); page(); asks(); code("258025"); rule.see(secret)
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Half a question"); rule.waitForIdle()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); assertFalse("at once, not when it is opened again", lock.open.value)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); asks(); hides("back"); assertFalse("Half a question" in rule.words())
        code("258025"); rule.see(secret); rule.see("Half a question")
    }

    @Test fun aShortMomentElsewhereIsNoLeaving() {
        turn(); locked(); page(); asks(); code("258025"); rule.see(secret)
        chats(); later(5); page(); rule.see(secret); assertEquals(null, rule.activity.asking.value)
        chats(); later(31); page(); hides("long away"); asks(); code("258025"); rule.see(secret)
        rule.runOnUiThread { nav.go(Page.Settings("assistant")) }; rule.see("Lock the assistant"); later(31); rule.runOnUiThread { nav.back() }; hides("back from another page"); asks()
    }

    /** What is being written belongs to the app: it goes on behind the lock and is there afterwards. */
    @Test fun theAnswerGoesOn() {
        locked(); page(); asks(); code("258025"); rule.see("Sum up a chat")
        val t = Turn(Task.ASK, "Where is the key?", "", null).apply { text = "The blue" }; rule.runOnUiThread { Talk.turns += t }; rule.see("The blue")
        away(); asks(); rule.runOnUiThread { t.text = secret; t.busy = false }; hides("written while it was locked"); code("258025"); rule.see(secret)
    }

    /** No way from outside leads past it: there is no address for it, and "Ask about this chat" ends before the same lock. */
    @Test fun noWayAroundIt() {
        turn(); locked()
        for (to in listOf("assistant", "assistant/1", "settings/assistant")) { rule.arrives(Intent(Intent.ACTION_VIEW, Uri.parse("open:$to")).setPackage(app.packageName)); rule.see("Chats"); hides(to) }
        assertTrue("no shortcut", androidx.core.content.pm.ShortcutManagerCompat.getDynamicShortcuts(app).none { "ssistant" in it.shortLabel })
        app.graph.assistant.about("nobody", "Contact"); page(); asks(); hides("asked about a chat"); assertFalse("Reading: Contact" in rule.words())
        code("258025"); rule.see(secret)
    }

    // ---- with the lock of the app

    /** Whoever locks the assistant beside the app wants to be asked for it: having opened the app a moment ago does not open it. */
    @Test fun theLockOfTheAppDoesNotOpenTheAssistant() {
        turn(); locked(); rule.work { e.save { it.copy(lock = true, lockAfter = 0) } }; page(); asks(); code("258025"); rule.see(secret)
        away(); rule.see("Forgot the code?"); hides("the app is locked"); code("258025"); rule.see("Locked"); hides("the app is open, the assistant is not"); asks(); code("258025"); rule.see(secret)
    }

    /** The question was put away, and the app was left: it comes again by itself. It stayed away until the lock was switched off and on (31 December, a real phone). */
    @Test fun putAwayOnceItAsksAgainAfterLeaving() {
        turn(); locked(); page(); asks(); rule.tap("Close"); rule.see("Locked"); assertEquals("not at once again", null, rule.activity.asking.value)
        away(); asks(); hides("asked again"); rule.tap("Close"); rule.see("Locked")
        rule.activityRule.scenario.recreate(); rule.see("Locked"); assertEquals("turning the phone is no leaving", null, rule.activity.asking.value)
        away(); asks(); code("258025"); rule.see(secret)
    }

    @Test fun longAfterTheLockOfTheAppItAsks() {
        turn(); locked(); rule.runOnUiThread { app.graph.lock.open() }; later(40); page(); hides("40 seconds later"); asks()
    }

    // ---- on and off

    @Test fun theSwitchIsInTwoPlaces() {
        rule.runOnUiThread { nav.go(Page.Settings("assistant")) }; rule.tap("Lock the assistant"); rule.holds("on") { e.settings.value.aiLock }
        rule.see("What you talked about opens with your code for this app")
        rule.runOnUiThread { nav.back(); nav.go(Page.Settings("privacy")) }; rule.tap("Lock the assistant"); rule.see("Stop locking the assistant")
        code("111111"); rule.see("Wrong code"); rule.tap("Close"); assertTrue("not without the code", e.settings.value.aiLock)
        rule.tap("Lock the assistant"); code("258025"); rule.holds("off") { !e.settings.value.aiLock }
        turn(); page(); rule.see(secret)
        rule.work { e.save { it.copy(ai = false) } }; rule.runOnUiThread { nav.go(Page.Settings("privacy")) }; rule.see("Lock the app"); assertFalse("without an assistant no row about it", "Lock the assistant" in rule.words())
    }

    /** A phone without any lock: the person first chooses a code, and it goes on opening the assistant when the app is no longer locked with it. */
    @Test fun withoutALockACodeComesFirst() {
        rule.work { app.graph.code.off() }; noLock(); page(); rule.tap("Lock it"); rule.see("The assistant needs a lock"); rule.tap("Cancel"); assertFalse(e.settings.value.aiLock)
        rule.tap("Lock it"); rule.tap("Choose a code"); rule.see("4 to 16 digits"); code("1470"); rule.see("The same code again"); code("1470"); rule.holds("on") { e.settings.value.aiLock && app.graph.code.on.value }
        turn(); away(); asks(); hides("left"); code("1470"); rule.see(secret)
        rule.work { e.save { it.copy(lock = true) } }; rule.runOnUiThread { nav.go(Page.Settings("privacy")) }; rule.tap("Lock the app"); code("1470"); rule.see("Your code stays: it opens the assistant."); assertTrue(app.graph.code.on.value)
    }

    /** The phone's lock was taken away after the assistant was locked with it: nobody is shut out, and nobody comes in without a new code. */
    @Test fun thePhoneLostItsLock() {
        turn(); locked(); rule.work { app.graph.code.off() }; noLock(); page(); rule.see("Locked"); hides("no lock left")
        rule.tap("Open"); rule.see("The assistant needs a lock"); hides("asked for a code"); rule.tap("Choose a code"); code("1470"); code("1470"); rule.see(secret)
    }

    @Test fun switchedOffNothingChanges() { turn(); rule.work { e.save { it.copy(aiLockAsked = true) } }; page(); rule.see(secret); away(); rule.see(secret); chats(); later(600); page(); rule.see(secret) }

    @Test fun theRuleAlone() {
        rule.runOnUiThread {
            assertFalse(lock.open.value); lock.here(); assertFalse("nobody came through anything", lock.open.value)
            lock.unlock(); lock.away(); later(AssistantLock.SHORT / 1000 - 1); lock.here(); assertTrue(lock.open.value)
            lock.away(); later(AssistantLock.SHORT / 1000 + 1); lock.here(); assertFalse(lock.open.value)
            app.graph.lock.open(); lock.here(); assertFalse("the lock of the app is another one", lock.open.value); lock.unlock(); lock.shut(); lock.here(); assertFalse("left since", lock.open.value)
        }
    }

    // ---- pictures

    private fun looks(name: String, theme: Int) {
        rule.work { e.save { it.copy(theme = theme) } }; page(); rule.see("Lock the assistant?"); rule.shot("assistant-lock/offer-$name")
        if (!name.startsWith("small")) for (w in listOf("Lock it", "Not now")) assertTrue("$w is whole without scrolling", rule.whole(w)); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
        locked(); rule.runOnUiThread { lock.shut(); }; asks(); rule.shot("assistant-lock/code-$name"); rule.runOnUiThread { rule.activity.asking.value = null }
        rule.see("Locked"); rule.shot("assistant-lock/shut-$name"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
        rule.runOnUiThread { nav.go(Page.Settings("assistant")) }; rule.see("Lock the assistant"); rule.shot("assistant-lock/settings-$name"); assertEquals(emptyList<String>(), rule.crooked())
    }
    @Test fun looksByDay() = looks("day", Theme.LIGHT)
    @Test fun looksByNight() { Daylight.held = 22.5f; looks("night", Theme.DARK) }
    @Config(qualifiers = "w384dp-h760dp-xhdpi") @Test fun offeredWholeOnAnOrdinaryPhone() {
        rule.work { app.graph.code.off() }; page(); rule.see("Lock the assistant?"); rule.shot("assistant-lock/offer-ordinary"); for (w in listOf("Lock it", "Not now")) assertTrue("$w is in sight", rule.whole(w))
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = looks("small-large", Theme.LIGHT)
    @Config(qualifiers = "w1280dp-h800dp-mdpi") @Test fun looksOnATablet() = looks("tablet", Theme.DARK)
}
